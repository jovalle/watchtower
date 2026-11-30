# Artwork Caching and Library Pre-Warmer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Persist, resize (WebP), deduplicate, and pre-warm Watchtower's library artwork on disk so web and Android clients load covers, backdrops, logos, episode stills, and actor photos locally in ~615–850 MB without hammering Plex or hitting external rate limits.

**Architecture:** Route Plex artwork and Plex-hosted cast portraits through Plex's native `/photo/:/transcode?format=webp` endpoint (zero extra native dependencies, ~20–30x smaller than raw originals), store entries in a persistent LRU-capped disk cache under `$DATA_PATH/images` shared across web and native APIs with in-flight coalescing, route remaining uncached Discover/TMDB images through the same proxy cache, and add a throttled, cancellable background warmer with Settings UI controls.

**Tech Stack:** Remix v2, Express, Node 22+, TypeScript, Vitest, Plex `/photo/:/transcode`, Coil 3 (Android).

**Spec:** Empirical library audit and storage estimate captured from the live Watchtower Plex server (1,228 movies, 436 series, 1,517 seasons, 21,737 episodes, 47 video collections, 1,613 Plex clearLogos, 3,914 top-billed / ~13,000 top-15 / ~50,000 full unique actors).

## Global Constraints

- Node `>=22.0.0`, no new native image-processing dependencies (use Plex `/photo/:/transcode?format=webp` for Plex and `metadata-static.plex.tv` resizing; keep TMDB CDN pre-sized paths direct).
- Never forward `X-Plex-Token` to any external host (`metadata-static.plex.tv`, `image.tmdb.org`, `plex.tv`); preserve all SSRF, path-traversal, and host-allowlist guards in `apps/web/app/lib/plex/image-proxy.server.ts`.
- Follow Watchtower `AGENTS.md` UI copy rules: title case for all headings, button labels, and status headings (e.g., `Artwork Cache`, `Warm Artwork Cache`, `Stop Warming`, `Clear Cache`); sentence case for descriptions, help text, and error messages.
- Follow global naming rules: new files use single lowercase words (`warmer.server.ts`, `cache.test.ts`, `warmer.test.ts`); existing filenames stay in place.
- Never add AI attribution trailers or tool references to commits, branches, or PR text.

## Review Focus

- **Transparent PNG clearLogos:** Sending a `/clearLogo/` path through lossy JPEG transcoding strips alpha and creates opaque boxes; clearLogos must preserve transparency (bypass transcode or keep original PNG).
- **SSRF & token isolation on external transcode fallback:** Rejecting non-allowlisted external hosts and private IPs must run *before* constructing a local Plex `/photo/:/transcode?url=...` URL, and any direct fallback fetch must strip `X-Plex-Token`.
- **Cold-load thundering herd & partial upstream errors:** Concurrent requests for the same uncached key must share one upstream fetch; HTTP `429`/`502` responses must never be written to the image cache and must back off cleanly in the warmer.
- **Torn disk reads during concurrent writes:** Writing cache files directly can serve truncated bytes to concurrent readers; writes must go to a temp file and atomically `fs.rename`, ignoring missing/corrupt files on read.
- **Unconfigured server & disk budget enforcement:** Startup warming must no-op silently when `/setup` has not been completed or `IMAGE_WARMER_ENABLED=false`, and disk usage must stay bounded by `IMAGE_CACHE_MAX_MB` (default `2048`).

---

### Task 1: Real Resizing and WebP Transcoding in the Image Proxy

**Files:**
- Modify: `apps/web/app/lib/plex/image-proxy.server.ts`
- Modify: `apps/web/app/routes/api.plex.image.ts`
- Modify: `apps/web/app/routes/api.v1.images.ts`
- Modify: `apps/web/app/routes/app.media.$type.$ratingKey.tsx:1200-1203`
- Test: `apps/web/test/lib/image-proxy.test.ts`

**Interfaces:**
- Consumes: existing `resolveImageUrl(path, token, plexServerUrl)` behavior and `isAllowedExternalHost`.
- Produces:
  ```ts
  export interface ResolvedImageTarget {
    url: string;
    fallbackUrl: string | null;
    isExternal: boolean;
    normalizedSource: string;
    width: number | null;
    height: number | null;
    format: "webp" | "original";
  }

  export function resolveImageTarget(
    rawPath: string,
    token: string,
    plexServerUrl: string,
    dims?: { width?: number | null; height?: number | null },
  ): ResolvedImageTarget | null;
  ```

