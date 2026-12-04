import { LRUCache } from "lru-cache";
import { franchiseTimeline, type Franchise, type FranchiseFilm } from "./franchise";
import { getLibraryIndex } from "./library-index.server";
import type { PlexClient } from "./plex/client.server";
import { buildBackdropUrl, buildPosterUrl, buildProxiedExternalImageUrl } from "./plex/images";
import type { PlexMediaItem, PlexResult } from "./plex/types";
import { sagas } from "./sagas";
import type { TMDBClient } from "./tmdb/client.server";
import type { TMDBCollection } from "./tmdb/types";

interface LocalFilm {
  item: PlexMediaItem;
  watched: boolean;
}

interface FranchiseCatalog {
  franchises: Franchise[];
  collections: "disabled" | "partial" | "complete";
}

const curatedFilmIds = new Set<number>(sagas.flatMap(({ films }) => films.map(([id]) => id)));
const curatedCollectionIds = new Set<number>(sagas.flatMap(({ collections }) => [...collections]));
const lookupLimit = 24;

// TMDB membership is public. Plex matches and watch state stay within the current viewer's result.
const memberships = new LRUCache<number, { collectionId: number | null }>({ max: 20000, ttl: 86_400_000 });
const collections = new LRUCache<number, TMDBCollection>({ max: 500, ttl: 86_400_000 });

function tmdbMovieId(item: PlexMediaItem) {
  const ids = new Set<number>();
  for (const guid of [item.guid, ...(item.Guid ?? []).map(({ id }) => id)]) {
    const match = /^(?:tmdb|com\.plexapp\.agents\.themoviedb):\/\/([1-9]\d*)(?:\?.*)?$/.exec(guid ?? "");
    if (match && Number.isSafeInteger(Number(match[1]))) ids.add(Number(match[1]));
  }
  return ids.size === 1 ? [...ids][0] : undefined;
}

function localFilms(items: PlexMediaItem[]) {
  const matches = new Map<number, LocalFilm>();
  for (const item of items) {
    if (item.type !== "movie" || !item.ratingKey) continue;
    const id = tmdbMovieId(item);
    if (!id) continue;
    const existing = matches.get(id);
    const preferred = !existing || (item.viewOffset ?? 0) > (existing.item.viewOffset ?? 0);
    matches.set(id, {
      item: preferred ? item : existing.item,
      watched: (item.viewCount ?? 0) > 0 || existing?.watched === true,
    });
  }
  return matches;
}

function image(path: string | null | undefined, size: "w342" | "w780") {
  return path && /^\/[\w.-]+$/.test(path)
    ? buildProxiedExternalImageUrl(`https://image.tmdb.org/t/p/${size}${path}`)
    : null;
}

function releaseDate(value: string | null | undefined): string | null {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const timestamp = Date.parse(value);
  return Number.isFinite(timestamp) && new Date(timestamp).toISOString().slice(0, 10) === value ? value : null;
}

function makeFilm(tmdbId: number, title: string, date: string | null, posterPath: string | null, local?: LocalFilm): FranchiseFilm {
  const key = local ? encodeURIComponent(local.item.ratingKey) : null;
  return {
    tmdbId,
    title: local?.item.title || title,
    releaseDate: date,
    posterUrl: buildPosterUrl(local?.item.thumb) || image(posterPath, "w342"),
    ratingKey: local?.item.ratingKey ?? null,
    watched: local?.watched ?? false,
    detailsHref: `/app/media/movie/${key ?? `tmdb-${tmdbId}`}`,
    playHref: key ? `/app/watch/${key}` : null,
  };
}

function franchise(
  key: string, name: string, chronological: boolean, films: FranchiseFilm[],
  local: Map<number, LocalFilm>, backdropUrl: string | null = null
): Franchise {
  const available = films.filter((film) => film.ratingKey);
  const localArtwork = available.find((film) => local.get(film.tmdbId)?.item.art);
  return {
    key,
    name,
    chronological,
    films,
    backdropUrl: backdropUrl || (localArtwork ? buildBackdropUrl(local.get(localArtwork.tmdbId)?.item.art) : null),
    inLibrary: available.length,
    watched: available.filter((film) => film.watched).length,
  };
}

function curatedFranchise(saga: typeof sagas[number], local: Map<number, LocalFilm>) {
  if (!saga.films.some(([id]) => local.has(id))) return null;
  const films = saga.films.map(([id, title, date]) => makeFilm(id, title, date, null, local.get(id)));
  return franchise(saga.key, saga.name, true, films, local);
}

function collectionFranchise(collection: TMDBCollection, local: Map<number, LocalFilm>) {
  const films = new Map<number, FranchiseFilm>();
  for (const part of collection.parts) {
    if (!part || !Number.isSafeInteger(part.id) || part.id < 1 || curatedFilmIds.has(part.id)
        || typeof part.title !== "string" || !part.title.trim() || films.has(part.id)) continue;
    films.set(part.id, makeFilm(part.id, part.title, releaseDate(part.release_date), part.poster_path, local.get(part.id)));
  }
  const entry = franchise(`tmdb-${collection.id}`, collection.name, false, [...films.values()], local, image(collection.backdrop_path, "w780"));
  return entry.inLibrary ? { ...entry, films: franchiseTimeline(entry, "release") } : null;
}

