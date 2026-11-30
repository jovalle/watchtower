import { useCallback, useEffect, useRef, useState } from "react";

export function PosterCarousel({
  movies,
}: {
  movies: Array<{ ratingKey: string; title: string; posterUrl: string }>;
}) {
  const scrollRef = useRef<HTMLDivElement>(null);
  const [canScrollLeft, setCanScrollLeft] = useState(false);
  const [canScrollRight, setCanScrollRight] = useState(false);

  const checkScroll = useCallback(() => {
    const el = scrollRef.current;
    if (!el) return;
    setCanScrollLeft(el.scrollLeft > 2);
    setCanScrollRight(el.scrollLeft < el.scrollWidth - el.clientWidth - 2);
  }, []);

  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    el.addEventListener("scroll", checkScroll, { passive: true });
    const observer = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(checkScroll);
    observer?.observe(el);
    const raf = requestAnimationFrame(checkScroll);
    return () => {
      observer?.disconnect();
      el.removeEventListener("scroll", checkScroll);
      cancelAnimationFrame(raf);
    };
  }, [checkScroll, movies.length]);

  const scrollBy = useCallback((dir: -1 | 1) => {
    const el = scrollRef.current;
    if (!el) return;
    el.scrollBy({ left: dir * 360 });
  }, []);

  if (movies.length === 0) {
    return (
      <div className="flex items-center justify-center h-40 text-sm text-amber-200/40 italic">
        No movies yet — be the first to add one
      </div>
    );
  }

  return (
    <div className="relative group/carousel">
      {/* Left arrow */}
      {canScrollLeft && (
        <button
          onClick={(e) => {
            e.preventDefault();
            scrollBy(-1);
          }}
          className="absolute left-0 top-1/2 -translate-y-1/2 z-10 h-11 w-11 flex items-center justify-center rounded-full bg-black/70 border border-amber-500/20 text-amber-300 opacity-100 transition-opacity hover:bg-black/90 hover:border-amber-500/40 shadow-lg"
          aria-label="Scroll Left"
        >
          <svg
            className="h-5 w-5"
            fill="none"
            viewBox="0 0 24 24"
            stroke="currentColor"
            strokeWidth={2}
          >
            <path
              strokeLinecap="round"
              strokeLinejoin="round"
              d="M15 19l-7-7 7-7"
            />
          </svg>
        </button>
      )}

      {/* Right arrow */}
      {canScrollRight && (
        <button
          onClick={(e) => {
            e.preventDefault();
            scrollBy(1);
          }}
          className="absolute right-0 top-1/2 -translate-y-1/2 z-10 h-11 w-11 flex items-center justify-center rounded-full bg-black/70 border border-amber-500/20 text-amber-300 opacity-100 transition-opacity hover:bg-black/90 hover:border-amber-500/40 shadow-lg"
          aria-label="Scroll Right"
        >
          <svg
            className="h-5 w-5"
            fill="none"
            viewBox="0 0 24 24"
            stroke="currentColor"
            strokeWidth={2}
          >
            <path
              strokeLinecap="round"
              strokeLinejoin="round"
              d="M9 5l7 7-7 7"
            />
          </svg>
        </button>
      )}

      {/* Edge fade indicators */}
      {canScrollLeft && (
        <div className="absolute left-0 top-0 bottom-0 w-8 bg-gradient-to-r from-background-primary to-transparent z-[5] pointer-events-none" />
      )}
      {canScrollRight && (
        <div className="absolute right-0 top-0 bottom-0 w-8 bg-gradient-to-l from-background-primary to-transparent z-[5] pointer-events-none" />
      )}

      <div
        ref={scrollRef}
        className="flex justify-start gap-3 overflow-x-auto scrollbar-hide py-2 px-1 motion-safe:scroll-smooth snap-x snap-mandatory"
      >
        {movies.map((m) => (
          <div key={m.ratingKey} className="shrink-0 snap-start first:ml-auto last:mr-auto">
            <div className="w-[120px] aspect-[2/3] rounded-md overflow-hidden bg-black/40 ring-1 ring-amber-400/10 shadow-lg shadow-black/40">
              {m.posterUrl ? (
                <img
                  src={m.posterUrl}
                  alt={m.title}
                  className="h-full w-full object-cover"
                  loading="lazy"
                />
              ) : (
                <div className="flex h-full items-center justify-center text-xs text-amber-200/50 p-2 text-center leading-tight">
                  {m.title}
                </div>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