- [ ] **Step 1: Write failing unit tests for `resolveImageTarget` in `apps/web/test/lib/image-proxy.test.ts`**

Add tests asserting:
1. `/library/metadata/1/thumb/2?width=400&height=600` resolves to `http://plex:32400/photo/:/transcode?width=400&height=600&minSize=1&upscale=1&format=webp&url=%2Flibrary%2Fmetadata%2F1%2Fthumb%2F2&X-Plex-Token=tok` with `fallbackUrl: "http://plex:32400/library/metadata/1/thumb/2?X-Plex-Token=tok"` and `format: "webp"`.
2. `/library/metadata/1/clearLogo/99` with `width=800&height=310` bypasses `/photo/:/transcode` and returns the direct Plex URL with `format: "original"` (preserving PNG transparency).
3. `https://metadata-static.plex.tv/people/abc.jpg` with `dims: { width: 200, height: 300 }` resolves primary `url` to local Plex `/photo/:/transcode?width=200&height=300&minSize=1&upscale=1&format=webp&url=https%3A%2F%2Fmetadata-static.plex.tv%2Fpeople%2Fabc.jpg&X-Plex-Token=tok` and `fallbackUrl` to `https://metadata-static.plex.tv/people/abc.jpg` (no token).
4. `https://image.tmdb.org/t/p/w500/poster.jpg` with `dims: { width: 400, height: 600 }` resolves directly to `https://image.tmdb.org/t/p/w500/poster.jpg` with `fallbackUrl: null`, `isExternal: true`, no token, and no appended `width`/`height` query params.
5. All existing rejected paths (`attacker.example`, `http://image.tmdb.org/...`, traversal `/library/../:/prefs`, embedded `X-Plex-Token`) return `null`.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd apps/web && bun run test test/lib/image-proxy.test.ts`
Expected: FAIL because `resolveImageTarget` is not exported.

- [ ] **Step 3: Implement `resolveImageTarget` in `apps/web/app/lib/plex/image-proxy.server.ts`**

Keep `resolveImageUrl` exported for backward compatibility. In `resolveImageTarget`:
- Extract `width`/`height` either from `dims` or from query params embedded in `rawPath` (validating integers `1..4000`).
- Reject invalid protocols, non-allowlisted hosts, `..`, or `x-plex-token` in relative paths before building any URL.
- For relative Plex paths: if `/clearLogo/` appears in the path or neither `width` nor `height` is provided, return direct Plex URL (`format: "original"`, `fallbackUrl: null`). Otherwise build `/photo/:/transcode` with `minSize=1`, `upscale=1`, `format=webp`, `url=<cleanPath>`, and `X-Plex-Token=<token>`, plus direct Plex URL as `fallbackUrl`.
- For `https://metadata-static.plex.tv/...` (or `*.plex.tv` non-avatar photo paths) when `width` or `height` is set: build local Plex `/photo/:/transcode` URL as primary and token-stripped external URL as `fallbackUrl`.
- For `https://image.tmdb.org/...` (and external URLs without dimensions): return direct token-stripped URL (`fallbackUrl: null`, `format: "original"`).

- [ ] **Step 4: Wire `resolveImageTarget` into `api.plex.image.ts`, `api.v1.images.ts`, and `app.media.$type.$ratingKey.tsx`**

- In `apps/web/app/routes/api.plex.image.ts`: replace `resolveImageUrl` call with `resolveImageTarget(path, token, env.PLEX_SERVER_URL)`; on non-OK primary response when `target.fallbackUrl` is set (and status is not `404`), retry once against `target.fallbackUrl`.
- In `apps/web/app/routes/api.v1.images.ts`: replace `resolveImageUrl` + manual `width`/`height` mutation with `resolveImageTarget(source, principal.serverToken, principal.serverUrl, { width, height })`; retry `target.fallbackUrl` on non-404/non-401 primary failure; raise response `Cache-Control` from `private, max-age=3600` to `private, max-age=86400`.
- In `apps/web/app/routes/app.media.$type.$ratingKey.tsx:1200-1203`: update `buildPhotoUrl` to `buildPlexImageUrl(thumbPath, { width: 200, height: 300 })`.

- [ ] **Step 5: Run tests and typecheck**

