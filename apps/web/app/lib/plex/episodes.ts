import type { PlexMediaItem } from "./types";

export function orderedChildren(items: PlexMediaItem[], type: "season" | "episode") {
  return items.filter((item) => item.type === type)
    .sort((left, right) => (left.index ?? 0) - (right.index ?? 0));
}

export function selectOnDeckSeason(seasons: PlexMediaItem[]) {
  const regularSeasons = seasons.filter((season) => (season.index ?? 0) >= 1);
  return regularSeasons.find((season) => (season.leafCount ?? 0) > (season.viewedLeafCount ?? 0))
    ?? regularSeasons.at(-1)
    ?? seasons[0];
}

export function selectOnDeckEpisode(episodes: PlexMediaItem[]) {
  return episodes.find((episode) => (episode.viewOffset ?? 0) > 0)
    ?? episodes.find((episode) => (episode.viewCount ?? 0) === 0);
}
