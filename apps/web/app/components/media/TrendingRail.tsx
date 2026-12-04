import type { TrendingMovie } from "~/lib/home.server";
import { MediaCard } from "./MediaCard";
import { MediaRow } from "./MediaRow";

export function TrendingRail({ items, onDetails, onPlay }: {
  items: TrendingMovie[];
  onDetails: (item: TrendingMovie) => void;
  onPlay: (item: TrendingMovie) => void;
}) {
  return (
    <MediaRow
      title="Top 10 Trending Movies"
      items={items}
      getKey={(item) => item.ratingKey}
      renderItem={(item, index) => {
        const rank = index + 1;
        const ariaLabel = `Rank ${rank}, ${item.title}${item.year ? `, ${item.year}` : ""}${item.viewCount ? " (watched)" : ""}`;
        return (
          <div className="isolate flex items-center">
            <span
              aria-hidden="true"
              className="pointer-events-none -mr-3 select-none text-[6rem] font-black leading-none tracking-[-0.07em] text-foreground-muted/65 tabular-nums [-webkit-text-fill-color:transparent] [-webkit-text-stroke:3px_currentColor] sm:-mr-4 sm:text-[8rem] lg:text-[10rem]"
            >
              {rank}
            </span>
            <div className="relative w-32 shrink-0 sm:w-40 lg:w-48">
              <MediaCard
                variant="poster"
                fullWidth
                imageUrl={item.posterUrl}
                title={item.title}
                ariaLabel={ariaLabel}
                year={item.year}
                viewCount={item.viewCount}
                onClick={() => onDetails(item)}
                onPlay={() => onPlay(item)}
              />
            </div>
          </div>
        );
      }}
    />
  );
}