Run: `cd apps/web && bun run test test/lib/image-proxy.test.ts && bun run typecheck`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add apps/web/app/lib/plex/image-proxy.server.ts apps/web/app/routes/api.plex.image.ts apps/web/app/routes/api.v1.images.ts apps/web/app/routes/app.media.\$type.\$ratingKey.tsx apps/web/test/lib/image-proxy.test.ts
git commit -m "feat: resize and transcode proxied artwork to webp via plex"
```

---

### Task 2: Persistent LRU Disk Cache, Atomic Writes, and Cross-Client Deduplication

**Files:**
- Modify: `apps/web/app/lib/cache/image-cache.server.ts`
- Modify: `apps/web/app/routes/api.plex.image.ts`
- Modify: `apps/web/app/routes/api.v1.images.ts`
- Modify: `apps/web/docker-compose.yml`
- Create: `apps/web/test/lib/cache.test.ts`

**Interfaces:**
- Consumes: `env.DATA_PATH` from `~/lib/env.server`, `ResolvedImageTarget` from Task 1.
- Produces in `apps/web/app/lib/cache/image-cache.server.ts`:
  ```ts
  export interface DiskCacheStats {
    diskBytes: number;
    diskMaxBytes: number;
    diskItems: number;
    memorySize: number;
    memoryItems: number;
    memoryMaxSize: number;
    cacheDir: string;
  }

  export function buildImageCacheKey(
    serverMachineId: string | null,
    target: Pick<ResolvedImageTarget, "isExternal" | "normalizedSource" | "width" | "height" | "format">,
  ): string;
  export function hasCachedImage(cacheKey: string): Promise<boolean>;
  export function getOrFetchCachedImage(
    cacheKey: string,
    fetcher: () => Promise<{ data: Buffer; contentType: string } | null>,
    options?: { immutable?: boolean },
  ): Promise<{ data: Buffer; contentType: string; hit: boolean } | null>;
  export function pruneImageCache(maxBytes?: number): Promise<{ removed: number; freedBytes: number }>;
  export function getDiskCacheStats(): Promise<DiskCacheStats>;
  ```

- [ ] **Step 1: Write failing tests in `apps/web/test/lib/cache.test.ts`**

Stub `IMAGE_CACHE_DIR` to a temp dir (`os.tmpdir()`) and assert:
1. `buildImageCacheKey` produces identical keys for web and native API given the same `serverMachineId`, normalized source, dimensions, and format, and omits `serverMachineId` for external hosts (`image.tmdb.org`, `metadata-static.plex.tv`) so external assets are shared globally.
2. `setCachedImage` writes atomically (no leftover `.tmp` files) and `getCachedImage` + `hasCachedImage` return the stored image across a memory-cache clear.
3. Immutable versioned entries (e.g., `/library/metadata/1/thumb/1700000000`, `https://image.tmdb.org/t/p/w500/abc.jpg`) remain valid beyond 7 days, while mutable entries (`immutable: false`) expire after 7 days.
4. `getOrFetchCachedImage` coalesces 5 concurrent calls for the same uncached key into exactly 1 `fetcher` invocation, and does not cache `null` or thrown errors.
5. `pruneImageCache(maxBytes)` evicts oldest-accessed files until disk usage is `<= 90%` of `maxBytes`, leaving newer files intact.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd apps/web && bun run test test/lib/cache.test.ts`
Expected: FAIL with missing exports.

- [ ] **Step 3: Upgrade `apps/web/app/lib/cache/image-cache.server.ts`**

- Resolve `getDiskCacheDir()` dynamically from `process.env.IMAGE_CACHE_DIR || path.join(env.DATA_PATH, "images")` (so tests and Docker `/data` both work cleanly without import-time pinning).
- Raise `MEMORY_CACHE_MAX_ITEMS` from `1000` to `3000` (keeping `MEMORY_CACHE_MAX_SIZE = 100 * 1024 * 1024`).
- Support `IMAGE_CACHE_MAX_MB` env var (default `2048` MB).
- Store `{ contentType, cachedAt, immutable }` in `.meta`; write both `.cache` and `.meta` via `.tmp.<pid>.<rand>` + `fs.rename`.
- Update file `atime`/`mtime` (throttled: only if older than 1 hour) on disk hit so `pruneImageCache` approximates true LRU.
- Implement `getOrFetchCachedImage` with an in-memory `inFlight = new Map<string, Promise<...>>()` cleaned up in `finally`.
- Trigger `pruneImageCache()` lazily when cumulative written bytes since last prune exceed 50 MB.

- [ ] **Step 4: Switch `api.plex.image.ts` and `api.v1.images.ts` to `buildImageCacheKey` and `getOrFetchCachedImage`**

- Pass `getServerConfig()?.machineIdentifier ?? null` in `api.plex.image.ts` and `principal.serverMachineId` in `api.v1.images.ts` so both endpoints hit the exact same disk cache entry for every Plex poster, backdrop, episode still, logo, and actor photo.
- Mark versioned Plex paths (`/thumb/\d+`, `/art/\d+`, `/clearLogo/\d+`) and external `image.tmdb.org` / `metadata-static.plex.tv` URLs as `immutable: true`; mark user avatar URLs as `immutable: false`.
- Document optional `IMAGE_CACHE_MAX_MB: ${IMAGE_CACHE_MAX_MB:-2048}` in `apps/web/docker-compose.yml` (disk cache already persists automatically inside `./data:/data`).

- [ ] **Step 5: Run tests and typecheck**

Run: `cd apps/web && bun run test test/lib/cache.test.ts test/lib/image-proxy.test.ts && bun run typecheck`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add apps/web/app/lib/cache/image-cache.server.ts apps/web/app/routes/api.plex.image.ts apps/web/app/routes/api.v1.images.ts apps/web/docker-compose.yml apps/web/test/lib/cache.test.ts
git commit -m "feat: persist image cache in data volume with lru cap and deduplication"
```

