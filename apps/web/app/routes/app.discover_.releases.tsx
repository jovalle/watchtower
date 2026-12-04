import { json, redirect, type LoaderFunctionArgs } from "@remix-run/node";
import { Form, Link, useFetcher, useLoaderData, useNavigation } from "@remix-run/react";
import { useEffect, useState } from "react";
import { Container, PageHeader, SectionNavigation } from "~/components/layout";
import { RequestModal, type RequestableItem } from "~/components/media/RequestModal";
import { TrailerModal } from "~/components/media/TrailerModal";
import { inputClass } from "~/components/seerr/SeerrPage";
import { Button, buttonStyles } from "~/components/ui";
import { requireServerToken } from "~/lib/auth/session.server";
import { requireUser } from "~/lib/auth/user.server";
import { env } from "~/lib/env.server";
import { createSeerrClient } from "~/lib/integrations/seerr.server";
import { PlexClient } from "~/lib/plex/client.server";
import { buildProxiedExternalImageUrl } from "~/lib/plex/images";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { getUserSettings } from "~/lib/settings/storage.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";
import { loadReleases, type ReleaseCard, type ReleaseView } from "~/lib/tmdb/releases.server";
import type { loader as trailerLoader } from "./api.tmdb.trailer";

export const meta = () => [{ title: "Releases | Watchtower" }];
const tabs: Record<ReleaseView, string> = { all: "All", upcoming: "Upcoming", theaters: "In Theaters", streaming: "Streaming" };
const releaseViews = Object.keys(tabs) as ReleaseView[];
const releaseLabels = { theatrical: "Theatrical Release", digital: "Digital Release", premiere: "TV Premiere" };
const regionNames = new Intl.DisplayNames("en", { type: "region", fallback: "code" });
const releaseDate = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeZone: "UTC" });
const regions = ["US", "CA", "GB", "AU", "DE", "FR", "IN", "JP", "MX"];

export async function loader({ request }: LoaderFunctionArgs) {
  const [user, token] = await Promise.all([requireUser(request), requireServerToken(request)]);
  if ((await getUserSettings(user.id))?.preferences.discoveryDisabled) throw redirect("/app/watch");
  const params = new URL(request.url).searchParams;
  const selected = params.get("view") as ReleaseView | null;
  const view = selected && releaseViews.includes(selected) ? selected : "all";
  const rawRegion = params.get("region")?.trim().toUpperCase() || "US";
  const region = /^[A-Z]{2}$/.test(rawRegion) ? rawRegion : "US";
  const query = (params.get("q") ?? "").trim().slice(0, 100);
  const tmdb = createTMDBClient();
  const plex = new PlexClient({ serverUrl: env.PLEX_SERVER_URL, clientId: env.PLEX_CLIENT_ID, token });
  const result = tmdb ? await loadReleases(tmdb, view, region, query) : { items: [], unavailable: true };
  const items = await Promise.all(result.items.map(async (card) => {
    const { title } = card;
    const matches = await plex.findByTmdbId(title.type, title.id);
    const match = matches.success ? matches.data[0] : undefined;
    return {
      ...card,
      title: { ...title, posterUrl: buildProxiedExternalImageUrl(title.posterUrl) },
      local: match ? { ratingKey: match.ratingKey, viewOffset: match.viewOffset } : null,
      checkedLibrary: matches.success,
    };
  }));
  const requestsEnabled = nativeRequestsEnabled() || Boolean(await createSeerrClient());
  return json({ items, view, region, query, requestsEnabled, unavailable: result.unavailable });
}

function releasesHref(view: ReleaseView, region: string, query = "") {
  const params = new URLSearchParams({ view, region });
  if (query) params.set("q", query);
  return `/app/discover/releases?${params}`;
}

function ReleaseLabel({ card }: { card: ReleaseCard }) {
  if (card.kind === "search") return null;
  if (card.kind === "streaming") return <p className="text-sm font-semibold text-accent-primary">Streaming Now</p>;
  return <p className="text-sm text-foreground-secondary">
    {releaseLabels[card.kind]} · {card.date ? <time dateTime={card.date}>{releaseDate.format(new Date(card.date))}</time> : "Date Pending"}
    {card.days && card.days > 0 ? ` · In ${card.days} ${card.days === 1 ? "Day" : "Days"}` : ""}
  </p>;
}

