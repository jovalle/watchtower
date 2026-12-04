import * as fs from "node:fs/promises";
import * as os from "node:os";
import * as path from "node:path";
import * as React from "react";
import { cleanup, render } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const state = vi.hoisted(() => ({
  plexToken: "account-token-1",
  dataPath: "",
  loaderData: null as unknown,
}));

vi.mock("@remix-run/react", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@remix-run/react")>();
  return {
    ...actual,
    useLoaderData: () => state.loaderData,
    useRevalidator: () => ({ state: "idle", revalidate: vi.fn() }),
    Link: ({
      to,
      children,
      ...rest
    }: {
      to: string;
      children?: React.ReactNode;
      [key: string]: unknown;
    }) => React.createElement("a", { href: String(to), ...rest }, children),
  };
});

vi.mock("~/lib/auth/session.server", () => ({
  requirePlexToken: vi.fn(async () => state.plexToken),
  requireServerToken: vi.fn(async () => "server-token"),
}));

vi.mock("~/lib/auth/user.server", () => ({
  getCurrentUser: vi.fn(async () => ({ id: 1 })),
  requireUser: vi.fn(async () => ({ id: 1 })),
}));

vi.mock("~/lib/env.server", () => ({
  env: {
    get DATA_PATH() {
      return state.dataPath;
    },
    PLEX_SERVER_URL: "http://plex.test",
    PLEX_CLIENT_ID: "watchtower-test",
  },
}));

vi.mock("~/lib/plex/client.server", () => ({
  PlexClient: class {
    async search() {
      return { success: true, data: [] };
    }
  },
}));

vi.mock("~/lib/integrations/seerr.server", () => ({
  createSeerrClient: async () => null,
}));

vi.mock("~/lib/settings/storage.server", () => ({
  getUserSettings: async () => null,
  DEFAULT_PREFERENCES: {},
}));

vi.mock("~/lib/tmdb/client.server", () => ({
  createTMDBClient: () => ({
    searchMulti: async () => ({
      success: true,
      data: [
        {
          id: 550,
          title: "Fight Club",
          type: "movie",
          overview: "An insomniac office worker...",
          posterPath: "/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg",
          posterUrl: "https://image.tmdb.org/t/p/w342/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg",
          backdropUrl: "https://image.tmdb.org/t/p/w780/backdrop.jpg",
          rating: 8.4,
          releaseDate: "1999-10-15",
          tmdbUrl: "https://www.themoviedb.org/movie/550",
        },
      ],
    }),
  }),
}));

import { buildProxiedExternalImageUrl } from "~/lib/plex/images";

