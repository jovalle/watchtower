import { json, type ActionFunctionArgs, type HeadersFunction, type LoaderFunctionArgs } from "@remix-run/node";
import { Form, Link, useActionData, useLoaderData, useNavigation, useRevalidator } from "@remix-run/react";
import { Container, PageHeader, SectionNavigation } from "~/components/layout";
import { Button, buttonStyles } from "~/components/ui/Button";
import { alertLimits, isAlertRuleId, type AlertRuleId } from "~/lib/operations/alerts";
import { operationsPrivateHeaders as privateHeaders, requireOperationsOwner } from "~/lib/operations/owner.server";
import { configureOperationsAlert, readOperationsAlerts } from "~/lib/operations/runtime.server";
import { POLL_INTERVAL_MS } from "~/lib/operations/session.server";
import { requireSameOrigin } from "~/lib/rooms/http.server";
import {
  loadActivity,
  logsOf,
  overviewOf,
  readActivityQuery,
  sessionsOf,
  type ActivityRange,
  type ActivityView,
} from "~/lib/operations/dashboard.server";

export const headers: HeadersFunction = () => privateHeaders;
export const meta = () => [{ title: "Server Activity | Watchtower" }];

interface ActivityData {
  query: ReturnType<typeof readActivityQuery>;
  view: ActivityView;
  range: ActivityRange;
  coverage: ReturnType<typeof loadActivity>["coverage"] | null;
  overview: ReturnType<typeof overviewOf> | null;
  sessions: ReturnType<typeof sessionsOf> | null;
  logs: ReturnType<typeof logsOf> | null;
  alerts: ReturnType<typeof alertsOf> | null;
  error: string | null;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const config = await requireOperationsOwner(request);
  const query = readActivityQuery(new URL(request.url));
  const { view, range } = query;
  const data: ActivityData = { query, view, range, coverage: null, overview: null, sessions: null, logs: null, alerts: null, error: null };
  try {
    if (view === "logs") return json({ ...data, logs: logsOf(query) }, { headers: privateHeaders });
    const now = Date.now();
    if (view === "alerts") return json({ ...data, alerts: alertsOf(config.machineIdentifier, now) }, { headers: privateHeaders });
    const activity = loadActivity(config.machineIdentifier, range, now);
    data.coverage = activity.coverage;
    if (view === "overview") data.overview = overviewOf(activity, now);
    else data.sessions = sessionsOf(activity.history, query);
    return json(data, { headers: privateHeaders });
  } catch {
    return json({ ...data, error: "Server activity is temporarily unavailable." }, { status: 503, headers: privateHeaders });
  }
}

function alertsOf(serverId: string, now: number) {
  const state = readOperationsAlerts(serverId);
  return {
    ...state,
    rules: state.rules.map((rule) => {
      const maxAge = rule.ruleId === "job_failures" ? 15 * 60_000 : 2 * POLL_INTERVAL_MS;
      const stale = rule.observedAtMs === null || now - rule.observedAtMs > maxAge;
      return { ...rule, observed: stale ? null : rule.observed };
    }),
  };
}

function boundedNumber(value: FormDataEntryValue | null, max: number): number | null {
  if (typeof value !== "string" || !/^\d+$/.test(value)) return null;
  const number = Number(value);
  return Number.isSafeInteger(number) && number >= 1 && number <= max ? number : null;
}

