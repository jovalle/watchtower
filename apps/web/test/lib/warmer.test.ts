import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import * as fs from "node:fs/promises";
import * as os from "node:os";
import * as path from "node:path";
import type { ServerConfig } from "~/lib/config/server-config.server";
import { resolveImageTarget } from "~/lib/plex/image-proxy.server";

const state = vi.hoisted(() => ({
  serverConfig: null as ServerConfig | null,
}));

const mockGetServerConfig = vi.hoisted(() => vi.fn(() => state.serverConfig));

vi.mock("~/lib/config/server-config.server", async (importOriginal) => {
  const actual = await importOriginal<typeof import("~/lib/config/server-config.server")>();
  return {
    ...actual,
    getServerConfig: mockGetServerConfig,
  };
});

const PNG_BYTES = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3, 4]);
const WEBP_BYTES = Buffer.from([0x52, 0x49, 0x46, 0x46, 1, 2, 3, 4, 0x57, 0x45, 0x42, 0x50]);

function defaultServerConfig(): ServerConfig {
  return {
    version: 1,
    serverUrl: "http://plex.test:32400",
    machineIdentifier: "machine-warmer-1",
    serverName: "Test Plex",
    token: "secret-owner-token",
    adminUserId: 1,
    adminUsername: "admin",
    configuredAt: 1700000000,
  };
}

function makeImageResponse(bytes = WEBP_BYTES, contentType = "image/webp"): Response {
  return new Response(bytes, {
    status: 200,
    headers: { "Content-Type": contentType },
  });
}

