import type { TMDBClient } from "./client.server";
import { getRegionalOffers, type RegionalOffers } from "./offers.server";
import type { TMDBRecommendation } from "./types";

export type ReleaseView = "all" | "upcoming" | "theaters" | "streaming";
type ReleaseKind = "theatrical" | "digital" | "premiere" | "streaming" | "search";

export interface ReleaseCard {
  title: TMDBRecommendation;
  kind: ReleaseKind;
  date: string | null;
  days: number | null;
  availability?: RegionalOffers | null;
}

const dayMs = 86_400_000;
const cardLimit = 16;

function dateAfter(now: Date, days: number) {
  return new Date(now.getTime() + days * dayMs).toISOString().slice(0, 10);
}

function card(title: TMDBRecommendation, kind: ReleaseKind, today: string): ReleaseCard {
  const parsed = Date.parse(title.releaseDate);
  const date = kind !== "search" && kind !== "streaming" &&
    /^\d{4}-\d{2}-\d{2}$/.test(title.releaseDate) && Number.isFinite(parsed) ? title.releaseDate : null;
  return { title, kind, date, days: date ? (parsed - Date.parse(today)) / dayMs : null };
}

function fairSample<T>(feeds: T[][], limit: number) {
  return Array.from({ length: limit }, (_, index) => feeds.flatMap((feed) =>
    feed[index] === undefined ? [] : [feed[index]],
  )).flat();
}

export async function loadReleases(tmdb: TMDBClient, view: ReleaseView, region: string, query: string, now = new Date()) {
  const today = dateAfter(now, 0);
  const tomorrow = dateAfter(now, 1);
  const upcoming = dateAfter(now, 60);
  const recent = dateAfter(now, -28);
  const movieWindow = (gte: string, lte: string, type: string) => ({
    region, "release_date.gte": gte, "release_date.lte": lte, with_release_type: type,
  });
  const streaming = { watch_region: region, with_watch_monetization_types: "flatrate|free|ads|rent|buy" };
  type Feed = { kind: ReleaseKind; request: ReturnType<TMDBClient["getDiscoverTitles"]>; window?: [string, string] };
  const feeds: Feed[] = [];
  if (query) {
    feeds.push({ kind: "search", request: tmdb.searchMulti(query) });
  } else {
    if (view === "all" || view === "upcoming") {
      feeds.push(
        { kind: "theatrical", window: [tomorrow, upcoming], request: tmdb.getDiscoverTitles("movie", movieWindow(tomorrow, upcoming, "3|2")) },
        { kind: "digital", window: [tomorrow, upcoming], request: tmdb.getDiscoverTitles("movie", movieWindow(tomorrow, upcoming, "4")) },
        { kind: "premiere", window: [tomorrow, upcoming], request: tmdb.getDiscoverTitles("tv", { "first_air_date.gte": tomorrow, "first_air_date.lte": upcoming }) },
      );
    }
    if (view === "all" || view === "theaters") {
      feeds.push({ kind: "theatrical", window: [recent, today], request: tmdb.getDiscoverTitles("movie", movieWindow(recent, today, "3|2")) });
    }
    if (view === "all" || view === "streaming") {
      feeds.push(
        { kind: "streaming", request: tmdb.getDiscoverTitles("movie", streaming) },
        { kind: "streaming", request: tmdb.getDiscoverTitles("tv", streaming) },
      );
    }
  }
  let unavailable = false;
  const cards = await Promise.all(feeds.map(async (feed) => {
    const result = await feed.request;
    if (!result.success) {
      unavailable = true;
      return [];
    }
    return result.data.map((title) => card(title, feed.kind, today)).filter(({ date }) =>
      !date || !feed.window || (date >= feed.window[0] && date <= feed.window[1]),
    );
  }));
  const sorted = view === "upcoming" && !query
    ? cards.flat().sort((a, b) => (a.days ?? Infinity) - (b.days ?? Infinity))
    : fairSample(cards, cardLimit);
  const unique = new Map<string, ReleaseCard>();
  for (const item of sorted) {
    const key = `${item.title.type}:${item.title.id}`;
    if (!unique.has(key)) unique.set(key, item);
    if (unique.size >= cardLimit) break;
  }
  const items = [...unique.values()];
  const eligible = items.filter(({ kind }) => kind === "streaming" || kind === "search");
  for (let index = 0; index < eligible.length; index += 4) {
    await Promise.all(eligible.slice(index, index + 4).map(async (item) => {
      item.availability = await getRegionalOffers(tmdb, item.title.type, item.title.id, region);
      if (!item.availability) unavailable = true;
    }));
  }
  return {
    items: items.filter((item) => item.kind !== "streaming" || item.availability?.providers.length),
    unavailable,
  };
}
