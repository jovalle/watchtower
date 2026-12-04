import { json, redirect, type LoaderFunctionArgs } from "@remix-run/node";
import { Form, Link, useLoaderData, useRevalidator } from "@remix-run/react";
import { useEffect, useRef, useState } from "react";
import { Container, PageHeader } from "~/components/layout";
import { RequestModal } from "~/components/media/RequestModal";
import { actionClass, controlClass, inputClass, Pagination } from "~/components/seerr/SeerrPage";
import { requireUser } from "~/lib/auth/user.server";
import { boxOfficeEnabled, chartHistory, chartWeek, isChartLate } from "~/lib/boxoffice/chart.server";
import { enrichChart, type ResolvedChartMovie } from "~/lib/boxoffice/discovery.server";
import { boxOfficeRulesConfigured } from "~/lib/boxoffice/rules.server";
import { formatWeekendGross } from "~/lib/boxoffice/format";
import { nativePlexClient } from "~/lib/native/catalog.server";
import { resolveRequestPrincipal } from "~/lib/native/principal.server";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { getUserSettings } from "~/lib/settings/storage.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";

const headers = { "Cache-Control": "private, no-store" };
export const meta = () => [{ title: "Weekend Box Office | Watchtower" }];

export async function loader({ request }: LoaderFunctionArgs) {
  const user = await requireUser(request);
  if ((await getUserSettings(user.id))?.preferences.discoveryDisabled) throw redirect("/app/watch");
  if (!boxOfficeEnabled()) throw new Response("Weekend Box Office is unavailable.", { status: 404, headers });
  const principal = await resolveRequestPrincipal(request, { allowCookie: true });
  const params = new URL(request.url).searchParams;
  const history = await chartHistory().catch(() => ({ charts: [], refreshFailed: true }));
  const selected = chartWeek(history.charts, params.get("market"), params.get("week"));
  const latest = history.charts.find(({ market }) => market === selected.chart?.market);
  const perPage = 20;
  const pages = Math.ceil(selected.entries.length / perPage);
  const requestedPage = Number(params.get("page") ?? "1");
  const page = Number.isSafeInteger(requestedPage) && requestedPage > 0 ? Math.min(requestedPage, pages || 1) : 1;
  const rows = await enrichChart(selected.entries.slice((page - 1) * perPage, page * perPage), principal, nativePlexClient(principal), createTMDBClient());
  return json({
    chart: selected.chart ? {
      market: selected.chart.market, currency: selected.chart.currency, source: selected.chart.source,
      start: selected.chart.start, end: selected.chart.end, publishedAt: selected.chart.publishedAt,
    } : null,
    rows, page, pages, markets: selected.markets, weeks: selected.weeks,
    refreshFailed: history.refreshFailed,
    late: latest ? isChartLate(latest) : false,
    nativeRequests: nativeRequestsEnabled(),
    canPreviewRule: principal.isOwner && boxOfficeRulesConfigured(),
  }, { headers });
}

const dateFormat = new Intl.DateTimeFormat("en-US", { month: "short", day: "numeric", year: "numeric", timeZone: "UTC" });
const timestampFormat = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeStyle: "short", timeZone: "UTC" });
const marketNames = new Intl.DisplayNames(["en"], { type: "region" });
const marketName = (code: string) => code === "WW" ? "Worldwide" : marketNames.of(code) ?? code;
const dateRange = (start: string, end: string) => dateFormat.formatRange(new Date(start), new Date(end));

function movementLabel(movement: number | "new" | null) {
  if (movement === null) return null;
  if (movement === "new") return "New";
  if (movement > 0) return `Up ${movement}`;
  if (movement < 0) return `Down ${-movement}`;
  return "No change";
}

