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

export function SourceRatings({ ratings }: { ratings: ExternalScores | null }) {
  const { imdb, critic } = sourceScores(ratings);
  return <>
    {imdb !== null && <span role="img" aria-label={`IMDb ${imdb.toFixed(1)} out of 10`}
      className="inline-flex items-center gap-1.5 rounded border border-amber-300/30 bg-black/50 px-2 py-0.5 text-xs font-semibold text-white">
      <span className="rounded-sm bg-amber-300 px-1 text-black">IMDb</span> {imdb.toFixed(1)}/10
    </span>}
    {critic !== null && <span role="img" aria-label={`Tomatometer ${critic}%`}
      className="inline-flex items-center gap-1.5 rounded border border-white/20 bg-black/50 px-2 py-0.5 text-xs font-semibold text-white">
      <span className="text-foreground-secondary">Tomatometer</span> <span>{critic}%</span>
    </span>}
  </>;
}
