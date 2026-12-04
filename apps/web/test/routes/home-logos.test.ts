import { afterEach, beforeEach, expect, it, vi } from "vitest";
const state = vi.hoisted(() => ({
  logo: Promise.resolve<string | null>(null),
  getTrending: vi.fn(),
  getCachedMovieLogoUrl: vi.fn<(...args: unknown[]) => Promise<string | null>>(),
  getCachedTVLogoUrl: vi.fn<(...args: unknown[]) => Promise<string | null>>(),
}));
vi.mock("~/lib/auth/session.server", () => ({ requireServerToken: async () => "user", requirePlexToken: async () => "account" }));
vi.mock("~/lib/auth/user.server", () => ({ getCurrentUser: async () => ({ id: 1 }) }));
vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "http://plex.test", PLEX_CLIENT_ID: "test" } }));
vi.mock("~/lib/plex/cache.server", () => ({ getCache: async () => null, setCache: async () => {}, getUserCacheKey: (key: string) => key }));
vi.mock("~/lib/settings/storage.server", () => ({ getUserSettings: async () => ({ preferences: { discoveryDisabled: false, showTrending: false, showContinueWatching: true, showRecentlyAdded: true, showCollections: false } }), DEFAULT_PREFERENCES: {} }));
vi.mock("~/lib/tmdb/client.server", () => ({
  createTMDBClient: () => ({
    getTrending: state.getTrending,
    getCachedMovieLogoUrl: (...args: unknown[]) => state.getCachedMovieLogoUrl(...args),
    getCachedTVLogoUrl: (...args: unknown[]) => state.getCachedTVLogoUrl(...args),
  }),
}));
vi.mock("~/lib/home.server", async (importOriginal) => ({ ...await importOriginal<typeof import("~/lib/home.server")>(), personalRecommendations: async () => null }));
import { loader } from "~/routes/app._index";

