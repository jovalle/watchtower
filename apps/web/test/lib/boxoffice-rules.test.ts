import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import fixture from "../fixtures/boxoffice/chart.json";
import { currentBoxOfficeChart, parseCharts } from "~/lib/boxoffice/chart.server";
import { applyBoxOfficePlan, planBoxOfficeRule, readBoxOfficeRule, type BoxOfficeRule } from "~/lib/boxoffice/rules.server";
import { bindFulfillmentPolicy, claimFulfillment, listRequests, reviewRequest, submitRequest } from "~/lib/requests/store.server";
import type { FulfillmentPolicy } from "~/lib/requests/store.server";
import type { MatchCatalog } from "~/lib/boxoffice/discovery.server";
import type { PlexMetadata } from "~/lib/plex/types";

const now = Date.parse("2026-12-03T17:00:00Z");
const [chart] = parseCharts(fixture);
const ok = <T,>(data: T) => ({ success: true as const, data });
const owner = { isOwner: true, userId: "1", serverMachineId: "fixture-server" };
const rule: BoxOfficeRule = {
  enabled: false, serverMachineId: owner.serverMachineId, market: "US", currency: "USD", maxRank: 3,
  minimumGrossMinor: 920000000, is4k: true, rootId: "movies-uhd", profileId: "uhd", profileRevision: 2,
};
const profile: FulfillmentPolicy["profile"] = {
  version: 1, id: "uhd", revision: 2, name: "Fixture 4K", tiers: [["WEBDL-2160p"]], minimumScore: 0, formats: [],
  upgrade: { allowed: false, qualityCutoff: "WEBDL-2160p", scoreCutoff: 0, minimumGain: 1 },
};
const policy: FulfillmentPolicy = { type: "movie", is4k: true, rootId: "movies-uhd", profile };
const nextWeek = {
  ...chart, start: "2026-12-04", end: "2026-12-06", publishedAt: "2026-12-07T17:00:00.000Z",
};
let dir: string;
let feed: string;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "watchtower-boxoffice-rules-"));
  feed = join(dir, "chart.json");
  vi.stubEnv("DATA_PATH", dir);
  vi.stubEnv("WATCHTOWER_BOX_OFFICE_FILE", feed);
});

afterEach(() => {
  vi.unstubAllEnvs();
  rmSync(dir, { recursive: true, force: true });
});

function catalog() {
  const movies = chart.entries.map((row) => ({
    id: row.tmdbId ?? 56, title: row.title, release_date: "2026-11-01", imdb_id: row.imdbId,
  }));
  return {
    movieMatchesByImdb: vi.fn(async (id: string) => ok(movies.filter((movie) => movie.imdb_id === id).map(({ id }) => id))),
    getRequestTitle: vi.fn(async (_: string, id: number) => ok(movies.find((movie) => movie.id === id)!)),
    searchExactMovie: vi.fn().mockResolvedValue(ok([movies[2]])),
  } satisfies MatchCatalog;
}

it("validates operator rules and stays disabled unless enabled explicitly", () => {
  const { enabled: _, ...disabled } = rule;
  expect(readBoxOfficeRule({ version: 1, ...disabled })).toEqual(rule);
  expect(() => readBoxOfficeRule({ version: 1, ...rule, enabled: "true" })).toThrow();
  expect(() => readBoxOfficeRule({ version: 1, ...rule, minimumGrossMinor: 12.5 })).toThrow();
  expect(() => readBoxOfficeRule({ version: 1, ...rule, maxRank: 101 })).toThrow();
  expect(() => readBoxOfficeRule({ version: 1, ...rule, currency: "zzz" })).toThrow();
});

