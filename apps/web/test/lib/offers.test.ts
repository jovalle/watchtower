import { afterEach, expect, it, vi } from "vitest";
import { TMDBClient } from "~/lib/tmdb/client.server";
import { getRegionalOffers, getRegionalMovieReleaseDates } from "~/lib/tmdb/offers.server";

afterEach(() => vi.unstubAllGlobals());

it("uses the selected market and caches concurrent lookups by title, type, and market", async () => {
  const fetch = vi.fn(async (input: string) => {
    const mediaPath = new URL(input).pathname;
    return Response.json({ results: {
      US: {
        link: "https://www.themoviedb.org/movie/721/watch?locale=US",
        rent: [
          { provider_id: 2, provider_name: "Rent 2", display_priority: 5 },
          { provider_id: 1, provider_name: "Rent 1", display_priority: 1 },
        ],
      },
      CA: {
        link: "https://unrelated.example/movie/721",
        ads: [{ provider_id: 3, provider_name: mediaPath.includes("/tv/") ? "Series Ads" : "Movie Ads", logo_path: "/logo.png", display_priority: 0 }],
      },
    } });
  });
  vi.stubGlobal("fetch", fetch);
  const tmdb = new TMDBClient("test");
  const [first, second] = await Promise.all([
    getRegionalOffers(tmdb, "movie", 721, "US"),
    getRegionalOffers(tmdb, "movie", 721, "US"),
  ]);
  expect(second).toEqual(first);
  expect(first).toMatchObject({
    region: "US",
    link: "https://www.themoviedb.org/movie/721/watch?locale=US",
    providers: [{ id: 1, offer: "rent" }, { id: 2, offer: "rent" }],
  });
  expect(fetch).toHaveBeenCalledTimes(1);
  expect(await getRegionalOffers(tmdb, "movie", 721, "CA")).toMatchObject({
    region: "CA", link: null, providers: [{ id: 3, name: "Movie Ads", offer: "ads", logoUrl: expect.stringContaining("logo.png") }],
  });
  expect(await getRegionalOffers(tmdb, "show", 721, "CA")).toMatchObject({
    providers: [{ id: 3, name: "Series Ads" }],
  });
  expect(await getRegionalOffers(tmdb, "show", 721, "GB")).toEqual({ region: "GB", link: null, providers: [] });
  expect(fetch).toHaveBeenCalledTimes(4);
});

it("keeps an upstream failure distinct from an empty region and retries", async () => {
  const fetch = vi.fn()
    .mockResolvedValueOnce(new Response(null, { status: 500 }))
    .mockResolvedValueOnce(Response.json({ results: {} }));
  vi.stubGlobal("fetch", fetch);
  const tmdb = new TMDBClient("test");
  expect(await getRegionalOffers(tmdb, "movie", 722, "CA")).toBeNull();
  expect(await getRegionalOffers(tmdb, "movie", 722, "CA")).toEqual({ region: "CA", link: null, providers: [] });
});

it("separates dated digital and theatrical releases for the selected region", async () => {
  vi.stubGlobal("fetch", vi.fn(async () => Response.json({ results: [
    { iso_3166_1: "CA", release_dates: [
      { type: 3, release_date: "2026-02-02T00:00:00Z" },
      { type: 4, release_date: "2026-03-01T00:00:00Z" },
      { type: 4, release_date: "2026-03-01T00:00:00Z" },
      { type: 2, release_date: "2026-02-01T00:00:00Z" },
      { type: 5, release_date: "2026-02-15T00:00:00Z" },
      { type: 4, release_date: "unknown" },
    ] },
    { iso_3166_1: "US", release_dates: [{ type: 3, release_date: "2026-01-02T00:00:00Z" }] },
  ] })));
  expect(await getRegionalMovieReleaseDates(new TMDBClient("test"), 723, "CA")).toEqual({
    theatrical: ["2026-02-01", "2026-02-02"],
    digital: ["2026-03-01"],
  });
});
