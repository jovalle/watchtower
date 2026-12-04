export type FranchiseOrder = "chronological" | "release";

export interface FranchiseFilm {
  tmdbId: number;
  title: string;
  releaseDate: string | null;
  posterUrl: string | null;
  ratingKey: string | null;
  watched: boolean;
  detailsHref: string;
  playHref: string | null;
}

export interface Franchise {
  key: string;
  name: string;
  backdropUrl: string | null;
  chronological: boolean;
  films: FranchiseFilm[];
  inLibrary: number;
  watched: number;
}

export interface FranchiseCard extends Pick<Franchise, "key" | "name" | "backdropUrl" | "inLibrary"> {
  total: number;
}

export function franchiseHref(key: string) {
  return `/app/franchises/${encodeURIComponent(key)}`;
}

export function franchiseTimeline(franchise: Franchise, order: FranchiseOrder = "chronological") {
  if (franchise.chronological && order === "chronological") return franchise.films;
  return [...franchise.films].sort((left, right) =>
    (left.releaseDate ?? "\uffff").localeCompare(right.releaseDate ?? "\uffff")
      || left.title.localeCompare(right.title)
      || left.tmdbId - right.tmdbId
  );
}

export function nextUnwatched(franchise: Franchise, order?: FranchiseOrder) {
  return franchiseTimeline(franchise, order).find((film) => film.playHref && !film.watched) ?? null;
}
