import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import fixture from "../fixtures/boxoffice/chart.json";
import { chartHistory, chartWeek, parseCharts } from "~/lib/boxoffice/chart.server";
import { resolveChartMovie, type MatchCatalog } from "~/lib/boxoffice/discovery.server";

let dir: string;
let feed: string;
const start = Date.parse("2026-12-03T17:00:00Z");
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "watchtower-boxoffice-"));
  feed = join(dir, "chart.json");
  vi.stubEnv("DATA_PATH", dir);
  vi.stubEnv("WATCHTOWER_BOX_OFFICE_FILE", feed);
});
afterEach(() => { vi.unstubAllEnvs(); rmSync(dir, { recursive: true, force: true }); });

it("orders the dated fixture, preserves exact gross data, and compares the matching market's prior weekend", async () => {
  writeFileSync(feed, JSON.stringify(fixture));
  const result = await chartHistory(start);
  const selected = chartWeek(result.charts, null, null);
  expect(selected.chart).toMatchObject({ start: "2026-11-27", end: "2026-11-29", currency: "USD", market: "US" });
  expect(selected.entries.map(({ rank, grossMinor, movement }) => ({ rank, grossMinor, movement }))).toEqual([
    { rank: 1, grossMinor: 2840000000, movement: "new" },
    { rank: 2, grossMinor: 1610000000, movement: 1 },
    { rank: 3, grossMinor: 920000000, movement: -2 },
  ]);
  expect(chartWeek(result.charts, "US", "2026-11-20").chart?.start).toBe("2026-11-20");
});

it("reopens persisted last good data after an invalid refresh or a later file containing only one week", async () => {
  writeFileSync(feed, JSON.stringify(fixture));
  expect((await chartHistory(start)).refreshFailed).toBe(false);
  writeFileSync(feed, "{malformed");
  const stale = await chartHistory(start + 61_000);
  expect(stale).toMatchObject({ refreshFailed: true, charts: [{ start: "2026-11-27" }, { start: "2026-11-20" }] });
  writeFileSync(feed, JSON.stringify({ ...fixture, charts: fixture.charts.slice(0, 1) }));
  expect(await chartHistory(start + 122_000)).toMatchObject({ refreshFailed: false, charts: [{ start: "2026-11-27" }, { start: "2026-11-20" }] });
});

it("rejects duplicate ranks, dates, and gross semantics before replacing a saved week", () => {
  expect(() => parseCharts({ ...fixture, charts: [{ ...fixture.charts[0], entries: [
    fixture.charts[0].entries[0], { ...fixture.charts[0].entries[1], rank: 2 },
  ] }] })).toThrow(/rank/i);
  expect(() => parseCharts({ ...fixture, charts: [{ ...fixture.charts[0], end: "2026-02-31" }] })).toThrow(/date/i);
  expect(() => parseCharts({ ...fixture, charts: [{ ...fixture.charts[0], entries: [{ ...fixture.charts[0].entries[0], grossMinor: 1.5 }] }] })).toThrow(/gross/i);
});

it("rejects conflicting identifier mappings and only resolves unique verified title-year matches", async () => {
  const blue = fixture.charts[0].entries[0];
  const quiet = fixture.charts[0].entries[2];
  const verified = { id: 56, title: "Quiet Coast", original_title: "Quiet Coast", release_date: "2026-11-20", poster_path: "/quiet.jpg" };
  const catalog = {
    movieMatchesByImdb: vi.fn().mockResolvedValue({ success: true, data: [41] }),
    searchExactMovie: vi.fn().mockResolvedValue({ success: true, data: [verified] }),
    getRequestTitle: vi.fn().mockResolvedValue({ success: true, data: verified }),
  } satisfies MatchCatalog;
  expect(await resolveChartMovie(catalog, blue)).toBeNull();
  expect(catalog.getRequestTitle).not.toHaveBeenCalled();
  expect(await resolveChartMovie(catalog, quiet)).toMatchObject({ id: 56 });
  catalog.searchExactMovie.mockResolvedValue({ success: true, data: [verified, { ...verified, id: 99 }] });
  expect(await resolveChartMovie(catalog, quiet)).toBeNull();
});
