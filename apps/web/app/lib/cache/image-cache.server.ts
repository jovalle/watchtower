/**
 * Server-side image caching with LRU memory cache, atomic disk persistence,
 * in-flight request deduplication, and LRU disk budget enforcement.
 *
 * Cache hierarchy:
 * 1. Memory (LRU) - fastest, limited size
 * 2. Disk ($DATA_PATH/images or IMAGE_CACHE_DIR) - survives restarts
 * 3. Upstream (Plex server or allowlisted external CDN) - source of truth
 */

import { LRUCache } from "lru-cache";
import * as fs from "node:fs/promises";
import * as path from "node:path";
import * as crypto from "node:crypto";
import { env } from "~/lib/env.server";
import type { ResolvedImageTarget } from "~/lib/plex/image-proxy.server";

// Configuration
const MEMORY_CACHE_MAX_SIZE = 100 * 1024 * 1024; // 100 MB max memory
const MEMORY_CACHE_MAX_ITEMS = 3000; // Max 3000 images in memory
const DEFAULT_DISK_CACHE_MAX_MB = 2048; // 2 GB default disk cap
const DISK_CACHE_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000; // 7 days for mutable entries
const ATIME_UPDATE_THRESHOLD_MS = 60 * 60 * 1000; // Throttle disk atime/mtime touch to once/hour
const PRUNE_WRITE_THRESHOLD_BYTES = 50 * 1024 * 1024; // Lazy prune after 50 MB written
const VERSIONED_PLEX_PATH = /\/(?:thumb|art|clearLogo)\/\d+(?:[/?]|$)/;

interface CachedImage {
  data: Buffer;
  contentType: string;
  cachedAt: number;
  immutable: boolean;
}

interface DiskMeta {
  contentType: string;
  cachedAt: number;
  immutable: boolean;
}

interface DiskEntry {
  filePath: string;
  size: number;
  lastAccessMs: number;
}

export type ImageFetchErrorKind =
  | "not_found"
  | "rate_limited"
  | "unauthorized"
  | "invalid_content"
  | "upstream_error"
  | "network_error";

export class ImageFetchError extends Error {
  readonly status: number;
  readonly kind: ImageFetchErrorKind;
  readonly retryAfter?: string | null;
  readonly statusText?: string;
  readonly hitsPlexServer?: boolean;

  constructor(options: {
    status: number;
    kind: ImageFetchErrorKind;
    message: string;
    retryAfter?: string | null;
    statusText?: string;
    hitsPlexServer?: boolean;
  }) {
    super(options.message);
    this.name = "ImageFetchError";
    this.status = options.status;
    this.kind = options.kind;
    this.retryAfter = options.retryAfter;
    this.statusText = options.statusText;
    this.hitsPlexServer = options.hitsPlexServer;
  }
}

export interface DiskCacheStats {
  diskBytes: number;
  diskMaxBytes: number;
  diskItems: number;
  memorySize: number;
  memoryItems: number;
  memoryMaxSize: number;
  cacheDir: string;
}

// Memory cache - stores actual image buffers
const memoryCache = new LRUCache<string, CachedImage>({
  max: MEMORY_CACHE_MAX_ITEMS,
  maxSize: MEMORY_CACHE_MAX_SIZE,
  sizeCalculation: (value) => value.data.length,
  ttl: 24 * 60 * 60 * 1000, // 24 hours in memory
});

// In-flight deduplication map for concurrent uncached fetches
const inFlight = new Map<
  string,
  Promise<{ data: Buffer; contentType: string; hit: boolean } | null>
>();

let initializedCacheDir: string | null = null;
let initializingCacheDir: string | null = null;
let diskCacheInitPromise: Promise<void> | null = null;
let bytesWrittenSincePrune = 0;
let activePrunePromise: Promise<{ removed: number; freedBytes: number }> | null = null;

function getDiskCacheDir(): string {
  return process.env.IMAGE_CACHE_DIR || path.join(env.DATA_PATH, "images");
}

function getDiskCacheMaxBytes(): number {
  const raw = process.env.IMAGE_CACHE_MAX_MB;
  if (raw !== undefined && raw !== "") {
    const parsed = Number(raw);
    if (Number.isFinite(parsed) && parsed > 0) {
      return Math.floor(parsed * 1024 * 1024);
    }
  }
  return DEFAULT_DISK_CACHE_MAX_MB * 1024 * 1024;
}

function toStorageHash(cacheKey: string): string {
  if (/^[a-f0-9]{64}$/.test(cacheKey)) {
    return cacheKey;
  }
  return crypto.createHash("sha256").update(cacheKey).digest("hex");
}

