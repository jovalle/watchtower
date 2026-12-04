import { extname, isAbsolute, join, posix, win32 } from "node:path";
import type { PlexClient } from "~/lib/plex/client.server";
import type { PlexMetadata, PlexResult } from "~/lib/plex/types";
import { NativeError } from "~/lib/native/http.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";
import { directory, fingerprint, matchingFile, publishFile, sourceSegments, within } from "./files.server";
import {
  confirmImportedFile, importJobs, markImportPublished, planImport,
  type ImportFile, type ImportJob, type RequestActor,
} from "./store.server";

export type ImportPlex = Pick<PlexClient, "getLibraries" | "getLibraryItems" | "getMetadata" | "getAllLeaves">;
interface ImportRoot {
  id: string;
  type: "movie" | "tv";
  sectionKey: string;
  path: string;
  plexPath: string;
}
interface ImportSelection {
  rootId: string;
  source: string;
  episode?: number;
}

const plexPathApi = (path: string) => /^[A-Za-z]:[\\/]|^\\\\/.test(path) ? win32 : posix;

function importConfiguration() {
  const staging = process.env.WATCHTOWER_IMPORT_STAGING;
  const raw = process.env.WATCHTOWER_IMPORT_ROOTS;
  if (!staging || !raw) return null;
  let roots: ImportRoot[];
  try {
    roots = JSON.parse(raw);
    if (!isAbsolute(staging) || !Array.isArray(roots) || roots.length === 0 || new Set(roots.map(({ id }) => id)).size !== roots.length
      || roots.some((root) => typeof root.id !== "string" || !/^[a-z0-9][a-z0-9_-]{0,63}$/i.test(root.id)
        || (root.type !== "movie" && root.type !== "tv") || typeof root.sectionKey !== "string" || !/^\d+$/.test(root.sectionKey)
        || typeof root.path !== "string" || !isAbsolute(root.path)
        || typeof root.plexPath !== "string" || !plexPathApi(root.plexPath).isAbsolute(root.plexPath))) {
      throw new Error();
    }
  } catch {
    throw new NativeError(503, "feature_unavailable", "The staging or library import configuration is invalid.");
  }
  return { staging, roots };
}

export function importDestinations() {
  return importConfiguration()?.roots.map(({ id, type }) => ({ id, type })) ?? [];
}

function plexData<T>(result: PlexResult<T>): T {
  if (!result.success) throw new NativeError(503, "upstream_unavailable", "Plex could not verify the import. Try again later.", true, 15);
  return result.data;
}

function withinPlex(root: string, path: string) {
  const api = plexPathApi(root);
  const rel = api.relative(root, path);
  return !api.isAbsolute(rel) && rel !== ".." && !rel.startsWith(`..${api.sep}`);
}

function isSamePlexPath(path: string, expected: string) {
  const api = plexPathApi(expected);
  return api.isAbsolute(path) && api.relative(path, expected) === "";
}

async function importScope(job: ImportJob, rootId: string, plex: ImportPlex) {
  const config = importConfiguration();
  const root = config?.roots.find((candidate) => candidate.id === rootId && candidate.type === job.type);
  if (!config || !root) throw new NativeError(400, "invalid_request", "Choose a configured library destination for this media type.");

  const [localRoot, stagingRoot, libraries] = await Promise.all([
    directory(root.path), directory(config.staging), plex.getLibraries().then(plexData),
  ]);
  if (within(localRoot, stagingRoot) || within(stagingRoot, localRoot)) {
    throw new NativeError(409, "conflict", "Staging and library roots must be separate folders.");
  }
  const section = libraries.find((section) => String(section.key) === root.sectionKey && section.type === (job.type === "tv" ? "show" : "movie"));
  const plexRoot = plexPathApi(root.plexPath).normalize(root.plexPath);
  if (!section?.Location?.some((location) => plexPathApi(location.path).isAbsolute(location.path) && withinPlex(location.path, plexRoot))) {
    throw new NativeError(409, "conflict", "Plex does not list the configured import path under that library.");
  }
  return { rootId, localRoot, plexRoot, stagingRoot, sectionKey: root.sectionKey };
}

