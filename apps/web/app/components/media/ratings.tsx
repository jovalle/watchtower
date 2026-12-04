import type { PopcornmeterScore } from "~/lib/ratings/popcorn.server";

interface ExternalScores {
  imdb?: { rating: string };
  rottenTomatoes?: { rating: string };
}

function score(value: string | undefined, max: number, percentage = false) {
  if (!value || !(percentage ? /^\d+(?:\.\d+)?%$/ : /^\d+(?:\.\d+)?$/).test(value)) return null;
  const number = Number.parseFloat(value);
  return number <= max ? number : null;
}

export function sourceScores(ratings: ExternalScores | null) {
  return {
    imdb: score(ratings?.imdb?.rating, 10),
    critic: score(ratings?.rottenTomatoes?.rating, 100, true),
  };
}

export function SourceRatings({ ratings, popcornmeter }: { ratings: ExternalScores | null; popcornmeter?: PopcornmeterScore | null }) {
  const { imdb, critic } = sourceScores(ratings);
  return <>
    {imdb !== null && <span role="img" aria-label={`IMDb ${imdb.toFixed(1)} out of 10`}
      className="inline-flex items-center gap-1.5 rounded border border-amber-300/30 bg-black/50 px-2 py-0.5 text-xs font-semibold text-white">
      <span className="rounded-sm bg-amber-300 px-1 text-black">IMDb</span> {imdb.toFixed(1)}/10
    </span>}
    {critic !== null && <span role="img" aria-label={`Tomatometer ${critic}%`}
      className="inline-flex items-center gap-1.5 rounded border border-white/20 bg-black/50 px-2 py-0.5 text-xs font-semibold text-white">
      <span aria-hidden="true">🍅</span><span className="text-foreground-secondary">Tomatometer</span> <span>{critic}%</span>
    </span>}
    {popcornmeter && <a href={popcornmeter.url} target="_blank" rel="noopener noreferrer"
      aria-label={`Popcornmeter ${popcornmeter.score}% on Rotten Tomatoes`}
      className="inline-flex items-center gap-1.5 rounded border border-white/20 bg-black/50 px-2 py-0.5 text-xs font-semibold text-white underline-offset-2 hover:underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2">
      <span aria-hidden="true">🍿</span><span className="text-foreground-secondary">Popcornmeter</span> <span>{popcornmeter.score}%</span>
    </a>}
  </>;
}
