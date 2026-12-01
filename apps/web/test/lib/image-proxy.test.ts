import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  resolveDiscoverImageUrl,
  resolveImageTarget,
  resolveImageUrl,
} from "~/lib/plex/image-proxy.server";

const mockGetServerToken = vi.hoisted(() => vi.fn());
const mockGetServerConfig = vi.hoisted(() => vi.fn());
const mockBuildImageCacheKey = vi.hoisted(() => vi.fn());
const mockGetOrFetchCachedImage = vi.hoisted(() => vi.fn());
const mockIsImmutableImageTarget = vi.hoisted(() => vi.fn());
const mockRequireNativePrincipal = vi.hoisted(() => vi.fn());
const mockMarkPrincipalForVerification = vi.hoisted(() => vi.fn());

vi.mock("~/lib/env.server", () => ({
  env: {
    PLEX_SERVER_URL: "http://plex:32400",
    PLEX_TOKEN: "env-tok",
    DATA_PATH: "/tmp/watchtower-test",
  },
}));

vi.mock("~/lib/config/server-config.server", () => ({
  getServerConfig: mockGetServerConfig,
}));

vi.mock("~/lib/auth/session.server", () => ({
  getServerToken: mockGetServerToken,
}));

vi.mock("~/lib/cache/image-cache.server", async () => {
  const actual = await vi.importActual<typeof import("~/lib/cache/image-cache.server")>(
    "~/lib/cache/image-cache.server"
  );
  mockBuildImageCacheKey.mockImplementation(actual.buildImageCacheKey);
  mockIsImmutableImageTarget.mockImplementation(actual.isImmutableImageTarget);
  return {
    ...actual,
    buildImageCacheKey: mockBuildImageCacheKey,
    getOrFetchCachedImage: mockGetOrFetchCachedImage,
    isImmutableImageTarget: mockIsImmutableImageTarget,
  };
});

vi.mock("~/lib/native/principal.server", () => ({
  requireNativePrincipal: mockRequireNativePrincipal,
  markPrincipalForVerification: mockMarkPrincipalForVerification,
}));

import { loader as plexImageLoader } from "~/routes/api.plex.image";
import { loader as nativeImageLoader } from "~/routes/api.v1.images";

const SERVER = "http://plex:32400";

describe("resolveImageUrl", () => {
  it("adds the token to Plex library image paths", () => {
    expect(
      resolveImageUrl("/library/metadata/1/thumb/2?width=400", "tok", SERVER)
    ).toBe(
      "http://plex:32400/library/metadata/1/thumb/2?width=400&X-Plex-Token=tok"
    );
  });

  it("never sends the token to external hosts", () => {
    const url = resolveImageUrl(
      "https://metadata-static.plex.tv/a/b.jpg?X-Plex-Token=x",
      "tok",
      SERVER
    );
    expect(url).toBe("https://metadata-static.plex.tv/a/b.jpg");

    expect(
      resolveImageUrl(
        "https://metadata-static.plex.tv/a/b.jpg?x-plex-token=secret&X-PLEX-TOKEN=secret2",
        "tok",
        SERVER
      )
    ).toBe("https://metadata-static.plex.tv/a/b.jpg");
  });

  it.each([
    "https://attacker.example/x.jpg",
    "https://plex.tv.attacker.example/x.jpg",
    "https://user:pass@image.tmdb.org/t/p/w500/poster.jpg",
    "http://image.tmdb.org/t/p/w500/x.jpg",
    "http://192.168.1.10:8080/admin",
    "/:/prefs",
    "/accounts",
    "/library/../:/prefs",
    "/library/%2e%2e/:/prefs",
    "/library/%2e./:/prefs",
    "/library/.%2e/:/prefs",
    "/library/metadata/1?X-Plex-Token=other",
    "/library/metadata/1/thumb/2?%58-Plex-Token=other",
    "/photo/:/transcode?width=400&%58-Plex-Token=other",
    "library/metadata/1/thumb",
  ])("rejects %s", (path) => {
    expect(resolveImageUrl(path, "tok", SERVER)).toBeNull();
  });
});

