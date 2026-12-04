import { seerrPosterUrl } from "~/lib/integrations/artwork";
import type { CreateRequestBody, RequestAvailability, RequestStatus, RequestSummary } from "~/lib/native/contract";
import { NativeError } from "~/lib/native/http.server";
import { imageUrl } from "~/lib/native/catalog.server";
import type { PlexClient } from "~/lib/plex/client.server";
import type { PlexMetadata, PlexResult } from "~/lib/plex/types";
import { createTMDBClient } from "~/lib/tmdb/client.server";
import { listRequests, submitRequest, titleRequests, type QueueRequest, type RequestActor, type RequestTarget } from "./store.server";
import { requestLabels } from "./state";

export function nativeRequestsEnabled() {
  return process.env.WATCHTOWER_REQUEST_BACKEND === "native";
}

export function requestOptions(body: Record<string, unknown>): Pick<CreateRequestBody, "is4k" | "seasons"> {
  if (body.is4k !== undefined && typeof body.is4k !== "boolean") {
    throw new NativeError(400, "invalid_request", "is4k must be a boolean.");
  }
  const { seasons } = body;
  if (seasons === undefined || seasons === null || seasons === "all") {
    return { is4k: body.is4k === true, seasons: seasons ?? undefined };
  }
  if (!Array.isArray(seasons) || !seasons.length || seasons.some((s) => !Number.isSafeInteger(s) || s < 0)) {
    throw new NativeError(400, "invalid_request", "seasons must be 'all' or a non-empty array of season numbers.");
  }
  return { is4k: body.is4k === true, seasons };
}

type Catalog = Pick<PlexClient, "findByTmdbId" | "getAllLeaves">;
type AvailableSeason = RequestAvailability["seasons"][number];

function plexResult<T>(result: PlexResult<T>): T {
  if (!result.success) throw new NativeError(503, "upstream_unavailable", "Plex availability could not be checked.", true, 15);
  return result.data;
}

function is4k(item: Pick<PlexMetadata, "Media">): boolean {
  return item.Media?.some((media) => media.videoResolution?.toLowerCase() === "4k"
    || Number(media.height) >= 2160 || Number(media.width) >= 3800) ?? false;
}

function availableCount(count: number, expected: number): RequestStatus {
  if (count === 0) return "unknown";
  return count >= expected && expected > 0 ? "available" : "partially_available";
}

function seriesStatus(statuses: RequestStatus[]): RequestStatus {
  if (statuses.length && statuses.every((status) => status === "available")) return "available";
  if (statuses.some((status) => status === "available" || status === "partially_available")) return "partially_available";
  if (statuses.some((status) => status === "processing")) return "processing";
  if (statuses.some((status) => status === "pending")) return "pending";
  return "unknown";
}

async function checkCatalog(plex: Catalog, target: RequestTarget) {
  const tmdb = createTMDBClient();
  if (!tmdb) throw new NativeError(501, "feature_unavailable", "TMDB is required for native requests.");
  const [result, plexMatches] = await Promise.all([
    tmdb.getRequestTitle(target.type, target.tmdbId),
    plex.findByTmdbId(target.type === "tv" ? "show" : "movie", target.tmdbId),
  ]);
  if (!result.success) {
    if (result.error.status === 404) throw new NativeError(404, "not_found", "Title not found in TMDB.");
    throw new NativeError(503, "upstream_unavailable", "TMDB availability could not be checked.", true, 15);
  }
  const title = result.data.title || result.data.name;
  if (result.data.id !== target.tmdbId || !title) {
    throw new NativeError(503, "upstream_unavailable", "TMDB returned an unexpected title.", true, 15);
  }
  const matches = plexResult(plexMatches);
  const ratingKey = matches[0]?.ratingKey ?? null;
  const { overview, poster_path: posterPath, backdrop_path: backdropPath, release_date, first_air_date } = result.data;
  const details = { title, overview, posterPath, backdropPath, year: (release_date || first_air_date || "").slice(0, 4) };
  const posterUrl = seerrPosterUrl(posterPath);
  if (target.type === "movie") {
    return { details, posterUrl, ratingKey, seasons: [] as AvailableSeason[], knownSeasons: [] as number[], status: matches.length ? "available" as const : "unknown" as const, status4k: matches.some(is4k) ? "available" as const : "unknown" as const };
  }

  const allEpisodes = (await Promise.all(matches.map(async (show) => plexResult(await plex.getAllLeaves(show.ratingKey))))).flat();
  const episodeIds = new Map<number, Set<number>>();
  const episode4kIds = new Map<number, Set<number>>();
  for (const episode of allEpisodes as PlexMetadata[]) {
    const { index, parentIndex } = episode;
    if (episode.type !== "episode" || index === undefined || parentIndex === undefined) continue;
    const ids = episodeIds.get(parentIndex) ?? new Set<number>();
    ids.add(index);
    episodeIds.set(parentIndex, ids);
    if (is4k(episode)) {
      const ids4k = episode4kIds.get(parentIndex) ?? new Set<number>();
      ids4k.add(index);
      episode4kIds.set(parentIndex, ids4k);
    }
  }
  const seasons = (result.data.seasons ?? []).flatMap(({ season_number: number, episode_count: count }) => (
    Number.isSafeInteger(number) && number >= 0 && Number.isSafeInteger(count) && count >= 0
      ? [{ number, status: availableCount(episodeIds.get(number)?.size ?? 0, count), status4k: availableCount(episode4kIds.get(number)?.size ?? 0, count) }]
      : []
  )).sort((a, b) => a.number - b.number);
  const regularSeasons = seasons.filter((season) => season.number > 0);
  return {
    details, posterUrl, ratingKey, seasons,
    knownSeasons: (result.data.seasons ?? []).flatMap(({ season_number, episode_count }) =>
      Number.isSafeInteger(episode_count) && episode_count > 0 ? [season_number] : []),
    status: seriesStatus(regularSeasons.map((season) => season.status)),
    status4k: seriesStatus(regularSeasons.map((season) => season.status4k)),
  };
}

