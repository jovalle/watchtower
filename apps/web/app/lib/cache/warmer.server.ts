/**
 * Throttled, cancellable background warmer for Plex library artwork.
 * Crawls movie and show sections in priority order (catalog -> seasons & cast -> episodes),
 * deduplicates jobs by canonical image cache key, and populates the shared disk cache.
 */

import { getServerConfig, type ServerConfig } from "~/lib/config/server-config.server";
import { env } from "~/lib/env.server";
import { PLEX_HEADERS } from "~/lib/plex/constants";
import { resolveImageTarget, type ResolvedImageTarget } from "~/lib/plex/image-proxy.server";
import type { PlexCollection, PlexMediaItem, PlexMetadata, PlexRole } from "~/lib/plex/types";
import {
  buildImageCacheKey,
  getOrFetchCachedImage,
  hasCachedImage,
  ImageFetchError,
  isImmutableImageTarget,
  pruneImageCache,
} from "./image-cache.server";

export type WarmPhase =
  | "idle"
  | "catalog"
  | "seasons_and_cast"
  | "episodes"
  | "done"
  | "stopped"
  | "error";

export interface WarmOptions {
  includeEpisodes?: boolean; // default true
  castLimitPerTitle?: number; // default 15 (matches web CastRow)
  localConcurrency?: number; // default 3
  externalConcurrency?: number; // default 2
  localDelayMs?: number; // default 50
  externalDelayMs?: number; // default 200
}

export interface WarmStatus {
  running: boolean;
  phase: WarmPhase;
  total: number;
  completed: number;
  skipped: number;
  failed: number;
  bytesWritten: number;
  startedAt: number | null;
  finishedAt: number | null;
  lastError: string | null;
}

const DEFAULT_CAST_LIMIT = 15;
const DEFAULT_LOCAL_CONCURRENCY = 3;
const DEFAULT_EXTERNAL_CONCURRENCY = 2;
const DEFAULT_LOCAL_DELAY_MS = 50;
const DEFAULT_EXTERNAL_DELAY_MS = 200;
const METADATA_BATCH_SIZE = 20;
const PLEX_PAGE_SIZE = 1000;
const MAX_RETRIES = 2;
const BASE_BACKOFF_MS = 1000;
const MAX_BACKOFF_MS = 60_000;
const REQUEST_TIMEOUT_MS = 30_000;
const INITIAL_SCHEDULE_DELAY_MS = 30_000;
const REPEAT_SCHEDULE_INTERVAL_MS = 6 * 60 * 60 * 1000;
const VALID_RATING_KEY = /^[A-Za-z0-9_-]+$/;

interface NormalizedWarmOptions {
  includeEpisodes: boolean;
  castLimitPerTitle: number;
  localConcurrency: number;
  externalConcurrency: number;
  localDelayMs: number;
  externalDelayMs: number;
}

interface WarmJob {
  cacheKey: string;
  target: ResolvedImageTarget;
  immutable: boolean;
}

interface RateBucket {
  concurrency: number;
  delayMs: number;
  backoffUntil: number;
  nextLaunchAt: number;
  gate: Promise<void>;
}

interface PlexDirectorySection {
  key?: string | number;
  type?: string;
  title?: string;
}

interface PlexActorDirectoryEntry {
  thumb?: string;
}

interface PlexPageContainer<T> {
  MediaContainer?: {
    totalSize?: number;
    Metadata?: T[];
    Directory?: T[];
  };
}

const status: WarmStatus = {
  running: false,
  phase: "idle",
  total: 0,
  completed: 0,
  skipped: 0,
  failed: 0,
  bytesWritten: 0,
  startedAt: null,
  finishedAt: null,
  lastError: null,
};

let activeRunId: symbol | null = null;
let activeAbortController: AbortController | null = null;
let scheduled = false;

function snapshotStatus(): WarmStatus {
  return { ...status };
}

function isRunActive(runId: symbol, signal: AbortSignal): boolean {
  return activeRunId === runId && !signal.aborted;
}

function unrefTimer(timer: unknown): void {
  if (
    typeof timer === "object" &&
    timer !== null &&
    "unref" in timer &&
    typeof (timer as { unref: unknown }).unref === "function"
  ) {
    (timer as { unref: () => void }).unref();
  }
}