export default function BoxOfficePage() {
  const { chart, rows, page, pages, markets, weeks, refreshFailed, late, nativeRequests, canPreviewRule } = useLoaderData<typeof loader>();
  const revalidator = useRevalidator();
  const [selected, setSelected] = useState<{ rank: number; movie: ResolvedChartMovie } | null>(null);
  const [submitted, setSubmitted] = useState<number | null>(null);
  const returnFocus = useRef<number | null>(null);
  useEffect(() => {
    if (selected === null && returnFocus.current !== null) {
      document.getElementById(`box-office-request-${returnFocus.current}`)?.focus();
      returnFocus.current = null;
    }
  }, [selected, submitted]);
  useEffect(() => {
    if (submitted !== null && rows.some(({ movie }) => movie?.tmdbId === submitted && movie.action.kind !== "request")) {
      setSubmitted(null);
    }
  }, [rows, submitted]);

  return (
    <Container size="wide" className="pb-16 pt-8">
      <PageHeader title="Weekend Box Office" description={chart
        ? `${dateRange(chart.start, chart.end)} · ${marketName(chart.market)} · ${chart.currency}` : undefined}
        actions={<>
          {canPreviewRule && <Link to="/app/discover/boxoffice/rules" className={controlClass}>Preview Automatic Adds</Link>}
          <Link to="/app/discover" className={controlClass}>Discover</Link>
        </>}
      />
      {!chart && !refreshFailed && <p role="status">No box office chart is available yet.</p>}
      {refreshFailed && <p role="status" className="mb-5 rounded-lg border border-border-emphasis bg-background-elevated p-4">
        {chart ? "The chart source is unavailable. Showing the last saved chart." : "The chart source is unavailable. Check again when it has been refreshed."}
      </p>}
      {chart && !refreshFailed && late && <p role="status" className="mb-5 text-foreground-secondary">A newer chart has not arrived for this market.</p>}
      {chart && (
        <>
          <Form key={`${chart.market}:${chart.start}`} method="get" className="mb-6 flex flex-wrap items-end gap-3">
            <label className="grid gap-1 text-sm">
              Market
              <select name="market" defaultValue={chart.market} className={inputClass}>
                {markets.map((market) => <option key={market} value={market}>{marketName(market)}</option>)}
              </select>
            </label>
            <label className="grid gap-1 text-sm">
              Chart Week
              <select name="week" defaultValue={chart.start} className={inputClass}>
                {weeks.map(({ start, end }) => <option key={start} value={start}>{dateRange(start, end)}</option>)}
              </select>
            </label>
            <button type="submit" className={controlClass}>View Chart</button>
          </Form>
          <ol className="grid grid-cols-2 gap-x-3 gap-y-7 sm:grid-cols-3 md:gap-x-5 lg:grid-cols-4 2xl:grid-cols-5">
            {rows.map(({ title, rank, year, grossMinor, movement, movie }) => {
              const label = movementLabel(movement);
              const details = movie ? `/app/media/movie/tmdb-${movie.tmdbId}` : null;
              const action = movie?.action;
              const actionId = `box-office-request-${rank}`;
              const titleId = `box-office-title-${rank}`;
              const poster = (
                <div className="relative aspect-[2/3] overflow-hidden rounded-lg bg-background-elevated ring-1 ring-inset ring-border-subtle">
                  {movie?.posterUrl
                    ? <img className="size-full object-cover" src={movie.posterUrl} loading="lazy" alt="" />
                    : <div className="grid size-full content-center break-words px-3 text-center font-semibold text-foreground-secondary">{title}</div>}
                  <span className="absolute left-2 top-2 rounded bg-black/85 px-2 py-1 text-sm font-bold tabular-nums text-white">#{rank}</span>
                </div>
              );
              return (
                <li key={rank} className="flex min-w-0 flex-col">
                  {details ? (
                    <Link to={details} aria-labelledby={titleId} className="rounded-lg transition hover:brightness-110 focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary motion-reduce:transition-none">{poster}</Link>
                  ) : poster}
                  <h2 id={titleId} className="mt-2 break-words text-sm font-semibold sm:text-base">{title}{year ? <span className="font-normal text-foreground-muted"> ({year})</span> : null}</h2>
                  <p className="mb-2 flex flex-wrap items-center gap-x-2 text-sm tabular-nums text-foreground-secondary">
                    <span>{formatWeekendGross(grossMinor, chart.currency)}</span>{label && <span>{label}</span>}
                  </p>
                  <div className="mt-auto">
                    {action?.kind === "play" ? (
                      <Link to={`/app/watch/${encodeURIComponent(action.ratingKey)}`} className={`${controlClass} w-full`} aria-describedby={titleId}>Play</Link>
                    ) : action?.kind === "view" || (movie && movie.tmdbId === submitted) ? (
                      <Link id={actionId} to="/app/requests" className={`${controlClass} w-full`} aria-describedby={titleId}>View Request</Link>
                    ) : movie && action?.kind === "request" ? (
                      <button type="button" id={actionId} className={`${actionClass} w-full`} aria-describedby={titleId} onClick={() => setSelected({ rank, movie })}>Quick Request</button>
                    ) : !movie && <p className="text-sm text-foreground-muted">Title match unavailable.</p>}
                  </div>
                </li>
              );
            })}
          </ol>
          <Pagination page={page} pages={pages} />
          <p className="mt-6 break-words text-sm text-foreground-secondary">
            {chart.source} · Published <time dateTime={chart.publishedAt}>{timestampFormat.format(new Date(chart.publishedAt))} UTC</time>
          </p>
        </>
      )}
      {selected && <RequestModal
        item={{
          tmdbId: selected.movie.tmdbId,
          type: "movie",
          title: selected.movie.title,
          year: selected.movie.year,
          posterUrl: selected.movie.posterUrl,
          tmdbUrl: `https://www.themoviedb.org/movie/${selected.movie.tmdbId}`,
        }}
        onClose={() => setSelected(null)}
        quickRequest={{
          library: nativeRequests ? "Movies (destination selected during review)" : "Movies (configured by your request service)",
          onSubmitted: () => {
            setSubmitted(selected.movie.tmdbId);
            returnFocus.current = selected.rank;
            setSelected(null);
            revalidator.revalidate();
          },
        }}
      />}
    </Container>
  );
}