function getDiskPath(storageHash: string): string {
  const subDir = storageHash.substring(0, 2);
  return path.join(getDiskCacheDir(), subDir, `${storageHash}.cache`);
}

/**
 * Build a unified cache key shared across web and native image proxy routes.
 * External URLs omit serverMachineId so public assets are deduplicated globally.
 */
export function buildImageCacheKey(
  serverMachineId: string | null,
  target: Pick<
    ResolvedImageTarget,
    "isExternal" | "normalizedSource" | "width" | "height" | "format"
  >,
): string {
  const parts = target.isExternal
    ? ["external", target.normalizedSource, target.width, target.height, target.format]
    : [
        "plex",
        serverMachineId ?? "default",
        target.normalizedSource,
        target.width,
        target.height,
        target.format,
      ];
  return crypto.createHash("sha256").update(JSON.stringify(parts)).digest("hex");
}

/**
 * Determine whether a resolved image target points to an immutable/versioned resource.
 */
export function isImmutableImageTarget(
  target: Pick<ResolvedImageTarget, "isExternal" | "normalizedSource">,
): boolean {
  if (target.isExternal) {
    try {
      const url = new URL(target.normalizedSource);
      return (
        url.hostname === "image.tmdb.org" ||
        url.hostname === "metadata-static.plex.tv"
      );
    } catch {
      return false;
    }
  }
  return VERSIONED_PLEX_PATH.test(target.normalizedSource);
}

async function initDiskCache(): Promise<void> {
  const dir = getDiskCacheDir();
  if (initializedCacheDir === dir) return;

  if (!diskCacheInitPromise || initializingCacheDir !== dir) {
    initializingCacheDir = dir;
    diskCacheInitPromise = (async () => {
      try {
        await fs.mkdir(dir, { recursive: true });
        initializedCacheDir = dir;
        console.log(`[ImageCache] Disk cache initialized at ${dir}`);
      } catch (error) {
        console.error("[ImageCache] Failed to initialize disk cache:", error);
      } finally {
        if (initializingCacheDir === dir) {
          initializingCacheDir = null;
        }
        if (initializedCacheDir !== dir) {
          diskCacheInitPromise = null;
        }
      }
    })();
  }

  await diskCacheInitPromise;
}

function parseMeta(raw: string): DiskMeta | null {
  try {
    const parsed = JSON.parse(raw) as Partial<DiskMeta>;
    if (
      !parsed ||
      typeof parsed !== "object" ||
      typeof parsed.contentType !== "string" ||
      parsed.contentType.length === 0 ||
      typeof parsed.cachedAt !== "number" ||
      !Number.isFinite(parsed.cachedAt)
    ) {
      return null;
    }
    return {
      contentType: parsed.contentType,
      cachedAt: parsed.cachedAt,
      immutable: parsed.immutable === true,
    };
  } catch {
    return null;
  }
}

function isExpired(meta: DiskMeta): boolean {
  return !meta.immutable && Date.now() - meta.cachedAt > DISK_CACHE_MAX_AGE_MS;
}

async function removeDiskEntry(filePath: string, metaPath: string): Promise<void> {
  await Promise.all([
    fs.unlink(filePath).catch(() => {}),
    fs.unlink(metaPath).catch(() => {}),
  ]);
}

async function readFromDisk(storageHash: string): Promise<CachedImage | null> {
  const filePath = getDiskPath(storageHash);
  const metaPath = `${filePath}.meta`;

  try {
    const [data, metaRaw, stat] = await Promise.all([
      fs.readFile(filePath),
      fs.readFile(metaPath, "utf-8"),
      fs.stat(filePath),
    ]);

    const meta = parseMeta(metaRaw);
    if (data.length === 0 || !meta || isExpired(meta)) {
      await removeDiskEntry(filePath, metaPath);
      return null;
    }

    const lastAccess = Math.max(stat.atimeMs, stat.mtimeMs);
    if (Date.now() - lastAccess > ATIME_UPDATE_THRESHOLD_MS) {
      const now = new Date();
      await fs.utimes(filePath, now, now).catch(() => {});
    }

    return {
      data,
      contentType: meta.contentType,
      cachedAt: meta.cachedAt,
      immutable: meta.immutable,
    };
  } catch {
    return null;
  }
}

