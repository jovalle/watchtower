import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { importJobs, listRequests, reviewRequest, submitRequest } from "~/lib/requests/store.server";
import { monitorNextSeries } from "~/lib/requests/monitor.server";

const owner = { serverMachineId: "plex", userId: "1", isOwner: true };
const viewer = { ...owner, isOwner: false, userId: "2" };
const other = { ...viewer, userId: "3" };
const full = { type: "tv" as const, tmdbId: 16, title: "A Series", posterUrl: null, is4k: false, allSeasons: true, seasons: [1], knownSeasons: [1] };
const enabled = [{ type: "tv" as const, is4k: false, monitor: true }];
const now = Date.now();
let data: string;
beforeEach(() => {
  data = mkdtempSync(join(tmpdir(), "watchtower-series-watch-"));
  vi.stubEnv("DATA_PATH", data);
});
afterEach(() => { vi.unstubAllEnvs(); rmSync(data, { recursive: true, force: true }); });

it("adds newly confirmed regular seasons only for approved monitored full-series requests across restarts", async () => {
  const first = submitRequest(viewer, full);
  const second = submitRequest(other, full);
  const selected = submitRequest(other, { ...full, allSeasons: false });
  const pending = submitRequest({ ...other, userId: "4" }, full);
  for (const request of [first, second, selected]) reviewRequest(owner, request.id, "approve");
  const lookup = vi.fn().mockResolvedValue([
    { season_number: 0, episode_count: 1 }, { season_number: 1, episode_count: 6 },
    { season_number: 2, episode_count: 8 }, { season_number: 3, episode_count: 0 },
  ]);
  expect(await monitorNextSeries(owner, [], lookup, now)).toBe(false);
  expect(await monitorNextSeries(owner, enabled, lookup, now)).toBe(true);
  expect(await monitorNextSeries(owner, enabled, lookup, now)).toBe(true);
  expect(await monitorNextSeries(owner, enabled, lookup, now)).toBe(false);
  const jobsA = importJobs(owner, first.id), jobsB = importJobs(owner, second.id);
  expect(jobsA.map(({ season }) => season)).toEqual([1, 2]);
  expect(jobsA.map(({ id }) => id)).toEqual(jobsB.map(({ id }) => id));
  expect(importJobs(owner, selected.id).map(({ season }) => season)).toEqual([1]);
  expect(listRequests({ ...other, userId: "4" }, 1, "all").items.find(({ id }) => id === pending.id)?.seasons).toEqual([1]);
  expect(lookup).toHaveBeenCalledTimes(2);

  lookup.mockResolvedValue([{ season_number: 1, episode_count: 6 }, { season_number: 2, episode_count: 8 }, { season_number: 3, episode_count: 4 }]);
  await monitorNextSeries(owner, enabled, lookup, now + 7 * 60 * 60 * 1000);
  expect(importJobs(owner, first.id).map(({ season }) => season)).toEqual([1, 2, 3]);
});

it("uses the first check as the baseline for pre-existing full-series requests", async () => {
  const { knownSeasons: _, ...legacy } = full;
  const request = submitRequest(viewer, legacy);
  reviewRequest(owner, request.id, "approve");
  const lookup = vi.fn().mockResolvedValue([{ season_number: 1, episode_count: 6 }, { season_number: 2, episode_count: 8 }]);
  await monitorNextSeries(owner, enabled, lookup, now);
  expect(importJobs(owner, request.id).map(({ season }) => season)).toEqual([1]);
});
