import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { loadTrendingMovies } from "~/lib/home.server";
import { PlexClient } from "~/lib/plex/client.server";
import { TMDBClient } from "~/lib/tmdb/client.server";

const cache = vi.hoisted(() => new Map<string, unknown>());
vi.mock("~/lib/plex/cache.server", () => ({
  getCache: async (key: string) => cache.has(key) ? { data: cache.get(key), isStale: false } : null,
  setCache: async (key: string, data: unknown) => { cache.set(key, data); },
}));
beforeEach(() => cache.clear());
afterEach(() => vi.unstubAllGlobals());

const plex = (token: string) => new PlexClient({ serverUrl: "https://plex.test", token, clientId: "fixture" });
const tmdb = () => new TMDBClient("fixture");
const recommendation = (id: number, media_type = "movie") => ({
  id, media_type, title: `TMDB ${id}`, name: `Series ${id}`, release_date: "2022-06-01", poster_path: `/${id}.jpg`,
});
const local = (id: number) => ({
  ratingKey: String(id * 100), title: `Movie ${id}`, type: "movie", Guid: [{ id: `tmdb://${id}` }],
  ...(id === 2 ? { thumb: "/library/metadata/200/thumb/1", viewCount: 1, viewOffset: 42_000 } : {}),
});

it("preserves source rank after type, TMDB identity and viewer-library filtering", async () => {
  const profileReads: string[] = [];
  let tmdbReads = 0;
  const ranked = [14, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 1];
  vi.stubGlobal("fetch", async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    if (url.hostname === "api.themoviedb.org") {
      expect(url.pathname).toBe("/3/trending/all/week");
      tmdbReads++;
      return Response.json({ results: [
        recommendation(2, "tv"), recommendation(99, "person"), recommendation(55),
        recommendation(79), recommendation(14), ...ranked.map((id) => recommendation(id)),
      ] });
    }
    expect(url.hostname).toBe("plex.test");
    expect(url.pathname).toBe("/library/all");
    expect(url.searchParams.get("type")).toBe("1");
    expect(url.searchParams.get("includeGuids")).toBe("1");
    const token = new Headers(init?.headers).get("X-Plex-Token");
    profileReads.push(token ?? "");
    return Response.json({ MediaContainer: { Metadata: [
      ...(token === "restricted" ? [local(5)] : ranked.map(local)),
      { ...local(79), type: "show" }, { ratingKey: "55", title: "TMDB 55", type: "movie" },
    ] } });
  });

  const owner = await loadTrendingMovies(plex("owner"), tmdb());
  expect(owner.map(({ title }) => title)).toEqual(ranked.slice(0, 10).map((id) => `Movie ${id}`));
  expect(owner[9].ratingKey).toBe("1000");
  expect(owner[1]).toMatchObject({ ratingKey: "200", viewCount: 1, viewOffset: 42_000, year: "2022" });
  expect(owner[1].posterUrl).toContain(encodeURIComponent("/library/metadata/200/thumb/1"));
  expect(owner[0].posterUrl).toContain(encodeURIComponent("https://image.tmdb.org/t/p/w342/14.jpg"));
  const viewer = await loadTrendingMovies(plex("restricted"), tmdb());
  expect(viewer.map((movie) => movie.ratingKey)).toEqual(["500"]);
  expect(profileReads).toEqual(["owner", "restricted"]);
  expect(tmdbReads).toBe(1);
});

it.each(["empty", "unavailable", "disabled"])("hides an %s ranking without looking up Plex titles", async (state) => {
  const provider = vi.fn(async (input: RequestInfo | URL) => {
    expect(new URL(String(input)).hostname).toBe("api.themoviedb.org");
    return state === "empty" ? Response.json({ results: [] }) : new Response(null, { status: 503 });
  });
  vi.stubGlobal("fetch", provider);
  expect(await loadTrendingMovies(plex("viewer"), state === "disabled" ? null : tmdb())).toEqual([]);
  expect(provider).toHaveBeenCalledTimes(state === "disabled" ? 0 : 1);
});

it("keeps cached weekly rankings private to currently accessible Plex results", async () => {
  let access = true;
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.hostname === "api.themoviedb.org") return Response.json({ results: [recommendation(9)] });
    return access ? Response.json({ MediaContainer: { Metadata: [local(9)] } }) : new Response(null, { status: 403 });
  });
  expect(await loadTrendingMovies(plex("same-session"), tmdb())).toHaveLength(1);
  access = false;
  expect(await loadTrendingMovies(plex("same-session"), tmdb())).toEqual([]);
});