async function writeToDisk(storageHash: string, image: CachedImage): Promise<boolean> {
  const filePath = getDiskPath(storageHash);
  const metaPath = `${filePath}.meta`;
  const dir = path.dirname(filePath);
  const suffix = `.tmp.${process.pid}.${crypto.randomBytes(6).toString("hex")}`;
  const tmpFilePath = `${filePath}${suffix}`;
  const tmpMetaPath = `${metaPath}${suffix}`;

  try {
    await fs.mkdir(dir, { recursive: true });
    const metaJson = JSON.stringify({
      contentType: image.contentType,
      cachedAt: image.cachedAt,
      immutable: image.immutable,
    });

    await Promise.all([
      fs.writeFile(tmpFilePath, image.data),
      fs.writeFile(tmpMetaPath, metaJson, "utf-8"),
    ]);

    // Rename data before metadata so concurrent readers never see metadata without data
    await fs.rename(tmpFilePath, filePath);
    await fs.rename(tmpMetaPath, metaPath);
    return true;
  } catch (error) {
    console.error("[ImageCache] Failed to write to disk:", error);
    await Promise.all([
      fs.unlink(tmpFilePath).catch(() => {}),
      fs.unlink(tmpMetaPath).catch(() => {}),
    ]);
    return false;
  }
}

function recordBytesWritten(bytes: number): void {
  bytesWrittenSincePrune += bytes;
  if (bytesWrittenSincePrune >= PRUNE_WRITE_THRESHOLD_BYTES) {
    bytesWrittenSincePrune = 0;
    void pruneImageCache().catch((error) => {
      console.error("[ImageCache] Lazy prune failed:", error);
    });
  }
}

async function scanDiskCache(
  cacheDir: string,
): Promise<{ totalBytes: number; totalItems: number; entries: DiskEntry[] }> {
  const entries: DiskEntry[] = [];
  let totalBytes = 0;

  async function walk(dir: string): Promise<void> {
    let dirEntries;
    try {
      dirEntries = await fs.readdir(dir, { withFileTypes: true });
    } catch {
      return;
    }

    for (const item of dirEntries) {
      const fullPath = path.join(dir, item.name);
      if (item.isDirectory()) {
        await walk(fullPath);
      } else if (item.isFile() && item.name.endsWith(".cache") && !item.name.includes(".tmp.")) {
        try {
          const stat = await fs.stat(fullPath);
          entries.push({
            filePath: fullPath,
            size: stat.size,
            lastAccessMs: Math.max(stat.atimeMs, stat.mtimeMs),
          });
          totalBytes += stat.size;
        } catch {
          // File may have been evicted or expired concurrently
        }
      }
    }
  }

  await walk(cacheDir);
  return { totalBytes, totalItems: entries.length, entries };
}

async function runPrune(
  maxBytes?: number,
): Promise<{ removed: number; freedBytes: number }> {
  const limit = maxBytes ?? getDiskCacheMaxBytes();
  const targetBytes = Math.max(0, Math.floor(limit * 0.9));
  const cacheDir = getDiskCacheDir();
  const { totalBytes, entries } = await scanDiskCache(cacheDir);

  if (totalBytes <= targetBytes) {
    return { removed: 0, freedBytes: 0 };
  }

  entries.sort((a, b) => a.lastAccessMs - b.lastAccessMs);

  let currentBytes = totalBytes;
  let removed = 0;
  let freedBytes = 0;

  for (const entry of entries) {
    if (currentBytes <= targetBytes) break;
    await removeDiskEntry(entry.filePath, `${entry.filePath}.meta`);
    currentBytes -= entry.size;
    freedBytes += entry.size;
    removed += 1;
  }

  return { removed, freedBytes };
}

/**
 * Check whether a valid, non-expired entry exists in memory or on disk.
 */
