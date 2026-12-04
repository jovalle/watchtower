import { Link } from "@remix-run/react";
import { ProxiedImage } from "~/components/ui";
import { franchiseHref, type FranchiseCard } from "~/lib/franchise";
import { MediaRow } from "./MediaRow";

export function FranchiseRail({ items }: { items: FranchiseCard[] }) {
  return (
    <MediaRow
      title="Franchises & Sagas"
      items={items}
      getKey={(item) => item.key}
      renderItem={(item) => (
        <Link
          to={franchiseHref(item.key)}
          className="group relative isolate flex aspect-video w-[min(74vw,24rem)] items-end overflow-hidden rounded-lg border border-border-emphasis bg-background-secondary focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent-primary sm:w-80 lg:w-96"
        >
          <ProxiedImage src={item.backdropUrl ?? ""} alt="" />
          <div className="absolute inset-0 bg-gradient-to-t from-black/95 via-black/45 to-black/10" />
          <div className="relative z-10 min-w-0 p-4">
            <h3 className="line-clamp-2 break-words text-lg font-semibold text-white group-hover:text-accent-primary">{item.name}</h3>
            <p className="text-sm text-foreground-secondary">{item.inLibrary} of {item.total} in Library</p>
          </div>
        </Link>
      )}
    />
  );
}