describe("api.plex.discover-image caching", () => {
  let tempDir: string;

  beforeEach(async () => {
    vi.resetModules();
    tempDir = await fs.mkdtemp(path.join(os.tmpdir(), "watchtower-discover-cache-"));
    state.dataPath = tempDir;
    state.plexToken = "account-token-1";
    process.env.IMAGE_CACHE_DIR = tempDir;
  });

  afterEach(async () => {
    cleanup();
    vi.unstubAllGlobals();
    delete process.env.IMAGE_CACHE_DIR;
    await fs.rm(tempDir, { recursive: true, force: true });
  });

  it("caches discover images across requests and never includes X-Plex-Token in the cache key", async () => {
    const pngBytes = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
    const fetchMock = vi.fn(async (_input: RequestInfo | URL) => {
      return new Response(pngBytes, {
        status: 200,
        headers: { "Content-Type": "image/png" },
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { loader } = await import("~/routes/api.plex.discover-image");

    const url =
      "http://localhost/api/plex/discover-image?path=/library/metadata/5d77/thumb/1616&width=400&height=600";
    const first = await loader({
      request: new Request(url),
      params: {},
      context: {},
    });

    expect(first.status).toBe(200);
    expect(first.headers.get("X-Cache")).toBe("MISS");
    expect(first.headers.get("Content-Type")).toBe("image/png");
    expect(Buffer.from(await first.arrayBuffer())).toEqual(pngBytes);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    const fetchedUrl = new URL(String(fetchMock.mock.calls[0]?.[0]));
    expect(fetchedUrl.origin).toBe("https://discover.provider.plex.tv");
    expect(fetchedUrl.pathname).toBe("/library/metadata/5d77/thumb/1616");
    expect(fetchedUrl.searchParams.get("width")).toBe("400");
    expect(fetchedUrl.searchParams.get("height")).toBe("600");
    expect(fetchedUrl.searchParams.get("X-Plex-Token")).toBe("account-token-1");

    // Second request from a different user token must hit the same cache entry
    state.plexToken = "account-token-2";
    const second = await loader({
      request: new Request(url),
      params: {},
      context: {},
    });

    expect(second.status).toBe(200);
    expect(second.headers.get("X-Cache")).toBe("HIT");
    expect(second.headers.get("Content-Type")).toBe("image/png");
    expect(Buffer.from(await second.arrayBuffer())).toEqual(pngBytes);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("rejects invalid paths with 400 and does not cache non-image or 404 upstream responses", async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response("<html>error</html>", {
          status: 200,
          headers: { "Content-Type": "text/html" },
        })
      )
      .mockResolvedValueOnce(new Response("Not found", { status: 404 }))
      .mockResolvedValueOnce(
        new Response(Buffer.from([0xff, 0xd8, 0xff, 0xe0]), {
          status: 200,
          headers: { "Content-Type": "image/jpeg" },
        })
      );
    vi.stubGlobal("fetch", fetchMock);

    const { loader } = await import("~/routes/api.plex.discover-image");

    const badPath = await loader({
      request: new Request(
        "http://localhost/api/plex/discover-image?path=/library/../:/prefs"
      ),
      params: {},
      context: {},
    });
    expect(badPath.status).toBe(400);
    expect(fetchMock).not.toHaveBeenCalled();

    const targetUrl =
      "http://localhost/api/plex/discover-image?path=/library/metadata/5d77/thumb/1616&width=400&height=600";

    const nonImage = await loader({
      request: new Request(targetUrl),
      params: {},
      context: {},
    });
    expect(nonImage.status).toBe(502);

    const notFound = await loader({
      request: new Request(targetUrl),
      params: {},
      context: {},
    });
    expect(notFound.status).toBe(404);

    // Neither 502 nor 404 was cached, so third attempt reaches upstream and succeeds
    const recovered = await loader({
      request: new Request(targetUrl),
      params: {},
      context: {},
    });
    expect(recovered.status).toBe(200);
    expect(recovered.headers.get("X-Cache")).toBe("MISS");
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });
});

describe("buildProxiedExternalImageUrl", () => {
  it("wraps external TMDB URLs in /api/plex/image and returns null for nullish/empty values", () => {
    expect(
      buildProxiedExternalImageUrl("https://image.tmdb.org/t/p/w342/abc.jpg")
    ).toBe(
      "/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw342%2Fabc.jpg"
    );
    expect(buildProxiedExternalImageUrl(null)).toBeNull();
    expect(buildProxiedExternalImageUrl(undefined)).toBeNull();
    expect(buildProxiedExternalImageUrl("")).toBeNull();
    expect(
      buildProxiedExternalImageUrl(
        "/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw342%2Fabc.jpg"
      )
    ).toBe(
      "/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw342%2Fabc.jpg"
    );
  });
});

describe("web search TMDB artwork proxying", () => {
  it("proxies TMDB discover poster and backdrop URLs in app.search loader", async () => {
    const { loader } = await import("~/routes/app.search");
    const response = await loader({
      request: new Request("http://localhost/app/search?q=fight"),
      params: {},
      context: {},
    });
    const body = await response.json();
    expect(body.discover).toHaveLength(1);
    expect(body.discover[0].posterUrl).toBe(
      "/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw342%2FpB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg"
    );
    expect(body.discover[0].backdropUrl).toBe(
      "/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw780%2Fbackdrop.jpg"
    );
  });

  it("renders proxied TMDB poster URLs in DiscoverPage and ExternalTitle", async () => {
    const { default: DiscoverPage } = await import("~/routes/app.discover");
    const { ExternalTitle } = await import("~/components/media/ExternalTitle");

    state.loaderData = {
      error: null,
      rows: [
        {
          title: "Trending",
          error: null,
          items: [
            {
              id: 550,
              mediaType: "movie",
              title: "Fight Club",
              releaseDate: "1999-10-15",
              posterPath: "/poster.jpg",
            },
          ],
        },
      ],
    };

    const discoverView = render(React.createElement(DiscoverPage));
    const discoverImg = discoverView.container.querySelector("img");
    expect(discoverImg?.getAttribute("src")).toBe(
      "/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw342%2Fposter.jpg"
    );

    const router = createMemoryRouter([{
      path: "/",
      element: React.createElement(ExternalTitle, {
        data: {
          title: "Fight Club",
          posterPath: "/poster.jpg",
          year: "1999",
          type: "movie",
          id: 550,
          status: 1,
          status4k: null,
          requestEnabled: true,
          error: null,
        },
      }),
    }]);
    const externalView = render(React.createElement(RouterProvider, { router }));
    const externalImg = externalView.container.querySelector("img");
    expect(externalImg?.getAttribute("src")).toBe(
      "/api/plex/image?path=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw500%2Fposter.jpg"
    );
    cleanup();
  });
});
