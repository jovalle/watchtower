import { afterEach, expect, it, vi } from "vitest";
import { TMDBClient } from "~/lib/tmdb/client.server";
import { loadReleases } from "~/lib/tmdb/releases.server";

const now = new Date("2026-12-03T12:00:00Z");
const movie = (id: number, release_date = "") => ({ id, title: `Movie ${id}`, release_date });
const show = (id: number, first_air_date = "") => ({ id, name: `Series ${id}`, first_air_date });
afterEach(() => vi.unstubAllGlobals());

it("uses different regional theatrical and digital windows and preserves a typed series premiere", async () => {
  const fetch = vi.fn(async (input: string) => {
    const url = new URL(input);
    if (url.pathname.endsWith("/tv")) return Response.json({ results: [show(101, "2026-12-07")] });
    expect(url.searchParams.get("region")).toBe("CA");
    expect(url.searchParams.get("release_date.gte")).toBe("2026-12-04");
    return Response.json({ results: url.searchParams.get("with_release_type") === "4"
      ? [movie(102, "2026-12-09"), movie(103, "2026-12-10")]
      : [movie(102, "2026-12-08"), movie(104), movie(105, "2026-10-01")] });
  });
  vi.stubGlobal("fetch", fetch);
  const result = await loadReleases(new TMDBClient("fixture"), "upcoming", "CA", "", now);
  expect(result.items.map(({ title, kind, date, days }) => [title.id, kind, date, days])).toEqual([
    [101, "premiere", "2026-12-07", 4],
    [102, "theatrical", "2026-12-08", 5],
    [103, "digital", "2026-12-10", 7],
    [104, "theatrical", null, null],
  ]);
  expect(result.unavailable).toBe(false);
});

it("searches both media types without a feed filter and uses only the selected country's offers", async () => {
  const fetch = vi.fn(async (input: string) => {
    const url = new URL(input);
    if (url.pathname.endsWith("/search/multi")) {
      expect(url.searchParams.get("query")).toBe("Sample");
      return Response.json({ results: [{ ...movie(111), media_type: "movie" }, { ...show(111), media_type: "tv" }] });
    }
    if (url.pathname.includes("/tv/")) return new Response(null, { status: 503 });
    return Response.json({ results: {
      US: { free: [{ provider_id: 12, provider_name: "US Only", display_priority: 0 }] },
      CA: { rent: [{ provider_id: 13, provider_name: "Canada Rentals", display_priority: 0 }] },
    } });
  });
  vi.stubGlobal("fetch", fetch);
  const result = await loadReleases(new TMDBClient("fixture"), "theaters", "CA", "Sample", now);
  expect(result.items.map(({ title, kind, availability }) => [title.type, kind, availability?.providers[0]?.name])).toEqual([
    ["movie", "search", "Canada Rentals"],
    ["show", "search", undefined],
  ]);
  expect(result.unavailable).toBe(true);
  expect(fetch).toHaveBeenCalledTimes(3);
});

it("keeps known streaming offers and a partial-state signal when the other feed fails", async () => {
  vi.stubGlobal("fetch", vi.fn(async (input: string) => {
    const url = new URL(input);
    if (url.pathname.endsWith("/discover/tv")) return new Response(null, { status: 502 });
    if (url.pathname.endsWith("/discover/movie")) {
      expect(url.searchParams.get("watch_region")).toBe("GB");
      return Response.json({ results: [movie(121), movie(122), movie(121)] });
    }
    return Response.json({ results: url.pathname.includes("/121/") ? {
      GB: { flatrate: [{ provider_id: 15, provider_name: "UK Streaming", display_priority: 0 }] },
    } : {} });
  }));
  const result = await loadReleases(new TMDBClient("fixture"), "streaming", "GB", "", now);
  expect(result.items.map(({ title, date }) => [title.id, date])).toEqual([[121, null]]);
  expect(result.unavailable).toBe(true);
});
