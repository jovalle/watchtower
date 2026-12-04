import { afterEach, expect, it, vi } from "vitest";
import { franchiseTimeline, nextUnwatched } from "~/lib/franchise";
import { loadFranchises } from "~/lib/franchise.server";
import { PlexClient } from "~/lib/plex/client.server";
import { TMDBClient } from "~/lib/tmdb/client.server";

vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "https://plex.test" } }));

const item = (id: number, ratingKey: string, extra = {}) => ({
  key: `/library/metadata/${ratingKey}`,
  ratingKey,
  title: `Movie ${id}`,
  type: "movie",
  guid: `plex://movie/${ratingKey}`,
  Guid: [{ id: `tmdb://${id}` }],
  ...extra,
});

const sections = (...keys: string[]) => Response.json({
  MediaContainer: { Directory: [...keys.map((key) => ({ key, type: "movie" })), { key: "tv", type: "show" }] },
});

const titles = (...items: object[]) => Response.json({
  MediaContainer: { Metadata: items, totalSize: items.length, offset: 0 },
});

const load = (token: string, tmdb?: TMDBClient) => loadFranchises(new PlexClient({
  serverUrl: "https://plex.test", token, clientId: "fixture",
}), token, tmdb);

afterEach(() => vi.unstubAllGlobals());

it("includes all three curated sagas when their films are partially represented", async () => {
  vi.stubGlobal("fetch", async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    expect(url.hostname).toBe("plex.test");
    expect(new Headers(init?.headers).get("X-Plex-Token")).toBe("partial");
    if (url.pathname === "/library/sections") return sections("regular", "shared");
    expect(url.searchParams.get("includeGuids")).toBe("1");
    if (url.pathname === "/library/sections/regular/all") {
      return titles(item(695721, "5"), item(671, "30"), item(11, "40"));
    }
    expect(url.pathname).toBe("/library/sections/shared/all");
    return titles(item(70160, "1"), item(259316, "31"), item(330459, "41"));
  });

  const result = await load("partial");
  expect(result.success).toBe(true);
  if (!result.success) throw new Error("could not load fixture");
  const sagas = new Map(result.data.franchises.map((franchise) => [franchise.key, franchise]));
  const hunger = sagas.get("hunger-games")!;
  const harry = sagas.get("harry-potter")!;
  const star = sagas.get("star-wars")!;
  expect(franchiseTimeline(hunger).map((film) => film.tmdbId)).toEqual([695721, 1300968, 70160, 101299, 131631, 131634]);
  expect(franchiseTimeline(hunger, "release").map((film) => film.tmdbId)).toEqual([70160, 101299, 131631, 131634, 695721, 1300968]);
  expect(hunger).toMatchObject({ inLibrary: 2, watched: 0 });
  expect(hunger.films.find((film) => film.tmdbId === 1300968)).toMatchObject({
    ratingKey: null, detailsHref: "/app/media/movie/tmdb-1300968",
  });
  expect(franchiseTimeline(harry).map((film) => film.tmdbId)).toEqual([259316, 338952, 338953, 671, 672, 673, 674, 675, 767, 12444, 12445]);
  expect(franchiseTimeline(harry, "release")[0].tmdbId).toBe(671);
  expect(franchiseTimeline(star).map((film) => film.tmdbId)).toEqual([1893, 1894, 12180, 1895, 348350, 330459, 11, 1891, 1892, 1228710, 140607, 181808, 181812]);
  expect(franchiseTimeline(star, "release")[0].tmdbId).toBe(11);
  expect(nextUnwatched(star)?.ratingKey).toBe("41");
  expect(nextUnwatched(star, "release")?.ratingKey).toBe("40");
  expect(result.data.collections).toBe("disabled");
});

it("matches only unambiguous movie GUIDs across the current viewer's accessible libraries", async () => {
  const fetched: string[] = [];
  vi.stubGlobal("fetch", async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    const token = new Headers(init?.headers).get("X-Plex-Token");
    fetched.push(`${token}:${url.pathname}`);
    if (url.pathname === "/library/sections") return token === "owner" ? sections("public", "restricted") : sections("public");
    if (url.pathname === "/library/sections/restricted/all") return titles(item(101299, "owner-only"));
    expect(url.pathname).toBe("/library/sections/public/all");
    return titles(
      item(70160, "copy-played", { viewCount: 1 }),
      item(70160, "copy-resumable", { viewOffset: 60_000 }),
      item(695721, "lookalike", { title: "The Hunger Games: The Ballad of Songbirds & Snakes", Guid: [] }),
      item(131631, "conflicting", { Guid: [{ id: "tmdb://131631" }, { id: "tmdb://131634" }] }),
      item(131634, "wrong-type", { type: "show" }),
      item(1300968, "legacy", { guid: "com.plexapp.agents.themoviedb://1300968?lang=en", Guid: [] }),
    );
  });

  const owner = await load("owner");
  const viewer = await load("viewer");
  if (!owner.success || !viewer.success) throw new Error("could not load fixture");
  expect(owner.data.franchises[0].inLibrary).toBe(3);
  const franchise = viewer.data.franchises[0];
  expect(franchise).toMatchObject({ inLibrary: 2, watched: 1 });
  expect(franchise.films.find((film) => film.tmdbId === 70160)).toMatchObject({ ratingKey: "copy-resumable", watched: true });
  expect(franchise.films.filter((film) => film.ratingKey).map((film) => film.ratingKey)).toEqual(["legacy", "copy-resumable"]);
  expect(nextUnwatched(franchise)).toMatchObject({ ratingKey: "legacy", playHref: "/app/watch/legacy" });
  expect(fetched).not.toContain("viewer:/library/sections/restricted/all");
});

