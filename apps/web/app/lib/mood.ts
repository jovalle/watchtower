import type { PlexMediaItem } from "./plex/types";

export const MOOD_PATH = "/app/watch/mood";

export const MOODS = {
  "feel-good": {
    label: "Feel-Good",
    description: "Lighthearted comedies, family adventures, and stories with heart.",
    genres: ["comedy", "family", "animation"],
    summary: /\b(lighthearted|feel[ -]good|heartwarming|uplifting|good[ -]natured|laughs)\b/i,
  },
  "mind-benders": {
    label: "Mind-Benders",
    description: "Science fiction, mysteries, and stories that play with reality.",
    genres: ["science fiction", "sci-fi", "mystery"],
    summary: /\b(time loop|alternate reality|parallel (?:world|universe)|dystopian|psychological puzzle|memory loss)\b/i,
  },
  "crime-thriller": {
    label: "Crime & Thriller",
    description: "Detective stories, heists, and suspense.",
    genres: ["crime", "thriller"],
    summary: /\b(detective|murder|heist|mafia|undercover|serial killer|crime syndicate)\b/i,
  },
} as const;

type Mood = keyof typeof MOODS;

export function moodFilters(params: URLSearchParams) {
  const mood = Object.keys(MOODS).find((key) => key === params.get("mood")) as Mood | undefined;
  const type = params.get("type");
  const filter = params.get("filter");
  const year = Number(params.get("year"));
  return {
    mood: mood ?? "feel-good",
    type: type === "movie" || type === "show" ? type : "all",
    filter: filter === "unwatched" || filter === "inProgress" ? filter : "all",
    genre: params.get("genre")?.trim().slice(0, 128) || "",
    year: Number.isInteger(year) && year > 0 && year <= 9999 ? year : undefined,
  } as const;
}

type MoodFilters = ReturnType<typeof moodFilters>;

export function moodHref(filters: Partial<MoodFilters> & { pick?: boolean; after?: string } = {}) {
  const { mood, type, filter, genre, year, pick, after } = filters;
  const params = new URLSearchParams();
  if (mood) params.set("mood", mood);
  if (type && type !== "all") params.set("type", type);
  if (filter && filter !== "all") params.set("filter", filter);
  if (genre) params.set("genre", genre);
  if (year) params.set("year", String(year));
  if (pick) params.set("pick", "1");
  if (pick && after) params.set("after", after);
  return params.size ? `${MOOD_PATH}?${params}` : MOOD_PATH;
}

export function matchesMood(item: PlexMediaItem, mood: Mood) {
  const rule = MOODS[mood];
  return item.Genre?.some(({ tag }) => rule.genres.some((genre) => genre === tag.trim().toLowerCase()))
    || rule.summary.test(item.summary ?? "");
}
