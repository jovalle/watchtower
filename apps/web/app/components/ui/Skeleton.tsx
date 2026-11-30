/**
 * Shimmer skeleton placeholders for loading states.
 */

export function MediaRowSkeleton({
  label = "Loading Recommendations",
  count = 4,
}: {
  label?: string;
  count?: number;
}) {
  return (
    <section aria-busy="true" className="relative py-4">
      <p role="status" className="sr-only">
        {label}
      </p>
      <div className="mb-4 h-7 w-48 animate-pulse rounded-md bg-background-elevated" />
      <div className="-mx-4 flex gap-4 overflow-hidden px-4 py-2 sm:-mx-5 sm:px-5 md:gap-6">
        {Array.from({ length: count }, (_, index) => (
          <div
            key={index}
            className="w-[280px] flex-shrink-0 md:w-[340px] lg:w-[400px]"
          >
            <div className="aspect-[2/1] w-full animate-pulse rounded-xl bg-background-elevated" />
          </div>
        ))}
      </div>
    </section>
  );
}

export function PosterGridSkeleton({
  label = "Loading Content",
  count = 12,
  gridClassName = "grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6",
}: {
  label?: string;
  count?: number;
  gridClassName?: string;
}) {
  return (
    <div aria-busy="true">
      <p role="status" className="sr-only">
        {label}
      </p>
      <div className={`grid ${gridClassName}`}>
        {Array.from({ length: count }, (_, index) => (
          <div key={index} className="w-full">
            <div className="aspect-[2/3] w-full animate-pulse rounded-lg bg-background-elevated" />
            <div className="mt-2 space-y-1.5 px-1">
              <div className="h-4 w-4/5 animate-pulse rounded bg-background-elevated" />
              <div className="h-3 w-1/3 animate-pulse rounded bg-background-elevated/80" />
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
