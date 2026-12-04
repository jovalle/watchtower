import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { loader } from "~/routes/app.actor.$id";

const prefs = vi.hoisted(() => ({ discoveryDisabled: false }));
vi.mock("~/lib/auth/session.server", () => ({ requireServerToken: async () => "viewer-token" }));
vi.mock("~/lib/auth/user.server", () => ({ getCurrentUser: async () => ({ id: 5 }) }));
vi.mock("~/lib/settings/storage.server", () => ({ getUserSettings: async () => ({ preferences: prefs }) }));
vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "https://plex.test", PLEX_CLIENT_ID: "fixture" } }));
vi.mock("~/lib/tmdb/client.server", async (original) => {
  const { TMDBClient } = await original<typeof import("~/lib/tmdb/client.server")>();
  return { TMDBClient, createTMDBClient: () => new TMDBClient("fixture") };
});

const source = {
  ratingKey: "1", type: "movie", title: "Source Title", Guid: [{ id: "tmdb://10" }],
  Role: [{ id: 7, tag: "Avery Stone", role: "Lead", thumb: "/portrait" }],
  Director: [{ id: 8, tag: "Avery Stone" }],
};
const local = { ratingKey: "2", type: "movie", title: "Local Film", Guid: [{ id: "tmdb://20" }], thumb: "/thumb" };
const library = (...rows: object[]) => Response.json({ MediaContainer: { Metadata: rows, totalSize: rows.length } });
const work = (id: number, type = "movie", fields = {}) => ({
  id, media_type: type, title: `Work ${id}`, name: `Series ${id}`, poster_path: "/film.jpg",
  release_date: "2024-01-01", first_air_date: "2024-01-01", ...fields,
});

function open(id = "plex:8", query = "?source=1&credit=director") {
  return loader({ request: new Request(`https://watchtower.test/app/actor/${id}${query}`), params: { id }, context: {} });
}

function fixture({ ambiguous = false, unavailable = false }: { ambiguous?: boolean; unavailable?: boolean } = {}) {
  const calls: string[] = [];
  vi.stubGlobal("fetch", async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    calls.push(url.pathname);
    if (url.hostname === "plex.test") {
      expect(new Headers(init?.headers).get("X-Plex-Token")).toBe("viewer-token");
      if (url.pathname === "/library/metadata/1") return library(source);
      if (url.pathname === "/library/sections") return Response.json({ MediaContainer: {
        Directory: [{ key: "a", type: "movie" }, { key: "b", type: "movie" }, { key: "shows", type: "show" }],
      } });
      if (url.pathname === "/library/all") return url.searchParams.get("type") === "1" ? library(source, local) : library();
      const filter = url.searchParams.has("director") ? "director" : "actor";
      expect(url.searchParams.get(filter)).toBe(filter === "director" ? "8" : "7");
      if (url.pathname === "/library/sections/b/all") return library(local);
      return library();
    }
    expect(url.hostname).toBe("api.themoviedb.org");
    if (unavailable) return new Response(null, { status: 503 });
    if (url.pathname === "/3/movie/10/credits") return Response.json({
      cast: [{ id: 51, name: "Avery Stone", character: "Lead" }],
      crew: [
        { id: 50, name: "Avery Stone", job: "Director" },
        { id: 52, name: "Avery Stone", job: ambiguous ? "Director" : "Writer" },
      ],
    });
    if (/^\/3\/person\/(50|51)$/.test(url.pathname)) return Response.json({
      id: Number(url.pathname.split("/").at(-1)), name: "Avery Stone", biography: "Verified biography", profile_path: "/person.jpg",
    });
    if (/^\/3\/person\/(50|51)\/combined_credits$/.test(url.pathname)) return Response.json({
      cast: [work(20, "movie", { character: "Detective" }), work(20, "movie", { character: "Partner" }), work(20, "tv")],
      crew: [work(20, "movie", { job: "Director" }), work(30, "movie", { job: "Producer" })],
    });
    throw new Error(`Unexpected provider path ${url.pathname}`);
  });
  return calls;
}

beforeEach(() => { prefs.discoveryDisabled = false; });
afterEach(() => vi.unstubAllGlobals());

it("verifies the director through the scoped source and combines roles by type and TMDB ID", async () => {
  const calls = fixture();
  const response = await open();
  expect(response.status).toBe(200);
  const data = await response.json();
  expect(data).toMatchObject({ name: "Avery Stone", biography: "Verified biography", errors: [] });
  expect(data.photoUrl).toContain("/api/plex/image?");
  expect(data.library.find((item) => item.ratingKey === "2")).toMatchObject({
    title: "Local Film", type: "movie", roles: ["Detective", "Partner", "Director"],
  });
  expect(data.other).toEqual([expect.objectContaining({
    title: "Series 20", type: "show", tmdbId: 20, detailsHref: "/app/media/show/tmdb-20", playHref: null,
  })]);
  expect(calls).toContain("/3/person/50");
  expect(calls).not.toContain("/3/person/51");
  expect(calls).toContain("/library/sections/b/all");
});

it("still resolves an actor through the credited character", async () => {
  const calls = fixture();
  const data = await (await open("plex:7", "?source=1")).json();
  expect(data.biography).toBe("Verified biography");
  expect(calls).toContain("/3/person/51");
});

it.each([{ ambiguous: true }, { unavailable: true }])("preserves Plex works when external credits cannot be verified", async (failure) => {
  fixture(failure);
  const data = await (await open()).json();
  expect(data.biography).toBeNull();
  expect(data.other).toEqual([]);
  expect(data.library.map(({ ratingKey }) => ratingKey)).toEqual(["1", "2"]);
  expect(data.errors).toHaveLength(1);
});

it("uses Plex alone for Library Only and legacy links", async () => {
  prefs.discoveryDisabled = true;
  const calls = fixture();
  const direct = await (await open()).json();
  const legacy = await (await open("7", "?name=Avery%20Stone")).json();
  expect(direct.other).toEqual([]);
  expect(legacy.library).toHaveLength(1);
  expect(calls.some((path) => path.startsWith("/3/"))).toBe(false);
});

it("rejects credit IDs missing from the visible source", async () => {
  const calls = fixture();
  await expect(open("plex:9")).rejects.toMatchObject({ status: 404 });
  expect(calls).toEqual(["/library/metadata/1"]);
});
