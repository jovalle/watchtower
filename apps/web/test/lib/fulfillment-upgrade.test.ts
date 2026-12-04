import { mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { fingerprint } from "~/lib/requests/files.server";
import { installUpgrade, restoreUpgrade } from "~/lib/requests/upgrade.server";
import { readQualityProfile } from "~/lib/quality/profile";
import { createDirectoryAdapters, fulfillNext, type FulfillmentAdapters } from "~/lib/requests/fulfillment.server";
import { importJobs, listRequests, reviewRequest, submitRequest } from "~/lib/requests/store.server";
import type { ImportPlex } from "~/lib/requests/import.server";
import golden from "../fixtures/quality/profile.json";

let root: string;
let staging: string;
let movies: string;
let inbox: string;
const media = (body: string) => Buffer.concat([Buffer.from([0x1a, 0x45, 0xdf, 0xa3]), Buffer.from(body)]);
const old = media("original release");
const better = media("a replacement with better scoring and different bytes");
beforeEach(() => {
  root = realpathSync(mkdtempSync(join(tmpdir(), "watchtower-upgrade-")));
  staging = join(root, "staging");
  movies = join(root, "movies");
  inbox = join(root, "inbox");
  for (const dir of [staging, movies, inbox]) mkdirSync(dir);
  vi.stubEnv("DATA_PATH", join(root, "state"));
  vi.stubEnv("WATCHTOWER_IMPORT_STAGING", staging);
  vi.stubEnv("WATCHTOWER_IMPORT_ROOTS", JSON.stringify([
    { id: "movies", type: "movie", sectionKey: "1", path: movies, plexPath: "/plex/movies" },
  ]));
});
afterEach(() => { vi.unstubAllEnvs(); rmSync(root, { recursive: true, force: true }); });

it("installs once, recovers after an interrupted ledger write and restores the old version without changing staging", async () => {
  const target = join(movies, "movie.mkv");
  const source = join(staging, "new.mkv");
  writeFileSync(target, old);
  writeFileSync(source, better);
  const plan = { id: 12, root: movies, source, target, previous: await fingerprint(target), replacement: await fingerprint(source) };
  await installUpgrade(plan, () => {});
  expect(readFileSync(target)).toEqual(better);
  await installUpgrade(plan, () => {});
  expect(readFileSync(join(movies, ".watchtower-upgrade-12.bak"))).toEqual(old);
  await restoreUpgrade(plan, () => {});
  await restoreUpgrade(plan, () => {});
  expect(readFileSync(target)).toEqual(old);
  expect(readFileSync(source)).toEqual(better);
});

it("refuses to replace or roll back a target changed by another writer", async () => {
  const target = join(movies, "movie.mkv");
  const source = join(staging, "new.mkv");
  writeFileSync(target, old);
  writeFileSync(source, better);
  const plan = { id: 12, root: movies, source, target, previous: await fingerprint(target), replacement: await fingerprint(source) };
  await installUpgrade(plan, () => {});
  writeFileSync(target + ".outside", "external change");
  const { renameSync } = await import("node:fs");
  renameSync(target + ".outside", target);
  await expect(restoreUpgrade(plan, () => {})).rejects.toThrow(/unexpected|different/i);
  expect(readFileSync(target, "utf8")).toBe("external change");
});

const owner = { isOwner: true, userId: "1", serverMachineId: "test-plex" };
const viewer = { ...owner, isOwner: false, userId: "2" };
const profile = {
  type: "movie" as const, is4k: false, rootId: "movies", upgrades: true, profile: readQualityProfile(golden),
};
const result = <T,>(data: T) => ({ success: true as const, data });

async function importedFixture() {
  const manifest = join(root, "catalog.json");
  const initialRelease = { type: "movie", tmdbId: 42, is4k: false, quality: "web-1080p", id: "initial", path: "initial.mkv", codec: ["hevc"] };
  writeFileSync(join(inbox, "initial.mkv"), old);
  writeFileSync(manifest, JSON.stringify({ releases: [initialRelease] }));
  const request = submitRequest(viewer, { type: "movie", tmdbId: 42, title: "A Movie", posterUrl: null, is4k: false, allSeasons: false, seasons: [] });
  reviewRequest(owner, request.id, "approve");
  const plex = {
    getLibraries: vi.fn().mockResolvedValue(result([{ key: "1", type: "movie", Location: [{ path: "/plex/movies" }] }])),
    getLibraryItems: vi.fn().mockResolvedValue(result([])),
    getMetadata: vi.fn(), getAllLeaves: vi.fn(),
  } satisfies ImportPlex;
  const adapters: FulfillmentAdapters = createDirectoryAdapters({ manifest, inbox, staging });
  const notify = vi.fn().mockReturnValue(true);
  const start = Date.now();
  const work = (offset: number, enabled = true) => fulfillNext({
    actor: owner, plex, adapters, notify, scopes: [{ ...profile, upgrades: enabled }], now: () => start + offset,
  });
  await work(0);
  const file = importJobs(owner, request.id)[0].files[0];
  const indexedPlex = (size: number, path = `/plex/movies/${file.relativePath}`) => {
    plex.getLibraryItems.mockResolvedValue(result([{ ratingKey: "1", type: "movie", Guid: [{ id: "tmdb://42" }] }]));
    plex.getMetadata.mockResolvedValue(result({ ratingKey: "1", type: "movie", Media: [{ height: 1080, Part: [{ size, file: path }] }] }));
  };
  indexedPlex(old.length);
  await work(61_000);
  const betterRelease = { ...initialRelease, id: "upgrade", path: "upgrade.mkv", language: ["english"], hdr: ["hdr10"] };
  writeFileSync(join(inbox, "upgrade.mkv"), better);
  writeFileSync(manifest, JSON.stringify({ releases: [initialRelease, betterRelease] }));
  return { request, file, work, indexedPlex, notify, next: 6 * 60 * 60_000 + 62_000 };
}

it("scores an upgrade against the installed release and waits for Plex to index its exact size at the original path", async () => {
  const { request, file, work, indexedPlex, notify, next } = await importedFixture();
  await work(next);
  expect(readFileSync(join(movies, file.relativePath))).toEqual(better);
  expect(importJobs(owner, request.id)[0].files[0].digest).toBe(file.digest);
  expect(notify).toHaveBeenCalledTimes(1);
  indexedPlex(better.length, "/plex/movies/wrong.mkv");
  await work(next + 61_000);
  expect(notify).toHaveBeenCalledTimes(1);
  indexedPlex(better.length);
  await work(next + 122_000);
  expect(importJobs(owner, request.id)[0].files[0].digest).not.toBe(file.digest);
  expect(readFileSync(join(inbox, "initial.mkv"))).toEqual(old);
  expect(readFileSync(join(inbox, "upgrade.mkv"))).toEqual(better);
  expect(notify).toHaveBeenCalledTimes(2);
});

it("restores the previous file when Plex never acknowledges the replacement", async () => {
  const { request, file, work, notify, next } = await importedFixture();
  await work(next);
  expect(readFileSync(join(movies, file.relativePath))).toEqual(better);
  await work(next + 30 * 60_000 + 1);
  expect(readFileSync(join(movies, file.relativePath))).toEqual(old);
  expect(importJobs(owner, request.id)[0].files[0].digest).toBe(file.digest);
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("available");
  expect(notify.mock.lastCall?.[0]).toMatchObject({ result: "failed" });
});