---

### Task 3: Cache Remaining Uncached External Images and Prefer Plex ClearLogos

**Files:**
- Modify: `apps/web/app/routes/api.plex.discover-image.ts`
- Modify: `apps/web/app/lib/plex/images.ts`
- Modify: `apps/web/app/routes/app.discover.tsx:82-84`
- Modify: `apps/web/app/components/media/ExternalTitle.tsx:26`
- Modify: `apps/web/app/lib/watchlist/service.server.ts:193-195,237-239`
- Modify: `apps/web/app/lib/tmdb/client.server.ts:530-536,551-557`
- Modify: `apps/web/app/lib/integrations/artwork.ts`
- Modify: `apps/web/app/routes/app._index.tsx:315-340`
- Create: `apps/web/test/routes/discover.test.ts`

**Interfaces:**
- Consumes: `getOrFetchCachedImage` from Task 2, `resolveDiscoverImageUrl` from `image-proxy.server.ts`, `buildPlexImageUrl` from `~/lib/plex/images`.
- Produces: `buildProxiedExternalImageUrl(url: string | null | undefined): string | null` in `apps/web/app/lib/plex/images.ts` (wraps `https://image.tmdb.org/...` in `/api/plex/image?path=...`).

- [ ] **Step 1: Write failing tests in `apps/web/test/routes/discover.test.ts`**

