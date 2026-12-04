import { LRUCache } from "lru-cache";
import { getUserCacheKey } from "../plex/cache.server";
import { dedupeByGuid, type PlexClient } from "../plex/client.server";
import type { PlexMediaItem } from "../plex/types";

const totalsKinds = ["movies", "series", "episodes"] as const;
export type ViewingKind = typeof totalsKinds[number];
type Coverage = "complete" | "partial" | "unavailable";

interface Counts {
  count: number | null;
  watched: number | null;
  unwatched: number | null;
}

interface RecentItem {
  ratingKey: string;
  type: "movie" | "episode";
  title: string;
  seriesTitle: string | null;
  viewedAtMs: number;
}

interface ViewingStats {
  counts: Record<ViewingKind, Counts>;
  catalogCoverage: Coverage;
  recent: RecentItem[];
  recentCoverage: Coverage;
  watchTimeMs: null;
}

const plexTypes: Record<ViewingKind, number> = { movies: 1, series: 2, episodes: 4 };
const recentLimit = 10;
const cached = new LRUCache<string, ViewingStats>({ max: 256, ttl: 30_000 });

function coverage(known: number, all: number): Coverage {
  if (known === all) return "complete";
  return known ? "partial" : "unavailable";
}

function summary(totals: Counts[]): Counts {
  const count = totals.every((entry) => entry.count !== null)
    ? totals.reduce((total, entry) => total + (entry.count ?? 0), 0) : null;
  const unwatched = count !== null && totals.every((entry) => entry.unwatched !== null)
    ? totals.reduce((total, entry) => total + (entry.unwatched ?? 0), 0) : null;
  return { count, unwatched, watched: count !== null && unwatched !== null ? count - unwatched : null };
}

function isRecent(item: PlexMediaItem, expected: "movie" | "episode"): boolean {
  return item?.type === expected && /^\d+$/.test(item.ratingKey) && typeof item.title === "string" &&
    Number.isSafeInteger(item.lastViewedAt) && item.lastViewedAt! > 0 && item.lastViewedAt! <= 8_640_000_000_000;
}

async function readSection(client: PlexClient, key: string, kind: ViewingKind) {
  const filter = `type=${plexTypes[kind]}`;
  const recentType = kind === "series" ? null : kind === "movies" ? "movie" : "episode";
  const page = (query: { filter: string; limit: number; sort?: string }) =>
    /^\d+$/.test(key) ? client.getLibraryPage(key, { ...query, offset: 0 }).catch(() => null) : null;
  const [total, watchedPage, unwatchedPage, history] = await Promise.all([
    page({ filter, limit: 1 }),
    page({ filter: `${filter}&unwatched=0`, limit: 1 }),
    page({ filter: `${filter}&unwatched=1`, limit: 1 }),
    recentType ? page({ filter: `${filter}&lastViewedAt%3E%3E=0`, sort: "lastViewedAt:desc", limit: recentLimit }) : null,
  ]);
  const count = total?.success ? total.data.total : null;
  const statusKnown = count !== null && watchedPage?.success && unwatchedPage?.success &&
    watchedPage.data.total + unwatchedPage.data.total === count;
  const watched = statusKnown ? watchedPage.data.total : null;
  const unwatched = statusKnown ? unwatchedPage.data.total : null;
  const recent = history?.success && recentType && Array.isArray(history.data.items)
    ? history.data.items.filter((item) => isRecent(item, recentType)) : [];
  const covered = history?.success === true && recent.length === Math.min(recentLimit, history.data.total);
  return { kind, count, watched, unwatched, recent, expectsHistory: recentType !== null, covered };
}

function projectHistory(items: PlexMediaItem[]): RecentItem[] {
  return dedupeByGuid(items)
    .sort((a, b) => (b.lastViewedAt ?? 0) - (a.lastViewedAt ?? 0))
    .slice(0, recentLimit)
    .map((item) => ({
      ratingKey: item.ratingKey,
      type: item.type === "episode" ? "episode" : "movie",
      title: item.title,
      seriesTitle: item.type === "episode" ? item.grandparentTitle ?? null : null,
      viewedAtMs: (item.lastViewedAt ?? 0) * 1000,
    }));
}

export async function getViewingStats(
  client: PlexClient,
  scope: { machineId: string; userId: number; token: string },
  refresh: boolean,
): Promise<ViewingStats> {
  const key = getUserCacheKey(`viewing-${scope.machineId}-${scope.userId}`, scope.token);
  if (refresh) cached.delete(key);
  const current = cached.get(key);
  if (current) return current;

  const result = await client.getLibraries().catch(() => null);
  if (!result?.success || !Array.isArray(result.data)) {
    const unavailable = { count: null, watched: null, unwatched: null };
    return {
      counts: { movies: unavailable, series: unavailable, episodes: unavailable },
      catalogCoverage: "unavailable", recentCoverage: "unavailable", recent: [], watchTimeMs: null,
    };
  }

  const distinct = new Map(result.data
    .filter((library) => library?.type === "movie" || library?.type === "show")
    .map((library) => [String(library.key), library]));
  const groups = [...distinct.values()].flatMap(({ key: section, type }) =>
    (type === "movie" ? ["movies" as const] : ["series" as const, "episodes" as const]).map((kind) => ({
      section: String(section), kind,
    })),
  );
  const sections: Array<Awaited<ReturnType<typeof readSection>>> = [];
  for (let index = 0; index < groups.length; index += 4) {
    sections.push(...(await Promise.all(groups.slice(index, index + 4).map(({ section, kind }) => readSection(client, section, kind)))));
  }
  const counts = {
    movies: summary(sections.filter(({ kind }) => kind === "movies")),
    series: summary(sections.filter(({ kind }) => kind === "series")),
    episodes: summary(sections.filter(({ kind }) => kind === "episodes")),
  };
  const history = sections.filter(({ expectsHistory }) => expectsHistory);
  const catalogCoverage = coverage(sections.filter(({ count }) => count !== null).length, sections.length);
  const recent = projectHistory(history.flatMap((section) => section.recent));
  const knownHistory = history.filter(({ covered }) => covered).length;
  const recentCoverage = knownHistory === 0 && recent.length > 0 ? "partial" : coverage(knownHistory, history.length);
  const stats = { counts, catalogCoverage, recent, recentCoverage, watchTimeMs: null };
  if (catalogCoverage === "complete" && recentCoverage === "complete" &&
      totalsKinds.every((kind) => counts[kind].watched !== null)) {
    cached.set(key, stats);
  }
  return stats;
}