function clampInt(value: number | undefined, fallback: number, min: number): number {
  if (value === undefined || !Number.isFinite(value)) return fallback;
  return Math.max(min, Math.floor(value));
}

function normalizeOptions(options?: WarmOptions): NormalizedWarmOptions {
  return {
    includeEpisodes: options?.includeEpisodes ?? true,
    castLimitPerTitle: clampInt(options?.castLimitPerTitle, DEFAULT_CAST_LIMIT, 0),
    localConcurrency: clampInt(options?.localConcurrency, DEFAULT_LOCAL_CONCURRENCY, 1),
    externalConcurrency: clampInt(options?.externalConcurrency, DEFAULT_EXTERNAL_CONCURRENCY, 1),
    localDelayMs: clampInt(options?.localDelayMs, DEFAULT_LOCAL_DELAY_MS, 0),
    externalDelayMs: clampInt(options?.externalDelayMs, DEFAULT_EXTERNAL_DELAY_MS, 0),
  };
}

function createRateBucket(concurrency: number, delayMs: number): RateBucket {
  return {
    concurrency,
    delayMs,
    backoffUntil: 0,
    nextLaunchAt: 0,
    gate: Promise.resolve(),
  };
}

function sanitizeErrorMessage(error: unknown, token?: string): string {
  const raw = error instanceof Error ? error.message : String(error || "Unknown error");
  let sanitized = raw.replace(/X-Plex-Token=[^&\s]+/gi, "X-Plex-Token=[redacted]");
  if (token && token.length > 0) {
    sanitized = sanitized.split(token).join("[redacted]");
    const encoded = encodeURIComponent(token);
    if (encoded !== token) {
      sanitized = sanitized.split(encoded).join("[redacted]");
    }
  }
  return sanitized;
}

