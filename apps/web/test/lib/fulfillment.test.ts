import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { readQualityProfile } from "~/lib/quality/profile";
import { claimFulfillment, finishFulfillment, importJobs, listRequests, reviewRequest, submitRequest } from "~/lib/requests/store.server";
import { createDirectoryAdapters, fulfillNext, type FulfillmentAdapters } from "~/lib/requests/fulfillment.server";
import type { ImportPlex } from "~/lib/requests/import.server";
import golden from "../fixtures/quality/profile.json";

const getRequestSeason = vi.hoisted(() => vi.fn());
vi.mock("~/lib/tmdb/client.server", () => ({ createTMDBClient: () => ({ getRequestSeason }) }));

const owner = { isOwner: true, userId: "1", serverMachineId: "test-plex" };
const viewer = { ...owner, isOwner: false, userId: "2" };
const film = { type: "movie" as const, tmdbId: 42, title: "Example Film", posterUrl: null, is4k: false, allSeasons: false, seasons: [] };
const scope = { type: "movie" as const, is4k: false, rootId: "movies", profile: readQualityProfile(golden) };

let temp: string;
let inbox: string;
let staging: string;
let movies: string;
let tv: string;
const bytes = Buffer.concat([Buffer.from([0x1a, 0x45, 0xdf, 0xa3]), Buffer.from("synthetic film")]);
beforeEach(() => {
  temp = mkdtempSync(join(tmpdir(), "watchtower-fulfillment-"));
  inbox = join(temp, "inbox");
  staging = join(temp, "staging");
  movies = join(temp, "movies");
  tv = join(temp, "tv");
  for (const dir of [inbox, staging, movies, tv]) mkdirSync(dir);
  getRequestSeason.mockReset();
  vi.stubEnv("DATA_PATH", join(temp, "state"));
  vi.stubEnv("WATCHTOWER_IMPORT_STAGING", staging);
  vi.stubEnv("WATCHTOWER_IMPORT_ROOTS", JSON.stringify([
    { id: "movies", type: "movie", sectionKey: "1", path: movies, plexPath: "/plex/movies" },
    { id: "tv", type: "tv", sectionKey: "2", path: tv, plexPath: "/plex/tv" },
  ]));
});
afterEach(() => { vi.unstubAllEnvs(); rmSync(temp, { recursive: true, force: true }); });

const ok = <T,>(data: T) => ({ success: true as const, data });
function plex() {
  return {
    getLibraries: vi.fn().mockResolvedValue(ok([{ key: "1", type: "movie", Location: [{ path: "/plex/movies" }] }])),
    getLibraryItems: vi.fn().mockResolvedValue(ok([])),
    getMetadata: vi.fn(),
    getAllLeaves: vi.fn(),
  } satisfies ImportPlex;
}
function approved() {
  const request = submitRequest(viewer, film);
  reviewRequest(owner, request.id, "approve");
  return request;
}
const adapterFixture = {
  id: "release-42",
  quality: "web-1080p",
  codec: ["hevc"],
  path: "ready.mkv",
  type: "movie",
  is4k: false,
  tmdbId: 42,
};

it("fences an expired claim so it cannot finalize the replacement worker's attempt", () => {
  const request = approved();
  const first = claimFulfillment(owner, [scope], 1_000, 100);
  expect(first).toMatchObject({ requestId: request.id, failures: 0 });
  expect(claimFulfillment(owner, [scope], 1_099, 100)).toBeNull();
  const second = claimFulfillment(owner, [scope], 1_100, 100)!;
  expect(second.attemptId).not.toBe(first!.attemptId);
  expect(finishFulfillment(owner, first!, "failed", 1_101, 1_200)).toBe(false);
  expect(finishFulfillment(owner, second, "waiting", 1_101, 1_200)).toBe(true);
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("approved");
});

