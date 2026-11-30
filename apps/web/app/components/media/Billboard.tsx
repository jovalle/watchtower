import type { ReactNode } from "react";
import { Container } from "~/components/layout/Container";
import { Play, Info } from "lucide-react";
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
  actions?: ReactNode;
  /** Handler when mouse enters billboard (for pausing transitions) */
  onMouseEnter?: () => void;
  /** Handler when mouse leaves billboard (for resuming transitions) */
  onMouseLeave?: () => void;
  onFocusChange?: (focused: boolean) => void;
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
  actions,
  onMouseEnter,
  onMouseLeave,
  onFocusChange,
}: BillboardProps) {
  const hasMetadata = year || rating || duration;

  return (
    <div
      className="relative h-[70vh] min-h-[500px] w-full overflow-hidden"
      onFocus={() => onFocusChange?.(true)}
      onBlur={(event) => { if (!event.currentTarget.contains(event.relatedTarget)) onFocusChange?.(false); }}
      onMouseEnter={onMouseEnter}
      onMouseLeave={onMouseLeave}
    >
      {/* Backdrop image */}
      <div className="absolute inset-0 animate-fadeIn">
        <img
          src={backdropUrl}
          alt=""
          className="h-full w-full object-cover object-center"
        />
      </div>

      {/* Gradient overlays for cinematic effect */}
      {/* Overall darkening */}
      <div className="absolute inset-0 bg-black/20" />
      {/* Left vignette for text readability */}
      <div className="absolute inset-0 bg-gradient-to-r from-background-primary/80 via-transparent to-transparent" />
      {/* Bottom fade to background */}
      <div className="absolute inset-0 bg-gradient-to-t from-background-primary via-background-primary/40 to-transparent" />

      {/* Content container - matches Container component centering on ultrawide */}
      <div className="absolute inset-x-0 bottom-24">
        <Container size="wide">
          <div className="max-w-xl animate-slideUp">
        {/* Logo or title */}
        <Typography variant="hero" className="mb-4 break-words">
          {logoUrl ? (
            <img
              src={logoUrl}
              alt={title}
              className="max-h-36 w-auto max-w-[min(100%,400px)] object-contain object-left"
            />
          ) : title}
        </Typography>

        {/* Metadata row */}
        {hasMetadata && (
          <div className="mb-4 flex items-center gap-3">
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
          </div>
        )}

        {/* Description */}
        {description && (
          <Typography variant="body" className="mb-6 line-clamp-3">
            {description}
          </Typography>
        )}

        {/* Action buttons */}
        <div className="flex items-center gap-3">
          {actions ?? (
            <>
              <Button variant="primary" size="lg" onClick={onPlay}>
                <Play className="mr-2 h-5 w-5 fill-current" />
                Play
              </Button>
              <Button variant="secondary-light" size="lg" onClick={onMoreInfo}>
                <Info className="mr-2 h-5 w-5" />
                More Info
              </Button>
            </>
          )}
        </div>
          </div>
        </Container>
      </div>
    </div>
  );
}