beforeEach(() => {
  state.getCachedMovieLogoUrl.mockReset();
  state.getCachedTVLogoUrl.mockReset();
  state.getCachedMovieLogoUrl.mockImplementation(() => state.logo);
  state.getCachedTVLogoUrl.mockImplementation(() => state.logo);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

it("streams the home feed before a slow logo finishes and supplies it later", async () => {
  let release!: (value: string) => void;
  state.logo = new Promise((resolve) => { release = resolve; });
  vi.stubGlobal("fetch", vi.fn(async (input) => {
    const url = new URL(String(input));
    if (url.pathname === "/library/recentlyAdded") return Response.json({ MediaContainer: { Metadata: [{ ratingKey: "1", title: "Movie", type: "movie", guid: "plex://1" }] } });
    return Response.json({ MediaContainer: { Metadata: [] } });
  }));
  try {
    const result = await Promise.race([loader({ request: new Request("http://localhost/app"), params: {}, context: {} }), new Promise<null>((resolve) => setTimeout(() => resolve(null), 200))]);
    expect(result).not.toBeNull();
    expect(result && "data" in result && result.data.recentlyAdded).toHaveLength(1);
    release("/logo.png");
    expect(result && "data" in result && await result.data.logos).toEqual({ "1": "/logo.png" });
    expect(result && "data" in result && await result.data.trendingMovies).toEqual([]);
    expect(state.getTrending).not.toHaveBeenCalled();
  } finally { release("/logo.png"); }
});

it("prefers Plex clearLogo over TMDB lookup when present", async () => {
  state.getCachedMovieLogoUrl.mockResolvedValue("/tmdb-logo.png");
  vi.stubGlobal("fetch", vi.fn(async (input) => {
    const url = new URL(String(input));
    if (url.pathname === "/library/recentlyAdded") {
      return Response.json({
        MediaContainer: {
          Metadata: [
            {
              ratingKey: "1",
              title: "Movie With Plex Logo",
              type: "movie",
              guid: "plex://1",
              art: "/library/metadata/1/art/99",
              Image: [{ type: "clearLogo", url: "/library/metadata/1/clearLogo/99" }],
            },
            {
              ratingKey: "2",
              title: "Movie Without Plex Logo",
              type: "movie",
              guid: "plex://2",
              art: "/library/metadata/2/art/99",
            },
          ],
        },
      });
    }
    return Response.json({ MediaContainer: { Metadata: [] } });
  }));

  const result = await loader({ request: new Request("http://localhost/app"), params: {}, context: {} });
  expect("data" in result).toBe(true);
  if ("data" in result) {
    expect(result.data.billboardCandidates[0].logoUrl).toBe(
      "/api/plex/image?path=%2Flibrary%2Fmetadata%2F1%2FclearLogo%2F99"
    );
    expect(result.data.recentlyAdded[0].logoUrl).toBe(
      "/api/plex/image?path=%2Flibrary%2Fmetadata%2F1%2FclearLogo%2F99"
    );
    expect(await result.data.logos).toEqual({
      "1": "/api/plex/image?path=%2Flibrary%2Fmetadata%2F1%2FclearLogo%2F99",
      "2": "/tmdb-logo.png",
    });
    expect(state.getCachedMovieLogoUrl).toHaveBeenCalledTimes(1);
    expect(state.getCachedMovieLogoUrl).toHaveBeenCalledWith("Movie Without Plex Logo", undefined);
  }
});

it("falls back to TMDB when Plex clearLogo URL is unsafe or disallowed", async () => {
  state.getCachedMovieLogoUrl.mockResolvedValue("/tmdb-fallback.png");
  vi.stubGlobal("fetch", vi.fn(async (input) => {
    const url = new URL(String(input));
    if (url.pathname === "/library/recentlyAdded") {
      return Response.json({
        MediaContainer: {
          Metadata: [
            {
              ratingKey: "1",
              title: "Unsafe Logo Movie",
              type: "movie",
              guid: "plex://1",
              Image: [{ type: "clearLogo", url: "https://evil.test/logo.png" }],
            },
          ],
        },
      });
    }
    return Response.json({ MediaContainer: { Metadata: [] } });
  }));

  const result = await loader({ request: new Request("http://localhost/app"), params: {}, context: {} });
  expect("data" in result).toBe(true);
  if ("data" in result) {
    expect(result.data.recentlyAdded[0].logoUrl).toBeUndefined();
    expect(await result.data.logos).toEqual({ "1": "/tmdb-fallback.png" });
    expect(state.getCachedMovieLogoUrl).toHaveBeenCalledWith("Unsafe Logo Movie", undefined);
  }
});

it("streams the existing Home feed while the franchise library is still loading", async () => {
  let openSections!: () => void;
  const holdSections = new Promise<void>((resolve) => { openSections = resolve; });
  vi.stubGlobal("fetch", vi.fn(async (input) => {
    const url = new URL(String(input));
    if (url.pathname === "/library/sections") {
      await holdSections;
      return Response.json({ MediaContainer: { Directory: [{ key: "franchises", type: "movie" }] } });
    }
    if (url.pathname === "/library/sections/franchises/all") {
      return Response.json({ MediaContainer: { totalSize: 1, Metadata: [{
        ratingKey: "1", title: "Star Wars", type: "movie", Guid: [{ id: "tmdb://11" }],
      }] } });
    }
    return Response.json({ MediaContainer: { Metadata: [] } });
  }));
  try {
    const result = await Promise.race([
      loader({ request: new Request("http://localhost/app"), params: {}, context: {} }),
      new Promise<null>((resolve) => setTimeout(() => resolve(null), 200)),
    ]);
    expect(result).not.toBeNull();
    openSections();
    expect(result && "data" in result && await result.data.franchiseCards).toEqual([
      { key: "star-wars", name: "Star Wars", backdropUrl: null, inLibrary: 1, total: 13 },
    ]);
  } finally {
    openSections();
  }
});