it("resumes one lexical acquisition after reopening the queue and completes only from Plex proof", async () => {
  const request = approved();
  writeFileSync(join(inbox, "ready.mkv"), bytes);
  const manifest = join(temp, "catalog.json");
  writeFileSync(manifest, JSON.stringify({ releases: [adapterFixture] }));
  const client = plex();
  const first = createDirectoryAdapters({ manifest, inbox, staging });
  const firstDownload = vi.spyOn(first, "acquire");
  const notify = vi.fn().mockReturnValue(true);
  const start = Date.now();
  await fulfillNext({ actor: owner, plex: client, adapters: first, scopes: [scope], notify, now: () => start });
  expect(firstDownload).toHaveBeenCalledTimes(1);
  const job = importJobs(owner, request.id)[0];
  expect(job.files[0]).toMatchObject({ state: "published" });
  expect(readFileSync(join(inbox, "ready.mkv"))).toEqual(bytes);
  expect(notify).not.toHaveBeenCalled();

  const second = createDirectoryAdapters({ manifest, inbox, staging });
  const secondDownload = vi.spyOn(second, "acquire");
  client.getLibraryItems.mockResolvedValue(ok([{ ratingKey: "1", type: "movie", Guid: [{ id: "tmdb://42" }] }]));
  client.getMetadata.mockResolvedValue(ok({ ratingKey: "1", type: "movie", Media: [{ height: 1080, Part: [{ file: `/plex/movies/${job.files[0].relativePath}` }] }] }));
  await fulfillNext({ actor: owner, plex: client, adapters: second, scopes: [scope], notify, now: () => start + 120_000 });
  expect(secondDownload).not.toHaveBeenCalled();
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("available");
  expect(notify).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ result: "succeeded" }));
});

it("waits for sources and retries errors without turning them into immediate request failures", async () => {
  const request = approved();
  const client = plex();
  const adapters = { candidates: vi.fn().mockRejectedValue(new Error("fixture failure")), acquire: vi.fn() } satisfies FulfillmentAdapters;
  const now = Date.now();
  const notify = vi.fn().mockReturnValue(true);
  await fulfillNext({ actor: owner, plex: client, adapters, scopes: [scope], notify, now: () => now });
  await fulfillNext({ actor: owner, plex: client, adapters, scopes: [scope], notify, now: () => now + 1 });
  expect(adapters.candidates).toHaveBeenCalledTimes(1);
  expect(listRequests(viewer, 1, "all").items[0]).toMatchObject({ id: request.id, state: "approved" });
  expect(notify).not.toHaveBeenCalled();
});


it("retries terminal failures once per attempt, reports the terminal outcome, and supports owner retry", async () => {
  const request = approved();
  const client = plex();
  const adapters = { candidates: vi.fn().mockRejectedValue(new Error("catalog unavailable")), acquire: vi.fn() } satisfies FulfillmentAdapters;
  const start = Date.now();
  const notify = vi.fn().mockReturnValue(true);
  for (let attempt = 0; attempt < 5; attempt++) {
    await fulfillNext({ actor: owner, plex: client, adapters, scopes: [scope], notify, now: () => start + attempt * 3_600_000 });
  }
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("failed");
  expect(notify).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ result: "failed" }));
  reviewRequest(owner, request.id, "retry", true);
  await fulfillNext({ actor: owner, plex: client, adapters, scopes: [scope], notify, now: () => start + 20_000_000 });
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("approved");
  expect(notify).toHaveBeenCalledTimes(1);
});

