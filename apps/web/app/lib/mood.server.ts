import { getLibraryIndex } from "./library-index.server";
import { matchesMood, moodFilters } from "./mood";
import type { PlexClient } from "./plex/client.server";
import { orderedChildren, selectOnDeckEpisode, selectOnDeckSeason } from "./plex/episodes";
import { buildBackdropUrl, buildPosterUrl } from "./plex/images";
import type { PlexMediaItem } from "./plex/types";

const SHORTLIST_SIZE = 12;

function toMatch(item: PlexMediaItem) {
  return {
    ratingKey: item.ratingKey,
    title: item.title,
    type: item.type,
    year: item.year,
    detailsHref: `/app/media/${item.type}/${encodeURIComponent(item.ratingKey)}`,
    posterUrl: buildPosterUrl(item.thumb),
  };
}

function identity(item: PlexMediaItem) {
  return `${item.type}:${item.guid || item.ratingKey}`;
}

async function loadLibrary(client: PlexClient, token: string, filters: ReturnType<typeof moodFilters>) {
  const libraries = await client.getLibraries();
  if (!libraries.success) return null;
  const sections = libraries.data
    .filter(({ type }) => filters.type === "all" ? type === "movie" || type === "show" : type === filters.type)
    .map(({ key }) => key);
  const query = {
    year: filters.year,
    filter: filters.filter === "all" ? undefined : `${filters.filter}=1`,
  };

  if (!filters.genre) {
    const index = await getLibraryIndex(client, token, sections, query);
    return index.success ? index.data : null;
  }

  const indexes = await Promise.all(sections.map(async (section) => {
    // Plex genre keys are local to each section.
    const facet = await client.getLibraryFacet(section, "genre", query);
    if (!facet.success) return null;
    const genre = facet.data.find(({ title }) => title === filters.genre)?.key;
    if (!genre) return [];
    const index = await getLibraryIndex(client, token, [section], { ...query, genre });
    return index.success ? index.data : null;
  }));
  return indexes.some((index) => index === null) ? null : indexes.flatMap((index) => index ?? []);
}

async function loadPlayback(client: PlexClient, item: PlexMediaItem) {
  if (item.type === "movie") return item;

  const children = await client.getChildren(item.ratingKey);
  if (!children.success) return null;
  const season = selectOnDeckSeason(orderedChildren(children.data, "season"));
  if (!season) return null;
  const episodes = await client.getChildren(season.ratingKey);
  if (!episodes.success) return null;
  const ordered = orderedChildren(episodes.data, "episode");
  return selectOnDeckEpisode(ordered) ?? ordered[0];
}

export async function loadMood(client: PlexClient, token: string, params: URLSearchParams) {
  const filters = moodFilters(params);
  const response = { filters, picking: params.get("pick") === "1" };
  const catalog = await loadLibrary(client, token, filters);
  if (!catalog) {
    const matches: ReturnType<typeof toMatch>[] = [];
    return { ...response, matches, suggestion: null, error: "Could not load your Plex library. Try again." };
  }

  const matches = new Map<string, PlexMediaItem>();
  let previous: string | undefined;
  for (const item of catalog) {
    if (!item.ratingKey || (item.type !== "movie" && item.type !== "show")
        || (filters.type !== "all" && item.type !== filters.type)
        || !matchesMood(item, filters.mood)) continue;
    const key = identity(item);
    if (!matches.has(key)) matches.set(key, item);
    if (item.ratingKey === params.get("after")) previous = key;
  }
  const titles = [...matches.values()];
  const shortlist = [...titles]
    .sort((a, b) => (a.titleSort || a.title).localeCompare(b.titleSort || b.title))
    .slice(0, SHORTLIST_SIZE)
    .map(toMatch);
  const choices = titles.length > 1 && previous
    ? titles.filter((item) => identity(item) !== previous)
    : titles;
  const item = response.picking ? choices[Math.floor(Math.random() * choices.length)] : undefined;
  const playback = item ? await loadPlayback(client, item) : null;

  return {
    ...response,
    matches: shortlist,
    suggestion: item ? {
      ...toMatch(item),
      summary: item.summary,
      backdropUrl: buildBackdropUrl(item.art || item.thumb),
      playHref: playback ? `/app/watch/${encodeURIComponent(playback.ratingKey)}` : null,
      playLabel: playback?.viewOffset ? "Resume" : "Play",
    } : null,
    error: null,
  };
}