describe("resolveDiscoverImageUrl", () => {
  it("maps relative Discover paths to the Discover host with valid sizes", () => {
    expect(
      resolveDiscoverImageUrl("/library/metadata/5d77/thumb/1616", "400", "abc")
    ).toBe(
      "https://discover.provider.plex.tv/library/metadata/5d77/thumb/1616?width=400"
    );
  });

  it.each([
    "//attacker.example/library/x",
    "/library/../:/prefs",
    "/library/metadata/1?X-Plex-Token=other",
    "/library/metadata/1%2F..",
    "/actions/removeFromWatchlist",
    "https://discover.provider.plex.tv/library/metadata/1",
  ])("rejects %s", (path) => {
    expect(resolveDiscoverImageUrl(path, null, null)).toBeNull();
  });
});

describe("resolveImageTarget", () => {
  it("transcodes relative Plex artwork with embedded dimensions to WebP", () => {
    expect(
      resolveImageTarget("/library/metadata/1/thumb/2?width=400&height=600", "tok", SERVER)
    ).toEqual({
      url: "http://plex:32400/photo/:/transcode?width=400&height=600&minSize=1&upscale=1&format=webp&url=%2Flibrary%2Fmetadata%2F1%2Fthumb%2F2&X-Plex-Token=tok",
      fallbackUrl: "http://plex:32400/library/metadata/1/thumb/2?X-Plex-Token=tok",
      isExternal: false,
      normalizedSource: "/library/metadata/1/thumb/2",
      width: 400,
      height: 600,
      format: "webp",
    });
  });

  it("bypasses transcoding for clearLogo paths to preserve PNG transparency", () => {
    expect(
      resolveImageTarget("/library/metadata/1/clearLogo/99", "tok", SERVER, {
        width: 800,
        height: 310,
      })
    ).toEqual({
      url: "http://plex:32400/library/metadata/1/clearLogo/99?X-Plex-Token=tok",
      fallbackUrl: null,
      isExternal: false,
      normalizedSource: "/library/metadata/1/clearLogo/99",
      width: null,
      height: null,
      format: "original",
    });

    expect(
      resolveImageTarget("/library/metadata/1/clearLogo/99?width=800&height=310", "tok", SERVER)
    ).toEqual({
      url: "http://plex:32400/library/metadata/1/clearLogo/99?X-Plex-Token=tok",
      fallbackUrl: null,
      isExternal: false,
      normalizedSource: "/library/metadata/1/clearLogo/99",
      width: null,
      height: null,
      format: "original",
    });
  });

  it("transcodes metadata-static.plex.tv portraits through local Plex with tokenless fallback", () => {
    expect(
      resolveImageTarget("https://metadata-static.plex.tv/people/abc.jpg", "tok", SERVER, {
        width: 200,
        height: 300,
      })
    ).toEqual({
      url: "http://plex:32400/photo/:/transcode?width=200&height=300&minSize=1&upscale=1&format=webp&url=https%3A%2F%2Fmetadata-static.plex.tv%2Fpeople%2Fabc.jpg&X-Plex-Token=tok",
      fallbackUrl: "https://metadata-static.plex.tv/people/abc.jpg",
      isExternal: true,
      normalizedSource: "https://metadata-static.plex.tv/people/abc.jpg",
      width: 200,
      height: 300,
      format: "webp",
    });

    expect(
      resolveImageTarget("https://metadata-static.plex.tv/people/abc.jpg?width=200&height=300&X-Plex-Token=leak", "tok", SERVER)
    ).toEqual({
      url: "http://plex:32400/photo/:/transcode?width=200&height=300&minSize=1&upscale=1&format=webp&url=https%3A%2F%2Fmetadata-static.plex.tv%2Fpeople%2Fabc.jpg&X-Plex-Token=tok",
      fallbackUrl: "https://metadata-static.plex.tv/people/abc.jpg",
      isExternal: true,
      normalizedSource: "https://metadata-static.plex.tv/people/abc.jpg",
      width: 200,
      height: 300,
      format: "webp",
    });
  });

  it("keeps image.tmdb.org URLs direct without token or appended dimensions", () => {
    expect(
      resolveImageTarget("https://image.tmdb.org/t/p/w500/poster.jpg", "tok", SERVER, {
        width: 400,
        height: 600,
      })
    ).toEqual({
      url: "https://image.tmdb.org/t/p/w500/poster.jpg",
      fallbackUrl: null,
      isExternal: true,
      normalizedSource: "https://image.tmdb.org/t/p/w500/poster.jpg",
      width: null,
      height: null,
      format: "original",
    });
  });

  it("returns original format for relative Plex paths without dimensions and plex.tv avatars", () => {
    expect(
      resolveImageTarget("/library/metadata/1/thumb/2", "tok", SERVER)
    ).toEqual({
      url: "http://plex:32400/library/metadata/1/thumb/2?X-Plex-Token=tok",
      fallbackUrl: null,
      isExternal: false,
      normalizedSource: "/library/metadata/1/thumb/2",
      width: null,
      height: null,
      format: "original",
    });

    expect(
      resolveImageTarget("https://plex.tv/users/123/avatar?c=42&X-Plex-Token=x", "tok", SERVER, {
        width: 96,
        height: 96,
      })
    ).toEqual({
      url: "https://plex.tv/users/123/avatar?c=42",
      fallbackUrl: null,
      isExternal: true,
      normalizedSource: "https://plex.tv/users/123/avatar?c=42",
      width: null,
      height: null,
      format: "original",
    });
  });

  it("strips case-variant and percent-encoded token parameters from external URLs", () => {
    expect(
      resolveImageTarget(
        "https://metadata-static.plex.tv/people/abc.jpg?x-plex-token=secret&X-PLEX-TOKEN=secret2",
        "tok",
        SERVER,
        { width: 200, height: 300 }
      )
    ).toEqual({
      url: "http://plex:32400/photo/:/transcode?width=200&height=300&minSize=1&upscale=1&format=webp&url=https%3A%2F%2Fmetadata-static.plex.tv%2Fpeople%2Fabc.jpg&X-Plex-Token=tok",
      fallbackUrl: "https://metadata-static.plex.tv/people/abc.jpg",
      isExternal: true,
      normalizedSource: "https://metadata-static.plex.tv/people/abc.jpg",
      width: 200,
      height: 300,
      format: "webp",
    });

    expect(
      resolveImageTarget(
        "https://image.tmdb.org/t/p/w500/poster.jpg?x-plex-token=secret&%58-Plex-Token=secret2",
        "tok",
        SERVER,
        { width: 400, height: 600 }
      )
    ).toEqual({
      url: "https://image.tmdb.org/t/p/w500/poster.jpg",
      fallbackUrl: null,
      isExternal: true,
      normalizedSource: "https://image.tmdb.org/t/p/w500/poster.jpg",
      width: null,
      height: null,
      format: "original",
    });
  });

  it.each([
    "https://attacker.example/x.jpg",
    "https://plex.tv.attacker.example/x.jpg",
    "https://user:pass@image.tmdb.org/t/p/w500/poster.jpg",
    "http://image.tmdb.org/t/p/w500/x.jpg",
    "http://192.168.1.10:8080/admin",
    "/:/prefs",
    "/accounts",
    "/library/../:/prefs",
    "/library/%2e%2e/:/prefs",
    "/library/%2e./:/prefs",
    "/library/.%2e/:/prefs",
    "/library/metadata/1?X-Plex-Token=other",
    "/library/metadata/1/thumb/2?%58-Plex-Token=other",
    "/library/metadata/1/thumb/2?x-plex-token=other",
    "/photo/:/transcode?width=400&%58-Plex-Token=other",
    "library/metadata/1/thumb",
    "//attacker.example/library/x",
  ])("rejects %s", (path) => {
    expect(
      resolveImageTarget(path, "tok", SERVER, { width: 400, height: 600 })
    ).toBeNull();
  });
});

