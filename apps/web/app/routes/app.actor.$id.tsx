import { useEffect, useRef, useState } from "react";
import { json, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from "@remix-run/node";
import { Link, useFetcher, useLoaderData, useLocation } from "@remix-run/react";
import { Play, User } from "lucide-react";
import { Container } from "~/components/layout";
import { Button, buttonStyles, ProxiedImage } from "~/components/ui";
import { requireServerToken } from "~/lib/auth/session.server";
import { getCurrentUser } from "~/lib/auth/user.server";
import { env } from "~/lib/env.server";
import { mediaSummary } from "~/lib/native/catalog.server";
import type { MediaSummary } from "~/lib/native/contract";
import { NativeError } from "~/lib/native/http.server";
import { getVerifiedPerson, libraryPersonWorks, personWorkKey } from "~/lib/native/people.server";
import { PlexClient } from "~/lib/plex/client.server";
import { buildPosterUrl } from "~/lib/plex/images";
import { getUserSettings } from "~/lib/settings/storage.server";
import type { loader as offersLoader } from "./api.tmdb.offers";

const privateHeaders = { "Cache-Control": "private, no-store" };
const pageSize = 12;
const markets = ["US", "CA", "GB", "AU", "DE", "FR", "IN", "JP", "MX"];
const regionNames = new Intl.DisplayNames(["en"], { type: "region" });

function webImage(url?: string | null) {
  if (!url?.startsWith("/api/v1/images?")) return null;
  const source = new URLSearchParams(url.slice("/api/v1/images?".length)).get("src");
  return source && !/x-plex-token/i.test(source) ? buildPosterUrl(source) : null;
}

function toView(work: MediaSummary, roles: string[]) {
  const type = work.type === "show" || work.type === "episode" || work.type === "season" ? work.type : "movie";
  const { ratingKey, title, year } = work;
  const tmdbId = work.external?.provider === "tmdb" ? Number(work.external.id) : null;
  const key = ratingKey ? encodeURIComponent(ratingKey) : `tmdb-${tmdbId}`;
  return {
    key: personWorkKey(work), ratingKey, title, type, year, roles, tmdbId,
    posterUrl: webImage(work.posterUrl),
    detailsHref: `/app/media/${type}/${key}`,
    playHref: ratingKey && type !== "season" ? type === "show" ? `/app/watch/series/${key}/play` : `/app/watch/${key}` : null,
  };
}

type Work = ReturnType<typeof toView>;
interface LoaderData {
  name: string;
  photoUrl: string | null;
  biography: string | null;
  library: Work[];
  other: Work[];
  errors: string[];
}

export const headers: HeadersFunction = () => privateHeaders;
export const meta: MetaFunction<typeof loader> = ({ data }) => [
  { title: `${data?.name ?? "Filmography"} | Watchtower` },
];

export async function loader({ request, params }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const id = params.id ?? "";
  const query = new URL(request.url).searchParams;
  const source = query.get("source");
  const kind = query.get("credit") ?? "actor";
  if (kind !== "actor" && kind !== "director") throw new Response("Invalid credit type.", { status: 400 });
  const client = new PlexClient({ serverUrl: env.PLEX_SERVER_URL, token, clientId: env.PLEX_CLIENT_ID });
  try {
    if (!source) {
      // Legacy actor URLs carry a Plex tag and no verifiable source title.
      if (kind !== "actor" || !/^\d+$/.test(id) || !Number.isSafeInteger(Number(id))) {
        throw new Response("Invalid person link.", { status: 400 });
      }
      const matches = await libraryPersonWorks(client, kind, id);
      const credit = matches.items.flatMap((item) => item.Role ?? []).find((role) => String(role.id) === id);
      const library = new Map(matches.items.map((item) => {
        const work = toView(mediaSummary(item), ["Cast"]);
        return [work.key, work];
      }));
      const photo = query.get("photo");
      const photoPath = photo?.startsWith("/api/plex/image?")
        ? new URLSearchParams(photo.slice("/api/plex/image?".length)).get("path")
        : null;
      const safePhoto = photoPath && !/x-plex-token/i.test(photoPath) ? buildPosterUrl(photoPath) : null;
      return json<LoaderData>({
        name: credit?.tag || query.get("name")?.slice(0, 160) || "Unknown Actor",
        photoUrl: credit?.thumb ? buildPosterUrl(credit.thumb) : safePhoto,
        biography: null, library: [...library.values()], other: [],
        errors: matches.partial ? ["Some library works could not be loaded. Try again."] : [],
      }, { headers: privateHeaders });
    }
    const user = await getCurrentUser(request);
    const libraryOnly = user ? (await getUserSettings(user.id))?.preferences.discoveryDisabled : false;
    const { profile, workRoles } = await getVerifiedPerson(client, source, id, { kind, libraryOnly, web: true });
    const library = new Map<string, Work>();
    const other: Work[] = [];
    for (const item of [...profile.library, ...profile.filmography]) {
      const work = toView(item, workRoles.get(personWorkKey(item)) ?? []);
      if (work.ratingKey) library.set(work.key, work);
      else if (work.tmdbId && !libraryOnly) other.push(work);
    }
    return json<LoaderData>({
      name: profile.name, photoUrl: webImage(profile.thumbUrl), biography: profile.biography,
      library: [...library.values()], other, errors: profile.warnings,
    }, { headers: privateHeaders });
  } catch (error) {
    if (error instanceof NativeError) throw new Response(error.message, { status: error.status, headers: privateHeaders });
    throw error;
  }
}

export default function ActorPage() {
  const data = useLoaderData<typeof loader>();
  const { pathname, search } = useLocation();
  return <Filmography key={`${pathname}${search}`} data={data} />;
}

function Filmography({ data }: { data: LoaderData }) {
  const [market, setMarket] = useState("US");
  const [page, setPage] = useState(0);
  const lastPage = Math.max(0, Math.ceil(data.other.length / pageSize) - 1);
  const activePage = Math.min(page, lastPage);
  const visibleWorks = data.other.slice(activePage * pageSize, (activePage + 1) * pageSize);
  return (
    <Container size="wide" className="space-y-8 pb-16 pt-8">
      <header className="flex flex-col items-start gap-5 border-b border-border-subtle pb-7 sm:flex-row sm:gap-8">
        <div className="relative flex aspect-[2/3] w-28 shrink-0 items-center justify-center overflow-hidden rounded-lg bg-background-elevated sm:w-36">
          {data.photoUrl ? <ProxiedImage src={data.photoUrl} alt="" loading="eager" />
            : <User aria-hidden="true" className="h-10 w-10 text-foreground-muted" />}
        </div>
        <div className="min-w-0 space-y-3">
          <h1 className="text-3xl font-bold [overflow-wrap:anywhere] sm:text-5xl">{data.name}</h1>
          {data.biography && <p className="max-w-prose whitespace-pre-line break-words text-sm leading-relaxed text-foreground-secondary sm:text-base">{data.biography}</p>}
        </div>
      </header>
      {data.errors.map((error) => <p key={error} role="status" className="text-sm text-foreground-secondary">{error}</p>)}

      <section aria-labelledby="person-library" className="space-y-4">
        <h2 id="person-library" className="text-2xl font-semibold">In Your Library</h2>
        {data.library.length ? <WorkGrid items={data.library} /> : (
          <p className="text-foreground-secondary">No matching titles were found in your library.</p>
        )}
      </section>

      {data.other.length > 0 && (
        <section aria-labelledby="person-other" className="space-y-4">
          <div className="flex flex-wrap items-end justify-between gap-3">
            <h2 id="person-other" className="text-2xl font-semibold">Other Works</h2>
            <label className="grid gap-1 text-sm text-foreground-secondary">
              Streaming Country
              <select
                className="min-h-11 rounded-md border border-border-emphasis bg-background-elevated px-3 text-sm focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary"
                value={market}
                onChange={(event) => setMarket(event.target.value)}
              >
                {markets.map((code) => <option key={code} value={code}>{regionNames.of(code)}</option>)}
              </select>
            </label>
          </div>
          <WorkGrid items={visibleWorks} market={market} />
          {lastPage > 0 && (
            <nav aria-label="Other Works Pages" className="flex flex-wrap items-center gap-3">
              <Button size="sm" variant="secondary" disabled={activePage === 0} onClick={() => setPage(activePage - 1)}>Previous</Button>
              <span role="status" className="text-sm text-foreground-secondary">Page {activePage + 1} of {lastPage + 1}</span>
              <Button size="sm" variant="secondary" disabled={activePage === lastPage} onClick={() => setPage(activePage + 1)}>Next</Button>
            </nav>
          )}
          <p className="text-sm text-foreground-muted">Streaming data provided by JustWatch.</p>
        </section>
      )}
    </Container>
  );
}

function WorkGrid({ items, market }: { items: Work[]; market?: string }) {
  return (
    <ul className="grid grid-cols-2 gap-x-4 gap-y-6 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6">
      {items.map((item) => (
        <li key={item.key} className="min-w-0 space-y-2">
          <Link
            to={item.detailsHref}
            className="group block rounded-lg focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary"
          >
            <div className="relative aspect-[2/3] overflow-hidden rounded-lg bg-background-elevated">
              <ProxiedImage src={item.posterUrl ?? ""} alt="" />
            </div>
            <h3 className="mt-2 line-clamp-2 font-semibold [overflow-wrap:anywhere] group-hover:text-accent-primary">{item.title}</h3>
          </Link>
          <p className="text-sm text-foreground-secondary">{[item.type === "show" ? "Series" : item.type === "episode" ? "Episode" : item.type === "season" ? "Season" : "Movie", item.year].filter(Boolean).join(", ")}</p>
          {item.roles.length > 0 && <p className="text-sm text-foreground-secondary [overflow-wrap:anywhere]">{item.roles.join(", ")}</p>}
          {item.playHref && (
            <Link
              to={item.playHref}
              className={buttonStyles({ variant: "secondary", size: "sm", className: "gap-2" })}
            >
              <Play aria-hidden="true" className="h-4 w-4 fill-current" /> Play
              <span className="sr-only"> {item.title}</span>
            </Link>
          )}
          {market && item.tmdbId && (item.type === "movie" || item.type === "show") && (
            <RegionalBadges key={market} type={item.type} tmdbId={item.tmdbId} market={market} />
          )}
        </li>
      ))}
    </ul>
  );
}

function RegionalBadges({ type, tmdbId, market }: { type: "movie" | "show"; tmdbId: number; market: string }) {
  const { data, load } = useFetcher<typeof offersLoader>();
  const row = useRef<HTMLDivElement>(null);
  const requested = useRef(false);
  useEffect(() => {
    const target = row.current;
    if (!target || typeof IntersectionObserver === "undefined" || requested.current) return;
    const observer = new IntersectionObserver(([entry]) => {
      if (!entry?.isIntersecting || requested.current) return;
      requested.current = true;
      observer.disconnect();
      load(`/api/tmdb/offers?${new URLSearchParams({ type, id: String(tmdbId), region: market })}`);
    }, { rootMargin: "100px 0px" });
    observer.observe(target);
    return () => observer.disconnect();
  }, [load, market, tmdbId, type]);

  const providers = new Map<number, NonNullable<NonNullable<typeof data>["availability"]>["providers"][number]>();
  for (const offer of data?.availability?.providers ?? []) {
    if ((offer.offer === "flatrate" || offer.offer === "free" || offer.offer === "ads") && !providers.has(offer.id)) {
      providers.set(offer.id, offer);
    }
  }
  return (
    <div ref={row} className="min-h-px">
      {providers.size > 0 && (
        <ul aria-label={`Streaming in ${regionNames.of(market)}`} className="flex flex-wrap gap-1.5">
          {[...providers.values()].slice(0, 4).map(({ id, name, logoUrl }) => (
            <li key={id} className="max-w-full">
              {logoUrl ? <img src={logoUrl} alt={name} title={name} className="h-7 w-7 rounded object-contain" loading="lazy" />
                : <span className="break-words text-xs text-foreground-secondary">{name}</span>}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
