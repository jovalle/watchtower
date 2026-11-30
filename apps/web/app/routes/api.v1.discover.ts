import type { LoaderFunctionArgs } from "@remix-run/node";
import { seerrMediaStatus, type SeerrTitle } from "~/lib/integrations/seerr.server";
import { imageUrl, nativePlexClient } from "~/lib/native/catalog.server";
import type { DiscoverItem, DiscoverResponse, DiscoverRow } from "~/lib/native/contract";
import { NativeError, nativeJson, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";
import { requireSeerrUser } from "~/lib/native/requests.server";
import { getUserSettings } from "~/lib/settings/storage.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";
import type { TMDBRecommendation, TMDBResult } from "~/lib/tmdb/types";

export { nativeMethodNotAllowed as action } from "~/lib/native/http.server";

const FEEDS = [
  { id: "trending", title: "Trending Now", feed: "trending" },
  { id: "movies", title: "Popular Movies", feed: "movies" },
  { id: "tv", title: "Popular Series", feed: "tv" },
  { id: "movies_upcoming", title: "Upcoming Movies", feed: "movies/upcoming" },
  { id: "tv_upcoming", title: "Upcoming Series", feed: "tv/upcoming" },
] as const;

function tmdbItems(entries: TMDBRecommendation[], plexLookup: Map<string, string>): DiscoverItem[] {
  return entries.slice(0, 20).map((entry) => ({
    tmdbId: entry.id,
    type: entry.type,
    title: entry.title || "Untitled",
    year: parseYear(entry.releaseDate),
    posterUrl: imageUrl(entry.posterUrl ?? undefined, 400, 600),
    backdropUrl: imageUrl(entry.backdropUrl ?? undefined, 1280, 720),
    summary: entry.overview?.trim() || null,
    status: "unknown",
    ratingKey: plexLookup.get(`${entry.type}:${entry.id}`) ?? null,
  }));
}

function currentSeason(now = new Date()) {
  const month = Math.floor(now.getUTCMonth() / 3) * 3;
  const year = now.getUTCFullYear();
  return {
    start: new Date(Date.UTC(year, month, 1)).toISOString().slice(0, 10),
    end: new Date(Date.UTC(year, month + 3, 0)).toISOString().slice(0, 10),
  };
}

function parseYear(date: string | undefined): number | null {
  if (!date || date.length < 4) return null;
  const year = Number(date.slice(0, 4));
  return Number.isSafeInteger(year) && year > 1800 ? year : null;
}

function mapSeerrTitle(item: SeerrTitle, plexLookup: Map<string, string>): DiscoverItem | null {
  if (item.mediaType !== "movie" && item.mediaType !== "tv") return null;
  const type = item.mediaType === "tv" ? "show" : "movie";
  const ratingKey = plexLookup.get(`${type}:${item.id}`) ?? null;
  const status = ratingKey && type === "movie" ? "available" : seerrMediaStatus(item.mediaInfo?.status);
  const posterSource = item.posterPath ? `https://image.tmdb.org/t/p/w500${item.posterPath}` : undefined;
  return {
    tmdbId: item.id,
    type,
    title: item.title || item.name || "Untitled",
    year: parseYear(item.releaseDate || item.firstAirDate),
    posterUrl: imageUrl(posterSource, 400, 600),
    backdropUrl: null,
    summary: item.overview?.trim() || null,
    status,
    ratingKey,
  };
}

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    const settings = await getUserSettings(Number(principal.userId));
    const expanded = new URL(request.url).searchParams.get("feeds") === "expanded";
    const showTrending = !expanded || settings?.preferences.showTrending !== false;
    if (settings?.preferences.discoveryDisabled) {
      const empty: DiscoverResponse = { rows: [], errors: [] };
      return nativeJson(empty, requestId);
    }

    const plex = nativePlexClient(principal);
    const plexLookup = new Map<string, string>();
    const rows: DiscoverRow[] = [];
    const errors: string[] = [];

    let seerr: Awaited<ReturnType<typeof requireSeerrUser>> | null = null;
    try {
      seerr = await requireSeerrUser(Number(principal.userId));
    } catch (error) {
      if (error instanceof NativeError && (error.code === "feature_unavailable" || error.code === "requests_not_linked")) {
        seerr = null;
      } else {
        throw error;
      }
    }

    const tmdb = expanded || !seerr ? createTMDBClient() : null;
    const tmdbFeeds: { id: string; title: string; result: Promise<TMDBResult<TMDBRecommendation[]>> }[] = [];
    if (tmdb && !seerr && showTrending) {
      tmdbFeeds.push({ ...FEEDS[0], result: tmdb.getTrending() });
    }
    if (tmdb && expanded) {
      const season = currentSeason();
      if (!seerr) tmdbFeeds.push(
        { id: "movies", title: "Popular Movies", result: tmdb.getBrowseList("movie", "popular") },
        { id: "tv", title: "Popular Series", result: tmdb.getBrowseList("tv", "popular") },
        { id: "movies_upcoming", title: "Upcoming Movies", result: tmdb.getBrowseList("movie", "upcoming") },
      );
      tmdbFeeds.push(
        { id: "in-theaters", title: "Now in Theaters", result: tmdb.getBrowseList("movie", "now_playing") },
        { id: "on-the-air", title: "Currently Airing", result: tmdb.getBrowseList("tv", "on_the_air") },
        { id: "season-movies", title: "Movies This Season", result: tmdb.getBrowseList("movie", "season", season) },
        { id: "season-series", title: "Series This Season", result: tmdb.getBrowseList("tv", "season", season) },
      );
    }
    const tmdbResults = Promise.all(tmdbFeeds.map(async ({ id, title, result }) => {
      try {
        const response = await result;
        return { id, title, entries: response.success ? response.data : null };
      } catch {
        return { id, title, entries: null };
      }
    }));

    if (seerr) {
      const feedResults = await Promise.all(
        FEEDS.filter((entry) => showTrending || entry.id !== "trending").map(async (entry) => {
          try {
            const page = await seerr!.client.discover(entry.feed, seerr!.userId);
            return { entry, results: page.results, error: null as string | null };
          } catch {
            return { entry, results: [] as SeerrTitle[], error: `Couldn't load ${entry.title.toLowerCase()}.` };
          }
        }),
      );

      // Resolve exact local ratingKeys for titles Seerr already knows are available or partially available.
      const lookupTargets = new Map<string, { type: "movie" | "show"; tmdbId: number }>();
      for (const feed of feedResults) {
        for (const item of feed.results) {
          if (item.mediaType !== "movie" && item.mediaType !== "tv") continue;
          const status = seerrMediaStatus(item.mediaInfo?.status);
          if (status === "available" || status === "partially_available") {
            const type = item.mediaType === "tv" ? "show" : "movie";
            lookupTargets.set(`${type}:${item.id}`, { type, tmdbId: item.id });
          }
        }
      }
      await Promise.all(
        [...lookupTargets.values()].slice(0, 40).map(async ({ type, tmdbId }) => {
          const match = await plex.findByTmdbId(type, tmdbId).catch(() => null);
          const ratingKey = match && match.success ? match.data[0]?.ratingKey : undefined;
          if (ratingKey) plexLookup.set(`${type}:${tmdbId}`, ratingKey);
        }),
      );

      for (const { entry, results, error } of feedResults) {
        if (error) errors.push(error);
        const items = results
          .map((item) => mapSeerrTitle(item, plexLookup))
          .filter((item): item is DiscoverItem => item !== null);
        if (items.length > 0) rows.push({ id: entry.id, title: entry.title, items });
      }
    } else if (!tmdb) {
      errors.push("Connect Seerr or TMDB in Settings to browse Discover.");
    }

    for (const { id, title, entries } of await tmdbResults) {
      if (entries === null) {
        errors.push(`Couldn't load ${title.toLowerCase()}.`);
      } else {
        const items = tmdbItems(entries, plexLookup);
        if (items.length) rows.push({ id, title, items });
      }
    }

    await recheckPrincipal(principal);
    const payload: DiscoverResponse = { rows, errors };
    return nativeJson(payload, requestId);
  });
}