describe("image proxy routes", () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(async () => {
    vi.clearAllMocks();
    const actual = await vi.importActual<typeof import("~/lib/cache/image-cache.server")>(
      "~/lib/cache/image-cache.server"
    );
    vi.stubGlobal("fetch", fetchMock);
    mockGetServerToken.mockResolvedValue("session-tok");
    mockGetServerConfig.mockReturnValue({ machineIdentifier: "machine-1" });
    mockBuildImageCacheKey.mockImplementation(actual.buildImageCacheKey);
    mockIsImmutableImageTarget.mockImplementation(actual.isImmutableImageTarget);
    mockGetOrFetchCachedImage.mockImplementation(
      async (
        _cacheKey: string,
        fetcher: () => Promise<{ data: Buffer; contentType: string } | null>
      ) => {
        const fetched = await fetcher();
        return fetched ? { ...fetched, hit: false } : null;
      }
    );
    mockRequireNativePrincipal.mockResolvedValue({
      serverToken: "native-tok",
      serverUrl: SERVER,
      serverMachineId: "machine-1",
      userId: "user-1",
      deviceSessionId: "device-1",
    });
    mockMarkPrincipalForVerification.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("api.plex.image fetches transcoded WebP and retries fallbackUrl on non-404 error", async () => {
    fetchMock
      .mockResolvedValueOnce(new Response("transcode error", { status: 500, statusText: "Server Error" }))
      .mockResolvedValueOnce(
        new Response(Uint8Array.from([1, 2, 3]), {
          status: 200,
          headers: { "Content-Type": "image/jpeg" },
        })
      );

    const request = new Request(
      "http://localhost/api/plex/image?path=" +
        encodeURIComponent("/library/metadata/1/thumb/2?width=400&height=600")
    );
    const response = await plexImageLoader({ request, params: {}, context: {} });

    expect(response.status).toBe(200);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "http://plex:32400/photo/:/transcode?width=400&height=600&minSize=1&upscale=1&format=webp&url=%2Flibrary%2Fmetadata%2F1%2Fthumb%2F2&X-Plex-Token=session-tok"
    );
    expect(fetchMock.mock.calls[0]?.[1]?.signal).toBeInstanceOf(AbortSignal);
    expect(String(fetchMock.mock.calls[1]?.[0])).toBe(
      "http://plex:32400/library/metadata/1/thumb/2?X-Plex-Token=session-tok"
    );
    expect(fetchMock.mock.calls[1]?.[1]?.signal).toBeInstanceOf(AbortSignal);
  });

  it("api.plex.image parses top-level width/height query params, ignores invalid values, and matches embedded/native cache keys", async () => {
    fetchMock.mockImplementation(async () =>
      new Response(Uint8Array.from([1, 2, 3]), {
        status: 200,
        headers: { "Content-Type": "image/webp" },
      })
    );

    const topLevelRes = await plexImageLoader({
      request: new Request(
        "http://localhost/api/plex/image?path=" +
          encodeURIComponent("/library/metadata/1/thumb/2") +
          "&width=400&height=600"
      ),
      params: {},
      context: {},
    });

    expect(topLevelRes.status).toBe(200);
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "http://plex:32400/photo/:/transcode?width=400&height=600&minSize=1&upscale=1&format=webp&url=%2Flibrary%2Fmetadata%2F1%2Fthumb%2F2&X-Plex-Token=session-tok"
    );
    expect(fetchMock.mock.calls[0]?.[1]?.signal).toBeInstanceOf(AbortSignal);

    await plexImageLoader({
      request: new Request(
        "http://localhost/api/plex/image?path=" +
          encodeURIComponent("/library/metadata/1/thumb/2?width=400&height=600")
      ),
      params: {},
      context: {},
    });

    await nativeImageLoader({
      request: new Request(
        "http://localhost/api/v1/images?src=" +
          encodeURIComponent("/library/metadata/1/thumb/2") +
          "&w=400&h=600"
      ),
      params: {},
      context: {},
    });

    const [topLevelKey, , topLevelOpts] = mockGetOrFetchCachedImage.mock.calls[0]!;
    const [embeddedKey, , embeddedOpts] = mockGetOrFetchCachedImage.mock.calls[1]!;
    const [nativeKey, , nativeOpts] = mockGetOrFetchCachedImage.mock.calls[2]!;
    expect(topLevelKey).toBe(embeddedKey);
    expect(topLevelKey).toBe(nativeKey);
    expect(topLevelOpts).toEqual({ immutable: true });
    expect(embeddedOpts).toEqual({ immutable: true });
    expect(nativeOpts).toEqual({ immutable: true });

    fetchMock.mockClear();
    const invalidDimsRes = await plexImageLoader({
      request: new Request(
        "http://localhost/api/plex/image?path=" +
          encodeURIComponent("/library/metadata/1/thumb/2") +
          "&width=0&height=4001"
      ),
      params: {},
      context: {},
    });
    expect(invalidDimsRes.status).toBe(200);
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "http://plex:32400/library/metadata/1/thumb/2?X-Plex-Token=session-tok"
    );

    fetchMock.mockClear();
    const invalidWithEmbeddedRes = await plexImageLoader({
      request: new Request(
        "http://localhost/api/plex/image?path=" +
          encodeURIComponent("/library/metadata/1/thumb/2?width=400&height=600") +
          "&width=abc&height=-5"
      ),
      params: {},
      context: {},
    });
    expect(invalidWithEmbeddedRes.status).toBe(200);
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "http://plex:32400/photo/:/transcode?width=400&height=600&minSize=1&upscale=1&format=webp&url=%2Flibrary%2Fmetadata%2F1%2Fthumb%2F2&X-Plex-Token=session-tok"
    );
  });

  it("api.plex.image does not retry fallbackUrl on 404", async () => {
    fetchMock.mockResolvedValueOnce(new Response("missing", { status: 404, statusText: "Not Found" }));

    const request = new Request(
      "http://localhost/api/plex/image?path=" +
        encodeURIComponent("/library/metadata/1/thumb/2?width=400&height=600")
    );
    const response = await plexImageLoader({ request, params: {}, context: {} });

    expect(response.status).toBe(404);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("api.v1.images uses resolveImageTarget, retries fallback on 500, and sets 86400s Cache-Control", async () => {
    fetchMock
      .mockResolvedValueOnce(new Response("transcode failed", { status: 500 }))
      .mockResolvedValueOnce(
        new Response(Uint8Array.from([4, 5, 6]), {
          status: 200,
          headers: { "Content-Type": "image/jpeg" },
        })
      );

    const request = new Request(
      "http://localhost/api/v1/images?src=" +
        encodeURIComponent("https://metadata-static.plex.tv/people/abc.jpg") +
        "&w=200&h=300"
    );
    const response = await nativeImageLoader({ request, params: {}, context: {} });

    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("private, max-age=86400");
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "http://plex:32400/photo/:/transcode?width=200&height=300&minSize=1&upscale=1&format=webp&url=https%3A%2F%2Fmetadata-static.plex.tv%2Fpeople%2Fabc.jpg&X-Plex-Token=native-tok"
    );
    expect(String(fetchMock.mock.calls[1]?.[0])).toBe(
      "https://metadata-static.plex.tv/people/abc.jpg"
    );
  });

  it("api.v1.images does not retry fallback on 401 or 404", async () => {
    fetchMock.mockResolvedValueOnce(new Response("unauthorized", { status: 401 }));
    const req401 = new Request(
      "http://localhost/api/v1/images?src=" +
        encodeURIComponent("/library/metadata/1/thumb/2") +
        "&w=400&h=600"
    );
    const res401 = await nativeImageLoader({ request: req401, params: {}, context: {} });
    expect(res401.status).toBe(401);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(mockMarkPrincipalForVerification).toHaveBeenCalledTimes(1);

    fetchMock.mockClear();
    fetchMock.mockResolvedValueOnce(new Response("not found", { status: 404 }));
    const req404 = new Request(
      "http://localhost/api/v1/images?src=" +
        encodeURIComponent("/library/metadata/1/thumb/2") +
        "&w=400&h=600"
    );
    const res404 = await nativeImageLoader({ request: req404, params: {}, context: {} });
    expect(res404.status).toBe(404);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("api.v1.images does not mark principal for verification when external fallback or direct external URL returns 401", async () => {
    fetchMock
      .mockResolvedValueOnce(new Response("transcode failed", { status: 500 }))
      .mockResolvedValueOnce(new Response("external unauthorized", { status: 401 }));

    const reqExternalFallback = new Request(
      "http://localhost/api/v1/images?src=" +
        encodeURIComponent("https://metadata-static.plex.tv/people/abc.jpg") +
        "&w=200&h=300"
    );
    const resExternalFallback = await nativeImageLoader({
      request: reqExternalFallback,
      params: {},
      context: {},
    });
    expect(resExternalFallback.status).toBe(502);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(mockMarkPrincipalForVerification).not.toHaveBeenCalled();

    fetchMock.mockClear();
    fetchMock.mockResolvedValueOnce(new Response("tmdb unauthorized", { status: 401 }));

    const reqTmdb = new Request(
      "http://localhost/api/v1/images?src=" +
        encodeURIComponent("https://image.tmdb.org/t/p/w500/poster.jpg") +
        "&w=400&h=600"
    );
    const resTmdb = await nativeImageLoader({
      request: reqTmdb,
      params: {},
      context: {},
    });
    expect(resTmdb.status).toBe(502);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(mockMarkPrincipalForVerification).not.toHaveBeenCalled();
  });

  it("api.plex.image and api.v1.images compute identical cache keys and immutability flags", async () => {
    fetchMock.mockImplementation(async () =>
      new Response(Uint8Array.from([1, 2, 3]), {
        status: 200,
        headers: { "Content-Type": "image/webp" },
      })
    );

    await plexImageLoader({
      request: new Request(
        "http://localhost/api/plex/image?path=" +
          encodeURIComponent("/library/metadata/1/thumb/1700000000?width=400&height=600")
      ),
      params: {},
      context: {},
    });

    await nativeImageLoader({
      request: new Request(
        "http://localhost/api/v1/images?src=" +
          encodeURIComponent("/library/metadata/1/thumb/1700000000") +
          "&w=400&h=600"
      ),
      params: {},
      context: {},
    });

    expect(mockGetOrFetchCachedImage).toHaveBeenCalledTimes(2);
    const [webKey, , webOpts] = mockGetOrFetchCachedImage.mock.calls[0]!;
    const [nativeKey, , nativeOpts] = mockGetOrFetchCachedImage.mock.calls[1]!;
    expect(webKey).toBe(nativeKey);
    expect(webOpts).toEqual({ immutable: true });
    expect(nativeOpts).toEqual({ immutable: true });

    await plexImageLoader({
      request: new Request(
        "http://localhost/api/plex/image?path=" +
          encodeURIComponent("https://plex.tv/users/123/avatar?c=42")
      ),
      params: {},
      context: {},
    });

    const [, , avatarOpts] = mockGetOrFetchCachedImage.mock.calls[2]!;
    expect(avatarOpts).toEqual({ immutable: false });
  });
});
