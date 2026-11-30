import { Film } from "lucide-react";

export const mediaRowClass = "rounded-xl border border-border-subtle transition-colors hover:border-border-emphasis";
export const mediaLinkClass = "group flex min-w-0 items-center gap-3 rounded-xl p-3 focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent-primary sm:gap-4";

export function MediaPoster({ src }: { src?: string | null }) {
  return (
    <span aria-hidden="true" className="relative grid h-[4.5rem] w-12 shrink-0 place-items-center overflow-hidden rounded-md bg-background-elevated text-foreground-muted sm:h-[5.25rem] sm:w-14">
      <Film className="size-5" />
      {src && (
        <img
          key={src}
          src={src}
          alt=""
          loading="lazy"
          decoding="async"
          width={56}
          height={84}
          className="absolute inset-0 size-full object-cover"
          onError={(event) => { event.currentTarget.hidden = true; }}
        />
      )}
    </span>
  );
}

const statusTones: Record<string, string> = {
  Available: "bg-emerald-400/10 text-emerald-300",
  Resolved: "bg-emerald-400/10 text-emerald-300",
  Processing: "bg-sky-400/10 text-sky-300",
  Approved: "bg-sky-400/10 text-sky-300",
  "Awaiting approval": "bg-accent-primary/10 text-accent-primary",
  "Partially available": "bg-accent-primary/10 text-accent-primary",
  Open: "bg-accent-primary/10 text-accent-primary",
  Failed: "bg-red-400/10 text-red-300",
  Declined: "bg-red-400/10 text-red-300",
  Blocked: "bg-red-400/10 text-red-300",
};

export function MediaStatus({ state, label = state }: { state: string; label?: string }) {
  return (
    <span className={`inline-block rounded-md px-2 py-0.5 text-xs font-medium [overflow-wrap:anywhere] ${statusTones[state] ?? "bg-background-elevated text-foreground-secondary"}`}>
      {label}
    </span>
  );
}
