import { json, redirect, type HeadersFunction, type LoaderFunctionArgs } from "@remix-run/node";
import { Form, Link, useLoaderData, useNavigation } from "@remix-run/react";
import { Container, PageHeader } from "~/components/layout";
import { Button } from "~/components/ui/Button";
import { getSession, requireServerToken } from "~/lib/auth/session.server";
import { requireUser } from "~/lib/auth/user.server";
import { getServerConfig } from "~/lib/config/server-config.server";
import { env } from "~/lib/env.server";
import { PlexClient } from "~/lib/plex/client.server";
import { readProfileWatchTime } from "~/lib/operations/runtime.server";
import { getViewingStats, type ViewingKind } from "~/lib/stats/viewing.server";

const privateHeaders = { "Cache-Control": "private, no-store" };
export const headers: HeadersFunction = () => privateHeaders;
export const meta = () => [{ title: "Viewing Stats | Watchtower" }];

export async function loader({ request }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const session = await getSession(request);
  const config = getServerConfig();
  if (!config) throw redirect("/setup", { headers: privateHeaders });
  if (session.get("serverMachineId") !== config.machineIdentifier) {
    throw redirect("/auth/redirect", { headers: privateHeaders });
  }

  const viewer = await requireUser(request);
  const client = new PlexClient({ serverUrl: config.serverUrl, token, clientId: env.PLEX_CLIENT_ID });
  const refresh = new URL(request.url).searchParams.get("refresh") === "1";
  const stats = await getViewingStats(client, { machineId: config.machineIdentifier, userId: viewer.id, token }, refresh);
  const watchTimeMs = readProfileWatchTime({
    serverMachineId: config.machineIdentifier, accountUserId: viewer.id, profileUserId: viewer.id,
  });
  return json({ ...stats, watchTimeMs }, { headers: privateHeaders });
}

const labels: Record<ViewingKind, string> = { movies: "Movies", series: "Series", episodes: "Episodes" };
const numbers = new Intl.NumberFormat("en-US");
const dates = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeZone: "UTC" });
const panel = "min-w-0 overflow-hidden rounded-xl border border-border-emphasis bg-background-secondary";

function countLabel(count: number | null): string {
  return count === null ? "Unavailable" : numbers.format(count);
}

function watchTimeLabel(ms: number): string {
  if (ms === 0) return "0 Seconds";
  const seconds = Math.floor(ms / 1000);
  if (seconds < 1) return "Under a Second";
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  return hours > 0 ? `${hours}h ${minutes}m` : minutes > 0 ? `${minutes}m ${seconds % 60}s` : `${seconds}s`;
}

export default function ViewingStats() {
  const { counts, catalogCoverage, recent, recentCoverage, watchTimeMs } = useLoaderData<typeof loader>();
  const busy = useNavigation().state !== "idle";

  return (
    <Container size="wide" className="pb-16 pt-6">
      <PageHeader title="Viewing Stats" description="Your activity and the titles available to your Plex profile."
        actions={<Form method="get">
          <input type="hidden" name="refresh" value="1" />
          <Button size="sm" variant="secondary" type="submit" disabled={busy}>Refresh</Button>
        </Form>} />
      <div className="grid min-w-0 gap-4" aria-busy={busy}>
        {busy && <span role="status" className="sr-only">Loading Viewing Stats</span>}
        <section className={panel} aria-labelledby="catalog-stats">
          <h2 className="px-4 py-4 text-lg font-semibold sm:px-5" id="catalog-stats">Library Overview</h2>
          {catalogCoverage !== "complete" && <p className="px-4 pb-4 text-sm text-foreground-muted sm:px-5">
            {catalogCoverage === "partial" ? "Plex did not report totals for every library." : "Plex library totals are unavailable."}
          </p>}
          <dl className="grid divide-y divide-border-emphasis border-t border-border-emphasis sm:grid-cols-3 sm:divide-x sm:divide-y-0">
            {(Object.keys(labels) as ViewingKind[]).map((kind) => (
              <div className="min-w-0 space-y-1 px-4 py-4 sm:px-5" key={kind}>
                <dt className="text-sm font-medium text-foreground-secondary">{labels[kind]}</dt>
                <dd className="break-words text-xl font-semibold tabular-nums sm:text-2xl">{countLabel(counts[kind].count)}</dd>
                <dd className="text-sm text-foreground-muted">{counts[kind].watched === null
                  ? "Watch status unavailable"
                  : `${countLabel(counts[kind].watched)} watched · ${countLabel(counts[kind].unwatched)} unwatched`}</dd>
              </div>
            ))}
          </dl>
          <p className="border-t border-border-emphasis px-4 py-3 text-sm text-foreground-muted sm:px-5">Plex marks a series watched when all its episodes are watched.</p>
        </section>
        <section className={panel} aria-labelledby="recent-viewing">
          <h2 className="px-4 py-4 text-lg font-semibold sm:px-5" id="recent-viewing">Recent Viewing</h2>
          {recentCoverage !== "complete" && <p className="px-4 pb-4 text-sm text-foreground-muted sm:px-5">
            {recent.length ? "Some libraries did not report recent activity." : "Recent viewing activity is unavailable."}
          </p>}
          {recentCoverage === "complete" && recent.length === 0 && <p className="px-4 pb-4 text-sm text-foreground-muted sm:px-5">Plex has no recent viewing activity for your profile.</p>}
          {recent.length > 0 && (
            <ul className="divide-y divide-border-emphasis border-t border-border-emphasis">
              {recent.map((item) => {
                const viewedAt = new Date(item.viewedAtMs);
                return (
                  <li key={item.ratingKey}>
                    <Link className="flex min-h-11 flex-wrap items-center justify-between gap-x-4 gap-y-1 px-4 py-3 hover:bg-background-elevated focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent-primary sm:px-5"
                      to={`/app/media/${item.type}/${item.ratingKey}`}>
                      <div className="min-w-0">
                        <p className="break-words font-medium">{item.title}</p>
                        <p className="break-words text-sm text-foreground-muted">{item.seriesTitle ?? (item.type === "episode" ? "Episode" : "Movie")}</p>
                      </div>
                      <time className="text-sm tabular-nums text-foreground-muted" dateTime={viewedAt.toISOString()}>
                        {dates.format(viewedAt)} UTC
                      </time>
                    </Link>
                  </li>
                );
              })}
            </ul>
          )}
        </section>
        <section className={`${panel} px-4 py-4 sm:px-5`} aria-labelledby="viewing-time">
          <h2 className="text-lg font-semibold" id="viewing-time">Watch Time</h2>
          {watchTimeMs === null
            ? <p className="mt-1 text-sm text-foreground-muted">Watch time is unavailable for your profile.</p>
            : <>
                <p className="mt-2 text-xl font-semibold tabular-nums">{watchTimeLabel(watchTimeMs)}</p>
                <p className="mt-1 text-sm text-foreground-muted">Observed on Watchtower in the last seven days.</p>
              </>}
        </section>
      </div>
    </Container>
  );
}