describe("artwork warmer (warmer.server)", () => {
  let tempDir: string;

  beforeEach(async () => {
    vi.resetModules();
    vi.useRealTimers();
    tempDir = await fs.mkdtemp(path.join(os.tmpdir(), "watchtower-warmer-test-"));
    process.env.IMAGE_CACHE_DIR = tempDir;
    delete process.env.IMAGE_WARMER_ENABLED;
    state.serverConfig = defaultServerConfig();
    mockGetServerConfig.mockImplementation(() => state.serverConfig);
  });

  afterEach(async () => {
    vi.useRealTimers();
    vi.clearAllTimers();
    vi.unstubAllGlobals();
    delete process.env.IMAGE_CACHE_DIR;
    delete process.env.IMAGE_WARMER_ENABLED;
    await fs.rm(tempDir, { recursive: true, force: true });
  });

  it("crawls only movie and show sections in exact phase order, batches metadata by 20, caps top-15 cast, and deduplicates", async () => {
    const requestedPaths: string[] = [];
    const imageRequests: Array<{
      kind: "transcode" | "direct-plex" | "external";
      source: string;
      width: string | null;
      height: string | null;
      format: string | null;
      hasTokenHeader: boolean;
      hasTokenQuery: boolean;
    }> = [];

    const movieRoleThumbs = Array.from({ length: 18 }, (_, idx) => ({
      id: idx + 1,
      tag: `Actor ${idx + 1}`,
      thumb: `https://metadata-static.plex.tv/people/actor-${idx + 1}.jpg`,
    }));

    const extraMovies = Array.from({ length: 21 }, (_, idx) => ({
      ratingKey: String(100 + idx),
      key: `/library/metadata/${100 + idx}`,
      guid: `plex://movie/${100 + idx}`,
      type: "movie",
      title: `Extra Movie ${idx}`,
      thumb: "/library/metadata/10/thumb/1001", // intentionally duplicate thumb to test dedupe
    }));

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = new URL(String(input));
      const headers = new Headers(init?.headers);

      if (url.origin === "http://plex.test:32400") {
        if (url.pathname === "/photo/:/transcode") {
          const source = url.searchParams.get("url") ?? "";
          imageRequests.push({
            kind: "transcode",
            source,
            width: url.searchParams.get("width"),
            height: url.searchParams.get("height"),
            format: url.searchParams.get("format"),
            hasTokenHeader: headers.has("X-Plex-Token"),
            hasTokenQuery: url.searchParams.has("X-Plex-Token"),
          });
          return makeImageResponse();
        }

        if (url.pathname.includes("/clearLogo/")) {
          imageRequests.push({
            kind: "direct-plex",
            source: url.pathname,
            width: url.searchParams.get("width"),
            height: url.searchParams.get("height"),
            format: null,
            hasTokenHeader: headers.has("X-Plex-Token"),
            hasTokenQuery: url.searchParams.has("X-Plex-Token"),
          });
          return makeImageResponse(PNG_BYTES, "image/png");
        }

        requestedPaths.push(`${url.pathname}${url.search}`);

        if (url.pathname === "/library/sections") {
          return Response.json({
            MediaContainer: {
              Directory: [
                { key: "1", type: "movie", title: "Movies" },
                { key: "2", type: "show", title: "TV Shows" },
                { key: "3", type: "artist", title: "Music" },
                { key: "4", type: "photo", title: "Photos" },
              ],
            },
          });
        }

        if (url.pathname === "/library/sections/1/all") {
          return Response.json({
            MediaContainer: {
              Metadata: [
                {
                  ratingKey: "10",
                  key: "/library/metadata/10",
                  guid: "plex://movie/10",
                  type: "movie",
                  title: "Movie Ten",
                  thumb: "/library/metadata/10/thumb/1001",
                  art: "/library/metadata/10/art/1002",
                  Image: [{ type: "clearLogo", url: "/library/metadata/10/clearLogo/1003" }],
                },
                ...extraMovies,
              ],
            },
          });
        }

        if (url.pathname === "/library/sections/1/collections") {
          return Response.json({
            MediaContainer: {
              Metadata: [
                {
                  ratingKey: "50",
                  type: "collection",
                  title: "Best Movies",
                  thumb: "/library/collections/50/thumb/5001",
                  art: "/library/collections/50/art/5002",
                },
              ],
            },
          });
        }

        if (url.pathname === "/library/sections/1/actor") {
          return Response.json({
            MediaContainer: {
              Directory: [
                {
                  key: "/library/sections/1/all?actor=1",
                  title: "Actor 1",
                  // overlaps with movieRoleThumbs[0] -> must deduplicate!
                  thumb: "https://metadata-static.plex.tv/people/actor-1.jpg",
                },
                {
                  key: "/library/sections/1/all?actor=99",
                  title: "Facet Only Actor",
                  thumb: "https://metadata-static.plex.tv/people/facet-only.jpg",
                },
              ],
            },
          });
        }

        if (url.pathname === "/library/sections/2/all") {
          const typeParam = url.searchParams.get("type");
          if (typeParam === "3") {
            return Response.json({
              MediaContainer: {
                Metadata: [
                  {
                    ratingKey: "21",
                    type: "season",
                    title: "Season 1",
                    thumb: "/library/metadata/21/thumb/2101",
                  },
                ],
              },
            });
          }
          if (typeParam === "4") {
            return Response.json({
              MediaContainer: {
                Metadata: [
                  {
                    ratingKey: "22",
                    type: "episode",
                    title: "Episode 1",
                    thumb: "/library/metadata/22/thumb/2201",
                    grandparentThumb: "/library/metadata/20/thumb/2001",
                  },
                ],
              },
            });
          }
          return Response.json({
            MediaContainer: {
              Metadata: [
                {
                  ratingKey: "20",
                  key: "/library/metadata/20",
                  guid: "plex://show/20",
                  type: "show",
                  title: "Show Twenty",
                  thumb: "/library/metadata/20/thumb/2001",
                  art: "/library/metadata/20/art/2002",
                  Image: [{ type: "clearLogo", url: "/library/metadata/20/clearLogo/2003" }],
                },
              ],
            },
          });
        }

        if (url.pathname === "/library/sections/2/collections") {
          return Response.json({ MediaContainer: { Metadata: [] } });
        }

        if (url.pathname === "/library/sections/2/actor") {
          return Response.json({ MediaContainer: { Directory: [] } });
        }

        if (url.pathname.startsWith("/library/metadata/")) {
          const keys = url.pathname.replace("/library/metadata/", "").split(",");
          return Response.json({
            MediaContainer: {
              Metadata: keys.map((k) =>
                k === "10"
                  ? { ratingKey: "10", type: "movie", title: "Movie Ten", Role: movieRoleThumbs }
                  : { ratingKey: k, type: "movie", title: `Item ${k}`, Role: [] }
              ),
            },
          });
        }
      }

      if (url.origin === "https://metadata-static.plex.tv") {
        imageRequests.push({
          kind: "external",
          source: url.toString(),
          width: url.searchParams.get("width"),
          height: url.searchParams.get("height"),
          format: null,
          hasTokenHeader: headers.has("X-Plex-Token"),
          hasTokenQuery: url.searchParams.has("X-Plex-Token"),
        });
        return makeImageResponse();
      }

      throw new Error(`Unexpected fetch URL: ${url.toString()}`);
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");

    const started = startArtworkWarm({
      includeEpisodes: true,
      localDelayMs: 0,
      externalDelayMs: 0,
    });
    expect(started.started).toBe(true);

    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });

    const status = getArtworkWarmStatus();
    expect(status.phase).toBe("done");
    expect(status.failed).toBe(0);
    expect(status.skipped).toBe(0);

    // Music section (key 3) and Photo section (key 4) must never be queried
    expect(requestedPaths.some((p) => p.startsWith("/library/sections/3/"))).toBe(false);
    expect(requestedPaths.some((p) => p.startsWith("/library/sections/4/"))).toBe(false);

    // 23 unique ratingKeys (10, 100..120, 20) => batched as 20 + 3
    const metadataRequests = requestedPaths.filter((p) => p.startsWith("/library/metadata/"));
    expect(metadataRequests).toHaveLength(2);
    expect(metadataRequests[0].replace("/library/metadata/", "").split(",")).toHaveLength(20);
    expect(metadataRequests[1].replace("/library/metadata/", "").split(",")).toHaveLength(3);

    // Phase 1 (7 items):
    //   posters (400x600): movie 10, collection 50, show 20 (extraMovies duplicate skipped!) => 3
    //   backdrops (1280x720): movie 10, collection 50, show 20 => 3
    //   clearLogos (original): movie 10, show 20 => 2  -> wait: 3 + 3 + 2 = 8!
    // Phase 2 (17 items):
    //   season poster (400x600): season 21 => 1
    //   actors (200x300): /actor facet (actor-1 + facet-only) + top-15 cast (actor-1..actor-15, deduplicating actor-1; actor-16..18 omitted) => 16
    // Phase 3 (1 item):
    //   episode still (640x360): episode 22 => 1
    // Total: 8 + 17 + 1 = 26 unique items
    expect(status.total).toBe(26);
    expect(status.completed).toBe(26);
    expect(status.bytesWritten).toBe(24 * WEBP_BYTES.length + 2 * PNG_BYTES.length);

    // Verify exact phase ordering in imageRequests
    const sourceOrder = imageRequests.map((r) => r.source);
    const phase1Sources = new Set([
      "/library/metadata/10/thumb/1001",
      "/library/collections/50/thumb/5001",
      "/library/metadata/20/thumb/2001",
      "/library/metadata/10/art/1002",
      "/library/collections/50/art/5002",
      "/library/metadata/20/art/2002",
      "/library/metadata/10/clearLogo/1003",
      "/library/metadata/20/clearLogo/2003",
    ]);
    const phase2Sources = new Set([
      "/library/metadata/21/thumb/2101",
      "https://metadata-static.plex.tv/people/facet-only.jpg",
      ...Array.from({ length: 15 }, (_, i) => `https://metadata-static.plex.tv/people/actor-${i + 1}.jpg`),
    ]);
    const phase3Source = "/library/metadata/22/thumb/2201";

    const maxPhase1Idx = Math.max(...[...phase1Sources].map((s) => sourceOrder.indexOf(s)));
    const minPhase2Idx = Math.min(...[...phase2Sources].map((s) => sourceOrder.indexOf(s)));
    const maxPhase2Idx = Math.max(...[...phase2Sources].map((s) => sourceOrder.indexOf(s)));
    const phase3Idx = sourceOrder.indexOf(phase3Source);

    expect(maxPhase1Idx).toBeLessThan(minPhase2Idx);
    expect(maxPhase2Idx).toBeLessThan(phase3Idx);

    // Verify dimensions and formats
    const movieThumbReq = imageRequests.find((r) => r.source === "/library/metadata/10/thumb/1001");
    expect(movieThumbReq).toMatchObject({ width: "400", height: "600", format: "webp", kind: "transcode" });

    const movieArtReq = imageRequests.find((r) => r.source === "/library/metadata/10/art/1002");
    expect(movieArtReq).toMatchObject({ width: "1280", height: "720", format: "webp", kind: "transcode" });

    const clearLogoReq = imageRequests.find((r) => r.source === "/library/metadata/10/clearLogo/1003");
    expect(clearLogoReq).toMatchObject({ kind: "direct-plex", width: null, height: null, hasTokenQuery: true });

    const seasonReq = imageRequests.find((r) => r.source === "/library/metadata/21/thumb/2101");
    expect(seasonReq).toMatchObject({ width: "400", height: "600", format: "webp" });

    const actorReq = imageRequests.find((r) => r.source === "https://metadata-static.plex.tv/people/actor-2.jpg");
    expect(actorReq).toMatchObject({ width: "200", height: "300", format: "webp", kind: "transcode" });

    const episodeReq = imageRequests.find((r) => r.source === "/library/metadata/22/thumb/2201");
    expect(episodeReq).toMatchObject({ width: "640", height: "360", format: "webp", kind: "transcode" });

    // Actors 16..18 beyond castLimitPerTitle=15 must NOT be warmed
    expect(sourceOrder).not.toContain("https://metadata-static.plex.tv/people/actor-16.jpg");
    expect(sourceOrder).not.toContain("https://metadata-static.plex.tv/people/actor-17.jpg");
    expect(sourceOrder).not.toContain("https://metadata-static.plex.tv/people/actor-18.jpg");

    // Now test includeEpisodes: false omits /all?type=4 and episode stills
    requestedPaths.length = 0;
    imageRequests.length = 0;

    // Clear cache so all non-episode items re-run cleanly for includeEpisodes:false check
    const { clearCache } = await import("~/lib/cache/image-cache.server");
    await clearCache();

    startArtworkWarm({ includeEpisodes: false, localDelayMs: 0, externalDelayMs: 0 });
    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });

    expect(requestedPaths.some((p) => p.includes("type=4"))).toBe(false);
    expect(imageRequests.some((r) => r.source === phase3Source)).toBe(false);
    expect(getArtworkWarmStatus().total).toBe(25);
  });

  it("skips already-cached keys with zero fetch calls and increments skipped", async () => {
    const cache = await import("~/lib/cache/image-cache.server");
    const cachedTarget = resolveImageTarget(
      "/library/metadata/1/thumb/111",
      "secret-owner-token",
      "http://plex.test:32400",
      { width: 400, height: 600 }
    )!;
    const cachedKey = cache.buildImageCacheKey("machine-warmer-1", cachedTarget);
    await cache.setCachedImage(cachedKey, WEBP_BYTES, "image/webp", { immutable: true });

    const fetchedImages: string[] = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input));
      if (url.pathname === "/photo/:/transcode") {
        fetchedImages.push(url.searchParams.get("url") ?? "");
        return makeImageResponse();
      }
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie", title: "Movies" }] } });
      }
      if (url.pathname === "/library/sections/1/all") {
        return Response.json({
          MediaContainer: {
            Metadata: [
              {
                ratingKey: "1",
                type: "movie",
                title: "Cached Poster Movie",
                thumb: "/library/metadata/1/thumb/111",
                art: "/library/metadata/1/art/222",
              },
            ],
          },
        });
      }
      if (url.pathname === "/library/sections/1/collections" || url.pathname === "/library/sections/1/actor") {
        return Response.json({ MediaContainer: { Metadata: [], Directory: [] } });
      }
      if (url.pathname.startsWith("/library/metadata/")) {
        return Response.json({ MediaContainer: { Metadata: [{ ratingKey: "1", Role: [] }] } });
      }
      throw new Error(`Unexpected URL: ${url.toString()}`);
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");
    startArtworkWarm({ localDelayMs: 0, externalDelayMs: 0 });

    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });

    const status = getArtworkWarmStatus();
    expect(status.phase).toBe("done");
    expect(status.total).toBe(2);
    expect(status.skipped).toBe(1);
    expect(status.completed).toBe(1);
    expect(status.bytesWritten).toBe(WEBP_BYTES.length);
    expect(fetchedImages).toEqual(["/library/metadata/1/art/222"]);
  });

  it("enforces a single-flight lock while a warm run is active", async () => {
    let releaseImage!: (res: Response) => void;
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input));
      if (url.pathname === "/photo/:/transcode") {
        return new Promise<Response>((resolve) => {
          releaseImage = resolve;
        });
      }
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie", title: "Movies" }] } });
      }
      if (url.pathname === "/library/sections/1/all") {
        return Response.json({
          MediaContainer: {
            Metadata: [{ ratingKey: "1", type: "movie", title: "One", thumb: "/library/metadata/1/thumb/111" }],
          },
        });
      }
      return Response.json({ MediaContainer: { Metadata: [], Directory: [] } });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");

    const first = startArtworkWarm({ localDelayMs: 0, externalDelayMs: 0 });
    expect(first.started).toBe(true);
    expect(first.status.running).toBe(true);

    const second = startArtworkWarm({ localDelayMs: 0, externalDelayMs: 0 });
    expect(second.started).toBe(false);
    expect(second.status.running).toBe(true);

    await vi.waitFor(() => {
      expect(releaseImage).toBeTypeOf("function");
    });
    releaseImage(makeImageResponse());

    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });

    const third = startArtworkWarm({ localDelayMs: 0, externalDelayMs: 0 });
    expect(third.started).toBe(true);
    await vi.waitFor(() => {
      expect(releaseImage).toBeTypeOf("function");
    });
    releaseImage(makeImageResponse());
    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });
  });

  it("stopArtworkWarm aborts in-flight work cleanly and transitions phase to stopped", async () => {
    let inFlightSignal: AbortSignal | undefined;
    let resolveInFlight!: (res: Response) => void;

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = new URL(String(input));
      if (url.pathname === "/photo/:/transcode") {
        inFlightSignal = init?.signal as AbortSignal | undefined;
        return new Promise<Response>((resolve, reject) => {
          resolveInFlight = resolve;
          init?.signal?.addEventListener(
            "abort",
            () => reject(Object.assign(new Error("Aborted"), { name: "AbortError" })),
            { once: true }
          );
        });
      }
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie", title: "Movies" }] } });
      }
      if (url.pathname === "/library/sections/1/all") {
        return Response.json({
          MediaContainer: {
            Metadata: [
              { ratingKey: "1", type: "movie", title: "One", thumb: "/library/metadata/1/thumb/111" },
              { ratingKey: "2", type: "movie", title: "Two", thumb: "/library/metadata/2/thumb/222" },
            ],
          },
        });
      }
      return Response.json({ MediaContainer: { Metadata: [], Directory: [] } });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, stopArtworkWarm, getArtworkWarmStatus } = await import(
      "~/lib/cache/warmer.server"
    );

    startArtworkWarm({ localConcurrency: 1, localDelayMs: 0, externalDelayMs: 0 });

    await vi.waitFor(() => {
      expect(inFlightSignal).toBeDefined();
    });

    const stopped = stopArtworkWarm();
    expect(stopped.running).toBe(false);
    expect(stopped.phase).toBe("stopped");
    expect(inFlightSignal?.aborted).toBe(true);

    // Let microtasks flush and verify state remains stopped with zero spurious failures
    await new Promise((r) => setTimeout(r, 20));
    expect(resolveInFlight).toBeTypeOf("function");
    const after = getArtworkWarmStatus();
    expect(after.running).toBe(false);
    expect(after.phase).toBe("stopped");
    expect(after.failed).toBe(0);
    // Second item must not be started after abort
    const imageCalls = fetchMock.mock.calls.filter(([u]) => String(u).includes("/photo/:/transcode"));
    expect(imageCalls).toHaveLength(1);
  });

  it("backs off on HTTP 429 with Retry-After, retries up to max 2 times, never caches errors, and finishes without crashing", async () => {
    const realSetTimeout = globalThis.setTimeout;
    const realTick = (ms = 10) => new Promise<void>((resolve) => realSetTimeout(resolve, ms));
    vi.useFakeTimers({
      toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval", "Date"],
    });

    const imageCallTimes: Array<{ source: string; at: number }> = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input));
      if (url.pathname === "/photo/:/transcode") {
        const source = url.searchParams.get("url") ?? "";
        imageCallTimes.push({ source, at: Date.now() });
        if (source === "/library/metadata/1/thumb/111") {
          return new Response("Too Many Requests", {
            status: 429,
            statusText: "Too Many Requests",
            headers: { "Retry-After": "2" },
          });
        }
        return makeImageResponse();
      }
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie", title: "Movies" }] } });
      }
      if (url.pathname === "/library/sections/1/all") {
        return Response.json({
          MediaContainer: {
            Metadata: [
              { ratingKey: "1", type: "movie", title: "Rate Limited", thumb: "/library/metadata/1/thumb/111" },
              { ratingKey: "2", type: "movie", title: "Healthy", thumb: "/library/metadata/2/thumb/222" },
            ],
          },
        });
      }
      return Response.json({ MediaContainer: { Metadata: [], Directory: [] } });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");

    startArtworkWarm({ localConcurrency: 1, localDelayMs: 50, externalDelayMs: 0 });

    // Allow discovery + real fs checks (hasCachedImage/initDiskCache) + initial 429 request
    // while advancing only the single 50ms localDelayMs interval between metadata batch and item 1.
    for (
      let i = 0;
      i < 200 && !fetchMock.mock.calls.some(([u]) => String(u).includes("/library/metadata/"));
      i++
    ) {
      await realTick();
    }
    await realTick();
    await vi.advanceTimersByTimeAsync(50);
    for (let i = 0; i < 200 && imageCallTimes.length === 0; i++) {
      await realTick();
    }
    await realTick();
    expect(imageCallTimes).toHaveLength(1);
    expect(imageCallTimes[0].source).toBe("/library/metadata/1/thumb/111");

    // Advance 1500ms (still inside Retry-After: 2s window) -> NO request may have fired yet
    await vi.advanceTimersByTimeAsync(1500);
    await realTick();
    expect(imageCallTimes).toHaveLength(1);

    // Advance past first Retry-After (2s total from initial 429) -> retry 1 fires
    await vi.advanceTimersByTimeAsync(600);
    for (let i = 0; i < 100 && imageCallTimes.length < 2; i++) {
      await realTick();
    }
    expect(imageCallTimes.length).toBeGreaterThanOrEqual(2);
    expect(imageCallTimes[1].at - imageCallTimes[0].at).toBeGreaterThanOrEqual(2000);

    // Advance past retry 2 (4s) + item 2 backoff (8s) + disk writes/prune
    for (let i = 0; i < 200 && getArtworkWarmStatus().running; i++) {
      await vi.advanceTimersByTimeAsync(1000);
      await realTick();
    }

    const status = getArtworkWarmStatus();
    expect(status.running).toBe(false);
    expect(status.phase).toBe("done");
    expect(status.total).toBe(2);
    expect(status.failed).toBe(1);
    expect(status.completed).toBe(1);
    expect(status.lastError).toBeTruthy();
    expect(status.lastError).not.toContain("secret-owner-token");
    // 1 initial + 2 retries for item 1, plus 1 request for item 2
    expect(imageCallTimes.filter((c) => c.source === "/library/metadata/1/thumb/111")).toHaveLength(3);
    expect(imageCallTimes.filter((c) => c.source === "/library/metadata/2/thumb/222")).toHaveLength(1);
  });

  it("falls back to token-stripped external URL on non-404 transcode error without leaking X-Plex-Token", async () => {
    const requestedUrls: Array<{ url: string; tokenHeader: string | null }> = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = new URL(String(input));
      const headers = new Headers(init?.headers);
      if (url.pathname === "/photo/:/transcode") {
        requestedUrls.push({ url: url.toString(), tokenHeader: headers.get("X-Plex-Token") });
        return new Response("Transcode failed", { status: 500 });
      }
      if (url.origin === "https://metadata-static.plex.tv") {
        requestedUrls.push({ url: url.toString(), tokenHeader: headers.get("X-Plex-Token") });
        return makeImageResponse(PNG_BYTES, "image/png");
      }
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie", title: "Movies" }] } });
      }
      if (url.pathname === "/library/sections/1/actor") {
        return Response.json({
          MediaContainer: {
            Directory: [{ key: "1", title: "Star", thumb: "https://metadata-static.plex.tv/people/star.jpg" }],
          },
        });
      }
      return Response.json({ MediaContainer: { Metadata: [], Directory: [] } });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");
    startArtworkWarm({ localDelayMs: 0, externalDelayMs: 0 });

    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });

    const status = getArtworkWarmStatus();
    expect(status.phase).toBe("done");
    expect(status.completed).toBe(1);
    expect(status.failed).toBe(0);

    const externalCall = requestedUrls.find((r) => r.url.startsWith("https://metadata-static.plex.tv"));
    expect(externalCall).toBeDefined();
    expect(externalCall?.url).toBe("https://metadata-static.plex.tv/people/star.jpg");
    expect(externalCall?.tokenHeader).toBeNull();
  });

  it("scheduleArtworkWarm is a clean no-op when unconfigured or IMAGE_WARMER_ENABLED=false, and schedules 30s + 6h runs otherwise", async () => {
    const realSetTimeout = globalThis.setTimeout;
    const realTick = (ms = 10) => new Promise<void>((resolve) => realSetTimeout(resolve, ms));
    vi.useFakeTimers({
      toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval", "Date"],
    });

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input));
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [] } });
      }
      throw new Error(`Unexpected URL: ${url.toString()}`);
    });
    vi.stubGlobal("fetch", fetchMock);

    // Case 1: unconfigured server -> no-op
    state.serverConfig = null;
    let mod = await import("~/lib/cache/warmer.server");
    mod.scheduleArtworkWarm();
    await vi.advanceTimersByTimeAsync(7 * 60 * 60 * 1000);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(mod.getArtworkWarmStatus().phase).toBe("idle");

    // Case 2: IMAGE_WARMER_ENABLED === "false" -> no-op
    vi.resetModules();
    state.serverConfig = defaultServerConfig();
    process.env.IMAGE_WARMER_ENABLED = "false";
    mod = await import("~/lib/cache/warmer.server");
    mod.scheduleArtworkWarm();
    await vi.advanceTimersByTimeAsync(7 * 60 * 60 * 1000);
    expect(fetchMock).not.toHaveBeenCalled();
    expect(mod.getArtworkWarmStatus().phase).toBe("idle");

    // Case 3: configured & enabled -> initial run at 30s, repeats at +6h
    vi.resetModules();
    delete process.env.IMAGE_WARMER_ENABLED;
    mod = await import("~/lib/cache/warmer.server");
    mod.scheduleArtworkWarm();

    await vi.advanceTimersByTimeAsync(29_000);
    expect(fetchMock).not.toHaveBeenCalled();

    await vi.advanceTimersByTimeAsync(2_000);
    for (let i = 0; i < 200 && mod.getArtworkWarmStatus().running; i++) {
      await realTick();
    }
    expect(mod.getArtworkWarmStatus().running).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    await vi.advanceTimersByTimeAsync(6 * 60 * 60 * 1000);
    for (let i = 0; i < 200 && (fetchMock.mock.calls.length < 2 || mod.getArtworkWarmStatus().running); i++) {
      await realTick();
    }
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("paces metadata-static.plex.tv actor portraits in the external bucket even though they transcode through Plex", async () => {
    const realSetTimeout = globalThis.setTimeout;
    const realTick = (ms = 10) => new Promise<void>((resolve) => realSetTimeout(resolve, ms));
    vi.useFakeTimers({
      toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval", "Date"],
    });

    const externalCallTimes: number[] = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input));
      if (url.pathname === "/photo/:/transcode") {
        externalCallTimes.push(Date.now());
        return makeImageResponse();
      }
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie", title: "Movies" }] } });
      }
      if (url.pathname === "/library/sections/1/actor") {
        return Response.json({
          MediaContainer: {
            Directory: [
              { thumb: "https://metadata-static.plex.tv/people/a1.jpg" },
              { thumb: "https://metadata-static.plex.tv/people/a2.jpg" },
              { thumb: "https://metadata-static.plex.tv/people/a3.jpg" },
            ],
          },
        });
      }
      return Response.json({ MediaContainer: { Metadata: [], Directory: [] } });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");
    startArtworkWarm({
      localConcurrency: 10,
      localDelayMs: 0,
      externalConcurrency: 1,
      externalDelayMs: 500,
    });

    // Wait for the 1st external portrait fetch before advancing fake timers so real fs I/O
    // inside getOrFetchCachedImage cannot consume the 500ms pacing interval.
    for (let i = 0; i < 200 && externalCallTimes.length < 1; i++) {
      await realTick();
    }
    expect(externalCallTimes).toHaveLength(1);

    await vi.advanceTimersByTimeAsync(500);
    for (let i = 0; i < 200 && externalCallTimes.length < 2; i++) {
      await realTick();
    }
    expect(externalCallTimes).toHaveLength(2);

    await vi.advanceTimersByTimeAsync(500);
    for (let i = 0; i < 200 && (externalCallTimes.length < 3 || getArtworkWarmStatus().running); i++) {
      await realTick();
    }

    expect(getArtworkWarmStatus().phase).toBe("done");
    expect(externalCallTimes).toHaveLength(3);
    expect(externalCallTimes[1] - externalCallTimes[0]).toBeGreaterThanOrEqual(500);
    expect(externalCallTimes[2] - externalCallTimes[1]).toBeGreaterThanOrEqual(500);
  });

  it("caps Retry-After backoff at 60s and never caches 404 or non-image responses", async () => {
    const realSetTimeout = globalThis.setTimeout;
    const realTick = (ms = 10) => new Promise<void>((resolve) => realSetTimeout(resolve, ms));
    vi.useFakeTimers({
      toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval", "Date"],
    });

    const imageCalls: Array<{ url: string; at: number }> = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input));
      if (url.pathname === "/photo/:/transcode") {
        const source = url.searchParams.get("url") ?? "";
        imageCalls.push({ url: source, at: Date.now() });
        if (source === "/library/metadata/1/thumb/404") {
          return new Response("Missing", { status: 404 });
        }
        if (source === "/library/metadata/2/thumb/html") {
          return new Response("<html>not an image</html>", {
            status: 200,
            headers: { "Content-Type": "text/html" },
          });
        }
        if (source === "/library/metadata/3/thumb/cap") {
          const attempts = imageCalls.filter((c) => c.url === source).length;
          if (attempts === 1) {
            return new Response("Rate Limited", {
              status: 429,
              headers: { "Retry-After": "120" },
            });
          }
          return makeImageResponse();
        }
      }
      if (url.pathname.startsWith("/library/metadata/") && url.searchParams.has("X-Plex-Token")) {
        // Direct fallback URL must NOT be called for 404, only for non-404 (e.g. HTML 200)
        imageCalls.push({ url: `fallback:${url.pathname}`, at: Date.now() });
        return new Response("<html>still html</html>", {
          status: 200,
          headers: { "Content-Type": "text/html" },
        });
      }
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [{ key: "1", type: "movie", title: "Movies" }] } });
      }
      if (url.pathname === "/library/sections/1/all") {
        return Response.json({
          MediaContainer: {
            Metadata: [
              { ratingKey: "1", type: "movie", title: "404", thumb: "/library/metadata/1/thumb/404" },
              { ratingKey: "2", type: "movie", title: "HTML", thumb: "/library/metadata/2/thumb/html" },
              { ratingKey: "3", type: "movie", title: "Capped", thumb: "/library/metadata/3/thumb/cap" },
            ],
          },
        });
      }
      return Response.json({ MediaContainer: { Metadata: [], Directory: [] } });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");
    const cache = await import("~/lib/cache/image-cache.server");

    startArtworkWarm({ localConcurrency: 1, localDelayMs: 0, externalDelayMs: 0 });

    // Run through 404, HTML, and first 429 (Retry-After: 120 -> capped at 60s)
    // without advancing fake timers so real fs latency cannot drift the 60s timer.
    for (let i = 0; i < 200 && !imageCalls.some((c) => c.url === "/library/metadata/3/thumb/cap"); i++) {
      await realTick();
    }
    await realTick();

    // 404 must not trigger fallbackUrl
    expect(imageCalls.some((c) => c.url === "fallback:/library/metadata/1/thumb/404")).toBe(false);

    // At +59s, capped retry must NOT have fired yet; at +60s it fires (not waiting 120s!)
    await vi.advanceTimersByTimeAsync(59_000);
    await realTick();
    expect(imageCalls.filter((c) => c.url === "/library/metadata/3/thumb/cap")).toHaveLength(1);

    await vi.advanceTimersByTimeAsync(1_500);
    for (let i = 0; i < 200 && getArtworkWarmStatus().running; i++) {
      await realTick();
    }

    const status = getArtworkWarmStatus();
    expect(status.running).toBe(false);
    expect(status.phase).toBe("done");
    expect(status.completed).toBe(1);
    expect(status.failed).toBe(2);
    expect(imageCalls.filter((c) => c.url === "/library/metadata/3/thumb/cap")).toHaveLength(2);

    const key404 = cache.buildImageCacheKey(
      "machine-warmer-1",
      resolveImageTarget("/library/metadata/1/thumb/404", "secret-owner-token", "http://plex.test:32400", {
        width: 400,
        height: 600,
      })!
    );
    const keyHtml = cache.buildImageCacheKey(
      "machine-warmer-1",
      resolveImageTarget("/library/metadata/2/thumb/html", "secret-owner-token", "http://plex.test:32400", {
        width: 400,
        height: 600,
      })!
    );
    expect(await cache.hasCachedImage(key404)).toBe(false);
    expect(await cache.hasCachedImage(keyHtml)).toBe(false);
  });

  it("prunes oversized disk cache on completion and handles unconfigured/401 errors safely", async () => {
    const cache = await import("~/lib/cache/image-cache.server");
    process.env.IMAGE_CACHE_MAX_MB = "0.0001"; // ~104 bytes cap

    // Seed two entries totaling > 104 bytes so pruneImageCache will evict
    await cache.setCachedImage("old-key-1", Buffer.alloc(100, 1), "image/webp", { immutable: true });
    await cache.setCachedImage("old-key-2", Buffer.alloc(100, 2), "image/webp", { immutable: true });
    expect(await cache.hasCachedImage("old-key-1")).toBe(true);

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = new URL(String(input));
      if (url.pathname === "/library/sections") {
        return Response.json({ MediaContainer: { Directory: [] } });
      }
      throw new Error(`Unexpected URL: ${url.toString()}`);
    });
    vi.stubGlobal("fetch", fetchMock);

    const { startArtworkWarm, getArtworkWarmStatus } = await import("~/lib/cache/warmer.server");
    startArtworkWarm({ localDelayMs: 0, externalDelayMs: 0 });
    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });
    expect(getArtworkWarmStatus().phase).toBe("done");

    const stats = await cache.getDiskCacheStats();
    expect(stats.diskItems).toBe(0);
    delete process.env.IMAGE_CACHE_MAX_MB;

    // Unconfigured server returns started: false
    state.serverConfig = null;
    const unconfigured = startArtworkWarm();
    expect(unconfigured.started).toBe(false);
    expect(unconfigured.status.phase).toBe("error");

    // 401 on /library/sections transitions to phase error without leaking token
    state.serverConfig = defaultServerConfig();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response("Unauthorized", { status: 401, statusText: "Unauthorized" }))
    );
    const authedStart = startArtworkWarm({ localDelayMs: 0, externalDelayMs: 0 });
    expect(authedStart.started).toBe(true);
    await vi.waitFor(() => {
      expect(getArtworkWarmStatus().running).toBe(false);
    });
    expect(getArtworkWarmStatus().phase).toBe("error");
    expect(getArtworkWarmStatus().lastError).toContain("401");
    expect(getArtworkWarmStatus().lastError).not.toContain("secret-owner-token");
  });

  it("entry.server schedules artwork warming only when NODE_ENV=production", async () => {
    const scheduleMock = vi.fn();
    vi.doMock("~/lib/cache/warmer.server", () => ({
      scheduleArtworkWarm: scheduleMock,
    }));

    try {
      vi.stubEnv("NODE_ENV", "test");
      vi.resetModules();
      await import("~/entry.server");
      expect(scheduleMock).not.toHaveBeenCalled();

      vi.stubEnv("NODE_ENV", "production");
      vi.resetModules();
      await import("~/entry.server");
      expect(scheduleMock).toHaveBeenCalledTimes(1);
    } finally {
      vi.doUnmock("~/lib/cache/warmer.server");
      vi.unstubAllEnvs();
    }
  });
});