export async function action({ request }: ActionFunctionArgs) {
  const config = await requireOperationsOwner(request);
  if (request.method !== "POST") {
    return json({ message: "Use POST to change an alert rule.", ruleId: null, ok: false }, { status: 405, headers: privateHeaders });
  }
  if (requireSameOrigin(request)) {
    return json({ message: "This request did not come from Watchtower.", ruleId: null, ok: false }, { status: 403, headers: privateHeaders });
  }
  const form = await request.formData().catch(() => null);
  const ruleId = form?.get("ruleId") ?? null;
  const threshold = boundedNumber(form?.get("threshold") ?? null, alertLimits.maxThreshold);
  const cooldownMinutes = boundedNumber(form?.get("cooldownMinutes") ?? null, alertLimits.maxCooldownMinutes);
  if (!isAlertRuleId(ruleId) || threshold === null || cooldownMinutes === null) {
    return json({ message: "Enter a threshold from 1 to 100 and a cooldown from 1 to 1440 minutes.",
      ruleId: isAlertRuleId(ruleId) ? ruleId : null, ok: false }, { status: 400, headers: privateHeaders });
  }
  try {
    configureOperationsAlert(config.machineIdentifier, ruleId, { enabled: form?.get("enabled") === "on", threshold, cooldownMinutes }, config.adminUserId);
    return json({ message: "Alert rule saved.", ruleId, ok: true }, { headers: privateHeaders });
  } catch {
    return json({ message: "Could not save the alert rule. Try again.", ruleId, ok: false }, { status: 503, headers: privateHeaders });
  }
}

const ranges: Array<{ value: ActivityRange; label: string }> = [
  { value: "hour", label: "Last Hour" }, { value: "day", label: "Last 24 Hours" }, { value: "week", label: "Last 7 Days" },
];
const sections: Array<{ label: string; value: ActivityView }> = [
  { label: "Overview", value: "overview" }, { label: "Sessions", value: "sessions" }, { label: "Logs", value: "logs" }, { label: "Alerts", value: "alerts" },
];

const controls = "min-h-11 min-w-0 rounded-md border border-border-emphasis bg-background-elevated px-3 py-2 text-sm text-foreground-primary focus:border-accent-primary focus:outline-none focus:ring-1 focus:ring-accent-primary";
const panelClass = "min-w-0 overflow-hidden rounded-xl border border-border-emphasis bg-background-secondary";
const linkClass = buttonStyles({ variant: "secondary", size: "sm" });
const dateFormatter = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeStyle: "short", timeZone: "UTC" });
const hourFormatter = new Intl.DateTimeFormat("en-US", { hour: "numeric", minute: "2-digit", timeZone: "UTC" });

function href(view: ActivityView, params: Record<string, string | number | null | undefined> = {}) {
  const search = new URLSearchParams({ view });
  for (const [key, value] of Object.entries(params)) {
    if (value != null && value !== "") search.set(key, String(value));
  }
  return `/app/activity?${search}`;
}

function Time({ ms }: { ms: number }) {
  return <time className="tabular-nums" dateTime={new Date(ms).toISOString()}>{dateFormatter.format(ms)} UTC</time>;
}

function duration(ms: number | null): string {
  if (ms === null) return "Unknown";
  const seconds = Math.floor(ms / 1_000);
  const minutes = Math.floor(seconds / 60);
  const hours = Math.floor(minutes / 60);
  return hours > 0 ? `${hours}h ${minutes % 60}m` : minutes > 0 ? `${minutes}m ${seconds % 60}s` : `${seconds}s`;
}

function bandwidth(kbps: number | null): string {
  return kbps === null ? "Unknown" : kbps >= 1000 ? `${(kbps / 1000).toFixed(1)} Mbps` : `${kbps} kbps`;
}

const coverageLabels = {
  connected: "Plex Connected",
  partial: "Partial Coverage",
  stale: "Collector Stale",
  unavailable: "Plex Unavailable",
  waiting: "Awaiting First Sample",
};