it("has no next accessible unwatched title when the viewer has watched every available installment", async () => {
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) =>
    new URL(String(input)).pathname === "/library/sections"
      ? sections("all-watched")
      : titles(item(70160, "viewed", { viewCount: 3 })));
  const result = await load("all-watched");
  if (!result.success) throw new Error("could not load fixture");
  expect(result.data.franchises[0]).toMatchObject({ inLibrary: 1, watched: 1 });
  expect(nextUnwatched(result.data.franchises[0])).toBeNull();
});

it("discovers verified TMDB collections and puts undated installments last", async () => {
  const requested: string[] = [];
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.hostname === "plex.test") {
      return url.pathname === "/library/sections" ? sections("films") : titles(
        item(80001, "first-owned", { viewCount: 1 }), item(80002, "undated-owned"),
        item(80003, "misidentified"), item(11, "curated")
      );
    }
    expect(url.hostname).toBe("api.themoviedb.org");
    requested.push(url.pathname);
    if (url.pathname === "/3/movie/80001" || url.pathname === "/3/movie/80002") {
      return Response.json({ id: Number(url.pathname.split("/").at(-1)), belongs_to_collection: { id: 80000 } });
    }
    if (url.pathname === "/3/movie/80003") {
      return Response.json({ id: 88888, belongs_to_collection: { id: 79999 } });
    }
    expect(url.pathname).toBe("/3/collection/80000");
    return Response.json({
      id: 80000, name: "Example Collection", backdrop_path: "/collection.jpg",
      parts: [
        { id: 80002, title: "Unknown Date", release_date: "2024-02-30" },
        { id: 80001, title: "First Seen", release_date: "2009-03-14" },
        { id: 80004, title: "Missing Earlier Film", release_date: "2002-07-01" },
      ],
    });
  });

  const result = await load("generic", new TMDBClient("test-only"));
  if (!result.success) throw new Error("could not load fixture");
  expect(result.data.collections).toBe("partial");
  expect(requested.sort()).toEqual(["/3/collection/80000", "/3/movie/80001", "/3/movie/80002", "/3/movie/80003"]);
  const generic = result.data.franchises.find((franchise) => franchise.key === "tmdb-80000")!;
  expect(generic).toMatchObject({ name: "Example Collection", chronological: false, inLibrary: 2, watched: 1 });
  expect(generic.backdropUrl).toContain(encodeURIComponent("https://image.tmdb.org/t/p/w780/collection.jpg"));
  expect(franchiseTimeline(generic).map((film) => film.tmdbId)).toEqual([80004, 80001, 80002]);
  expect(franchiseTimeline(generic, "chronological").map((film) => film.tmdbId)).toEqual([80004, 80001, 80002]);
  expect(nextUnwatched(generic)?.ratingKey).toBe("undated-owned");
});

it("bounds uncached TMDB lookups and continues discovery from cached memberships", async () => {
  const movies = Array.from({ length: 26 }, (_, index) => item(81000 + index, `catalog-${index}`));
  let lookups = 0;
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) => {
    const url = new URL(String(input));
    if (url.hostname === "plex.test") return url.pathname === "/library/sections" ? sections("bounded") : titles(...movies);
    lookups++;
    return Response.json({ id: Number(url.pathname.split("/").at(-1)), belongs_to_collection: null });
  });
  const tmdb = new TMDBClient("test-only");
  const first = await load("bounded", tmdb);
  expect(first).toMatchObject({ success: true, data: { collections: "partial", franchises: [] } });
  expect(lookups).toBeLessThan(26);
  const second = await load("bounded", tmdb);
  expect(second).toMatchObject({ success: true, data: { collections: "complete", franchises: [] } });
  expect(lookups).toBe(26);
});

it("reports inaccessible Plex indexes as unavailable rather than listing missing installments", async () => {
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) =>
    new URL(String(input)).pathname === "/library/sections"
      ? sections("available", "outage")
      : new Response(null, { status: 503 }));
  expect(await load("outage")).toMatchObject({ success: false, error: { status: 503 } });
});
