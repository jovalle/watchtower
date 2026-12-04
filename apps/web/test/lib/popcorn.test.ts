import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { getVerifiedPopcornmeter, plexRatingIdentity } from "~/lib/ratings/popcorn.server";

const observedAt = "2026-11-30T17:00:00Z";
const now = Date.parse("2026-12-04T17:00:00Z");
const movie = { type: "movie", tmdbId: 12, imdbId: "tt1234567", score: 0, url: "https://www.rottentomatoes.com/m/a_movie", observedAt };
const show = { type: "show", tmdbId: 12, score: 59, url: "https://www.rottentomatoes.com/tv/a_show", observedAt };
const season = { ...show, type: "season", season: 2, score: 83, url: "https://www.rottentomatoes.com/tv/a_show/s02" };
let dir: string;
let file: string;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "watchtower-popcorn-"));
  file = join(dir, "scores.json");
  vi.stubEnv("WATCHTOWER_POPCORNMETER_FILE", file);
});

afterEach(() => {
  vi.unstubAllEnvs();
  rmSync(dir, { recursive: true, force: true });
});

function scores(entries: unknown[]) {
  writeFileSync(file, JSON.stringify({ version: 1, source: "rottentomatoes", scores: entries }));
}

it("preserves zero and keeps movie, show, and individual season scores independent", async () => {
  scores([movie, show, season]);
  expect(await getVerifiedPopcornmeter({ type: "movie", imdbId: "tt1234567" }, now)).toEqual({ score: 0, url: movie.url });
  expect(await getVerifiedPopcornmeter({ type: "show", tmdbId: 12 }, now)).toEqual({ score: 59, url: show.url });
  expect(await getVerifiedPopcornmeter({ type: "season", tmdbId: 12, season: 2 }, now)).toEqual({ score: 83, url: season.url });
  expect(await getVerifiedPopcornmeter({ type: "season", tmdbId: 12, season: 1 }, now)).toBeNull();
});

it("omits absent, stale, unverified, conflicting, duplicated and wrong-scope scores", async () => {
  const id = { type: "movie", tmdbId: 12, imdbId: "tt1234567" } as const;
  expect(await getVerifiedPopcornmeter(id, now)).toBeNull();
  scores([movie]);
  expect(await getVerifiedPopcornmeter(id, now + 4 * 86_400_000)).toBeNull();
  expect(await getVerifiedPopcornmeter(id, now - 5 * 86_400_000)).toBeNull();
  expect(await getVerifiedPopcornmeter({ ...id, imdbId: "tt7654321" }, now)).toBeNull();
  scores([movie, { ...movie, score: 20 }]);
  expect(await getVerifiedPopcornmeter(id, now)).toBeNull();
  scores([{ ...movie, score: 101 }, { ...season, url: show.url }, { ...show, url: "https://www.rottentomatoes.com.example/tv/a_show" }]);
  expect(await getVerifiedPopcornmeter(id, now)).toBeNull();
  expect(await getVerifiedPopcornmeter({ type: "season", tmdbId: 12, season: 2 }, now)).toBeNull();
  expect(await getVerifiedPopcornmeter({ type: "show", tmdbId: 12 }, now)).toBeNull();
  writeFileSync(file, "{");
  expect(await getVerifiedPopcornmeter(id, now)).toBeNull();
});

it("takes season identity only from its Plex show and rejects ambiguous provider IDs", () => {
  const metadata = { guid: "com.plexapp.agents.imdb://tt1234567?lang=en", Guid: [{ id: "tmdb://12" }] };
  expect(plexRatingIdentity("season", metadata, 2)).toEqual({ type: "season", imdbId: "tt1234567", tmdbId: 12, season: 2 });
  expect(plexRatingIdentity("season", metadata)).toBeNull();
  expect(plexRatingIdentity("movie", { ...metadata, Guid: [...metadata.Guid, { id: "tmdb://13" }] })).toBeNull();
  expect(plexRatingIdentity("show", { guid: "malformed://imdb://tt1234567" })).toBeNull();
});
