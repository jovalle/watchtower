import { useState } from "react";
import { json, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from "@remix-run/node";
import { Link, useLoaderData } from "@remix-run/react";
import { Play } from "lucide-react";
import { Container, PageHeader } from "~/components/layout";
import { RequestModal } from "~/components/media/RequestModal";
import { Button, buttonStyles, ProxiedImage } from "~/components/ui";
import { requireServerToken } from "~/lib/auth/session.server";
import { requireUser } from "~/lib/auth/user.server";
import { env } from "~/lib/env.server";
import { franchiseTimeline, nextUnwatched, type Franchise, type FranchiseFilm, type FranchiseOrder } from "~/lib/franchise";
import { loadFranchise } from "~/lib/franchise.server";
import { createSeerrClient } from "~/lib/integrations/seerr.server";
import { PlexClient } from "~/lib/plex/client.server";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { getUserSettings } from "~/lib/settings/storage.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";

const privateHeaders = { "Cache-Control": "private, no-store" };

interface LoaderData {
  franchise: Franchise | null;
  order: FranchiseOrder;
  canRequest: boolean;
  error: string | null;
  retryable: boolean;
}

export const headers: HeadersFunction = () => privateHeaders;
export const meta: MetaFunction<typeof loader> = ({ data }) => [
  { title: `${data?.franchise?.name ?? "Franchise"} | Watchtower` },
];

export async function loader({ request, params }: LoaderFunctionArgs) {
  const [token, user] = await Promise.all([requireServerToken(request), requireUser(request)]);
  const libraryOnly = (await getUserSettings(user.id))?.preferences.discoveryDisabled ?? false;
  const plex = new PlexClient({ serverUrl: env.PLEX_SERVER_URL, token, clientId: env.PLEX_CLIENT_ID });
  const result = await loadFranchise(plex, token, params.key ?? "", libraryOnly ? null : createTMDBClient());
  const franchise = result.success ? result.data : null;
  const requestedOrder = new URL(request.url).searchParams.get("order");
  const order = franchise?.chronological && requestedOrder !== "release" ? "chronological" : "release";

  if (!franchise) {
    const retryable = !result.success;
    return json<LoaderData>({
      franchise: null,
      order,
      canRequest: false,
      error: retryable ? "Could not load this franchise. Try again." : "This franchise has no titles available in your library.",
      retryable,
    }, { status: retryable ? 503 : 404, headers: privateHeaders });
  }

  const canRequest = !libraryOnly && franchise.inLibrary < franchise.films.length
    && (nativeRequestsEnabled() || Boolean(await createSeerrClient().catch(() => null)));

  return json<LoaderData>({
    franchise: libraryOnly ? { ...franchise, films: franchise.films.filter((film) => film.ratingKey) } : franchise,
    order,
    canRequest,
    error: null,
    retryable: false,
  }, { headers: privateHeaders });
}

export default function FranchisePage() {
  const { franchise, order, canRequest, error, retryable } = useLoaderData<typeof loader>();
  if (franchise) {
    return <Timeline key={franchise.key} franchise={franchise} order={order} canRequest={canRequest} />;
  }
  return (
    <Container size="wide" className="py-8">
      <PageHeader title="Franchise" />
      <p role="alert" className="mb-5 text-foreground-secondary">{error}</p>
      <div className="flex flex-wrap gap-2">
        {retryable && <Link className={buttonStyles()} to=".">Try Again</Link>}
        <Link className={buttonStyles({ variant: "secondary" })} to="/app">Back to Home</Link>
      </div>
    </Container>
  );
}

function Timeline({ franchise, order, canRequest }: {
  franchise: Franchise;
  order: FranchiseOrder;
  canRequest: boolean;
}) {
  const [requesting, setRequesting] = useState<FranchiseFilm | null>(null);
  const films = franchiseTimeline(franchise, order);
  const next = nextUnwatched(franchise, order);

  return (
    <Container size="wide" className="space-y-7 pb-16 pt-5 sm:pt-8">
      <Link to="/app" className={buttonStyles({ variant: "ghost", size: "sm", className: "-ml-3" })}>Back to Home</Link>
      <header className="relative isolate overflow-hidden rounded-xl bg-background-secondary">
        {franchise.backdropUrl && <ProxiedImage src={franchise.backdropUrl} alt="" loading="eager" />}
        <div className="absolute inset-0 bg-gradient-to-t from-black/95 via-black/65 to-black/20" />
        <div className="relative flex min-h-52 flex-col justify-end gap-4 p-5 sm:min-h-64 sm:p-8">
          <h1 className="text-3xl font-bold leading-tight [overflow-wrap:anywhere] sm:text-5xl">{franchise.name}</h1>
          <div className="flex flex-wrap gap-x-5 gap-y-2 text-sm text-foreground-secondary sm:text-base">
            <span>{franchise.inLibrary} of {franchise.films.length} in Library</span>
            <span>{franchise.watched} Watched</span>
          </div>
          {next?.playHref ? (
            <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
              <Link to={next.playHref} className={buttonStyles({ className: "gap-2" })}>
                <Play aria-hidden="true" className="h-4 w-4 fill-current" /> Play Next Unwatched
              </Link>
              <p className="text-sm text-foreground-secondary [overflow-wrap:anywhere]">{next.title}</p>
            </div>
          ) : <p className="text-sm text-foreground-secondary">You’ve watched every installment available in your library.</p>}
        </div>
      </header>

      <section aria-labelledby="franchise-timeline" className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 id="franchise-timeline" className="text-2xl font-semibold">Timeline</h2>
          {franchise.chronological ? (
            <nav aria-label="Timeline Order" className="flex flex-wrap gap-2">
              <OrderLink order="chronological" current={order}>Chronological Order</OrderLink>
              <OrderLink order="release" current={order}>Release Order</OrderLink>
            </nav>
          ) : <p className="text-sm text-foreground-secondary">Release Order</p>}
        </div>
        <ol className="space-y-2">
          {films.map((film, index) => (
            <li key={film.tmdbId} className="grid grid-cols-[1.5rem_3rem_minmax(0,1fr)] items-center gap-x-3 gap-y-2 rounded-lg border border-border-subtle bg-background-secondary p-3 sm:grid-cols-[2rem_3.5rem_minmax(0,1fr)_auto] sm:gap-4 sm:p-4">
              <span aria-hidden="true" className="text-center text-sm tabular-nums text-foreground-muted">{index + 1}</span>
              <div className="relative aspect-[2/3] w-full overflow-hidden rounded bg-background-elevated">
                <ProxiedImage src={film.posterUrl ?? ""} alt="" />
              </div>
              <div className="min-w-0 [overflow-wrap:anywhere]">
                <h3 className="font-semibold">{film.title}</h3>
                <p className="mt-1 flex flex-wrap gap-x-3 gap-y-1 text-sm text-foreground-secondary">
                  <span>{film.releaseDate?.slice(0, 4) ?? "Release date unknown"}</span>
                  <span>{film.watched ? "Watched" : film.ratingKey ? "In Library" : "Missing from Library"}</span>
                </p>
              </div>
              <div className="col-start-2 col-span-2 flex flex-wrap gap-2 sm:col-span-1 sm:col-start-4 sm:justify-end">
                <Link to={film.detailsHref} className={buttonStyles({ variant: "secondary", size: "sm" })}>Details</Link>
                {film.playHref ? (
                  <Link to={film.playHref} className={buttonStyles({ variant: "secondary", size: "sm" })}>Play</Link>
                ) : canRequest && (
                  <Button size="sm" variant="secondary" onClick={() => setRequesting(film)}>Request</Button>
                )}
              </div>
            </li>
          ))}
        </ol>
      </section>

      {requesting && (
        <RequestModal
          item={{
            tmdbId: requesting.tmdbId,
            type: "movie",
            title: requesting.title,
            year: requesting.releaseDate?.slice(0, 4),
            posterUrl: requesting.posterUrl,
            tmdbUrl: `https://www.themoviedb.org/movie/${requesting.tmdbId}`,
          }}
          onClose={() => setRequesting(null)}
        />
      )}
    </Container>
  );
}

function OrderLink({ order, current, children }: { order: FranchiseOrder; current: FranchiseOrder; children: string }) {
  return (
    <Link
      to={`?order=${order}`}
      aria-current={order === current ? "true" : undefined}
      preventScrollReset
      className={buttonStyles({ variant: order === current ? "primary" : "secondary", size: "sm" })}
    >
      {children}
    </Link>
  );
}
