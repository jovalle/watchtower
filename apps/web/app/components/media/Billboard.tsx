import { useEffect, useState, type ReactNode } from "react";
import { Container } from "~/components/layout/Container";
import { Play, Info, ChevronLeft, ChevronRight, Shuffle } from "lucide-react";
import { Typography, Button } from "~/components/ui";

interface BillboardProps {
  backdropUrl: string;
  title: string;
  description?: string;
  year?: string;
  rating?: string;
  duration?: string;
  logoUrl?: string;
  onPlay?: () => void;
  onMoreInfo?: () => void;
  onSurprise?: () => void;
  actions?: ReactNode;
  /** Handler when mouse enters billboard (for pausing transitions) */
  onMouseEnter?: () => void;
  /** Handler when mouse leaves billboard (for resuming transitions) */
  onMouseLeave?: () => void;
  onFocusChange?: (focused: boolean) => void;
  /** Optional carousel navigation props */
  slideCount?: number;
  activeIndex?: number;
  slideTitles?: string[];
  onSelectSlide?: (index: number) => void;
  onPreviousSlide?: () => void;
  onNextSlide?: () => void;
}

export function Billboard({
  backdropUrl,
  title,
  description,
  year,
  rating,
  duration,
  logoUrl,
  onPlay,
  onMoreInfo,
  onSurprise,
  actions,
  onMouseEnter,
  onMouseLeave,
  onFocusChange,
  slideCount = 1,
  activeIndex = 0,
  slideTitles,
  onSelectSlide,
  onPreviousSlide,
  onNextSlide,
}: BillboardProps) {
  const hasMetadata = year || rating || duration;
  const hasCarousel = slideCount > 1;

  const [backdrops, setBackdrops] = useState({ current: backdropUrl, previous: "" });
  const displayedBackdrop = backdrops.current;
  useEffect(() => {
    if (!backdropUrl || backdropUrl === displayedBackdrop) return;
    const image = new Image();
    image.onload = () => setBackdrops({
      current: backdropUrl,
      previous: window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ? "" : displayedBackdrop,
    });
    image.src = backdropUrl;
    return () => { image.onload = null; };
  }, [backdropUrl, displayedBackdrop]);

  return (
    <div
      className="relative flex min-h-[max(34rem,min(74svh,820px))] w-full flex-col justify-end overflow-hidden"
      onFocus={(event) => {
        if (event.target instanceof HTMLElement && event.target.tabIndex >= 0) onFocusChange?.(true);
      }}
      onBlur={(event) => {
        const next = event.relatedTarget;
        if (!(next instanceof HTMLElement) || !event.currentTarget.contains(next) || next.tabIndex < 0) {
          onFocusChange?.(false);
        }
      }}
      onMouseEnter={onMouseEnter}
      onMouseLeave={onMouseLeave}
    >
      {/* Previous backdrop (underneath during crossfade) */}
      {backdrops.previous && (
        <div className="absolute inset-0">
          <img
            src={backdrops.previous}
            alt=""
            className="h-full w-full object-cover object-center"
          />
        </div>
      )}

      {/* Active backdrop with smooth opacity crossfade */}
      {backdrops.current && (
        <img key={backdrops.current} src={backdrops.current} alt=""
          onAnimationEnd={() => setBackdrops((value) => ({ ...value, previous: "" }))}
          className={`absolute inset-0 h-full w-full object-cover object-center ${backdrops.previous ? "motion-safe:animate-[billboard-reveal_800ms_ease-out]" : ""}`} />
      )}

      {/* Gradient overlays for cinematic effect */}
      {/* Overall darkening */}
      <div className="absolute inset-0 bg-black/25" />
      {/* Top header legibility vignette */}
      <div className="absolute inset-x-0 top-0 h-32 bg-gradient-to-b from-black/70 via-black/30 to-transparent" />
      {/* Left vignette for text readability */}
      <div className="absolute inset-0 bg-gradient-to-r from-background-primary/85 via-background-primary/25 to-transparent" />
      {/* Bottom fade to background */}
      <div className="absolute inset-0 bg-gradient-to-t from-background-primary via-background-primary/45 to-transparent" />

      {/* Content container - offset below fixed header and above overlapping media rows */}
      <div className="z-10 w-full pb-20 pt-[calc(var(--app-header-offset)+1.5rem)] sm:pb-24">
        <Container size="wide">
          <div className="flex flex-col gap-6 lg:flex-row lg:items-end lg:justify-between">
            <div className="max-w-xl">
              <div key={title} className="motion-safe:animate-[billboard-reveal_500ms_ease-out]">
                {/* Logo or title (fixed min-height prevents slide transitions from shifting metadata/CTAs) */}
                <div className="mb-3 flex min-h-[3.5rem] items-end sm:mb-4 sm:min-h-[4.5rem]">
                  <Typography variant="hero" className="line-clamp-2 break-words">
                    {logoUrl ? (
                      <img
                        src={logoUrl}
                        alt={title}
                        className="max-h-24 w-auto max-w-[min(100%,380px)] object-contain object-left sm:max-h-32"
                      />
                    ) : (
                      title
                    )}
                  </Typography>
                </div>

                {/* Metadata row (always reserves uniform height) */}
                <div className="mb-3 flex min-h-[1.75rem] flex-wrap items-center gap-3 sm:mb-4">
                  {hasMetadata && (
                    <>
                      {year && (
                        <Typography variant="caption" as="span">
                          {year}
                        </Typography>
                      )}
                      {rating && (
                        <span className="rounded bg-white/10 px-2 py-0.5 text-sm text-foreground-secondary">
                          {rating}
                        </span>
                      )}
                      {duration && (
                        <Typography variant="caption" as="span">
                          {duration}
                        </Typography>
                      )}
                    </>
                  )}
                </div>

                {/* Description (fixed min-height keeps CTAs anchored across slides) */}
                <Typography
                  variant="body"
                  className="mb-5 min-h-[3rem] line-clamp-2 sm:mb-6 sm:min-h-[4.5rem] sm:line-clamp-3"
                >
                  {description ?? ""}
                </Typography>
              </div>

              {/* Action buttons */}
              <div className="flex flex-wrap items-center gap-3">
                {actions ?? (
                  <>
                    <Button type="button" variant="primary" size="lg" onClick={onPlay}>
                      <Play className="mr-2 h-5 w-5 fill-current" />
                      Play
                    </Button>
                    <Button type="button" variant="secondary-light" size="lg" onClick={onMoreInfo}>
                      <Info className="mr-2 h-5 w-5" />
                      More Info
                    </Button>
                    {onSurprise && (
                      <Button type="button" variant="secondary" size="lg" onClick={onSurprise}>
                        <Shuffle aria-hidden="true" className="mr-2 h-5 w-5" />
                        Surprise Me
                      </Button>
                    )}
                  </>
                )}
              </div>
            </div>

            {/* Carousel Controls: Prev/Next + Pagination Pills */}
            {hasCarousel && (
              <div className="flex flex-wrap items-center justify-between gap-3 lg:justify-end">
                <div
                  role="group"
                  aria-label="Featured Slides"
                  className="flex flex-wrap items-center gap-1"
                >
                  {Array.from({ length: slideCount }, (_, index) => {
                    const isActive = index === activeIndex;
                    const slideTitle = slideTitles?.[index];
                    return (
                      <button
                        key={index}
                        type="button"
                        onClick={() => onSelectSlide?.(index)}
                        aria-label={
                          slideTitle
                            ? `Show Featured Title ${index + 1}: ${slideTitle}`
                            : `Show Featured Title ${index + 1}`
                        }
                        aria-pressed={isActive}
                        className="flex min-h-11 items-center justify-center px-1.5 focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary"
                      >
                        <span
                          aria-hidden="true"
                          className={`block h-1.5 rounded-full transition-all duration-300 ${
                            isActive
                              ? "w-7 bg-accent-primary"
                              : "w-2 bg-white/40 hover:bg-white/70"
                          }`}
                        />
                      </button>
                    );
                  })}
                </div>
                <div className="flex shrink-0 items-center gap-2 lg:pointer-events-none lg:absolute lg:inset-x-4 lg:top-1/2 lg:-translate-y-1/2 lg:justify-between">
                  <button
                    type="button"
                    onClick={onPreviousSlide}
                    aria-label="Previous Featured Title"
                    className="pointer-events-auto flex h-11 w-11 items-center justify-center rounded-full border border-white/20 bg-black/45 text-white/90 backdrop-blur-sm transition-colors hover:border-white/35 hover:bg-black/70 hover:text-white"
                  >
                    <ChevronLeft className="h-5 w-5" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={onNextSlide}
                    aria-label="Next Featured Title"
                    className="pointer-events-auto flex h-11 w-11 items-center justify-center rounded-full border border-white/20 bg-black/45 text-white/90 backdrop-blur-sm transition-colors hover:border-white/35 hover:bg-black/70 hover:text-white"
                  >
                    <ChevronRight className="h-5 w-5" aria-hidden="true" />
                  </button>
                </div>
              </div>
            )}
          </div>
        </Container>
      </div>
    </div>
  );
}