it("waits for a future episode and resumes a season with its first applied profile", async () => {
  const start = Date.now();
  const day = 86_400_000;
  const date = (offset: number) => new Date(start + offset).toISOString().slice(0, 10);
  getRequestSeason.mockResolvedValue(ok({ season_number: 1, episodes: [
    { episode_number: 1, air_date: date(-day) }, { episode_number: 2, air_date: date(day) },
  ] }));
  const request = submitRequest(viewer, { ...film, type: "tv", seasons: [1] });
  reviewRequest(owner, request.id, "approve");
  const client = plex();
  client.getLibraries.mockResolvedValue(ok([{ key: "2", type: "show", Location: [{ path: "/plex/tv" }] }]));
  const profile = { ...scope, type: "tv" as const, rootId: "tv" };
  const manifest = join(temp, "catalog.json");
  writeFileSync(join(inbox, "one.mkv"), bytes);
  writeFileSync(join(inbox, "two.mkv"), bytes);
  writeFileSync(manifest, JSON.stringify({ releases: [
    { ...adapterFixture, id: "one", type: "tv", season: 1, episode: 1, path: "one.mkv" },
    { ...adapterFixture, id: "two", type: "tv", season: 1, episode: 2, path: "two.mkv" },
  ] }));
  const adapters = createDirectoryAdapters({ manifest, inbox, staging });
  const acquire = vi.spyOn(adapters, "acquire");
  const run = { actor: owner, plex: client, adapters };
  await fulfillNext({ ...run, scopes: [profile], now: () => start });
  const job = importJobs(owner, request.id)[0];
  expect(job.files.map(({ episode }) => episode)).toEqual([1]);
  const one = { ratingKey: "ep1", type: "episode", index: 1, parentIndex: 1, grandparentRatingKey: "series",
    Media: [{ height: 1080, Part: [{ file: `/plex/tv/${job.files[0].relativePath}` }] }] };
  client.getLibraryItems.mockResolvedValue(ok([{ ratingKey: "series", type: "show", Guid: [{ id: "tmdb://42" }] }]));
  client.getAllLeaves.mockResolvedValue(ok([one]));
  await fulfillNext({ ...run, scopes: [profile], now: () => start + 61_000 });
  await fulfillNext({ ...run, scopes: [profile], now: () => start + 122_000 });
  expect(acquire).toHaveBeenCalledTimes(1);

  const changed = { ...profile, profile: { ...profile.profile, revision: 4, minimumScore: 100 } };
  await fulfillNext({ ...run, scopes: [changed], now: () => start + day + 122_000 });
  expect(acquire).toHaveBeenCalledTimes(2);
  expect(acquire.mock.calls[1][0].profile.revision).toBe(profile.profile.revision);
  const [, second] = importJobs(owner, request.id)[0].files;
  expect(second.episode).toBe(2);
  client.getAllLeaves.mockResolvedValue(ok([one, {
    ...one, ratingKey: "ep2", index: 2, Media: [{ height: 1080, Part: [{ file: `/plex/tv/${second.relativePath}` }] }],
  }]));
  await fulfillNext({ ...run, scopes: [changed], now: () => start + day + 184_000 });
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("available");
});


it("replays the same terminal outcome ID if Operations is temporarily unavailable", async () => {
  const request = approved();
  const client = plex();
  client.getLibraryItems.mockResolvedValue(ok([{ ratingKey: "1", type: "movie", Guid: [{ id: "tmdb://42" }] }]));
  client.getMetadata.mockResolvedValue(ok({ ratingKey: "1", type: "movie", Media: [{ height: 1080, Part: [{ file: "/plex/movies/existing.mkv" }] }] }));
  const adapters = { candidates: vi.fn(), acquire: vi.fn() } satisfies FulfillmentAdapters;
  const now = Date.now();
  const notify = vi.fn().mockReturnValueOnce(false).mockReturnValue(true);
  const worker = { actor: owner, plex: client, adapters, scopes: [scope], notify, now: () => now };
  expect(await fulfillNext(worker)).toBe(true);
  expect(listRequests(viewer, 1, "all").items[0]).toMatchObject({ id: request.id, state: "available" });
  expect(await fulfillNext(worker)).toBe(false);
  expect(await fulfillNext(worker)).toBe(false);
  expect(notify).toHaveBeenCalledTimes(2);
  expect(notify.mock.calls[0]).toEqual(notify.mock.calls[1]);
  expect(adapters.acquire).not.toHaveBeenCalled();
});