function Coverage({ data }: { data: NonNullable<ActivityData["coverage"]> }) {
  if (data.totalGaps === 0 && data.state === "connected") return null;
  return (
    <aside aria-label="Collection Coverage" className="rounded-xl border border-border-emphasis px-4 py-2 text-sm">
      {data.gaps.length > 0 ? (
        <details>
          <summary className="min-h-11 cursor-pointer content-center font-medium text-foreground-secondary focus-visible:outline-accent-primary">
            {data.totalGaps} collection {data.totalGaps === 1 ? "gap" : "gaps"} in this range
          </summary>
          <ol className="space-y-2 pb-2 text-foreground-muted">
            {data.gaps.map(({ fromMs, throughMs }) => (
              <li key={`${fromMs}:${throughMs}`}><Time ms={fromMs} /> to <Time ms={throughMs} /></li>
            ))}
          </ol>
          {data.totalGaps > data.gaps.length && <p className="pb-2 text-foreground-muted">Showing the five most recent gaps.</p>}
          {data.lastObservedAtMs !== null && <p className="pb-2 text-foreground-muted">Last observation <Time ms={data.lastObservedAtMs} /></p>}
        </details>
      ) : data.lastObservedAtMs !== null ? <p className="py-2 text-foreground-muted">Last observation <Time ms={data.lastObservedAtMs} /></p>
        : <p className="py-2 text-foreground-muted">{coverageLabels[data.state]}</p>}
    </aside>
  );
}

function Concurrency({ chart }: { chart: NonNullable<ActivityData["overview"]>["chart"] }) {
  const observedCounts = chart.flatMap((bucket) => bucket.peak === null ? [] : [bucket.peak]);
  const peak = observedCounts.length ? Math.max(...observedCounts) : null;
  const scale = Math.max(1, peak ?? 0);
  return (
    <section className={`${panelClass} p-4 sm:p-5`} aria-labelledby="concurrency-title">
      <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <h2 id="concurrency-title" className="text-lg font-semibold">Concurrent Streams</h2>
        <p className="text-sm tabular-nums text-foreground-muted">Observed peak {peak ?? "unknown"}</p>
      </div>
      <figure className="mt-4">
        <ol className="grid h-36 grid-cols-12 items-end gap-1 border-b border-border-emphasis sm:gap-2" aria-label="Peak Observed Streams by Interval">
          {chart.map(({ fromMs, throughMs, peak, partial }) => {
            const label = `${dateFormatter.format(fromMs)} UTC to ${dateFormatter.format(throughMs)} UTC. ${peak === null ? "No observation" : `${peak} peak concurrent streams`}.${partial ? " Contains a coverage gap." : ""}`;
            return (
              <li key={fromMs} title={label} className="flex h-full min-w-0 items-end">
                <span className="sr-only">{label}</span>
                <span
                  aria-hidden="true"
                  className={`w-full rounded-t-sm ${partial ? "border border-dashed border-foreground-muted bg-background-elevated" : "bg-accent-primary/75"}`}
                  style={{ height: peak ? `${(peak / scale) * 100}%` : 5 }}
                />
              </li>
            );
          })}
        </ol>
        <figcaption className="mt-2 flex flex-wrap justify-between gap-x-3 gap-y-1 text-xs text-foreground-muted">
          <span>{hourFormatter.format(chart[0].fromMs)} UTC</span>
          <span>Dashed bars mark gaps</span>
          <span>Now</span>
        </figcaption>
      </figure>
    </section>
  );
}

const modeLabels = { direct_play: "Direct Play", direct_stream: "Direct Stream", transcode: "Transcode" };
const stateLabels = { playing: "Playing", paused: "Paused", buffering: "Buffering", stopped: "Stopped" };

function Mode({ mode }: { mode: keyof typeof modeLabels | null }) {
  const tone = mode === "transcode" ? "bg-amber-300/10 text-amber-200"
    : mode === "direct_play" ? "bg-emerald-300/10 text-emerald-200"
    : "bg-white/10 text-foreground-secondary";
  return <span className={`inline-block rounded px-2 py-0.5 text-xs font-medium ${tone}`}>{mode ? modeLabels[mode] : "Unknown"}</span>;
}