async function movieMembership(tmdb: TMDBClient, id: number) {
  const cached = memberships.get(id);
  if (cached) return cached.collectionId;
  const result = await tmdb.getMovieCollection(id);
  if (!result.success) return undefined;
  memberships.set(id, { collectionId: result.data });
  return result.data;
}

async function collectionDetail(tmdb: TMDBClient, id: number) {
  const cached = collections.get(id);
  if (cached) return { success: true as const, data: cached };
  const result = await tmdb.getCollection(id);
  if (result.success) collections.set(id, result.data);
  return result;
}

async function accessibleFilms(client: PlexClient, token: string) {
  const libraries = await client.getLibraries();
  if (!libraries.success) return libraries;
  const sections = libraries.data.filter((section) => section.type === "movie").map(({ key }) => key);
  const index = await getLibraryIndex(client, token, sections, { includeGuids: true });
  return index.success ? { success: true as const, data: localFilms(index.data) } : index;
}

export async function movieFranchiseKey(item: PlexMediaItem, tmdb?: TMDBClient | null) {
  const id = item.type === "movie" ? tmdbMovieId(item) : undefined;
  if (!id) return null;
  const saga = sagas.find(({ films }) => films.some(([filmId]) => filmId === id));
  if (saga) return saga.key;
  const collection = tmdb ? await movieMembership(tmdb, id) : null;
  return collection && !curatedCollectionIds.has(collection) ? `tmdb-${collection}` : null;
}

export async function loadFranchise(
  client: PlexClient,
  token: string,
  key: string,
  tmdb?: TMDBClient | null,
): Promise<PlexResult<Franchise | null>> {
  const saga = sagas.find((entry) => entry.key === key);
  const collectionId = /^tmdb-[1-9]\d*$/.test(key) ? Number(key.slice(5)) : NaN;
  if (!saga && (!tmdb || !Number.isSafeInteger(collectionId) || curatedCollectionIds.has(collectionId))) {
    return { success: true, data: null };
  }
  const local = await accessibleFilms(client, token);
  if (!local.success) return local;
  if (saga) return { success: true, data: curatedFranchise(saga, local.data) };
  if (!tmdb || !local.data.size) return { success: true, data: null };
  const collection = await collectionDetail(tmdb, collectionId);
  if (!collection.success) {
    return collection.error.status === 404 ? { success: true, data: null } : collection;
  }
  return { success: true, data: collectionFranchise(collection.data, local.data) };
}

async function inBatches<T, R>(items: T[], fetchOne: (item: T) => Promise<R>) {
  const results: R[] = [];
  for (let offset = 0; offset < items.length; offset += 6) {
    results.push(...await Promise.all(items.slice(offset, offset + 6).map(fetchOne)));
  }
  return results;
}

async function discoverCollections(tmdb: TMDBClient, local: Map<number, LocalFilm>) {
  const candidates = [...local.keys()].filter((id) => !curatedFilmIds.has(id));
  const uncached = candidates.filter((id) => !memberships.has(id));
  // Limit cold work per consumer load. Subsequent loads continue from the public cache.
  await inBatches(uncached.slice(0, lookupLimit), (id) => movieMembership(tmdb, id));

  let complete = true;
  const represented = new Map<number, Set<number>>();
  for (const id of candidates) {
    const result = memberships.get(id);
    if (!result) {
      complete = false;
      continue;
    }
    const { collectionId } = result;
    if (collectionId === null || curatedCollectionIds.has(collectionId)) continue;
    const seeds = represented.get(collectionId) ?? new Set<number>();
    seeds.add(id);
    represented.set(collectionId, seeds);
  }

  const pending = [...represented.keys()].filter((id) => !collections.has(id));
  await inBatches(pending.slice(0, lookupLimit), (id) => collectionDetail(tmdb, id));

  const franchises: Franchise[] = [];
  for (const [id, seeds] of represented) {
    const collection = collections.get(id);
    if (!collection || !collection.parts.some((part) => part && seeds.has(part.id))) {
      complete = false;
      continue;
    }
    const entry = collectionFranchise(collection, local);
    if (!entry) {
      complete = false;
      continue;
    }
    franchises.push(entry);
  }
  return { franchises, complete };
}

export async function loadFranchises(client: PlexClient, token: string, tmdb?: TMDBClient | null): Promise<PlexResult<FranchiseCatalog>> {
  const accessible = await accessibleFilms(client, token);
  if (!accessible.success) return accessible;
  const local = accessible.data;
  const curated = sagas.map((saga) => curatedFranchise(saga, local)).filter((entry) => entry !== null);
  const discovered = tmdb ? await discoverCollections(tmdb, local) : null;
  const franchises = [...curated, ...(discovered?.franchises ?? [])].sort((left, right) =>
    right.inLibrary - left.inLibrary || left.name.localeCompare(right.name)
  );
  return {
    success: true,
    data: { franchises, collections: discovered ? (discovered.complete ? "complete" : "partial") : "disabled" },
  };
}