it("only uses the latest live market and currency while it is current", async () => {
  writeFileSync(feed, JSON.stringify(fixture));
  expect(await currentBoxOfficeChart("US", "USD", now)).toEqual(chart);
  expect(await currentBoxOfficeChart("GB", "GBP", now)).toBeNull();
  expect(await currentBoxOfficeChart("US", "CAD", now)).toBeNull();
  expect(await currentBoxOfficeChart("US", "USD", now + 10 * 86_400_000)).toBeNull();
  writeFileSync(feed, "{broken");
  expect(await currentBoxOfficeChart("US", "USD", now)).toBeNull();
  writeFileSync(feed, JSON.stringify({ version: 1, charts: [nextWeek, chart] }));
  expect(await currentBoxOfficeChart("US", "USD", now)).toBeNull();
  const changeover = Date.parse("2026-12-08T00:00:00Z");
  expect(await currentBoxOfficeChart("US", "USD", changeover)).toMatchObject({ start: nextWeek.start });
  writeFileSync(feed, JSON.stringify({ version: 1, charts: [chart] }));
  expect(await currentBoxOfficeChart("US", "USD", changeover)).toBeNull();
});

it("previews without creating requests and skips rank, gross, library, or conflicting identity cases", async () => {
  const plex = [{ type: "movie", title: "Blue Meridian", year: 2026, Guid: [{ id: "imdb://tt0000042" }] }] as PlexMetadata[];
  const movie = catalog();
  const tighter = { ...rule, minimumGrossMinor: 1000000000, maxRank: 2 };
  const first = await planBoxOfficeRule(owner, tighter, chart, movie, plex);
  expect(first.map(({ status }) => status)).toEqual(["eligible", "in_library", "rank"]);
  expect(movie.getRequestTitle).toHaveBeenCalledTimes(2);
  const mismatch = catalog();
  mismatch.movieMatchesByImdb.mockResolvedValue(ok([99]));
  const second = await planBoxOfficeRule(owner, { ...rule, minimumGrossMinor: 1000000000 }, chart, mismatch, []);
  expect(second.map(({ status }) => status)).toEqual(["unverified", "unverified", "gross"]);
  expect(listRequests(owner, 1, "all", true).items).toHaveLength(0);
});

it("honors requests from other profiles and deduplicates approved additions across repeated runs and chart weeks", async () => {
  submitRequest({ ...owner, isOwner: false, userId: "2" }, {
    type: "movie", tmdbId: 42, title: "Blue Meridian", is4k: false, allSeasons: false, seasons: [], posterUrl: null,
  });
  const active = { ...rule, enabled: true };
  const first = await planBoxOfficeRule(owner, active, chart, catalog(), []);
  expect(first.map(({ status }) => status)).toEqual(["eligible", "already_requested", "eligible"]);
  expect(applyBoxOfficePlan(owner, rule, policy, first)).toEqual([]);
  expect(applyBoxOfficePlan(owner, active, { ...policy, rootId: "other" }, first)).toEqual([]);
  const ids = applyBoxOfficePlan(owner, active, policy, first);
  expect(ids).toHaveLength(2);
  expect(applyBoxOfficePlan(owner, active, policy, first)).toEqual([]);
  const queued = listRequests(owner, 1, "all", true).items;
  expect(queued.filter(({ state, is4k }) => state === "approved" && is4k).map(({ tmdbId }) => tmdbId).sort()).toEqual([17, 56]);
  const claim = claimFulfillment(owner, [policy], now, 60_000);
  expect(claim).toMatchObject({ requestId: ids[0], type: "movie", is4k: true });
  expect(bindFulfillmentPolicy(owner, claim!, now, { ...policy, rootId: "changed" })).toEqual(policy);
  reviewRequest(owner, ids[0], "cancel", true);
  const afterChangeover = await planBoxOfficeRule(owner, active, nextWeek, catalog(), []);
  expect(afterChangeover.map(({ status }) => status)).toEqual(["already_added", "already_requested", "already_added"]);
  expect(applyBoxOfficePlan(owner, active, policy, afterChangeover)).toEqual([]);
  await expect(planBoxOfficeRule({ ...owner, isOwner: false }, active, chart, catalog(), [])).rejects.toMatchObject({ status: 403 });
});