function Overview({ data, coverage }: { data: NonNullable<ActivityData["overview"]>; coverage: NonNullable<ActivityData["coverage"]> }) {
  const stats = [
    { label: "Active Streams", value: data.activeStreams ?? "Unknown" },
    { label: "Transcoding", value: data.transcodes ?? "Unknown" },
    { label: "Observed Playback Time", value: duration(data.playedMs) },
    { label: "Observed Peak Bandwidth", value: bandwidth(data.peakBandwidthKbps) },
  ];
  return (
    <>
      <dl className="grid grid-cols-2 gap-x-4 gap-y-4 rounded-xl border border-border-emphasis bg-background-secondary p-4 sm:grid-cols-4 sm:p-5">
        {stats.map(({ label, value }) => (
          <div className="min-w-0" key={label}>
            <dt className="text-xs text-foreground-muted sm:text-sm">{label}</dt>
            <dd className="mt-1 break-words text-xl font-semibold tabular-nums sm:text-2xl">{value}</dd>
          </div>
        ))}
      </dl>
      <div className="grid min-w-0 gap-4 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
        <div className="grid min-w-0 content-start gap-4">
          <Concurrency chart={data.chart} />
          <section className={panelClass} aria-labelledby="now-playing-title">
            <h2 className="px-4 pt-4 text-lg font-semibold sm:px-5" id="now-playing-title">Now Playing</h2>
            {data.current.length === 0 ? (
              <p className="p-4 text-sm text-foreground-muted sm:px-5">{coverage.state === "connected"
                ? "Plex reported no active streams." : "Current sessions are unavailable."}</p>
            ) : (
              <ul className="mt-3 divide-y divide-border-emphasis">
                {data.current.map((session) => (
                  <li key={session.id} className="flex flex-wrap items-start justify-between gap-2 px-4 py-3 sm:px-5">
                    <div className="min-w-0 flex-1">
                      <p className="break-words font-medium">{session.title ?? "Unknown Title"}</p>
                      <p className="break-words text-sm text-foreground-muted">
                        {[session.userName, session.client, session.platform].filter(Boolean).join(" / ") || "Unknown viewer or client"}
                      </p>
                    </div>
                    <div className="min-w-0 text-right text-xs text-foreground-muted">
                      <Mode mode={session.mode} />
                      <p className="mt-1">{session.state ? stateLabels[session.state] : "Unknown"} / {bandwidth(session.bandwidthKbps)}</p>
                    </div>
                  </li>
                ))}
              </ul>
            )}
            {data.currentCount > data.current.length && <p className="px-4 pb-4 text-sm text-foreground-muted">Showing {data.current.length} of {data.currentCount} streams.</p>}
          </section>
        </div>
        <section className={`${panelClass} self-start`} aria-labelledby="recent-events-title">
          <div className="flex flex-wrap items-center justify-between gap-x-2 gap-y-1 px-4 py-2 sm:px-5">
            <h2 className="text-lg font-semibold" id="recent-events-title">Recent Events</h2>
            <Link to={href("logs")} className={buttonStyles({ variant: "ghost", size: "sm" })}>View Logs</Link>
          </div>
          <LogRows rows={data.recentLogs} compact />
        </section>
      </div>
    </>
  );
}