export default function ReleasesPage() {
  const { items, view, region, query, requestsEnabled, unavailable } = useLoaderData<typeof loader>();
  const [searchInput, setSearchInput] = useState(query);
  const [countryInput, setCountryInput] = useState(region);
  useEffect(() => { setSearchInput(query); setCountryInput(region); }, [query, region]);
  const navigation = useNavigation();
  const [request, setRequest] = useState<RequestableItem | null>(null);
  const [selectedTrailer, setSelectedTrailer] = useState<RequestableItem | null>(null);
  const trailers = useFetcher<typeof trailerLoader>();
  const checkingTrailer = trailers.state !== "idle";
  const sameTrailer = trailers.data?.type === selectedTrailer?.type && trailers.data?.id === selectedTrailer?.tmdbId;
  const pending = navigation.location?.pathname === "/app/discover/releases";
  const attribution = items.some(({ availability }) => availability && availability.providers.length);
  const country = regionNames.of(region);

  return (
    <Container size="wide" className="space-y-6 pb-12 pt-8">
      <PageHeader title="Releases" description={`Browse new releases and find where to watch in ${country}.`}
        actions={<Link to="/app/discover" className={buttonStyles({ variant: "ghost" })}>Discover</Link>} />
      <SectionNavigation label="Release Feeds" items={releaseViews.map((item) => ({
        label: tabs[item], to: releasesHref(item, region, query), selected: view === item,
      }))} />
      <Form method="get" role="search" className="flex flex-wrap items-end gap-3">
        <input type="hidden" name="view" value={view} />
        <label className="flex min-w-48 flex-1 flex-col gap-1 sm:max-w-lg">
          <span className="text-sm">Where to Watch</span>
          <input className={inputClass} type="search" name="q" value={searchInput} onChange={(event) => setSearchInput(event.target.value)} maxLength={100}
            placeholder="Search movies and series" />
        </label>
        <label className="flex w-28 flex-col gap-1">
          <span className="text-sm">Country Code</span>
          <input className={inputClass} name="region" value={countryInput} onChange={(event) => setCountryInput(event.target.value)} required maxLength={2}
            pattern="[A-Za-z]{2}" list="release-regions" />
        </label>
        <datalist id="release-regions">{regions.map((value) =>
          <option key={value} value={value}>{regionNames.of(value)}</option>,
        )}</datalist>
        <Button type="submit" disabled={pending}>Search</Button>
        {query && <Link to={releasesHref(view, region)} className={buttonStyles({ variant: "ghost" })}>Clear Search</Link>}
      </Form>
      {query && <h2 className="text-xl font-semibold">Search Results for “{query}”</h2>}
      {!query && view === "theaters" && <p className="text-sm text-foreground-secondary">Recently released in theaters in {country}. Local showtimes vary.</p>}
      {unavailable && <p role="status" className="rounded-md border border-border-subtle px-4 py-3 text-sm text-foreground-secondary">Some release or streaming information is temporarily unavailable.</p>}
      {checkingTrailer && <p role="status" className="text-sm text-foreground-secondary">Loading Trailer…</p>}
      {selectedTrailer && sameTrailer && !checkingTrailer && !trailers.data?.trailer &&
        <p role="status" className="text-sm text-foreground-secondary">A trailer is unavailable for {selectedTrailer.title}.</p>}
      {!items.length && !unavailable && <h2 className="text-lg font-semibold">{query ? "No Titles Found" : "No Releases Found"}</h2>}
      <ul className="grid gap-5 min-[420px]:grid-cols-2 md:grid-cols-3 xl:grid-cols-4">
        {items.map((card) => {
          const { title, local, availability } = card;
          const item = { tmdbId: title.id, type: title.type, title: title.title, tmdbUrl: title.tmdbUrl, posterUrl: title.posterUrl };
          const details = `/app/media/${title.type}/${local?.ratingKey ?? `tmdb-${title.id}`}?region=${encodeURIComponent(region)}`;
          return <li key={`${title.type}:${title.id}`} className="flex min-w-0 flex-col gap-3 rounded-lg border border-border-subtle bg-background-elevated p-3">
            <Link to={details} className="group flex flex-col gap-2">
              <div className="aspect-[2/3] overflow-hidden rounded-md bg-background-primary">
                {title.posterUrl ? <img src={title.posterUrl} alt="" loading="lazy" className="h-full w-full object-cover" />
                  : <span className="grid h-full place-items-center p-4 text-center text-foreground-secondary">{title.title}</span>}
              </div>
              <h3 className="break-words font-semibold group-hover:text-accent-primary">{title.title}</h3>
            </Link>
            <ReleaseLabel card={card} />
            {availability?.providers.length ? <ul aria-label="Regional Providers" className="flex flex-wrap gap-2">
              {availability.providers.map(({ id, name, offer, logoUrl }) => (
                <li key={`${id}:${offer}`} className="flex items-center gap-1.5 text-xs text-foreground-secondary">
                  {logoUrl && <img src={logoUrl} alt="" loading="lazy" className="h-6 w-6 rounded object-contain" />}
                  {name}
                </li>
              ))}
            </ul> : query && <p className="text-sm text-foreground-secondary">{availability
              ? "No regional offers found." : "Streaming availability is unavailable."}</p>}
            {availability?.link && <a href={availability.link} className="inline-flex min-h-11 items-center self-start text-sm text-accent-primary underline">View Regional Offers</a>}
            <div className="mt-auto flex flex-wrap gap-2">
              {local && title.type === "movie" && <Link className={buttonStyles({ size: "sm" })}
                to={`/app/watch/${local.ratingKey}${local.viewOffset ? `?t=${local.viewOffset}` : ""}`}>
                {local.viewOffset ? "Resume" : "Play"}
              </Link>}
              {local && title.type === "show" && <Link className={buttonStyles({ size: "sm" })} to={details}>View in Library</Link>}
              {!local && requestsEnabled && card.checkedLibrary && <Button type="button" size="sm" onClick={() => setRequest(item)}>Request</Button>}
              <Button type="button" variant="secondary" size="sm" disabled={checkingTrailer} onClick={() => {
                setSelectedTrailer(item);
                trailers.load(`/api/tmdb/trailer?type=${title.type}&id=${title.id}`);
              }}>Trailer</Button>
            </div>
          </li>;
        })}
      </ul>
      {attribution && <p className="text-sm text-foreground-secondary">Streaming data provided by JustWatch.</p>}
      {request && <RequestModal item={request} onClose={() => setRequest(null)} />}
      {selectedTrailer && sameTrailer && !checkingTrailer && trailers.data?.trailer && (
        <TrailerModal youtubeKey={trailers.data.trailer} title={selectedTrailer.title} onClose={() => setSelectedTrailer(null)} />
      )}
    </Container>
  );
}
