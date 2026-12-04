import type { PlexClient } from "./plex/client.server";
import type { PlexMetadata } from "./plex/types";
import type { TMDBRecommendation } from "./tmdb/types";
import { getCache, setCache } from "./plex/cache.server";
import { buildPosterUrl, buildProxiedExternalImageUrl } from "./plex/images";
import { createTMDBClient, type TMDBClient } from "./tmdb/client.server";

export function splitContinueWatching<
  T extends {
    type: string;
    viewOffset?: number | null;
    viewCount?: number | null;
  },
>(items: T[]): { continuing: T[]; nextEpisodes: T[] } {
  return {
    continuing: items.filter((item) => Boolean(item.viewOffset)),
    nextEpisodes: items.filter(
      (item) =>
        item.type === "episode" && !item.viewOffset && !item.viewCount,
    ),
  };
}

export async function resolveTrendingLibraryMatches(
  client: PlexClient,
  trending: TMDBRecommendation[],
): Promise<
  Array<{ recommendation: TMDBRecommendation; match: PlexMetadata | null }>
> {
  return Promise.all(
    trending.map(async (recommendation) => {
      const matches = await client.findByTmdbId(
        recommendation.type,
        recommendation.id,
      );
      return {
        recommendation,
        match: matches.success ? (matches.data[0] ?? null) : null,
      };
    }),
  );
}

export interface TrendingMovie {
  ratingKey: string;
  title: string;
  year?: string;
  posterUrl: string;
  viewCount?: number;
  viewOffset?: number;
}

export async function loadTrendingMovies(
  client: PlexClient,
  tmdb: Pick<TMDBClient, "getTrending"> | null = createTMDBClient(),
): Promise<TrendingMovie[]> {
  if (!tmdb) return [];
  // Cache only the public feed. Plex visibility and resume state belong to the requesting viewer.
  const cacheKey = "home-weekly-movie-feed";
  const cached = await getCache<TMDBRecommendation[]>(cacheKey);
  let feed = cached?.isStale === false ? cached.data : undefined;
  if (!feed) {
    const result = await tmdb.getTrending();
    if (!result.success) return [];
    feed = result.data;
    await setCache(cacheKey, feed);
  }

  const movies = new Map<number, TMDBRecommendation>();
  for (const item of feed) {
    if (item.type === "movie" && Number.isSafeInteger(item.id) && item.id > 0 && !movies.has(item.id)) {
      movies.set(item.id, item);
    }
  }
  const matches = await resolveTrendingLibraryMatches(client, [...movies.values()]);
  const items: TrendingMovie[] = [];
  const seen = new Set<string>();
  for (const { recommendation, match } of matches) {
    if (match?.type !== "movie" || !match.ratingKey || seen.has(match.ratingKey)) continue;
    seen.add(match.ratingKey);
    items.push({
      ratingKey: match.ratingKey,
      title: match.title,
      year: match.year?.toString() || recommendation.releaseDate?.slice(0, 4),
      posterUrl: buildPosterUrl(match.thumb) || buildProxiedExternalImageUrl(recommendation.posterUrl) || "",
      viewCount: match.viewCount,
      viewOffset: match.viewOffset,
    });
    if (items.length === 10) break;
  }
  return items;
}

/** Plex history and similar titles are requested with this viewer's server token. */
export async function personalRecommendations(client: PlexClient) {
  const viewed = await client.getRecentlyViewed({ limit: 1 });
  if (!viewed.success || !viewed.data.items.length) return null;
  const seed = viewed.data.items[0];
  const detail = await client.getMetadata(seed.ratingKey);
  if (!detail.success) return null;
  const keys = [...new Set((detail.data.Similar ?? []).flatMap((item) => item.ratingKey ? [item.ratingKey] : item.id ? [String(item.id)] : []))].slice(0, 8);
  const matches = await Promise.all(keys.map((key) => client.getMetadata(key)));
  const items = matches.flatMap((result) => result.success && ["movie", "show"].includes(result.data.type) && !result.data.viewCount && !result.data.viewedLeafCount && !result.data.viewOffset && result.data.ratingKey !== seed.ratingKey ? [result.data] : []);
  return items.length ? { title: `Because You Watched ${seed.title}`, items } : null;
}
