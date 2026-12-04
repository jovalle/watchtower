import { requireSeerrUser, requestAvailability } from "~/lib/native/requests.server";
import type { RequestAvailability } from "~/lib/native/contract";
import type { PlaybackPrincipal } from "~/lib/native/principal.server";
import { buildProxiedExternalImageUrl } from "~/lib/plex/images";
import type { PlexClient } from "~/lib/plex/client.server";
import { getRequestAvailability, nativeRequestsEnabled } from "~/lib/requests/service.server";
import type { TMDBClient } from "~/lib/tmdb/client.server";
import type { ChartEntry } from "./chart.server";

export type MatchCatalog = Pick<TMDBClient, "movieMatchesByImdb" | "searchExactMovie" | "getRequestTitle">;
type MovieIdentity = { title?: string; original_title?: string; release_date?: string };

function titleKey(title: string) {
  return title.normalize("NFKD").replace(/\p{M}/gu, "").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();
}

export function matchesChartTitle(movie: MovieIdentity, row: Pick<ChartEntry, "title" | "year">) {
  const title = titleKey(row.title);
  return Boolean(title) && (movie.title && titleKey(movie.title) === title || movie.original_title && titleKey(movie.original_title) === title)
    && (row.year === undefined || Number(movie.release_date?.slice(0, 4)) === row.year);
}

export async function resolveChartMovie(tmdb: MatchCatalog, row: ChartEntry) {
  let id = row.tmdbId;
  if (row.imdbId) {
    const result = await tmdb.movieMatchesByImdb(row.imdbId);
    if (!result.success || result.data.length !== 1 || (id !== undefined && id !== result.data[0])) return null;
    id = result.data[0];
  } else if (!id) {
    if (!row.year) return null;
    const result = await tmdb.searchExactMovie(row.title, row.year);
    if (!result.success) return null;
    const exact = [...new Set(result.data.filter((movie) => matchesChartTitle(movie, row)).map((movie) => movie.id))];
    if (exact.length !== 1) return null;
    [id] = exact;
  }
  if (!Number.isSafeInteger(id) || id < 1) return null;
  const result = await tmdb.getRequestTitle("movie", id);
  return result.success && result.data.id === id && matchesChartTitle(result.data, row)
    && (!row.imdbId || !result.data.imdb_id || result.data.imdb_id === row.imdbId) ? result.data : null;
}

type BoxPlex = Pick<PlexClient, "findByTmdbId" | "findByImdbId" | "getAllLeaves">;

export type ChartAction = { kind: "play"; ratingKey: string }
  | { kind: "request" }
  | { kind: "view" }
  | { kind: "none" };

export interface ResolvedChartMovie {
  tmdbId: number;
  title: string;
  year?: string;
  posterUrl: string | null;
  action: ChartAction;
}

function eligibility(availability: RequestAvailability): ChartAction {
  if (availability.requests.some((request) => request.mine && (request.status === "pending" || request.status === "approved"))) {
    return { kind: "view" };
  }
  if (availability.canRequest) return { kind: "request" };
  return { kind: "none" };
}

async function requestLookup(actor: PlaybackPrincipal, plex: BoxPlex) {
  if (nativeRequestsEnabled()) {
    return (tmdbId: number) => getRequestAvailability(actor, { type: "movie", tmdbId }, plex);
  }
  const link = await requireSeerrUser(Number(actor.userId)).catch(() => null);
  return link ? (tmdbId: number) => requestAvailability(link.client, { type: "movie", tmdbId }, link.userId, plex) : null;
}

async function chartAction(row: ChartEntry, tmdbId: number, plex: BoxPlex, lookup: Awaited<ReturnType<typeof requestLookup>>): Promise<ChartAction> {
  const [byTmdb, byImdb] = await Promise.all([
    plex.findByTmdbId("movie", tmdbId), row.imdbId ? plex.findByImdbId("movie", row.imdbId) : null,
  ]);
  const items = [...(byTmdb.success ? byTmdb.data : []), ...(byImdb?.success ? byImdb.data : [])];
  const playable = items.find((item) => {
    const ids = [item.guid, ...(item.Guid ?? []).map(({ id }) => id)].filter(Boolean);
    const conflict = ids.some((id) => (id.startsWith("tmdb://") && id !== `tmdb://${tmdbId}`)
      || (row.imdbId && id.startsWith("imdb://") && id !== `imdb://${row.imdbId}`));
    return item.type === "movie" && !conflict && Boolean(item.ratingKey);
  });
  if (playable) return { kind: "play", ratingKey: playable.ratingKey };
  if (!lookup || !byTmdb.success || byImdb?.success === false || items.length) return { kind: "none" };
  try { return eligibility(await lookup(tmdbId)); }
  catch { return { kind: "none" }; }
}

export async function enrichChart<T extends ChartEntry>(
  rows: T[], actor: PlaybackPrincipal, plex: BoxPlex, tmdb: MatchCatalog | null,
): Promise<Array<T & { movie: ResolvedChartMovie | null }>> {
  if (!tmdb) return rows.map((row) => ({ ...row, movie: null }));
  const lookup = await requestLookup(actor, plex);
  const output: Array<T & { movie: ResolvedChartMovie | null }> = [];
  for (let index = 0; index < rows.length; index += 6) {
    const batch = await Promise.all(rows.slice(index, index + 6).map(async (row) => {
      try {
        const title = await resolveChartMovie(tmdb, row);
        if (!title) return { ...row, movie: null };
        const action = await chartAction(row, title.id, plex, lookup).catch((): ChartAction => ({ kind: "none" }));
        return {
          ...row, movie: {
            tmdbId: title.id, title: title.title || row.title, year: title.release_date?.slice(0, 4),
            posterUrl: buildProxiedExternalImageUrl(title.poster_path ? `https://image.tmdb.org/t/p/w342${title.poster_path}` : null),
            action,
          },
        };
      } catch { return { ...row, movie: null }; }
    }));
    output.push(...batch);
  }
  return output;
}