function Sessions({ data, query, busy }: { data: NonNullable<ActivityData["sessions"]>; query: ActivityData["query"]; busy: boolean }) {
  const { range, viewer, device } = query;
  const download = new URLSearchParams({ range });
  if (viewer !== null) download.set("viewer", String(viewer));
  if (device !== null) download.set("device", device);
  return (
    <section className={panelClass} aria-labelledby="session-history-title">
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-4 sm:px-5">
        <h2 className="text-lg font-semibold" id="session-history-title">Playback History</h2>
        <div className="flex flex-wrap items-center gap-3">
          <p className="text-sm tabular-nums text-foreground-muted">{data.total} observed {data.total === 1 ? "play" : "plays"}</p>
          <a className={linkClass} href={`/api/operations/export?${download}`} download>Export CSV</a>
          <a className={linkClass} href={`/api/operations/export?format=evidence&range=${range}`} download>Export Rehearsal Evidence</a>
        </div>
      </div>
      <Form key={`${viewer}:${device}`} method="get" className="flex flex-wrap items-end gap-3 px-4 pb-4 sm:px-5">
        <input type="hidden" name="view" value="sessions" />
        <input type="hidden" name="range" value={range} />
        <label className="flex min-w-0 max-w-full flex-col gap-1 text-sm">
          Viewer<select className={controls} name="viewer" defaultValue={viewer ?? ""} disabled={busy}>
            <option value="">All Viewers</option>
            {data.viewers.map(({ id, label }) => <option key={id} value={id}>{label}</option>)}
            {viewer !== null && !data.viewers.some(({ id }) => id === viewer) && <option value={viewer}>Viewer Unavailable</option>}
          </select>
        </label>
        <label className="flex min-w-0 max-w-full flex-col gap-1 text-sm">
          Device<select className={controls} name="device" defaultValue={device ?? ""} disabled={busy}>
            <option value="">All Devices</option>
            {data.devices.map(({ id, label }) => <option key={id} value={id}>{label}</option>)}
            {device && !data.devices.some(({ id }) => id === device) && <option value={device}>Device Unavailable</option>}
          </select>
        </label>
        <Button type="submit" variant="secondary" size="sm" disabled={busy}>Apply Filters</Button>
      </Form>
      {data.rows.length === 0 ? <p className="px-4 pb-5 text-sm text-foreground-muted sm:px-5">No playback matches this view.</p> : (
        <ul className="divide-y divide-border-emphasis border-t border-border-emphasis">
          {data.rows.map((row) => (
            <li key={row.id} className="grid min-w-0 gap-3 px-4 py-3 sm:grid-cols-[minmax(0,1fr)_minmax(0,1fr)_auto] sm:items-center sm:px-5">
              <div className="min-w-0">
                <p className="break-words font-medium">{row.title ?? "Unknown Title"}</p>
                <p className="break-words text-sm text-foreground-muted">
                  {[row.userName, row.client, row.platform].filter(Boolean).join(" / ") || "Unknown viewer or client"}
                </p>
              </div>
              <div className="min-w-0 text-sm text-foreground-muted">
                <p><Time ms={row.firstObservedAtMs} /></p>
                <p className="flex flex-wrap items-center gap-2"><Mode mode={row.mode} /> <span>{duration(row.playedMs)} observed</span></p>
              </div>
              {row.correlationId && (
                <Link className={`${linkClass} justify-self-start sm:justify-self-end`} to={href("logs", { correlation: row.correlationId })}>
                  View Latest Event
                </Link>
              )}
            </li>
          ))}
        </ul>
      )}
      {data.pages > 1 && (
        <nav aria-label="Playback History Pages" className="flex flex-wrap items-center justify-between gap-3 border-t border-border-emphasis p-4">
          <p className="text-sm text-foreground-muted">Page {data.page} of {data.pages}</p>
          <div className="flex flex-wrap gap-2">
            {data.page > 1 && <Link className={linkClass} to={href("sessions", { range, viewer, device, page: data.page - 1 })}>Newer Plays</Link>}
            {data.page < data.pages && <Link className={linkClass} to={href("sessions", { range, viewer, device, page: data.page + 1 })}>Older Plays</Link>}
          </div>
        </nav>
      )}
    </section>
  );
}

const eventLabels = {
  "request.completed": "HTTP Request Completed",
  "collector.unavailable": "Plex Poll Unavailable",
  "collector.incomplete": "Plex Poll Incomplete",
  "collector.recovered": "Plex Poll Recovered",
  "operations.unavailable": "Storage Unavailable",
  "fulfillment.unavailable": "Fulfillment Worker Unavailable",
  "server.started": "Server Started",
  "server.failed": "Server Failed",
  "timeline.accepted": "Playback Update Accepted",
};
const levelLabels = { debug: "Debug", info: "Info", warn: "Warning", error: "Error" };
const levelClasses = {
  debug: "text-foreground-muted", info: "text-sky-300", warn: "text-amber-200", error: "text-red-300",
};