export async function hasCachedImage(cacheKey: string): Promise<boolean> {
  if (memoryCache.has(cacheKey)) {
    return true;
  }

  const storageHash = toStorageHash(cacheKey);
  const filePath = getDiskPath(storageHash);
  const metaPath = `${filePath}.meta`;

  try {
    const [stat, metaRaw] = await Promise.all([
      fs.stat(filePath),
      fs.readFile(metaPath, "utf-8"),
    ]);
    const meta = parseMeta(metaRaw);
    if (stat.size === 0 || !meta || isExpired(meta)) {
      await removeDiskEntry(filePath, metaPath);
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

/**
 * Get an image from cache (memory or disk).
 */
export async function getCachedImage(
  imagePath: string,
): Promise<{ data: Buffer; contentType: string; cachedAt: number } | null> {
  const memCached = memoryCache.get(imagePath);
  if (memCached) {
    return memCached;
  }

  await initDiskCache();
  const diskCached = await readFromDisk(toStorageHash(imagePath));
  if (diskCached) {
    memoryCache.set(imagePath, diskCached);
    return diskCached;
  }

  return null;
}

/**
 * Store an image in cache (memory + atomic disk write).
 */
export async function setCachedImage(
  imagePath: string,
  data: Buffer,
  contentType: string,
  options?: { immutable?: boolean },
): Promise<void> {
  const image: CachedImage = {
    data,
    contentType,
    cachedAt: Date.now(),
    immutable: options?.immutable ?? false,
  };

  memoryCache.set(imagePath, image);

  await initDiskCache();
  const wrote = await writeToDisk(toStorageHash(imagePath), image);
  if (wrote) {
    recordBytesWritten(data.length);
  }
}

/**
 * Fetch an image from cache or coalesce concurrent upstream fetches into one request.
 * Never caches null responses, non-image content types, empty buffers, or thrown errors.
 */
export async function getOrFetchCachedImage(
  cacheKey: string,
  fetcher: () => Promise<{ data: Buffer; contentType: string } | null>,
  options?: { immutable?: boolean },
): Promise<{ data: Buffer; contentType: string; hit: boolean } | null> {
  const memCached = memoryCache.get(cacheKey);
  if (memCached && memCached.contentType.startsWith("image/")) {
    return {
      data: memCached.data,
      contentType: memCached.contentType,
      hit: true,
    };
  }

  const existing = inFlight.get(cacheKey);
  if (existing) {
    return existing;
  }

  const storageHash = toStorageHash(cacheKey);
  const promise = (async (): Promise<{
    data: Buffer;
    contentType: string;
    hit: boolean;
  } | null> => {
    await initDiskCache();
    const diskCached = await readFromDisk(storageHash);
    if (diskCached && diskCached.contentType.startsWith("image/")) {
      memoryCache.set(cacheKey, diskCached);
      return {
        data: diskCached.data,
        contentType: diskCached.contentType,
        hit: true,
      };
    }

    const fetched = await fetcher();
    if (
      !fetched ||
      !fetched.contentType.startsWith("image/") ||
      fetched.data.length === 0
    ) {
      return null;
    }

    const image: CachedImage = {
      data: fetched.data,
      contentType: fetched.contentType,
      cachedAt: Date.now(),
      immutable: options?.immutable ?? false,
    };
    memoryCache.set(cacheKey, image);
    const wrote = await writeToDisk(storageHash, image);
    if (wrote) {
      recordBytesWritten(image.data.length);
    }

    return {
      data: image.data,
      contentType: image.contentType,
      hit: false,
    };
  })().finally(() => {
    inFlight.delete(cacheKey);
  });

  inFlight.set(cacheKey, promise);
  return promise;
}

/**
 * Evict oldest-accessed disk cache files until disk usage is <= 90% of maxBytes.
 */
export async function pruneImageCache(
  maxBytes?: number,
): Promise<{ removed: number; freedBytes: number }> {
  if (activePrunePromise) {
    return activePrunePromise;
  }
  activePrunePromise = runPrune(maxBytes).finally(() => {
    activePrunePromise = null;
  });
  return activePrunePromise;
}

/**
 * Get memory cache statistics (synchronous, preserved for existing callers).
 */
export function getCacheStats(): {
  memorySize: number;
  memoryItems: number;
  memoryMaxSize: number;
} {
  return {
    memorySize: memoryCache.calculatedSize || 0,
    memoryItems: memoryCache.size,
    memoryMaxSize: MEMORY_CACHE_MAX_SIZE,
  };
}

/**
 * Get combined memory + disk cache statistics.
 */
export async function getDiskCacheStats(): Promise<DiskCacheStats> {
  const cacheDir = getDiskCacheDir();
  const diskMaxBytes = getDiskCacheMaxBytes();
  const { totalBytes, totalItems } = await scanDiskCache(cacheDir);

  return {
    diskBytes: totalBytes,
    diskMaxBytes,
    diskItems: totalItems,
    memorySize: memoryCache.calculatedSize || 0,
    memoryItems: memoryCache.size,
    memoryMaxSize: MEMORY_CACHE_MAX_SIZE,
    cacheDir,
  };
}

/**
 * Clear all memory and disk caches.
 */
export async function clearCache(): Promise<void> {
  memoryCache.clear();
  bytesWrittenSincePrune = 0;
  initializedCacheDir = null;
  initializingCacheDir = null;
  diskCacheInitPromise = null;

  const dir = getDiskCacheDir();
  try {
    await fs.rm(dir, { recursive: true, force: true });
    console.log("[ImageCache] Cache cleared");
  } catch (error) {
    console.error("[ImageCache] Failed to clear disk cache:", error);
  }
}
