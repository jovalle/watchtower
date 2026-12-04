import { open } from "node:fs/promises";
import { isAbsolute } from "node:path";
import type { PlexMetadata } from "~/lib/plex/types";

export interface PopcornmeterScore {
  score: number;
  url: string;
}

type RatingType = "movie" | "show" | "season";
type Identity = { type: RatingType; tmdbId?: number; imdbId?: string; season?: number };
const maximumBytes = 1024 * 1024;
const maximumAge = 7 * 86_400_000;
const imdbIdPattern = /^tt\d{7,}$/;

export function plexRatingIdentity(type: RatingType, metadata: Pick<PlexMetadata, "Guid" | "guid">, season?: number): Identity | null {
  if (type === "season" && (season === undefined || !Number.isSafeInteger(season) || season < 0)) return null;
  const guids = [...(metadata.Guid?.map(({ id }) => id) ?? []), metadata.guid];
  const imdb = new Set<string>();
  const tmdb = new Set<number>();
  for (const guid of guids) {
    const imdbMatch = /^(?:com\.plexapp\.agents\.)?imdb:\/\/(tt\d{7,})(?:\?[^#]*)?$/.exec(guid);
    const tmdbMatch = /^(?:com\.plexapp\.agents\.)?tmdb:\/\/([1-9]\d*)(?:\?[^#]*)?$/.exec(guid);
    if (imdbMatch) imdb.add(imdbMatch[1]);
    if (tmdbMatch && Number.isSafeInteger(Number(tmdbMatch[1]))) tmdb.add(Number(tmdbMatch[1]));
  }
  if (imdb.size > 1 || tmdb.size > 1 || (!imdb.size && !tmdb.size)) return null;
  return { type, imdbId: [...imdb][0], tmdbId: [...tmdb][0], ...(type === "season" ? { season } : {}) };
}

function officialTitleUrl(value: unknown, { type, season }: Identity): string | null {
  if (typeof value !== "string" || value.length > 512) return null;
  try {
    const url = new URL(value);
    if (url.origin !== "https://www.rottentomatoes.com" || url.username || url.password || url.search || url.hash) return null;
    if (type === "movie") return /^\/m\/[a-z0-9_-]+$/i.test(url.pathname) ? url.href : null;
    if (type === "show") return /^\/tv\/[a-z0-9_-]+$/i.test(url.pathname) ? url.href : null;
    const match = /^\/tv\/[a-z0-9_-]+\/s(\d+)$/i.exec(url.pathname);
    return match && Number(match[1]) === season ? url.href : null;
  } catch {
    return null;
  }
}

function matchingScore(value: unknown, identity: Identity, now: number) {
  if (!value || typeof value !== "object") return [];
  const { type, tmdbId, imdbId, season, score, url, observedAt } = value as Record<string, unknown>;
  if (type !== identity.type || season !== identity.season) return [];
  if ((tmdbId !== undefined && (typeof tmdbId !== "number" || !Number.isSafeInteger(tmdbId) || tmdbId < 1))
    || (imdbId !== undefined && (typeof imdbId !== "string" || !imdbIdPattern.test(imdbId)))) return [];
  const sharesIdentity = (tmdbId !== undefined && tmdbId === identity.tmdbId) || (imdbId !== undefined && imdbId === identity.imdbId);
  if (!sharesIdentity) return [];
  if ((tmdbId !== undefined && identity.tmdbId !== undefined && tmdbId !== identity.tmdbId)
    || (imdbId !== undefined && identity.imdbId !== undefined && imdbId !== identity.imdbId)) return [null];
  const link = officialTitleUrl(url, identity);
  if (typeof score !== "number" || !Number.isInteger(score) || score < 0 || score > 100 || !link || typeof observedAt !== "string") return [null];
  const timestamp = Date.parse(observedAt);
  if (!Number.isFinite(timestamp) || timestamp > now || now - timestamp > maximumAge) return [null];
  if (new Date(timestamp).toISOString() !== observedAt.replace(/(:\d{2})Z$/, "$1.000Z")) return [null];
  return [{ score, url: link }];
}

export async function getVerifiedPopcornmeter(identity: Identity | null, now = Date.now()): Promise<PopcornmeterScore | null> {
  const path = process.env.WATCHTOWER_POPCORNMETER_FILE;
  if (!identity || !path || !isAbsolute(path)) return null;
  try {
    const file = await open(path, "r");
    try {
      const stat = await file.stat();
      if (!stat.isFile() || stat.size > maximumBytes) return null;
      const buffer = Buffer.alloc(stat.size);
      for (let offset = 0; offset < buffer.length;) {
        const { bytesRead } = await file.read(buffer, offset, buffer.length - offset, offset);
        if (bytesRead === 0) return null;
        offset += bytesRead;
      }
      const feed = JSON.parse(buffer.toString("utf8"));
      if (feed?.version !== 1 || feed.source !== "rottentomatoes" || !Array.isArray(feed.scores)) return null;
      const matches = feed.scores.flatMap((entry: unknown) => matchingScore(entry, identity, now));
      return matches.length === 1 ? matches[0] : null;
    } finally {
      await file.close();
    }
  } catch {
    return null;
  }
}