function sleep(ms: number, signal?: AbortSignal): Promise<void> {
  if (ms <= 0 || signal?.aborted) return Promise.resolve();
  return new Promise((resolve) => {
    const onAbort = () => {
      clearTimeout(timer);
      resolve();
    };
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    unrefTimer(timer);
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

function parseRetryAfterMs(retryAfter: string | null | undefined): number | null {
  if (!retryAfter) return null;
  const trimmed = retryAfter.trim();
  if (/^\d+(?:\.\d+)?$/.test(trimmed)) {
    const seconds = Number(trimmed);
    if (Number.isFinite(seconds) && seconds >= 0) {
      return Math.min(MAX_BACKOFF_MS, Math.ceil(seconds * 1000));
    }
  }
  const dateMs = Date.parse(trimmed);
  if (!Number.isNaN(dateMs)) {
    return Math.min(MAX_BACKOFF_MS, Math.max(0, dateMs - Date.now()));
  }
  return null;
}

function computeBackoffMs(attempt: number, retryAfter?: string | null): number {
  const expMs = Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * 2 ** attempt);
  const parsedRetryAfter = parseRetryAfterMs(retryAfter);
  if (parsedRetryAfter !== null && parsedRetryAfter > 0) {
    return Math.min(MAX_BACKOFF_MS, parsedRetryAfter * 2 ** attempt);
  }
  return expMs;
}

function createAbortableAbortError(): Error {
  return Object.assign(new Error("Aborted"), { name: "AbortError" });
}

function createRequestSignal(
  parentSignal: AbortSignal,
  timeoutMs = REQUEST_TIMEOUT_MS
): { signal: AbortSignal; cleanup: () => void } {
  const controller = new AbortController();
  const onParentAbort = () => controller.abort(parentSignal.reason ?? createAbortableAbortError());
  if (parentSignal.aborted) {
    onParentAbort();
  } else {
    parentSignal.addEventListener("abort", onParentAbort, { once: true });
  }
  const timer = setTimeout(() => {
    controller.abort(new Error("Request timed out"));
  }, timeoutMs);
  unrefTimer(timer);

  return {
    signal: controller.signal,
    cleanup: () => {
      clearTimeout(timer);
      parentSignal.removeEventListener("abort", onParentAbort);
    },
  };
}

async function acquireRequestSlot(bucket: RateBucket, signal: AbortSignal): Promise<void> {
  const myTurn = bucket.gate.then(async () => {
    while (!signal.aborted) {
      const targetTime = Math.max(bucket.nextLaunchAt, bucket.backoffUntil);
      const waitMs = targetTime - Date.now();
      if (waitMs <= 0) break;
      await sleep(waitMs, signal);
    }
    if (signal.aborted) return;
    bucket.nextLaunchAt = Math.max(Date.now(), bucket.backoffUntil) + bucket.delayMs;
  });
  bucket.gate = myTurn.catch(() => {});
  await myTurn;
}

function createHttpFetchError(
  status: number,
  statusText: string,
  retryAfter: string | null,
  message: string,
  hitsPlexServer?: boolean
): ImageFetchError {
  const kind =
    status === 429
      ? "rate_limited"
      : status === 404
        ? "not_found"
        : status === 401
          ? "unauthorized"
          : "upstream_error";
  return new ImageFetchError({
    status,
    kind,
    retryAfter,
    statusText,
    hitsPlexServer,
    message,
  });
}

async function fetchPlexJson<T>(
  config: ServerConfig,
  pathAndQuery: string,
  signal: AbortSignal,
  options?: { allowNotFound?: boolean; bucket?: RateBucket }
): Promise<T | null> {
  const baseUrl = config.serverUrl.replace(/\/+$/, "");
  const url = `${baseUrl}${pathAndQuery}`;

  for (let attempt = 0; attempt <= MAX_RETRIES; attempt++) {
    if (signal.aborted) throw createAbortableAbortError();
    if (options?.bucket) {
      await acquireRequestSlot(options.bucket, signal);
      if (signal.aborted) throw createAbortableAbortError();
    }

    const { signal: reqSignal, cleanup } = createRequestSignal(signal);
    let retryDelayMs: number | null = null;
    let rateLimitedResponse: { status: number; retryAfter: string | null; statusText: string } | null = null;

    try {
      const response = await fetch(url, {
        headers: {
          ...PLEX_HEADERS,
          "X-Plex-Client-Identifier": env.PLEX_CLIENT_ID,
          "X-Plex-Token": config.token,
        },
        signal: reqSignal,
      });

      if (response.status === 429 || response.status === 503) {
        const retryAfter = response.headers.get("Retry-After");
        const statusText = response.statusText;
        const statusCode = response.status;
        await response.body?.cancel().catch(() => {});
        retryDelayMs = computeBackoffMs(attempt, retryAfter);
        if (options?.bucket) {
          options.bucket.backoffUntil = Math.max(options.bucket.backoffUntil, Date.now() + retryDelayMs);
        }
        rateLimitedResponse = { status: statusCode, retryAfter, statusText };
      } else if (response.status === 404 && options?.allowNotFound) {
        await response.body?.cancel().catch(() => {});
        return null;
      } else if (!response.ok) {
        await response.body?.cancel().catch(() => {});
        throw createHttpFetchError(
          response.status,
          response.statusText,
          response.headers.get("Retry-After"),
          `Plex API returned HTTP ${response.status}${
            response.statusText ? `: ${response.statusText}` : ""
          }`
        );
      } else {
        return (await response.json()) as T;
      }
    } finally {
      cleanup();
    }

    if (rateLimitedResponse) {
      if (attempt < MAX_RETRIES && retryDelayMs !== null) {
        await sleep(retryDelayMs, signal);
        continue;
      }
      throw createHttpFetchError(
        rateLimitedResponse.status,
        rateLimitedResponse.statusText,
        rateLimitedResponse.retryAfter,
        `Plex API returned HTTP ${rateLimitedResponse.status}`
      );
    }
  }

  return null;
}

async function fetchPagedMetadata<T>(
  config: ServerConfig,
  pathname: string,
  baseParams: Record<string, string>,
  signal: AbortSignal,
  options?: { allowNotFound?: boolean }
): Promise<T[]> {
  const results: T[] = [];
  let offset = 0;

  while (!signal.aborted) {
    const params = new URLSearchParams(baseParams);
    params.set("X-Plex-Container-Start", String(offset));
    params.set("X-Plex-Container-Size", String(PLEX_PAGE_SIZE));

    const payload = await fetchPlexJson<PlexPageContainer<T>>(
      config,
      `${pathname}?${params.toString()}`,
      signal,
      options
    );
    if (!payload) break;

    const container = payload.MediaContainer;
    const entries = container?.Metadata ?? [];
    results.push(...entries);
    if (entries.length === 0) break;

    offset += entries.length;
    const totalSize = container?.totalSize;
    if (totalSize !== undefined ? offset >= totalSize : entries.length < PLEX_PAGE_SIZE) {
      break;
    }
  }

  return results;
}

function enqueueJob(
  queue: WarmJob[],
  seenKeys: Set<string>,
  config: ServerConfig,
  rawPath: string | undefined | null,
  dims?: { width?: number; height?: number }
): void {
  if (!rawPath) return;
  const target = resolveImageTarget(rawPath, config.token, config.serverUrl, dims);
  if (!target) return;

  const cacheKey = buildImageCacheKey(config.machineIdentifier ?? null, target);
  if (seenKeys.has(cacheKey)) return;

  seenKeys.add(cacheKey);
  queue.push({
    cacheKey,
    target,
    immutable: isImmutableImageTarget(target),
  });
}

function enqueueCatalogArtwork(
  queue: WarmJob[],
  seenKeys: Set<string>,
  config: ServerConfig,
  entries: Array<{
    thumb?: string;
    art?: string;
    Image?: Array<{ type: string; url: string }>;
  }>
): void {
  for (const entry of entries) {
    enqueueJob(queue, seenKeys, config, entry.thumb, { width: 400, height: 600 });
  }
  for (const entry of entries) {
    enqueueJob(queue, seenKeys, config, entry.art, { width: 1280, height: 720 });
  }
  for (const entry of entries) {
    for (const image of entry.Image ?? []) {
      if (image.type === "clearLogo") {
        enqueueJob(queue, seenKeys, config, image.url);
      }
    }
  }
}

function enqueueRoles(
  queue: WarmJob[],
  seenKeys: Set<string>,
  config: ServerConfig,
  roles: PlexRole[] | undefined,
  castLimit: number
): void {
  if (!roles || castLimit <= 0) return;
  for (const role of roles.slice(0, castLimit)) {
    enqueueJob(queue, seenKeys, config, role.thumb, { width: 200, height: 300 });
  }
}

async function fetchUpstreamImage(
  target: ResolvedImageTarget,
  signal: AbortSignal
): Promise<{ data: Buffer; contentType: string }> {
  const { signal: reqSignal, cleanup } = createRequestSignal(signal);
  try {
    let response = await fetch(target.url, {
      headers: { Accept: "image/*" },
      signal: reqSignal,
    });
    const primaryHitsPlex = !target.isExternal || target.format === "webp";

    if (response.status === 429 || response.status === 503) {
      const retryAfter = response.headers.get("Retry-After");
      const statusText = response.statusText;
      const statusCode = response.status;
      await response.body?.cancel().catch(() => {});
      throw createHttpFetchError(
        statusCode,
        statusText,
        retryAfter,
        `Image upstream returned HTTP ${statusCode}`
      );
    }

    if (primaryHitsPlex && response.status === 401) {
      const statusText = response.statusText;
      await response.body?.cancel().catch(() => {});
      throw createHttpFetchError(
        401,
        statusText,
        null,
        "Plex authorization failed while fetching image",
        true
      );
    }

    if (!response.ok && response.status !== 404 && target.fallbackUrl) {
      await response.body?.cancel().catch(() => {});
      response = await fetch(target.fallbackUrl, {
        headers: { Accept: "image/*" },
        signal: reqSignal,
      });
    }

    if (!response.ok) {
      const statusCode = response.status;
      const statusText = response.statusText;
      const retryAfter = response.headers.get("Retry-After");
      await response.body?.cancel().catch(() => {});
      throw createHttpFetchError(
        statusCode,
        statusText,
        retryAfter,
        `Image upstream returned HTTP ${statusCode}`
      );
    }

    const rawContentType = response.headers.get("Content-Type") || "";
    if (!rawContentType.toLowerCase().startsWith("image/")) {
      await response.body?.cancel().catch(() => {});
      throw new ImageFetchError({
        status: 502,
        kind: "invalid_content",
        message: `Upstream returned non-image content type (${rawContentType || "none"})`,
      });
    }

    const contentType = rawContentType.replace(/^image\//i, "image/");
    const data = Buffer.from(await response.arrayBuffer());
    if (data.length === 0) {
      throw new ImageFetchError({
        status: 502,
        kind: "invalid_content",
        message: "Upstream returned an empty image body",
      });
    }

    return { data, contentType };
  } finally {
    cleanup();
  }
}

async function executeJob(
  job: WarmJob,
  bucket: RateBucket,
  runId: symbol,
  signal: AbortSignal,
  token: string
): Promise<void> {
  if (!isRunActive(runId, signal)) return;

  if (await hasCachedImage(job.cacheKey)) {
    if (isRunActive(runId, signal)) {
      status.skipped += 1;
    }
    return;
  }

  for (let attempt = 0; attempt <= MAX_RETRIES; attempt++) {
    await acquireRequestSlot(bucket, signal);
    if (!isRunActive(runId, signal)) return;

    try {
      const result = await getOrFetchCachedImage(
        job.cacheKey,
        () => fetchUpstreamImage(job.target, signal),
        { immutable: job.immutable }
      );
      if (!isRunActive(runId, signal)) return;

      if (!result) {
        status.failed += 1;
        status.lastError = "Upstream returned invalid image response";
        return;
      }

      if (result.hit) {
        status.skipped += 1;
        return;
      }

      status.completed += 1;
      status.bytesWritten += result.data.length;
      return;
    } catch (error) {
      if (!isRunActive(runId, signal)) return;

      const isRetryable =
        error instanceof ImageFetchError && (error.status === 429 || error.status === 503);
      if (isRetryable) {
        const delayMs = computeBackoffMs(attempt, error.retryAfter);
        bucket.backoffUntil = Math.max(bucket.backoffUntil, Date.now() + delayMs);
        if (attempt < MAX_RETRIES) {
          continue;
        }
      }

      status.failed += 1;
      status.lastError = sanitizeErrorMessage(error, token);
      return;
    }
  }
}

async function runJobBucket(
  jobs: WarmJob[],
  bucket: RateBucket,
  runId: symbol,
  signal: AbortSignal,
  token: string
): Promise<void> {
  if (jobs.length === 0) return;

  let nextIndex = 0;
  const workerCount = Math.min(bucket.concurrency, jobs.length);
  const workers = Array.from({ length: workerCount }, async () => {
    while (isRunActive(runId, signal)) {
      const index = nextIndex++;
      if (index >= jobs.length) break;
      await executeJob(jobs[index], bucket, runId, signal, token);
    }
  });

  await Promise.all(workers);
}

async function runPhase(
  phase: WarmPhase,
  jobs: WarmJob[],
  localBucket: RateBucket,
  externalBucket: RateBucket,
  runId: symbol,
  signal: AbortSignal,
  token: string
): Promise<void> {
  if (!isRunActive(runId, signal)) return;
  status.phase = phase;
  if (jobs.length === 0) return;

  const localJobs = jobs.filter((job) => !job.target.isExternal);
  const externalJobs = jobs.filter((job) => job.target.isExternal);

  await Promise.all([
    runJobBucket(localJobs, localBucket, runId, signal, token),
    runJobBucket(externalJobs, externalBucket, runId, signal, token),
  ]);
}

async function collectWarmJobs(
  config: ServerConfig,
  options: NormalizedWarmOptions,
  localBucket: RateBucket,
  runId: symbol,
  signal: AbortSignal
): Promise<{ phase1: WarmJob[]; phase2: WarmJob[]; phase3: WarmJob[] }> {
  const sectionsPayload = await fetchPlexJson<PlexPageContainer<PlexDirectorySection>>(
    config,
    "/library/sections",
    signal
  );
  const sections = (sectionsPayload?.MediaContainer?.Directory ?? []).filter(
    (section): section is PlexDirectorySection & { key: string | number; type: "movie" | "show" } =>
      (section.type === "movie" || section.type === "show") && section.key !== undefined
  );

  const seenKeys = new Set<string>();
  const phase1: WarmJob[] = [];
  const phase2: WarmJob[] = [];
  const phase3: WarmJob[] = [];

  const showSections: Array<{ key: string }> = [];
  const fallbackRolesByKey = new Map<string, PlexRole[]>();
  const orderedRatingKeys: string[] = [];
  const seenRatingKeys = new Set<string>();

  const catalogEntries: Array<{
    thumb?: string;
    art?: string;
    Image?: Array<{ type: string; url: string }>;
  }> = [];

  for (const section of sections) {
    if (!isRunActive(runId, signal)) return { phase1, phase2, phase3 };
    const sectionKey = String(section.key);
    if (section.type === "show") {
      showSections.push({ key: sectionKey });
    }

    const items = await fetchPagedMetadata<PlexMediaItem>(
      config,
      `/library/sections/${sectionKey}/all`,
      {},
      signal
    );
    for (const item of items) {
      catalogEntries.push(item);
      if (
        typeof item.ratingKey === "string" &&
        VALID_RATING_KEY.test(item.ratingKey) &&
        !seenRatingKeys.has(item.ratingKey)
      ) {
        seenRatingKeys.add(item.ratingKey);
        orderedRatingKeys.push(item.ratingKey);
        if (item.Role && item.Role.length > 0) {
          fallbackRolesByKey.set(item.ratingKey, item.Role);
        }
      }
    }

    const collections = await fetchPagedMetadata<PlexCollection>(
      config,
      `/library/sections/${sectionKey}/collections`,
      {},
      signal,
      { allowNotFound: true }
    );
    for (const collection of collections) {
      catalogEntries.push(collection);
    }
  }

  enqueueCatalogArtwork(phase1, seenKeys, config, catalogEntries);
  if (isRunActive(runId, signal)) {
    status.total = phase1.length;
  }

  for (const showSection of showSections) {
    if (!isRunActive(runId, signal)) return { phase1, phase2, phase3 };
    const seasons = await fetchPagedMetadata<PlexMediaItem>(
      config,
      `/library/sections/${showSection.key}/all`,
      { type: "3" },
      signal,
      { allowNotFound: true }
    );
    for (const season of seasons) {
      enqueueJob(phase2, seenKeys, config, season.thumb, { width: 400, height: 600 });
    }
  }

  for (const section of sections) {
    if (!isRunActive(runId, signal)) return { phase1, phase2, phase3 };
    const sectionKey = String(section.key);
    const actorPayload = await fetchPlexJson<PlexPageContainer<PlexActorDirectoryEntry>>(
      config,
      `/library/sections/${sectionKey}/actor`,
      signal,
      { allowNotFound: true }
    );
    const actors = [
      ...(actorPayload?.MediaContainer?.Directory ?? []),
      ...(actorPayload?.MediaContainer?.Metadata ?? []),
    ];
    for (const actor of actors) {
      enqueueJob(phase2, seenKeys, config, actor.thumb, { width: 200, height: 300 });
    }
  }

  if (options.castLimitPerTitle > 0 && orderedRatingKeys.length > 0) {
    for (let i = 0; i < orderedRatingKeys.length; i += METADATA_BATCH_SIZE) {
      if (!isRunActive(runId, signal)) return { phase1, phase2, phase3 };
      const batch = orderedRatingKeys.slice(i, i + METADATA_BATCH_SIZE);
      const returnedKeys = new Set<string>();

      try {
        const batchPayload = await fetchPlexJson<PlexPageContainer<PlexMetadata>>(
          config,
          `/library/metadata/${batch.join(",")}`,
          signal,
          { allowNotFound: true, bucket: localBucket }
        );
        for (const item of batchPayload?.MediaContainer?.Metadata ?? []) {
          if (item.ratingKey) returnedKeys.add(item.ratingKey);
          enqueueRoles(phase2, seenKeys, config, item.Role, options.castLimitPerTitle);
        }
      } catch (error) {
        if (!isRunActive(runId, signal)) return { phase1, phase2, phase3 };
        if (error instanceof ImageFetchError && error.kind === "unauthorized") {
          throw error;
        }
        status.lastError = sanitizeErrorMessage(error, config.token);
      }

      for (const ratingKey of batch) {
        if (!returnedKeys.has(ratingKey)) {
          enqueueRoles(
            phase2,
            seenKeys,
            config,
            fallbackRolesByKey.get(ratingKey),
            options.castLimitPerTitle
          );
        }
      }
    }
  }

  if (isRunActive(runId, signal)) {
    status.total = phase1.length + phase2.length;
  }

  if (options.includeEpisodes) {
    for (const showSection of showSections) {
      if (!isRunActive(runId, signal)) return { phase1, phase2, phase3 };
      const episodes = await fetchPagedMetadata<PlexMediaItem>(
        config,
        `/library/sections/${showSection.key}/all`,
        { type: "4" },
        signal,
        { allowNotFound: true }
      );
      for (const episode of episodes) {
        enqueueJob(phase3, seenKeys, config, episode.thumb, { width: 640, height: 360 });
      }
    }
    if (isRunActive(runId, signal)) {
      status.total = phase1.length + phase2.length + phase3.length;
    }
  }

  return { phase1, phase2, phase3 };
}

async function runWarm(
  config: ServerConfig,
  options: NormalizedWarmOptions,
  runId: symbol,
  controller: AbortController
): Promise<void> {
  const signal = controller.signal;
  const localBucket = createRateBucket(options.localConcurrency, options.localDelayMs);
  const externalBucket = createRateBucket(options.externalConcurrency, options.externalDelayMs);

  try {
    const { phase1, phase2, phase3 } = await collectWarmJobs(
      config,
      options,
      localBucket,
      runId,
      signal
    );

    await runPhase("catalog", phase1, localBucket, externalBucket, runId, signal, config.token);
    await runPhase(
      "seasons_and_cast",
      phase2,
      localBucket,
      externalBucket,
      runId,
      signal,
      config.token
    );
    if (options.includeEpisodes) {
      await runPhase("episodes", phase3, localBucket, externalBucket, runId, signal, config.token);
    }

    if (!isRunActive(runId, signal)) return;

    await pruneImageCache().catch((error) => {
      console.error("[ArtworkWarmer] Failed to prune image cache:", error);
    });

    if (!isRunActive(runId, signal)) return;

    activeRunId = null;
    activeAbortController = null;
    status.running = false;
    status.phase = "done";
    status.finishedAt = Date.now();
  } catch (error) {
    if (!isRunActive(runId, signal)) return;

    activeRunId = null;
    activeAbortController = null;
    status.running = false;
    status.phase = "error";
    status.finishedAt = Date.now();
    status.lastError = sanitizeErrorMessage(error, config.token);
  } finally {
    if (activeRunId === runId) {
      activeRunId = null;
      activeAbortController = null;
      status.running = false;
    }
  }
}

export function startArtworkWarm(options?: WarmOptions): {
  started: boolean;
  status: WarmStatus;
} {
  if (status.running && activeRunId !== null) {
    return { started: false, status: snapshotStatus() };
  }

  const config = getServerConfig();
  if (!config) {
    status.running = false;
    status.phase = "error";
    status.finishedAt = Date.now();
    status.lastError = "Plex server is not configured";
    return { started: false, status: snapshotStatus() };
  }

  const runId = Symbol("artwork-warm-run");
  const controller = new AbortController();
  const normalized = normalizeOptions(options);

  activeRunId = runId;
  activeAbortController = controller;
  status.running = true;
  status.phase = "catalog";
  status.total = 0;
  status.completed = 0;
  status.skipped = 0;
  status.failed = 0;
  status.bytesWritten = 0;
  status.startedAt = Date.now();
  status.finishedAt = null;
  status.lastError = null;

  void runWarm(config, normalized, runId, controller);

  return { started: true, status: snapshotStatus() };
}

export function stopArtworkWarm(): WarmStatus {
  if (!status.running || activeRunId === null) {
    return snapshotStatus();
  }

  const controller = activeAbortController;
  activeRunId = null;
  activeAbortController = null;
  status.running = false;
  status.phase = "stopped";
  status.finishedAt = Date.now();

  controller?.abort(createAbortableAbortError());
  return snapshotStatus();
}

export function getArtworkWarmStatus(): WarmStatus {
  return snapshotStatus();
}

export function scheduleArtworkWarm(): void {
  if (scheduled || process.env.IMAGE_WARMER_ENABLED?.toLowerCase() === "false") {
    return;
  }
  if (!getServerConfig()) {
    return;
  }

  scheduled = true;
  const initialTimer = setTimeout(() => {
    if (process.env.IMAGE_WARMER_ENABLED?.toLowerCase() === "false" || !getServerConfig()) {
      return;
    }
    void startArtworkWarm();

    const repeatTimer = setInterval(() => {
      if (process.env.IMAGE_WARMER_ENABLED?.toLowerCase() === "false" || !getServerConfig()) {
        return;
      }
      void startArtworkWarm();
    }, REPEAT_SCHEDULE_INTERVAL_MS);
    unrefTimer(repeatTimer);
  }, INITIAL_SCHEDULE_DELAY_MS);
  unrefTimer(initialTimer);
}
