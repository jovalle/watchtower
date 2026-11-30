import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import * as fs from "node:fs/promises";
import * as os from "node:os";
import * as path from "node:path";
import { resolveImageTarget } from "~/lib/plex/image-proxy.server";

describe("image-cache.server", () => {
  let tempDir: string;

  beforeEach(async () => {
    vi.resetModules();
    vi.useRealTimers();
    tempDir = await fs.mkdtemp(path.join(os.tmpdir(), "watchtower-cache-test-"));
    process.env.IMAGE_CACHE_DIR = tempDir;
    delete process.env.IMAGE_CACHE_MAX_MB;
  });

  afterEach(async () => {
    vi.useRealTimers();
    delete process.env.IMAGE_CACHE_DIR;
    delete process.env.IMAGE_CACHE_MAX_MB;
    await fs.rm(tempDir, { recursive: true, force: true });
  });

  async function loadCacheModule() {
    return await import("~/lib/cache/image-cache.server");
  }

  async function collectFiles(dir: string): Promise<string[]> {
    const results: string[] = [];
    let entries;
    try {
      entries = await fs.readdir(dir, { withFileTypes: true });
    } catch {
      return results;
    }
    for (const entry of entries) {
      const fullPath = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        results.push(...(await collectFiles(fullPath)));
      } else {
        results.push(fullPath);
      }
    }
    return results;
  }

  it("builds identical cache keys for web and native targets and omits serverMachineId for external hosts", async () => {
    const { buildImageCacheKey } = await loadCacheModule();
    const serverUrl = "http://plex:32400";

    const webPlexTarget = resolveImageTarget(
      "/library/metadata/1/thumb/1700000000?width=400&height=600",
      "web-secret-token",
      serverUrl
    )!;
    const nativePlexTarget = resolveImageTarget(
      "/library/metadata/1/thumb/1700000000",
      "native-secret-token",
      serverUrl,
      { width: 400, height: 600 }
    )!;

    const webKey = buildImageCacheKey("machine-1", webPlexTarget);
    const nativeKey = buildImageCacheKey("machine-1", nativePlexTarget);
    const otherServerKey = buildImageCacheKey("machine-2", nativePlexTarget);

    expect(webKey).toBe(nativeKey);
    expect(webKey).not.toBe(otherServerKey);
    expect(webKey).not.toContain("web-secret-token");
    expect(webKey).not.toContain("native-secret-token");

    const tmdbTarget = resolveImageTarget(
      "https://image.tmdb.org/t/p/w500/abc.jpg?X-Plex-Token=leak",
      "tok",
      serverUrl,
      { width: 400, height: 600 }
    )!;
    expect(buildImageCacheKey("machine-1", tmdbTarget)).toBe(
      buildImageCacheKey("machine-2", tmdbTarget)
    );
    expect(buildImageCacheKey("machine-1", tmdbTarget)).toBe(
      buildImageCacheKey(null, tmdbTarget)
    );

    const staticPlexTarget = resolveImageTarget(
      "https://metadata-static.plex.tv/people/actor.jpg",
      "tok",
      serverUrl,
      { width: 200, height: 300 }
    )!;
    expect(buildImageCacheKey("machine-1", staticPlexTarget)).toBe(
      buildImageCacheKey("machine-2", staticPlexTarget)
    );
  });

  it("writes atomically with no leftover temp files and persists across memory cache clears", async () => {
    const cache1 = await loadCacheModule();
    const payload = Buffer.from([0x52, 0x49, 0x46, 0x46, 1, 2, 3, 4]);
    const key = "plex:machine-1:/library/metadata/42/thumb/1700000000:400x600:webp";

    await cache1.setCachedImage(key, payload, "image/webp");

    const files = await collectFiles(tempDir);
    expect(files.some((f) => f.includes(".tmp"))).toBe(false);
    expect(files.some((f) => f.endsWith(".cache"))).toBe(true);
    expect(files.some((f) => f.endsWith(".meta"))).toBe(true);

    // Simulate process restart / memory cache clear by re-importing the module
    vi.resetModules();
    const cache2 = await loadCacheModule();

    expect(await cache2.hasCachedImage(key)).toBe(true);
    const loaded = await cache2.getCachedImage(key);
    expect(loaded).not.toBeNull();
    expect(loaded?.contentType).toBe("image/webp");
    expect(loaded?.data.equals(payload)).toBe(true);
  });

  it("keeps immutable entries beyond 7 days while expiring mutable entries after 7 days", async () => {
    const baseTime = new Date("2026-01-01T00:00:00Z").getTime();
    vi.useFakeTimers();
    vi.setSystemTime(baseTime);

    const cache1 = await loadCacheModule();
    const { buildImageCacheKey } = cache1;
    const serverUrl = "http://plex:32400";

    const immutableTarget = resolveImageTarget(
      "/library/metadata/1/thumb/1700000000",
      "tok",
      serverUrl,
      { width: 400, height: 600 }
    )!;
    const tmdbTarget = resolveImageTarget(
      "https://image.tmdb.org/t/p/w500/abc.jpg",
      "tok",
      serverUrl
    )!;
    const avatarTarget = resolveImageTarget(
      "https://plex.tv/users/123/avatar?c=1",
      "tok",
      serverUrl
    )!;

    const immutableKey = buildImageCacheKey("machine-1", immutableTarget);
    const tmdbKey = buildImageCacheKey("machine-1", tmdbTarget);
    const mutableKey = buildImageCacheKey("machine-1", avatarTarget);

    await cache1.setCachedImage(immutableKey, Buffer.from("plex-thumb"), "image/webp", {
      immutable: true,
    });
    await cache1.setCachedImage(tmdbKey, Buffer.from("tmdb-poster"), "image/jpeg", {
      immutable: true,
    });
    await cache1.setCachedImage(mutableKey, Buffer.from("avatar"), "image/png", {
      immutable: false,
    });

    // Advance 8 days and simulate cold memory cache
    vi.setSystemTime(baseTime + 8 * 24 * 60 * 60 * 1000);
    vi.resetModules();
    const cache2 = await loadCacheModule();

    expect(await cache2.hasCachedImage(immutableKey)).toBe(true);
    expect((await cache2.getCachedImage(immutableKey))?.data.toString()).toBe("plex-thumb");

    expect(await cache2.hasCachedImage(tmdbKey)).toBe(true);
    expect((await cache2.getCachedImage(tmdbKey))?.data.toString()).toBe("tmdb-poster");

    expect(await cache2.hasCachedImage(mutableKey)).toBe(false);
    expect(await cache2.getCachedImage(mutableKey)).toBeNull();
  });

  it("coalesces concurrent getOrFetchCachedImage calls and never caches null, non-images, or errors", async () => {
    const { getOrFetchCachedImage, hasCachedImage } = await loadCacheModule();

    let resolveFetch!: (value: { data: Buffer; contentType: string } | null) => void;
    const fetcher = vi.fn(
      () =>
        new Promise<{ data: Buffer; contentType: string } | null>((resolve) => {
          resolveFetch = resolve;
        })
    );

    const calls = Array.from({ length: 5 }, () =>
      getOrFetchCachedImage("coalesce-key", fetcher, { immutable: true })
    );

    await vi.waitFor(() => expect(fetcher).toHaveBeenCalledTimes(1));
    resolveFetch({ data: Buffer.from("webp-bytes"), contentType: "image/webp" });

    const results = await Promise.all(calls);
    expect(fetcher).toHaveBeenCalledTimes(1);
    for (const result of results) {
      expect(result?.contentType).toBe("image/webp");
      expect(result?.data.toString()).toBe("webp-bytes");
    }

    // Subsequent call hits cache without invoking fetcher
    const hitResult = await getOrFetchCachedImage("coalesce-key", fetcher, { immutable: true });
    expect(hitResult?.hit).toBe(true);
    expect(fetcher).toHaveBeenCalledTimes(1);

    // Null response is not cached
    const nullFetcher = vi.fn().mockResolvedValue(null);
    expect(await getOrFetchCachedImage("null-key", nullFetcher)).toBeNull();
    expect(await hasCachedImage("null-key")).toBe(false);
    expect(await getOrFetchCachedImage("null-key", nullFetcher)).toBeNull();
    expect(nullFetcher).toHaveBeenCalledTimes(2);

    // Non-image response is not cached
    const htmlFetcher = vi.fn().mockResolvedValue({
      data: Buffer.from("<html>error</html>"),
      contentType: "text/html",
    });
    expect(await getOrFetchCachedImage("html-key", htmlFetcher)).toBeNull();
    expect(await hasCachedImage("html-key")).toBe(false);

    // Thrown error is not cached and clears in-flight entry
    const errFetcher = vi
      .fn()
      .mockRejectedValueOnce(new Error("upstream down"))
      .mockResolvedValueOnce({ data: Buffer.from("ok"), contentType: "image/png" });
    await expect(getOrFetchCachedImage("err-key", errFetcher)).rejects.toThrow("upstream down");
    expect(await hasCachedImage("err-key")).toBe(false);
    const recovered = await getOrFetchCachedImage("err-key", errFetcher);
    expect(recovered?.data.toString()).toBe("ok");
    expect(errFetcher).toHaveBeenCalledTimes(2);
  });

  it("pruneImageCache evicts oldest-accessed files until disk usage is <= 90% of maxBytes", async () => {
    const cache = await loadCacheModule();

    const bufA = Buffer.alloc(1000, 1);
    const bufB = Buffer.alloc(1000, 2);
    const bufC = Buffer.alloc(1000, 3);

    await cache.setCachedImage("key-oldest", bufA, "image/webp", { immutable: true });
    await cache.setCachedImage("key-middle", bufB, "image/webp", { immutable: true });
    await cache.setCachedImage("key-newest", bufC, "image/webp", { immutable: true });

    const files = (await collectFiles(tempDir)).filter((f) => f.endsWith(".cache"));
    expect(files).toHaveLength(3);

    // Set deterministic access/mod times on the three .cache files
    const now = Date.now();
    const { default: crypto } = await import("node:crypto");
    const pathFor = (key: string) => {
      const hash = crypto.createHash("sha256").update(key).digest("hex");
      return path.join(tempDir, hash.substring(0, 2), `${hash}.cache`);
    };

    await fs.utimes(pathFor("key-oldest"), new Date(now - 30_000), new Date(now - 30_000));
    await fs.utimes(pathFor("key-middle"), new Date(now - 20_000), new Date(now - 20_000));
    await fs.utimes(pathFor("key-newest"), new Date(now - 10_000), new Date(now - 10_000));

    // Max 2000 bytes -> 90% target is 1800 bytes, so oldest and middle (2000 bytes) must be evicted to reach 1000 <= 1800
    const result = await cache.pruneImageCache(2000);
    expect(result.removed).toBe(2);
    expect(result.freedBytes).toBe(2000);

    const stats = await cache.getDiskCacheStats();
    expect(stats.diskBytes).toBeLessThanOrEqual(Math.floor(2000 * 0.9));
    expect(stats.diskItems).toBe(1);
    expect(stats.cacheDir).toBe(tempDir);

    // Evict memory cache to verify disk state directly
    vi.resetModules();
    const cacheAfter = await loadCacheModule();
    expect(await cacheAfter.hasCachedImage("key-oldest")).toBe(false);
    expect(await cacheAfter.hasCachedImage("key-middle")).toBe(false);
    expect(await cacheAfter.hasCachedImage("key-newest")).toBe(true);
  });
});
