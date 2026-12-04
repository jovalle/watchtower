import { LRUCache } from "lru-cache";
import { buildProxiedExternalImageUrl } from "~/lib/plex/images";
import type { TMDBClient, WatchOffer } from "./client.server";

const offers: WatchOffer[] = ["flatrate", "free", "ads", "rent", "buy"];

export interface RegionalOffers {
  region: string;
  link: string | null;
  providers: Array<{ id: number; name: string; offer: WatchOffer; logoUrl: string | null }>;
}

type OffersLookup = { tmdb: TMDBClient; type: "movie" | "show"; tmdbId: number; region: string };

const regionalOffers = new LRUCache<string, RegionalOffers, OffersLookup>({
  max: 500,
  ttl: 6 * 60 * 60 * 1000,
  fetchMethod: async (_key, _cached, { context: { tmdb, type, tmdbId, region } }) => {
    const result = await tmdb.getWatchProviders(type, tmdbId);
    if (!result.success || !result.data.results) return undefined;
    const regional = result.data.results[region];
    const providers = offers.flatMap((offer) =>
      (regional?.[offer] ?? []).filter((provider) => provider.provider_name?.trim())
        .sort((a, b) => a.display_priority - b.display_priority)
        .map((provider) => ({
          id: provider.provider_id,
          name: provider.provider_name.trim(),
          offer,
          logoUrl: provider.logo_path && /^\/[\w.-]+$/.test(provider.logo_path)
            ? buildProxiedExternalImageUrl(`https://image.tmdb.org/t/p/w92${provider.logo_path}`)
            : null,
        })),
    );
    const link = regional?.link?.startsWith("https://www.themoviedb.org/") ? regional.link : null;
    return { region, link, providers };
  },
});

export async function getRegionalOffers(tmdb: TMDBClient, type: "movie" | "show", tmdbId: number, region: string): Promise<RegionalOffers | null> {
  if (!Number.isSafeInteger(tmdbId) || tmdbId < 1 || !/^[A-Z]{2}$/.test(region)) return null;
  return await regionalOffers.fetch(`${type}:${tmdbId}:${region}`, { context: { tmdb, type, tmdbId, region } }) ?? null;
}

interface RegionalReleaseDates {
  theatrical: string[];
  digital: string[];
}

const movieReleases = new LRUCache<string, RegionalReleaseDates, Pick<OffersLookup, "tmdb" | "tmdbId" | "region">>({
  max: 500,
  ttl: 6 * 60 * 60 * 1000,
  fetchMethod: async (_key, _cached, { context: { tmdb, tmdbId, region } }) => {
    const result = await tmdb.getMovieReleaseDates(tmdbId);
    if (!result.success || !Array.isArray(result.data.results)) return undefined;
    const dates = result.data.results.find((entry) => entry.iso_3166_1 === region)?.release_dates ?? [];
    const theatrical = new Set<string>();
    const digital = new Set<string>();
    for (const { type, release_date } of dates) {
      if (!/^\d{4}-\d{2}-\d{2}T/.test(release_date) || !Number.isFinite(Date.parse(release_date))) continue;
      const date = release_date.slice(0, 10);
      if (type === 2 || type === 3) theatrical.add(date);
      if (type === 4) digital.add(date);
    }
    return { theatrical: [...theatrical].sort(), digital: [...digital].sort() };
  },
});

export async function getRegionalMovieReleaseDates(tmdb: TMDBClient, tmdbId: number, region: string): Promise<RegionalReleaseDates | null> {
  if (!Number.isSafeInteger(tmdbId) || tmdbId < 1 || !/^[A-Z]{2}$/.test(region)) return null;
  return await movieReleases.fetch(`${tmdbId}:${region}`, { context: { tmdb, tmdbId, region } }) ?? null;
}
