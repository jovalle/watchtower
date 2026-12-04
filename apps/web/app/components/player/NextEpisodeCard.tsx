import { useCallback, useEffect, useRef, useState } from "react";
import { Button } from "~/components/ui/Button";
import { Play } from "lucide-react";

export interface NextEpisode {
  ratingKey: string;
  title: string;
  label: string;
  thumbUrl?: string;
}

interface NextEpisodeCardProps {
  episode: NextEpisode;
  showTitle?: string;
  seconds?: number;
  autoPlay?: boolean;
  paused?: boolean;
  onPlay: () => void;
  onCancel: () => void;
}

export function NextEpisodeCard({ episode, showTitle, seconds = 10, autoPlay = true, paused = false, onPlay, onCancel }: NextEpisodeCardProps) {
  const countdown = Math.max(5, Math.min(30, seconds));
  const [remaining, setRemaining] = useState(countdown);
  const advanced = useRef(false);
  const play = useCallback(() => {
    if (advanced.current) return;
    advanced.current = true;
    onPlay();
  }, [onPlay]);

  useEffect(() => {
    if (!autoPlay || paused) return;
    if (remaining <= 0) {
      play();
      return;
    }
    const timer = setTimeout(() => setRemaining((value) => value - 1), 1000);
    return () => clearTimeout(timer);
  }, [remaining, play, autoPlay, paused]);

  return (
    <section aria-label="Up Next"
      className="absolute inset-x-3 bottom-32 z-40 max-h-[calc(100dvh-9rem)] overflow-y-auto rounded-lg border border-white/20 bg-black/95 shadow-2xl sm:left-auto sm:right-4 sm:w-[24rem] [@media(max-height:480px)]:bottom-24 [@media(max-height:480px)]:max-h-[calc(100dvh-7rem)]">
      <div className="flex min-w-0 items-center gap-3 p-3">
        {autoPlay && (
          <span role="timer" aria-label={`${remaining} seconds until next episode`}
            className="grid h-12 w-12 shrink-0 place-items-center rounded-full p-0.5 font-semibold tabular-nums text-white"
            style={{ background: `conic-gradient(var(--color-accent-primary) ${(remaining / countdown) * 100}%, #ffffff33 0)` }}>
            <span className="grid h-full w-full place-items-center rounded-full bg-black">{remaining}</span>
          </span>
        )}
        <div className="min-w-0 flex-1">
          <h2 className="text-sm font-semibold text-accent-primary">Up Next</h2>
          <p className="truncate text-sm text-white/75">{showTitle} {episode.label}</p>
          <p className="truncate font-semibold text-white">{episode.title}</p>
        </div>
        {episode.thumbUrl && <img src={episode.thumbUrl} alt="" className="aspect-video w-20 shrink-0 rounded object-cover" />}
      </div>
      <div className="flex flex-wrap gap-2 border-t border-white/15 p-3">
        <Button type="button" size="sm" onClick={play} className="flex-1 gap-2 whitespace-nowrap">
          <Play aria-hidden="true" className="h-4 w-4 fill-current" /> Play Now
        </Button>
        <Button type="button" size="sm" variant="secondary" onClick={onCancel} className="flex-1 whitespace-nowrap">
          Watch Credits
        </Button>
      </div>
    </section>
  );
}