function LogRows({ rows, compact = false }: { rows: NonNullable<ActivityData["logs"]>["rows"]; compact?: boolean }) {
  if (!rows.length) return <p className="px-4 pb-5 text-sm text-foreground-muted sm:px-5">{compact ? "No events recorded yet." : "No events match this view."}</p>;
  return (
    <ul className="divide-y divide-border-emphasis border-t border-border-emphasis">
      {rows.map((row) => (
        <li key={row.id} className="flex min-w-0 flex-wrap items-start justify-between gap-2 px-4 py-3 sm:px-5">
          <div className="min-w-0">
            {compact ? (
              <Link className="inline-flex min-h-11 max-w-full items-center break-words text-sm font-medium underline-offset-4 hover:underline focus-visible:outline-accent-primary" to={href("logs", { correlation: row.correlationId })}>
                {eventLabels[row.event]}
              </Link>
            ) : <p className="break-words text-sm font-medium">{eventLabels[row.event]}</p>}
            {!compact && <p className="mt-1 text-xs text-foreground-muted">
              {row.event === "request.completed" ? `${row.method} ${row.target} · ${row.status} · ${row.durationMs} ms`
                : row.event === "timeline.accepted" ? `${row.source === "watchtower_web" ? "Watchtower Web" : "Watchtower Android"} / ${stateLabels[row.state]}`
                : row.subsystem}
            </p>}
            {!compact && (
              <Link className="mt-1 inline-flex min-h-11 max-w-full items-center break-all text-xs text-foreground-muted underline underline-offset-4 hover:text-foreground-primary focus-visible:outline-accent-primary" to={href("logs", { correlation: row.correlationId })}>
                <code>{row.correlationId}</code>
              </Link>
            )}
          </div>
          <div className="flex min-w-0 flex-col items-end gap-1 text-xs text-foreground-muted">
            <span className={`font-medium ${levelClasses[row.level]}`}>{levelLabels[row.level]}</span>
            <Time ms={row.timestampMs} />
          </div>
        </li>
      ))}
    </ul>
  );
}

function Logs({ data, query, busy }: { data: NonNullable<ActivityData["logs"]>; query: ActivityData["query"]; busy: boolean }) {
  const params = { q: query.search, level: query.level, correlation: query.correlationId };
  return (
    <section className={panelClass} aria-labelledby="structured-logs-title">
      <div className="space-y-3 p-4 sm:p-5">
        <h2 className="text-lg font-semibold" id="structured-logs-title">Structured Logs</h2>
        <Form key={JSON.stringify(params)} method="get" className="flex flex-wrap items-end gap-3">
          <input type="hidden" name="view" value="logs" />
          {query.correlationId && <input type="hidden" name="correlation" value={query.correlationId} />}
          <label className="flex min-w-0 flex-1 basis-48 flex-col gap-1 text-sm">
            Search Events<input className={controls} type="search" name="q" maxLength={120} defaultValue={query.search} disabled={busy} />
          </label>
          <label className="flex min-w-0 flex-col gap-1 text-sm">
            Log Level<select className={controls} name="level" defaultValue={query.level ?? ""} disabled={busy}>
              <option value="">All Levels</option>
              {Object.entries(levelLabels).map(([level, label]) => <option key={level} value={level}>{label}</option>)}
            </select>
          </label>
          <Button type="submit" size="sm" disabled={busy}>Search</Button>
        </Form>
        {query.correlationId && (
          <p className="flex flex-wrap items-center gap-x-3 text-sm text-foreground-muted">
            Correlation <code className="break-all">{query.correlationId}</code>
            <Link className={buttonStyles({ variant: "ghost", size: "sm" })} to={href("logs", { q: query.search, level: query.level })}>Clear Correlation</Link>
          </p>
        )}
      </div>
      <LogRows rows={data.rows} />
      {(query.beforeId || data.nextBeforeId) && (
        <nav aria-label="Log Pages" className="flex flex-wrap gap-2 border-t border-border-emphasis p-4">
          {query.beforeId && <Link className={linkClass} to={href("logs", params)}>Newest Events</Link>}
          {data.nextBeforeId && <Link className={linkClass} to={href("logs", { ...params, before: data.nextBeforeId })}>Older Events</Link>}
        </nav>
      )}
    </section>
  );
}

