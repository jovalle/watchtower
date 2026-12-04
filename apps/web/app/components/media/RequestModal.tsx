import { useEffect, useRef, useState } from "react";
import { ExternalLink, Loader2, X } from "lucide-react";
import { Button, buttonStyles } from "~/components/ui";
import { inputClass } from "~/components/seerr/SeerrPage";
import { usePageScrollLock } from "~/hooks/usePageScrollLock";

export interface RequestableItem {
  tmdbId: number;
  type: "movie" | "show";
  title: string;
  year?: string;
  posterUrl?: string | null;
  tmdbUrl: string;
}

type Status =
  | "unknown"
  | "pending"
  | "processing"
  | "partially_available"
  | "available"
  | "blocklisted";

const STATUS_LABEL: Record<Status, string> = {
  unknown: "Not requested",
  pending: "Requested, awaiting approval",
  processing: "Requested",
  partially_available: "Partially available",
  available: "Available",
  blocklisted: "Blocked from requests on Seerr",
};

interface RequestModalProps {
  item: RequestableItem;
  onClose: () => void;
  quickRequest?: { library: string; onSubmitted: () => void };
}

export function RequestModal({ item, onClose, quickRequest }: RequestModalProps) {
  usePageScrollLock(true);
  const dialogRef = useRef<HTMLDialogElement>(null);
  const mediaType = item.type === "show" ? "tv" : "movie";
  const [native, setNative] = useState(false);
  const [is4k, setIs4k] = useState(false);
  const [allSeasons, setAllSeasons] = useState(true);
  const [selected, setSelected] = useState<number[]>([]);
  const [status, setStatus] = useState<Status | null>(null);
  const [status4k, setStatus4k] = useState<Status | null>(null);
  const [seasons, setSeasons] = useState<Array<{ number: number; status: Status; status4k: Status }>>([]);
  const [requests, setRequests] = useState<Array<{ id: number; is4k: boolean; state: string }>>([]);
  const [error, setError] = useState("");
  const [isRequesting, setIsRequesting] = useState(false);

  useEffect(() => {
    let cancelled = false;
    fetch(`/api/seerr?type=${mediaType}&tmdbId=${item.tmdbId}`)
      .then(async (res) => {
        const data = await res.json();
        if (cancelled) return;
        if (res.ok) { setNative(data.native === true); setStatus(data.status); setStatus4k(data.status4k); setSeasons(data.seasons ?? []); setRequests(data.requests ?? []); }
        else setError(data.error || "Couldn't check availability.");
      })
      .catch(() => !cancelled && setError("Couldn't check availability."));
    return () => {
      cancelled = true;
    };
  }, [mediaType, item.tmdbId]);

  useEffect(() => {
    const dialog = dialogRef.current;
    const trigger = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    dialog?.showModal();
    return () => {
      dialog?.close();
      if (trigger?.isConnected) trigger.focus({ preventScroll: true });
    };
  }, []);

  const requestable = (value: Status | null) => value === "unknown" || (item.type === "show" && value === "partially_available");
  const availableSeasons = seasons.filter((season) => requestable(is4k ? season.status4k : season.status));
  const checkedSeasons = selected.filter((season) => availableSeasons.some(({ number }) => number === season));
  const canRequest = native && item.type === "show"
    ? allSeasons ? availableSeasons.some(({ number }) => number > 0) : checkedSeasons.length > 0
    : requestable(is4k ? status4k : status);

  const request = async () => {
    setIsRequesting(true);
    setError("");
    try {
      const res = await fetch("/api/seerr", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          type: mediaType, tmdbId: item.tmdbId,
          ...(native ? { is4k, seasons: item.type === "show" ? allSeasons ? "all" : checkedSeasons : undefined } : {}),
        }),
      });
      const data = await res.json();
      if (res.ok) {
        setStatus(data.status); setStatus4k(data.status4k); setSeasons(data.seasons ?? []); setRequests(data.requests ?? []); setError(data.statusError || "");
        quickRequest?.onSubmitted();
      } else setError(data.error || "Request failed");
    } catch {
      setError("Request failed");
    } finally {
      setIsRequesting(false);
    }
  };

  return (
    <dialog
      ref={dialogRef}
      onCancel={onClose}
      onPointerDown={(event) => {
        if (event.target !== event.currentTarget) return;
        const bounds = event.currentTarget.getBoundingClientRect();
        if (event.clientX < bounds.left || event.clientX > bounds.right || event.clientY < bounds.top || event.clientY > bounds.bottom) onClose();
      }}
      className="fixed inset-0 m-auto max-h-[calc(100dvh-2rem)] w-[calc(100%-2rem)] max-w-md overflow-y-auto rounded-lg border border-border-subtle bg-background-elevated p-0 text-foreground-primary shadow-2xl backdrop:bg-black/70"
      aria-label={`Request ${item.title}`}
    >
      <div className="relative flex flex-col gap-4 p-5 sm:flex-row">
        {item.posterUrl && (
          <img
            src={item.posterUrl}
            alt=""
            className="aspect-[2/3] w-20 shrink-0 self-start rounded object-cover sm:w-24"
          />
        )}
        <div className="min-w-0 flex-1 break-words">
          <Button
            variant="ghost"
            size="sm"
            onClick={onClose}
            className="absolute right-3 top-3"
            aria-label="Close"
          >
            <X className="h-5 w-5" />
          </Button>
          <h2 className="pr-10 text-lg font-semibold text-foreground-primary">
            {item.title}
          </h2>
          {item.year && (
            <p className="text-sm text-foreground-muted">{item.year}</p>
          )}
          <p className="mt-3 text-sm text-foreground-secondary">
            {status ? STATUS_LABEL[status] : error ? "" : "Checking Availability…"}
          </p>
          {requests.map((request) => <p className="mt-2 text-sm" key={request.id}>Your {request.is4k ? "4K " : ""}request: {request.state}</p>)}
          {status4k && <p className="text-sm text-foreground-secondary">4K: {STATUS_LABEL[status4k]}</p>}
          {seasons.length > 0 && <ul className="mt-3 max-h-40 overflow-y-auto text-sm">{seasons.map((season) => <li key={season.number}>Season {season.number}: {STATUS_LABEL[season.status]}{season.status4k !== "unknown" ? ` (4K: ${STATUS_LABEL[season.status4k]})` : ""}</li>)}</ul>}
          {!native && status === "partially_available" && item.type === "show" && <p className="mt-3 text-sm">Some episodes are available. Seerr checks which remaining seasons can be requested.</p>}
          {quickRequest && (
            <dl className="mt-4 space-y-2 text-sm">
              <div>
                <dt className="font-medium">Library Destination</dt>
                <dd className="text-foreground-secondary">{quickRequest.library}</dd>
              </div>
              {!native && (
                <div>
                  <dt className="font-medium">Requested Quality</dt>
                  <dd className="text-foreground-secondary">Standard</dd>
                </div>
              )}
            </dl>
          )}
          {native && (
            <fieldset disabled={isRequesting} className="mt-4 grid gap-2 text-sm">
              <label className="grid gap-1">
                Requested Quality
                <select value={is4k ? "4k" : "standard"} onChange={(event) => setIs4k(event.target.value === "4k")} className={inputClass}>
                  <option value="standard">Standard</option>
                  <option value="4k">4K</option>
                </select>
              </label>
              {item.type === "show" && (
                <>
                  <label className="flex min-h-11 items-center gap-2">
                    <input type="checkbox" checked={allSeasons} onChange={(event) => setAllSeasons(event.target.checked)} /> Full Series
                  </label>
                  {!allSeasons && availableSeasons.map(({ number }) => (
                    <label key={number} className="flex min-h-11 items-center gap-2">
                      <input type="checkbox" checked={selected.includes(number)} onChange={(event) => {
                        setSelected((previous) => event.target.checked ? [...previous, number] : previous.filter((season) => season !== number));
                      }} /> Season {number}
                    </label>
                  ))}
                </>
              )}
            </fieldset>
          )}
          {error && <p role="alert" className="mt-1 text-sm text-red-400">{error}</p>}
          <div role="group" aria-label="Request Actions" className="mt-4 flex flex-col gap-2 sm:flex-row sm:flex-wrap">
            <a href="/app/requests" className={buttonStyles({ variant: "secondary" })}>Your Requests</a>
            {canRequest && (
              <Button
                onClick={request}
                disabled={isRequesting}
                className="gap-2"
              >
                {isRequesting && <Loader2 className="h-4 w-4 animate-spin" />}
                {quickRequest ? "Confirm Request" : native && item.type === "show" && !allSeasons ? "Request Selected Seasons" : status === "partially_available" ? "Request Missing Seasons" : "Request"}
              </Button>
            )}
            <a
              href={item.tmdbUrl}
              target="_blank"
              rel="noopener noreferrer"
              className={buttonStyles({ variant: "secondary", className: "gap-2" })}
            >
              <ExternalLink className="h-4 w-4" />
              TMDB
            </a>
          </div>
        </div>
      </div>
    </dialog>
  );
}