function getJob(actor: RequestActor, requestId: number, jobId: number) {
  const job = importJobs(actor, requestId).find(({ id }) => id === jobId);
  if (!job) throw new NativeError(404, "not_found", "Import job not found for this request.");
  return job;
}

async function expectedEpisodes(job: ImportJob): Promise<number[]> {
  if (job.type === "movie") return [];
  const season = await createTMDBClient()?.getRequestSeason(job.tmdbId, job.season);
  if (season?.success && season.data.season_number === job.season && Array.isArray(season.data.episodes)) {
    const episodes = season.data.episodes.map(({ episode_number }) => episode_number);
    if (episodes.length && episodes.every((number) => Number.isSafeInteger(number) && number >= 0)) {
      return [...new Set(episodes)];
    }
  }
  throw new NativeError(503, "upstream_unavailable", "TMDB could not verify the episode scope. Try again later.", true, 15);
}

function targetPath(job: ImportJob, source: string, episode: number): string {
  const safeTitle = job.title.normalize("NFC").replace(/[<>:"/\\|?*{}\p{Cc}]/gu, " ").replace(/\s+/g, " ").trim();
  const title = Array.from(safeTitle).slice(0, 55).join("").replace(/[. ]+$/g, "") || "Title";
  const folder = `${title} {tmdb-${job.tmdbId}}`;
  const suffix = job.is4k ? " [4K]" : "";
  const extension = extname(source).toLowerCase();
  if (job.type === "movie") return `${folder}/${title}${suffix}${extension}`;
  const season = String(job.season).padStart(2, "0");
  const number = String(episode).padStart(2, "0");
  return `${folder}/Season ${season}/${title} - S${season}E${number}${suffix}${extension}`;
}

function matchingVersion(item: PlexMetadata, is4k: boolean, expectedPath?: string): boolean {
  return item.Media?.some((version) => {
    const resolution = version.videoResolution?.trim().toLowerCase();
    const width = Number(version.width) || 0;
    const height = Number(version.height) || 0;
    const ultraHd = resolution === "4k" || resolution === "2160" || resolution === "2160p"
      || (!["8k", "4320", "4320p"].includes(resolution ?? "") && ((width >= 3800 && width < 5000) || (height >= 2000 && height <= 2300)));
    const standard = !ultraHd && !["8k", "4320", "4320p"].includes(resolution ?? "")
      && ((width > 0 && width < 3800) || (height > 0 && height < 2000) || /^(?:sd|(?:480|576|720|1080)p?)$/.test(resolution ?? ""));
    return (is4k ? ultraHd : standard) && version.Part?.some((part) => Boolean(part.file && (!expectedPath || isSamePlexPath(part.file, expectedPath))));
  }) ?? false;
}

async function verifyPlex(job: ImportJob, file: ImportFile, episodes: number[], plex: ImportPlex) {
  const kind = job.type === "movie" ? "movie" : "show";
  const guid = `tmdb://${job.tmdbId}`;
  const candidates = plexData(await plex.getLibraryItems(file.sectionKey, { all: true, includeGuids: true }))
    .filter((item) => item.type === kind && (item.guid === guid || item.Guid?.some(({ id }) => id === guid)));
  const expectedPath = plexPathApi(file.plexRoot).join(file.plexRoot, ...file.relativePath.split("/"));
  let matchedFile = false;
  let scopeComplete = false;
  for (const candidate of candidates) {
    if (kind === "movie") {
      const metadata = plexData(await plex.getMetadata(candidate.ratingKey));
      if (metadata.ratingKey === candidate.ratingKey && metadata.type === "movie" && matchingVersion(metadata, job.is4k, expectedPath)) {
        return { matchedFile: true, scopeComplete: true };
      }
      continue;
    }
    const leaves = plexData(await plex.getAllLeaves(candidate.ratingKey)).filter((item) =>
      item.type === "episode" && item.parentIndex === job.season && item.index !== undefined && episodes.includes(item.index));
    const visible = new Set<number>();
    let found = false;
    for (let i = 0; i < leaves.length; i += 8) {
      const batch = await Promise.all(leaves.slice(i, i + 8).map(async (leaf) => {
        const metadata = leaf as PlexMetadata;
        return metadata.Media?.length && leaf.index !== file.episode ? metadata : plexData(await plex.getMetadata(leaf.ratingKey));
      }));
      for (const metadata of batch) {
        if (metadata.type !== "episode" || metadata.parentIndex !== job.season || metadata.grandparentRatingKey !== candidate.ratingKey
          || metadata.index === undefined || !episodes.includes(metadata.index)) continue;
        if (matchingVersion(metadata, job.is4k)) visible.add(metadata.index);
        if (metadata.index === file.episode && matchingVersion(metadata, job.is4k, expectedPath)) found = true;
      }
    }
    matchedFile ||= found;
    scopeComplete ||= found && episodes.every((episode) => visible.has(episode));
  }
  return { matchedFile, scopeComplete };
}

async function processImport(actor: RequestActor, requestId: number, job: ImportJob, file: ImportFile, episodes: number[], plex: ImportPlex) {
  const target = join(file.localRoot, ...file.relativePath.split("/"));
  const recheck = () => getJob(actor, requestId, job.id);
  if (file.state === "planned") {
    const source = join(file.stagingRoot, ...sourceSegments(file.source));
    if (!await matchingFile(target, file)) await publishFile(source, target, file.localRoot, file, recheck);
    file = markImportPublished(actor, requestId, job.id, file.id);
  } else if (!await matchingFile(target, file)) {
    throw new NativeError(409, "conflict", "The published file is missing. Restore it to the approved path before verifying.");
  }
  const verification = await verifyPlex(job, file, episodes, plex);
  if (!verification.matchedFile) return { fileId: file.id, state: file.state, jobAvailable: false };
  return confirmImportedFile(actor, requestId, job.id, file.id, verification.scopeComplete);
}

export async function startImport(actor: RequestActor, requestId: number, jobId: number, selection: ImportSelection, plex: ImportPlex) {
  const job = getJob(actor, requestId, jobId);
  const segments = sourceSegments(selection.source);
  const [scope, episodes] = await Promise.all([importScope(job, selection.rootId, plex), expectedEpisodes(job)]);
  const episode = job.type === "tv" ? selection.episode : -1;
  if (episode === undefined || (job.type === "tv" && !episodes.includes(episode)) || (job.type === "movie" && selection.episode !== undefined)) {
    throw new NativeError(400, "invalid_request", "Choose an episode in the requested season, or leave the episode blank for a movie.");
  }
  const source = join(scope.stagingRoot, ...segments);
  const stamp = await fingerprint(source).catch((error: NodeJS.ErrnoException) => {
    if (error.code !== "ENOENT") throw error;
    throw new NativeError(400, "invalid_request", "The staged media file was not found.");
  });
  const file = planImport(actor, requestId, jobId, { ...scope, ...stamp, episode, source: selection.source, relativePath: targetPath(job, selection.source, episode) });
  return processImport(actor, requestId, job, file, episodes, plex);
}

export async function resumeImport(actor: RequestActor, requestId: number, jobId: number, fileId: number, plex: ImportPlex) {
  const job = getJob(actor, requestId, jobId);
  const file = job.files.find(({ id }) => id === fileId);
  if (!file) throw new NativeError(404, "not_found", "Import file not found in this job.");
  const [scope, episodes] = await Promise.all([importScope(job, file.rootId, plex), expectedEpisodes(job)]);
  if (scope.localRoot !== file.localRoot || scope.plexRoot !== file.plexRoot || scope.sectionKey !== file.sectionKey || scope.stagingRoot !== file.stagingRoot) {
    throw new NativeError(409, "conflict", "The import roots changed after approval. Restore the original configuration before resuming.");
  }
  if (job.type === "tv" && !episodes.includes(file.episode)) {
    throw new NativeError(409, "conflict", "TMDB no longer lists this episode in the requested season.");
  }
  return processImport(actor, requestId, job, file, episodes, plex);
}