const alertLabels: Record<AlertRuleId, { title: string; description: string }> = {
  plex_health: { title: "Plex Health", description: "Consecutive failed polls." },
  transcodes: { title: "Transcoding Load", description: "Simultaneous transcodes in a complete sample." },
  concurrency: { title: "Concurrent Streams", description: "Simultaneous streams in a complete sample." },
  job_failures: { title: "Repeated Job Failures", description: "Failed attempts in the last 15 minutes." },
};

const alertEventLabels = { configured: "Rule Updated", triggered: "Triggered", recovered: "Recovered" };

function Alerts({ data, busy }: { data: NonNullable<ActivityData["alerts"]>; busy: boolean }) {
  const result = useActionData<typeof action>();
  return (
    <>
      {result && result.ruleId === null && <p role="alert" className="p-2 text-red-300">{result.message}</p>}
      <section className={panelClass} aria-labelledby="alert-rules-title">
        <h2 className="px-4 py-4 text-lg font-semibold sm:px-5" id="alert-rules-title">Alert Rules</h2>
        <ul className="divide-y divide-border-emphasis border-t border-border-emphasis">
          {data.rules.map((rule) => {
            const label = alertLabels[rule.ruleId];
            const status = !rule.enabled ? "Disabled" : rule.observed === null ? "Waiting for Signal"
              : rule.active ? "Alerting" : rule.observed >= rule.threshold ? "Cooling Down" : "Clear";
            const updated = result?.ruleId === rule.ruleId ? result : null;
            return (
              <li className="grid gap-3 px-4 py-4 sm:px-5 lg:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]" key={rule.ruleId}>
                <div className="min-w-0">
                  <h3 className="font-medium">{label.title}</h3>
                  <p className="mt-1 text-sm text-foreground-muted">{label.description}</p>
                  <p className="mt-2 text-sm text-foreground-secondary">
                    {status}{rule.observed !== null ? ` · Observed ${rule.observed}` : ""}
                  </p>
                </div>
                <Form
                  key={`${rule.ruleId}:${rule.threshold}:${rule.cooldownMinutes}:${rule.enabled}`}
                  method="post"
                  action={href("alerts")}
                  className="flex min-w-0 flex-wrap items-end gap-3"
                  aria-label={`${label.title} Rule`}
                >
                  <input type="hidden" name="ruleId" value={rule.ruleId} />
                  <label className="inline-flex min-h-11 items-center gap-2 text-sm">
                    <input type="checkbox" name="enabled" defaultChecked={rule.enabled} disabled={busy} className="size-4 accent-accent-primary" /> Enabled
                  </label>
                  <label className="flex min-w-0 flex-col gap-1 text-sm">
                    Threshold<input className={`${controls} w-24`} type="number" name="threshold" min={1} max={alertLimits.maxThreshold} defaultValue={rule.threshold} required disabled={busy} />
                  </label>
                  <label className="flex min-w-0 flex-col gap-1 text-sm">
                    Cooldown (Minutes)<input className={`${controls} w-28`} type="number" name="cooldownMinutes" min={1} max={alertLimits.maxCooldownMinutes} defaultValue={rule.cooldownMinutes} required disabled={busy} />
                  </label>
                  <Button type="submit" variant="secondary" size="sm" disabled={busy}>Save Rule</Button>
                  {updated && <p className={`basis-full text-sm ${updated.ok ? "text-emerald-200" : "text-red-300"}`} role={updated.ok ? "status" : "alert"}>{updated.message}</p>}
                </Form>
              </li>
            );
          })}
        </ul>
      </section>
      <section className={panelClass} aria-labelledby="alert-audit-title">
        <h2 className="px-4 py-4 text-lg font-semibold sm:px-5" id="alert-audit-title">Alert History</h2>
        {data.audit.length === 0 ? <p className="px-4 pb-5 text-sm text-foreground-muted sm:px-5">No alerts or rule changes have been recorded.</p> : (
          <ul className="divide-y divide-border-emphasis border-t border-border-emphasis">
            {data.audit.map((event) => (
              <li className="flex min-w-0 flex-wrap items-start justify-between gap-2 px-4 py-3 sm:px-5" key={event.id}>
                <div className="min-w-0">
                  <p className="break-words text-sm font-medium">{alertLabels[event.ruleId].title} · {alertEventLabels[event.kind]}</p>
                  <p className="mt-1 text-xs text-foreground-muted">{event.observed === null
                    ? `${event.enabled ? "Enabled" : "Disabled"} · Threshold ${event.threshold} · Cooldown ${event.cooldownMinutes} min`
                    : `Observed ${event.observed} · Threshold ${event.threshold}`}</p>
                </div>
                <p className="text-xs text-foreground-muted"><Time ms={event.atMs} /></p>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  );
}

export default function ServerActivityPage() {
  const { view, range, query, coverage, overview, sessions, logs, alerts, error } = useLoaderData<typeof loader>();
  const navigation = useNavigation();
  const revalidator = useRevalidator();
  const busy = navigation.state !== "idle" || revalidator.state !== "idle";
  return (
    <Container size="wide" className="py-8 sm:py-10">
      <PageHeader title="Server Activity"
        actions={<>
          {coverage && <span className={`rounded-md px-2.5 py-1 text-xs font-medium ${coverage.state === "connected"
            ? "bg-emerald-300/10 text-emerald-200" : "bg-amber-300/10 text-amber-200"}`}>{coverageLabels[coverage.state]}</span>}
          <Button type="button" variant="secondary" size="sm" onClick={() => revalidator.revalidate()} disabled={busy}>Refresh</Button>
        </>}
        navigation={<SectionNavigation label="Server Activity Sections" items={sections.map(({ label, value }) => ({
          label, selected: value === view, to: href(value, value === "logs" || value === "alerts" ? {} : { range }),
        }))} />}
      />
      <div className="mt-6 grid gap-4" aria-busy={busy}>
        {(view === "overview" || view === "sessions") && (
          <Form key={`${view}:${range}`} method="get" className="flex flex-wrap items-end gap-2">
            <input type="hidden" name="view" value={view} />
            <label className="flex min-w-0 flex-col gap-1 text-sm">
              Date Range<select className={controls} name="range" defaultValue={range} disabled={busy}>
                {ranges.map(({ value, label }) => <option value={value} key={value}>{label}</option>)}
              </select>
            </label>
            <Button type="submit" variant="secondary" size="sm" disabled={busy}>Apply Range</Button>
          </Form>
        )}
        {busy && <span className="sr-only" role="status">Loading Activity</span>}
        {error && <p role="alert" className="rounded-xl border border-border-emphasis p-4">{error} Use Refresh to try again.</p>}
        {coverage && <Coverage data={coverage} />}
        {overview && coverage && <Overview data={overview} coverage={coverage} />}
        {sessions && <Sessions data={sessions} query={query} busy={busy} />}
        {logs && <Logs data={logs} query={query} busy={busy} />}
        {alerts && <Alerts data={alerts} busy={busy} />}
      </div>
    </Container>
  );
}
