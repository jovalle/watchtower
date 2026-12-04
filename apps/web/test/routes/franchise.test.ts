import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { loader } from "~/routes/app.franchises.$key";

const preferences = vi.hoisted(() => ({ discoveryDisabled: false, requests: true }));
vi.mock("~/lib/auth/session.server", () => ({
  requireServerToken: async (request: Request) => request.headers.get("Fixture-Profile"),
}));
vi.mock("~/lib/auth/user.server", () => ({ requireUser: async () => ({ id: 1 }) }));
vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "https://plex.test", PLEX_CLIENT_ID: "fixture" } }));
vi.mock("~/lib/settings/storage.server", () => ({
  getUserSettings: async () => ({ preferences }),
}));
vi.mock("~/lib/requests/service.server", () => ({ nativeRequestsEnabled: () => preferences.requests }));
vi.mock("~/lib/integrations/seerr.server", () => ({ createSeerrClient: async () => null }));
vi.mock("~/lib/tmdb/client.server", async (original) => {
  const { TMDBClient } = await original<typeof import("~/lib/tmdb/client.server")>();
  return { TMDBClient, createTMDBClient: () => new TMDBClient("fixture") };
});

beforeEach(() => Object.assign(preferences, { discoveryDisabled: false, requests: true }));
afterEach(() => vi.unstubAllGlobals());

const film = (tmdbId: number, ratingKey: string, viewCount = 0) => ({
  ratingKey, title: `Movie ${tmdbId}`, type: "movie", Guid: [{ id: `tmdb://${tmdbId}` }], viewCount,
});

const sections = (...keys: string[]) => Response.json({ MediaContainer: {
  Directory: keys.map((key) => ({ key, type: "movie" })),
} });

const films = (...items: object[]) => Response.json({ MediaContainer: {
  Metadata: items, totalSize: items.length, offset: 0,
} });

const open = (key: string, search = "", profile = "viewer") => loader({
  request: new Request(`https://watchtower.test/app/franchises/${key}${search}`, { headers: { "Fixture-Profile": profile } }),
  params: { key },
  context: {},
});

it("uses the active profile's Plex token and returns missing titles with private cache headers", async () => {
  const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    expect(url.hostname).toBe("plex.test");
    expect(new Headers(init?.headers).get("X-Plex-Token")).toBe("with-access");
    if (url.pathname === "/library/sections") return sections("shared");
    expect(url.pathname).toBe("/library/sections/shared/all");
    return films(film(70160, "42", 1), film(695721, "43"));
  });
  vi.stubGlobal("fetch", fetcher);

  const response = await open("hunger-games", "?order=release", "with-access");
  expect(response.status).toBe(200);
  expect(response.headers.get("Cache-Control")).toBe("private, no-store");
  const data = await response.json();
  expect(data).toMatchObject({ order: "release", canRequest: true, franchise: { inLibrary: 2, watched: 1 } });
  expect(data.franchise?.films).toContainEqual(expect.objectContaining({
    tmdbId: 101299, ratingKey: null, detailsHref: "/app/media/movie/tmdb-101299", playHref: null,
  }));
  expect(fetcher).toHaveBeenCalledTimes(2);
});

it("keeps unavailable films and request targets out of Library Only responses", async () => {
  preferences.discoveryDisabled = true;
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    expect(url.hostname).toBe("plex.test");
    return url.pathname === "/library/sections" ? sections("visible") : films(film(11, "visible-film"));
  });
  const data = await (await open("star-wars", "", "library-only")).json();
  expect(data).toMatchObject({ order: "chronological", canRequest: false, franchise: { inLibrary: 1 } });
  expect(data.franchise?.films.map(({ tmdbId }: { tmdbId: number }) => tmdbId)).toEqual([11]);
});

it("fetches only one TMDB collection for a direct generic timeline", async () => {
  const requests: string[] = [];
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.hostname === "plex.test") {
      return url.pathname === "/library/sections" ? sections("shared") : films(film(90501, "matched"), film(90502, "another"));
    }
    requests.push(url.pathname);
    expect(url.pathname).toBe("/3/collection/90500");
    return Response.json({ id: 90500, name: "Verified Collection", parts: [{ id: 90501, title: "Matched", release_date: "2010-01-01" }] });
  });
  const response = await open("tmdb-90500", "?order=chronological", "generic-timeline");
  expect(response.status).toBe(200);
  expect(await response.json()).toMatchObject({ order: "release", franchise: { inLibrary: 1, chronological: false } });
  expect(requests).toEqual(["/3/collection/90500"]);
});

it("returns 404 when a viewer has no matching title and 503 when the index fails", async () => {
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) =>
    new URL(String(input)).pathname === "/library/sections" ? sections("shared") : films(film(1, "unrelated")));
  expect((await open("star-wars", "", "restricted")).status).toBe(404);
  vi.stubGlobal("fetch", async () => new Response(null, { status: 503 }));
  expect((await open("star-wars", "", "outage")).status).toBe(503);
});