type CheckedTitle = Awaited<ReturnType<typeof checkCatalog>>;

function availability(checked: CheckedTitle, requests: QueueRequest[]): RequestAvailability {
  function project(status: RequestStatus, is4k: boolean, season?: number): RequestStatus {
    if (status === "available") return status;
    const active = requests.filter((request) => request.is4k === is4k && (season === undefined || request.seasons.includes(season)));
    if (active.some((request) => request.state === "approved")) return "processing";
    return active.some((request) => request.state === "pending") ? "pending" : status;
  }
  const seasons = checked.seasons.map((season) => ({
    number: season.number,
    status: project(season.status, false, season.number),
    status4k: project(season.status4k, true, season.number),
  }));
  const regularSeasons = seasons.filter(({ number }) => number > 0);
  const status = checked.status === "partially_available" ? checked.status
    : regularSeasons.length ? seriesStatus(regularSeasons.map((season) => season.status)) : project(checked.status, false);
  const status4k = checked.status4k === "partially_available" ? checked.status4k
    : regularSeasons.length ? seriesStatus(regularSeasons.map((season) => season.status4k)) : project(checked.status4k, true);
  return {
    status, status4k, ratingKey: checked.ratingKey,
    canRequest: seasons.length
      ? regularSeasons.some((season) => season.status === "unknown" || season.status === "partially_available")
      : status === "unknown",
    requests: requests.map(({ id, is4k, state }) => ({
      id, is4k, mine: true, status: state === "pending" || state === "approved" || state === "declined" ? state : "unknown",
    })),
    seasons,
  };
}

export async function getRequestAvailability(actor: RequestActor, target: RequestTarget, plex: Catalog) {
  const checked = await checkCatalog(plex, target);
  const requests = titleRequests(actor, target);
  return { ...availability(checked, requests), decisions: webDecisions(requests), details: checked.details };
}

export async function createNativeRequest(
  actor: RequestActor,
  body: CreateRequestBody,
  plex: Catalog,
  recheck: () => Promise<void> = async () => {},
) {
  const { type, tmdbId, seasons: requested, is4k = false } = body;
  if (type === "movie" && requested !== undefined) {
    throw new NativeError(400, "invalid_request", "Season selection is only available for series.");
  }
  const checked = await checkCatalog(plex, { type, tmdbId });
  const allSeasons = type === "tv" && (!requested || requested === "all");
  let seasons: number[] = [];
  if (type === "tv") {
    const selected = allSeasons ? checked.seasons.filter((season) => season.number > 0).map((season) => season.number) : requested as number[];
    if (!selected.length || selected.some((number) => !checked.seasons.some((season) => season.number === number))) {
      throw new NativeError(400, "invalid_request", "Choose seasons listed for this series.");
    }
    seasons = checked.seasons.filter((season) => selected.includes(season.number) && (is4k ? season.status4k : season.status) !== "available")
      .map(({ number }) => number);
    if (!seasons.length) throw new NativeError(409, "conflict", "The selected seasons are already available.");
  } else if ((is4k ? checked.status4k : checked.status) === "available") {
    throw new NativeError(409, "conflict", "This title is already available in the requested quality.");
  }
  await recheck();
  submitRequest(actor, { type, tmdbId, is4k, allSeasons, seasons, knownSeasons: checked.knownSeasons,
    title: checked.details.title, posterUrl: checked.posterUrl });
  const requests = titleRequests(actor, { type, tmdbId });
  return { ...availability(checked, requests), decisions: webDecisions(requests) };
}

function webDecisions(requests: QueueRequest[]) {
  return requests.map(({ id, is4k, state }) => ({ id, is4k, state: requestLabels[state] }));
}

export function nativeRequestInbox(actor: RequestActor, page: number, filter: string) {
  const result = listRequests(actor, page, filter);
  return {
    ...result,
    items: result.items.map((item): RequestSummary => ({
      id: item.id, type: item.type, tmdbId: item.tmdbId, is4k: item.is4k, title: item.title,
      posterUrl: imageUrl(item.posterUrl ?? undefined, 400, 600), ratingKey: null,
      status: requestLabels[item.state], createdAt: item.createdAt,
    })),
  };
}
