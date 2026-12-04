import type { PlexMetadata } from "./types";

export function plexExternalIds(metadata: Pick<PlexMetadata, "Guid" | "guid">) {
  const guids = [...(metadata.Guid?.map(({ id }) => id) ?? []), metadata.guid];
  const imdb = new Set<string>();
  const tmdb = new Set<number>();
  for (const guid of guids) {
    const imdbMatch = /^(?:com\.plexapp\.agents\.)?imdb:\/\/(tt\d{5,})(?:\?[^#]*)?$/.exec(guid);
    const tmdbMatch = /^(?:com\.plexapp\.agents\.)?tmdb:\/\/([1-9]\d*)(?:\?[^#]*)?$/.exec(guid);
    if (imdbMatch) imdb.add(imdbMatch[1]);
    if (tmdbMatch && Number.isSafeInteger(Number(tmdbMatch[1]))) tmdb.add(Number(tmdbMatch[1]));
  }
  return { imdb, tmdb };
}
