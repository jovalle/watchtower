import { mkdirSync, mkdtempSync, readFileSync, readdirSync, realpathSync, rmSync, statSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { importJobs, listRequests, reviewRequest, submitRequest } from "~/lib/requests/store.server";
import { resumeImport, startImport, type ImportPlex } from "~/lib/requests/import.server";

const { getRequestSeason, requirePrincipal, mockPlexClient, forceCopy } = vi.hoisted(() => ({
  getRequestSeason: vi.fn(), requirePrincipal: vi.fn(), mockPlexClient: vi.fn(), forceCopy: vi.fn(),
}));
vi.mock("node:fs/promises", async (original) => {
  const fs = await original<typeof import("node:fs/promises")>();
  return {
    ...fs,
    link: async (source: string, target: string) => {
      if (forceCopy(source)) throw Object.assign(new Error("Cross-device link"), { code: "EXDEV" });
      return fs.link(source, target);
    },
  };
});
vi.mock("~/lib/native/principal.server", () => ({ resolveRequestPrincipal: requirePrincipal }));
vi.mock("~/lib/native/catalog.server", async (original) => ({
  ...await original<typeof import("~/lib/native/catalog.server")>(),
  nativePlexClient: mockPlexClient,
}));
vi.mock("~/lib/tmdb/client.server", () => ({ createTMDBClient: () => ({ getRequestSeason }) }));
import { action as importAction, loader as importLoader } from "~/routes/app.requests_.import.$id";

const owner = { isOwner: true, userId: "1", serverMachineId: "plex" };
const viewer = { ...owner, isOwner: false, userId: "2" };
const movie = { type: "movie" as const, tmdbId: 42, title: "Example Film", posterUrl: null, is4k: true, allSeasons: false, seasons: [] };

let temp: string;
let staging: string;
let movies: string;
let tv: string;
beforeEach(() => {
  temp = mkdtempSync(join(tmpdir(), "watchtower-import-"));
  staging = join(temp, "staging");
  movies = join(temp, "movies");
  tv = join(temp, "tv");
  for (const dir of [staging, movies, tv]) mkdirSync(dir);
  vi.stubEnv("DATA_PATH", join(temp, "state"));
  vi.stubEnv("WATCHTOWER_IMPORT_STAGING", staging);
  vi.stubEnv("WATCHTOWER_IMPORT_ROOTS", JSON.stringify([
    { id: "movies", type: "movie", sectionKey: "1", path: movies, plexPath: "/plex/movies" },
    { id: "tv", type: "tv", sectionKey: "2", path: tv, plexPath: "/plex/tv" },
  ]));
  forceCopy.mockReset();
  forceCopy.mockReturnValue(false);
  requirePrincipal.mockResolvedValue(owner);
  mockPlexClient.mockReset();
  vi.stubEnv("WATCHTOWER_REQUEST_BACKEND", "native");
  getRequestSeason.mockReset();
  getRequestSeason.mockResolvedValue({ success: true, data: { season_number: 1, episodes: [{ episode_number: 1 }, { episode_number: 2 }] } });
});
afterEach(() => { vi.unstubAllEnvs(); rmSync(temp, { recursive: true, force: true }); });

const bytes = (text: string) => Buffer.concat([Buffer.from([0x1a, 0x45, 0xdf, 0xa3]), Buffer.from(text)]);
const success = <T,>(data: T) => ({ success: true as const, data });
function plex() {
  return {
    getLibraries: vi.fn().mockResolvedValue(success([
      { key: "1", type: "movie", Location: [{ id: 1, path: "/plex/movies" }] },
      { key: "2", type: "show", Location: [{ id: 2, path: "/plex/tv" }] },
    ])),
    getLibraryItems: vi.fn().mockResolvedValue(success([])),
    getMetadata: vi.fn(),
    getAllLeaves: vi.fn(),
  } satisfies ImportPlex;
}

it("publishes an approved movie once and verifies the exact 4K library part", async () => {
  writeFileSync(join(staging, "incoming.mkv"), bytes("original media"));
  const request = submitRequest(viewer, movie);
  reviewRequest(owner, request.id, "approve");
  const [job] = importJobs(owner, request.id);
  const client = plex();
  const plan = { rootId: "movies", source: "incoming.mkv" };
  await expect(startImport(viewer, request.id, job.id, plan, client)).rejects.toMatchObject({ status: 403 });
  const started = await startImport(owner, request.id, job.id, plan, client);
  expect(started).toMatchObject({ state: "published", jobAvailable: false });
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("approved");
  const relative = importJobs(owner, request.id)[0].files[0].relativePath;
  expect(readFileSync(join(movies, relative))).toEqual(bytes("original media"));
  expect(statSync(join(movies, relative)).ino).toBe(statSync(join(staging, "incoming.mkv")).ino);

  client.getLibraryItems.mockResolvedValue(success([{ ratingKey: "m1", type: "movie", Guid: [{ id: "tmdb://42" }] }]));
  client.getMetadata.mockResolvedValue(success({ ratingKey: "m1", type: "movie", Guid: [{ id: "tmdb://42" }],
    Media: [{ width: 1920, Part: [{ file: `/plex/movies/${relative}` }] }] }));
  expect(await resumeImport(owner, request.id, job.id, started.fileId, client)).toMatchObject({ jobAvailable: false });
  client.getMetadata.mockResolvedValue(success({ ratingKey: "m1", type: "movie", Guid: [{ id: "tmdb://42" }],
    Media: [{ width: 3840, Part: [{ file: "/plex/movies/other.mkv" }] }] }));
  expect(await resumeImport(owner, request.id, job.id, started.fileId, client)).toMatchObject({ jobAvailable: false });
  client.getMetadata.mockResolvedValue(success({ ratingKey: "m1", type: "movie", Guid: [{ id: "tmdb://42" }],
    Media: [{ width: 3840, Part: [{ file: `/plex/movies/${relative}` }] }] }));
  const verified = await resumeImport(owner, request.id, job.id, started.fileId, client);
  expect(verified).toMatchObject({ state: "verified", jobAvailable: true });
  expect(await resumeImport(owner, request.id, job.id, started.fileId, client)).toEqual(verified);
  expect(listRequests(owner, 1, "available", true).items[0].history.map((event) => event.status)).toEqual(["pending", "approved", "available"]);
});

it("refuses traversal, symlinks, or an occupied destination and resumes a durable plan", async () => {
  writeFileSync(join(staging, "clip.mkv"), bytes("original media"));
  symlinkSync(join(staging, "clip.mkv"), join(staging, "link.mkv"));
  const request = submitRequest(viewer, movie);
  reviewRequest(owner, request.id, "approve");
  const [job] = importJobs(owner, request.id);
  const client = plex();
  await expect(startImport(owner, request.id, job.id, { rootId: "movies", source: "../clip.mkv" }, client)).rejects.toMatchObject({ status: 400 });
  await expect(startImport(owner, request.id, job.id, { rootId: "movies", source: "link.mkv" }, client)).rejects.toMatchObject({ status: 400 });
  expect(readdirSync(movies)).toEqual([]);

  const existing = join(movies, "Example Film {tmdb-42}", "Example Film [4K].mkv");
  mkdirSync(join(movies, "Example Film {tmdb-42}"));
  writeFileSync(existing, "other media");
  await expect(startImport(owner, request.id, job.id, { rootId: "movies", source: "clip.mkv" }, client)).rejects.toMatchObject({ status: 409 });
  expect(readFileSync(existing, "utf8")).toBe("other media");
  const plan = importJobs(owner, request.id)[0].files[0];
  expect(plan.state).toBe("planned");
  rmSync(existing);
  expect(await resumeImport(owner, request.id, job.id, plan.id, client)).toMatchObject({ state: "published" });
  expect(readFileSync(existing)).toEqual(bytes("original media"));
});

it("requires every expected episode in the selected library before completing the shared season", async () => {
  const request = submitRequest(viewer, { ...movie, type: "tv", is4k: false, seasons: [1] });
  reviewRequest(owner, request.id, "approve");
  const [job] = importJobs(owner, request.id);
  writeFileSync(join(staging, "ep2.mkv"), bytes("episode media"));
  const client = plex();
  await expect(startImport(owner, request.id, job.id, { rootId: "tv", source: "ep2.mkv", episode: 3 }, client)).rejects.toMatchObject({ status: 400 });
  const { fileId } = await startImport(owner, request.id, job.id, { rootId: "tv", source: "ep2.mkv", episode: 2 }, client);
  const relative = importJobs(owner, request.id)[0].files[0].relativePath;
  client.getLibraryItems.mockResolvedValue(success([{ ratingKey: "show", type: "show", Guid: [{ id: "tmdb://42" }] }]));
  const ep2 = { ratingKey: "ep2", type: "episode", index: 2, parentIndex: 1, grandparentRatingKey: "show",
    Media: [{ height: 1080, Part: [{ file: `/plex/tv/${relative}` }] }] };
  const ep1 = { ...ep2, ratingKey: "ep1", index: 1, Media: [{ height: 1080, Part: [{ file: "/plex/tv/already-there.mkv" }] }] };
  client.getAllLeaves.mockResolvedValue(success([ep2]));
  client.getMetadata.mockImplementation(async (key: string) => success(key === "ep2" ? ep2 : ep1));
  expect(await resumeImport(owner, request.id, job.id, fileId, client)).toMatchObject({ state: "verified", jobAvailable: false });
  expect(listRequests(viewer, 1, "all").items[0].state).toBe("approved");
  client.getAllLeaves.mockResolvedValue(success([ep1, ep2]));
  expect(await resumeImport(owner, request.id, job.id, fileId, client)).toMatchObject({ state: "verified", jobAvailable: true });
});


it("copies across filesystems, preserves the original, and reuses the persisted plan", async () => {
  const staged = join(staging, "clip.mkv");
  writeFileSync(staged, bytes("copyable media"));
  const canonicalSource = realpathSync(staged);
  forceCopy.mockImplementation((source) => source === canonicalSource);
  const request = submitRequest(viewer, movie);
  reviewRequest(owner, request.id, "approve");
  const [job] = importJobs(owner, request.id);
  const client = plex();
  const select = { rootId: "movies", source: "clip.mkv" };
  const first = await startImport(owner, request.id, job.id, select, client);
  expect(await startImport(owner, request.id, job.id, select, client)).toEqual(first);
  const [file] = importJobs(owner, request.id)[0].files;
  const target = join(movies, file.relativePath);
  expect(readFileSync(target)).toEqual(readFileSync(staged));
  expect(statSync(target).ino).not.toBe(statSync(staged).ino);
  expect(readdirSync(join(movies, "Example Film {tmdb-42}"))).toEqual(["Example Film [4K].mkv"]);
});

it("keeps the browser import route owner-only and checks the selected job and Plex library mapping", async () => {
  const request = submitRequest(viewer, movie);
  reviewRequest(owner, request.id, "approve");
  const [job] = importJobs(owner, request.id);
  const client = plex();
  mockPlexClient.mockReturnValue(client);
  writeFileSync(join(staging, "clip.mkv"), bytes("copyable media"));
  const url = `https://watchtower.test/app/requests/import/${request.id}`;
  const post = (jobId: number) => importAction({
    request: new Request(url, { method: "POST", body: new URLSearchParams({ jobId: String(jobId), intent: "approve", rootId: "movies", source: "clip.mkv" }) }),
    params: { id: String(request.id) }, context: {},
  });
  requirePrincipal.mockResolvedValue(viewer);
  await expect(importLoader({ request: new Request(url), params: { id: String(request.id) }, context: {} })).rejects.toMatchObject({ status: 403 });
  await expect(post(job.id)).rejects.toMatchObject({ status: 403 });
  expect(client.getLibraries).not.toHaveBeenCalled();
  requirePrincipal.mockResolvedValue(owner);
  expect((await post(job.id + 1)).status).toBe(404);
  client.getLibraries.mockResolvedValue(success([{ key: "1", type: "movie", Location: [{ id: 1, path: "/different/library" }] }]));
  expect((await post(job.id)).status).toBe(409);
  expect(readdirSync(movies)).toEqual([]);
});