Stub `requirePlexToken`, `fetch`, and `IMAGE_CACHE_DIR`; assert:
1. Two `GET /api/plex/discover-image?path=/library/metadata/5d77/thumb/1616&width=400&height=600` requests only call upstream `fetch` once (`X-Cache: MISS` then `X-Cache: HIT`).
2. Invalid paths still return `400`, and non-image upstream responses are not cached and return `502`.
3. `buildProxiedExternalImageUrl("https://image.tmdb.org/t/p/w342/abc.jpg")` returns `/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw342%2Fabc.jpg` and returns `null` for `null`/`undefined`.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd apps/web && bun run test test/routes/discover.test.ts`
Expected: FAIL.

- [ ] **Step 3: Cache Discover images and proxy web TMDB artwork**

- In `apps/web/app/routes/api.plex.discover-image.ts`: wrap upstream fetch in `getOrFetchCachedImage(\`discover:${imageUrl}\`, ..., { immutable: true })` (the cache key uses `imageUrl` *without* `X-Plex-Token`) and emit `X-Cache: HIT|MISS`.
- In `apps/web/app/lib/plex/images.ts`: export `buildProxiedExternalImageUrl` and use it in `app.discover.tsx`, `ExternalTitle.tsx`, `lib/watchlist/service.server.ts`, `lib/tmdb/client.server.ts`, and `lib/integrations/artwork.ts` so every web TMDB poster/backdrop flows through Watchtower's disk cache.
- In `apps/web/app/routes/app._index.tsx`: when building billboard logos, check `item.Image?.find((img) => img.type === "clearLogo")?.url` first and serve it via `buildPlexImageUrl(logoUrl)` before calling `tmdb.getCachedMovieLogoUrl` / `getCachedTVLogoUrl`.

- [ ] **Step 4: Run tests (including existing home logo and watchlist tests)**

Run: `cd apps/web && bun run test test/routes/discover.test.ts test/routes/home-logos.test.ts test/native/watchlist-artwork.test.ts && bun run typecheck`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/web/app/routes/api.plex.discover-image.ts apps/web/app/lib/plex/images.ts apps/web/app/routes/app.discover.tsx apps/web/app/components/media/ExternalTitle.tsx apps/web/app/lib/watchlist/service.server.ts apps/web/app/lib/tmdb/client.server.ts apps/web/app/lib/integrations/artwork.ts apps/web/app/routes/app._index.tsx apps/web/test/routes/discover.test.ts
git commit -m "feat: cache discover and tmdb artwork locally and prefer plex clearlogos"
```

---

### Task 4: Throttled Background Library Artwork Warmer

**Files:**
- Create: `apps/web/app/lib/cache/warmer.server.ts`
- Modify: `apps/web/app/entry.server.tsx`
- Create: `apps/web/test/lib/warmer.test.ts`

**Interfaces:**
- Consumes: `getServerConfig()` from `~/lib/config/server-config.server`, `resolveImageTarget` from Task 1, `buildImageCacheKey`, `hasCachedImage`, `getOrFetchCachedImage`, `pruneImageCache` from Task 2.
- Produces in `apps/web/app/lib/cache/warmer.server.ts`:
  ```ts
  export type WarmPhase = "idle" | "catalog" | "seasons_and_cast" | "episodes" | "done" | "stopped" | "error";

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

  export function startArtworkWarm(options?: WarmOptions): { started: boolean; status: WarmStatus };
  export function stopArtworkWarm(): WarmStatus;
  export function getArtworkWarmStatus(): WarmStatus;
  export function scheduleArtworkWarm(): void;
  ```

- [ ] **Step 1: Write failing tests in `apps/web/test/lib/warmer.test.ts`**

Stub `getServerConfig`, `fetch`, and `IMAGE_CACHE_DIR`; assert:
1. Crawls only `movie` and `show` sections (skips `artist`/Music), queuing in exact phase order: (1) movie/show/collection posters (`400×600`), backdrops (`1280×720`), clearLogos (`original`), (2) season posters (`400×600`) + deduplicated `/actor` & top-15 cast portraits (`200×300`), (3) episode stills (`640×360`) when `includeEpisodes: true` (omitted when `false`).
2. Skips already-cached keys (`skipped` increments, zero `fetch` calls for cached entries).
3. Enforces single-flight lock: calling `startArtworkWarm()` while already running returns `{ started: false }`.
4. `stopArtworkWarm()` aborts in-flight work cleanly and transitions `phase` to `"stopped"`.
5. On HTTP `429` with `Retry-After`, backs off instead of immediately firing more requests, and records failure without crashing the run.
6. `scheduleArtworkWarm()` is a clean no-op when `getServerConfig()` returns `null` or `IMAGE_WARMER_ENABLED === "false"`.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd apps/web && bun run test test/lib/warmer.test.ts`
Expected: FAIL because `warmer.server.ts` does not exist.

- [ ] **Step 3: Implement `apps/web/app/lib/cache/warmer.server.ts`**

- Enumerate movie & show sections via Plex JSON API (`/library/sections`, `/all`, `/collections`, `/actor`, plus `type=3` seasons and `type=4` episodes). For top-15 cast beyond `/actor`, fetch metadata in paced batches of 20 ratingKeys (`/library/metadata/k1,k2,...` — Plex supports comma-separated multi-key lookup, cutting 1,664 metadata calls down to **84 requests**!).
- Deduplicate all jobs by canonical cache key before fetching.
- Run local Plex jobs with `localConcurrency` + `localDelayMs` and external jobs with `externalConcurrency` + `externalDelayMs`; honor `Retry-After` on `429`/`503` with exponential backoff (capped at 60 s, max 2 retries per item).
- Call `pruneImageCache()` after the run finishes.
- In `scheduleArtworkWarm()`: if `process.env.IMAGE_WARMER_ENABLED === "false"`, return; otherwise schedule an initial run 30 seconds after startup and repeat every 6 hours (`unref()` timers so they never block graceful shutdown).
- In `apps/web/app/entry.server.tsx`: call `scheduleArtworkWarm()` once at module initialization when `process.env.NODE_ENV === "production"` (bundled into `./build/server/index.js`, so it works in Docker without copying extra files into the runner stage).

- [ ] **Step 4: Run tests and typecheck**

Run: `cd apps/web && bun run test test/lib/warmer.test.ts && bun run typecheck`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/web/app/lib/cache/warmer.server.ts apps/web/app/entry.server.tsx apps/web/test/lib/warmer.test.ts
git commit -m "feat: add throttled background library artwork warmer"
```

---

### Task 5: Admin Cache API, Settings UI Controls, and Android Cache Sizing

**Files:**
- Modify: `apps/web/app/routes/api.cache.ts`
- Modify: `apps/web/app/routes/app.settings.tsx`
- Modify: `apps/android/app/src/main/java/io/github/jovalle/watchtower/tv/AppGraph.kt:134-139`
- Create: `apps/web/test/routes/cache.test.ts`

**Interfaces:**
- Consumes: `getDiskCacheStats`, `clearCache`, `pruneImageCache` from Task 2; `startArtworkWarm`, `stopArtworkWarm`, `getArtworkWarmStatus` from Task 4.
- Produces:
  - `GET /api/cache` (owner-only) → `{ images: DiskCacheStats, warmer: WarmStatus }`
  - `POST /api/cache` (owner-only, JSON `{ action: "warm" | "stop" | "prune", includeEpisodes?: boolean }`) → `{ ok: true, warmer: WarmStatus, pruned?: { removed: number; freedBytes: number } }`
  - `DELETE /api/cache?scope=plex|images|all` (owner-only, defaults to `"plex"` for backward compatibility)

- [ ] **Step 1: Write failing route tests in `apps/web/test/routes/cache.test.ts`**

Stub `requireServerToken`, `isServerOwner`, cache stats, and warmer functions; assert:
1. Non-owner receives `403` on `GET`, `POST`, and `DELETE /api/cache`.
2. Owner `GET /api/cache` returns `200` with `images` and `warmer` objects.
3. Owner `POST /api/cache` with `{ action: "warm", includeEpisodes: false }` calls `startArtworkWarm({ includeEpisodes: false })` and returns `200`; `{ action: "stop" }` calls `stopArtworkWarm()`; unknown actions return `400`.
4. Owner `DELETE /api/cache?scope=images` calls `clearCache()` and returns `200`.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd apps/web && bun run test test/routes/cache.test.ts`
Expected: FAIL.

- [ ] **Step 3: Implement API handlers, Settings UI, and Android Coil cache bump**

- In `apps/web/app/routes/api.cache.ts`: add owner-gated `loader` (`GET`) and extend `action` for `POST` (`warm`, `stop`, `prune`) and `DELETE` (`?scope=plex|images|all`).
- In `apps/web/app/routes/app.settings.tsx` (inside the existing `isOwner` section): add an `Artwork Cache` panel showing current disk usage (e.g., `615 MB / 2,048 MB`, cached file count), live warming status/progress (polled every 2 s only while `warmer.running` is true), an `Include Episode Stills` checkbox, and `Warm Artwork Cache` / `Stop Warming` / `Clear Artwork Cache` buttons (all headings/buttons in title case; descriptions/errors in sentence case).
- In `apps/android/app/src/main/java/io/github/jovalle/watchtower/tv/AppGraph.kt:137`: increase Coil `DiskCache` `maxSizeBytes` from `64L * 1024 * 1024` to `128L * 1024 * 1024`.

- [ ] **Step 4: Run full web test suite, lint, typecheck, and build**

Run: `cd apps/web && bun run test && bun run typecheck && bun run lint && bun run build`
Expected: All tests pass, zero TypeScript/ESLint errors, production build succeeds.

- [ ] **Step 5: Commit**

```bash
git add apps/web/app/routes/api.cache.ts apps/web/app/routes/app.settings.tsx apps/android/app/src/main/java/io/github/jovalle/watchtower/tv/AppGraph.kt apps/web/test/routes/cache.test.ts
git commit -m "feat: add artwork cache stats, warmer controls, and larger android disk cache"
```
