import { useEffect, useState } from "react";
import { Button } from "~/components/ui/Button";
import { Play, X } from "lucide-react";

export interface NextEpisode {
  ratingKey: string;
  title: string;
  label: string;
  thumbUrl?: string;
}

interface NextEpisodeCardProps {
  episode: NextEpisode;
  seconds?: number;
  autoPlay?: boolean;
  paused?: boolean;
  onPlay: () => void;
  onCancel: () => void;
}

export function NextEpisodeCard({
  episode,
  seconds = 10,
  autoPlay = true,
  paused = false,
  onPlay,
  onCancel,
}: NextEpisodeCardProps) {
  const [remaining, setRemaining] = useState(seconds);

  useEffect(() => {
    if (!autoPlay || paused) return;
    if (remaining <= 0) {
      onPlay();
      return;
    }
    const timer = setTimeout(() => setRemaining((r) => r - 1), 1000);
    return () => clearTimeout(timer);
  }, [remaining, onPlay, autoPlay, paused]);

  return (
    <div className="absolute bottom-28 right-4 z-40 max-h-[calc(100dvh-8rem)] w-80 max-w-[calc(100%-2rem)] overflow-y-auto rounded-lg bg-black/90 shadow-2xl ring-1 ring-white/20 [@media(max-height:480px)]:bottom-16">
      <div className="relative aspect-video bg-white/5">
        {episode.thumbUrl && (
          <img
            src={episode.thumbUrl}
            alt=""
            className="h-full w-full object-cover"
          />
        )}
        <button
          type="button"
          onClick={onCancel}
          className="absolute right-2 top-2 flex h-11 w-11 items-center justify-center rounded-full bg-black/60 text-white/80 transition-colors hover:bg-black/80 hover:text-white"
          aria-label="Cancel Next Episode"
        >
          <X className="h-4 w-4" />
        </button>
      </div>
      <div className="p-3">
        <p className="flex items-center gap-2 text-xs tracking-wide text-white/70">
          <span>Next Episode</span>
          <span className="rounded bg-white/10 px-1.5 py-0.5 text-[11px] font-medium text-white/85">{episode.label}</span>
        </p>
        <p className="mt-0.5 truncate text-sm font-medium text-white">
          {episode.title}
        </p>
        <Button
          type="button"
          size="sm"
          onClick={onPlay}
          className="relative mt-3 w-full gap-2 overflow-hidden"
        >
          <span
            className="absolute bottom-0 left-0 h-1 bg-accent-foreground transition-[width] duration-1000 ease-linear"
            style={{ width: `${autoPlay && seconds > 0 ? ((seconds - remaining) / seconds) * 100 : 0}%` }}
          />
          <Play className="relative h-4 w-4" fill="currentColor" />
          <span className="relative">{autoPlay ? `Play in ${remaining}s` : "Play Next Episode"}</span>
        </Button>
      </div>
    </div>
  );
}
