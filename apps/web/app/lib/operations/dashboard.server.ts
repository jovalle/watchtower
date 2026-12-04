import { readOperationsActivity, readOperationsLogs } from "./runtime.server";
import {
  POLL_INTERVAL_MS,
  type ActivityHistory,
  type PlaybackActivity,
  type PollSnapshot,
  type SessionSample,
} from "./session.server";
import type { OperationsLog } from "./log.server";

const PAGE_SIZE = 50;
const CHART_BUCKETS = 12;

const rangeHours = { hour: 1, day: 24, week: 168 };

export type ActivityRange = keyof typeof rangeHours;

export function activityRangeStart(range: ActivityRange, now: number): number {
  return now - rangeHours[range] * 3_600_000;
}
export type ActivityView = "overview" | "sessions" | "logs" | "alerts";

export function readActivityQuery(url: URL) {
  const input = url.searchParams;
  const view = input.get("view");
  const range = input.get("range");
  const level = input.get("level");
  const id = input.get("correlation");
  const device = input.get("device");
  return {
    view: (view === "logs" || view === "sessions" || view === "alerts" ? view : "overview") as ActivityView,
    range: (range === "hour" || range === "week" ? range : "day") as ActivityRange,
    page: positiveInteger(input.get("page")) ?? 1,
    viewer: positiveInteger(input.get("viewer")) ?? null,
    device: device && /^[a-f0-9]{64}$/.test(device) ? device : null,
    beforeId: positiveInteger(input.get("before")) ?? null,
    search: input.get("q")?.trim().slice(0, 120) ?? "",
    level: (level === "debug" || level === "info" || level === "warn" || level === "error" ? level : null) as OperationsLog["level"] | null,
    correlationId: id && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(id) ? id : null,
  };
}

function positiveInteger(value: string | null): number | undefined {
  if (!value || !/^\d+$/.test(value)) return undefined;
  const number = Number(value);
  return Number.isSafeInteger(number) && number > 0 ? number : undefined;
}

function currentSession(sample: SessionSample) {
  return {
    id: sample.id, title: sample.title, userName: sample.userName,
    client: sample.client, platform: sample.platform, state: sample.state,
    mode: sample.mode, bandwidthKbps: sample.bandwidthKbps,
  };
}

function historySession(play: PlaybackActivity) {
  return {
    ...currentSession(play.sample), id: play.id, playedMs: play.playedMs,
    firstObservedAtMs: play.firstObservedAtMs, lastObservedAtMs: play.lastObservedAtMs,
    endedAtMs: play.endedAtMs, correlationId: play.correlationIds.at(-1) ?? null,
    sources: play.sources,
  };
}

function coverageOf(history: ActivityHistory, fromMs: number, now: number) {
  const latest = history.polls.at(-1);
  const state = !latest ? "waiting"
    : now - latest.observedAtMs > 2 * POLL_INTERVAL_MS ? "stale"
    : latest.coverage === "unavailable" ? "unavailable"
    : latest.coverage === "incomplete" ? "partial" : "connected";
  let lastObservedAtMs: number | null = null;
  for (let index = history.polls.length - 1; index >= 0; index--) {
    const poll = history.polls[index];
    if (poll.coverage !== "unavailable") {
      lastObservedAtMs = poll.observedAtMs;
      break;
    }
  }
  const gaps = history.gaps.filter((gap) => {
    const withinExpectedStart = gap.fromMs === fromMs && gap.throughMs - fromMs <= POLL_INTERVAL_MS;
    const withinExpectedEnd = state === "connected" && gap.fromMs === latest?.observedAtMs && gap.throughMs === now;
    return !withinExpectedStart && !withinExpectedEnd;
  });
  return { state, lastObservedAtMs, gaps } as const;
}

function concurrencyChart(
  polls: PollSnapshot[],
  gaps: ActivityHistory["gaps"],
  fromMs: number,
  throughMs: number,
) {
  const interval = (throughMs - fromMs) / CHART_BUCKETS;
  const buckets = Array.from({ length: CHART_BUCKETS }, (_, index) => ({
    fromMs: fromMs + index * interval,
    throughMs: fromMs + (index + 1) * interval,
    peak: null as number | null,
  }));
  for (const poll of polls) {
    if (poll.coverage === "unavailable") continue;
    const bucket = buckets[Math.min(buckets.length - 1, Math.floor((poll.observedAtMs - fromMs) / interval))];
    if (bucket) bucket.peak = Math.max(bucket.peak ?? 0, poll.sessions.length);
  }
  return buckets.map((bucket) => ({
    ...bucket,
    partial: gaps.some((gap) => gap.fromMs < bucket.throughMs && gap.throughMs > bucket.fromMs),
  }));
}

function peakBandwidth(polls: PollSnapshot[]): number | null {
  let peak: number | null = null;
  for (const poll of polls) {
    if (poll.coverage !== "observed" || poll.sessions.some((sample) => sample.bandwidthKbps === null)) continue;
    const total = poll.sessions.reduce((sum, sample) => sum + (sample.bandwidthKbps ?? 0), 0);
    peak = Math.max(peak ?? 0, total);
  }
  return peak;
}

export function loadActivity(serverMachineId: string, range: ActivityRange, now: number) {
  const fromMs = activityRangeStart(range, now);
  const history = readOperationsActivity(serverMachineId, fromMs, now);
  const coverage = coverageOf(history, fromMs, now);
  return {
    history, fromMs,
    coverage: { ...coverage, totalGaps: coverage.gaps.length, gaps: coverage.gaps.slice(-5).reverse() },
    gaps: coverage.gaps,
  };
}

export function overviewOf(data: ReturnType<typeof loadActivity>, now: number) {
  const { coverage, history } = data;
  const latest = history.polls.at(-1);
  const current = coverage.state === "connected" || coverage.state === "partial" ? latest?.sessions ?? [] : [];
  const played = history.sessions.flatMap((play) => play.playedMs === null ? [] : [play.playedMs]);
  return {
    activeStreams: coverage.state === "connected" ? current.length : null,
    transcodes: coverage.state === "connected" && current.every((sample) => sample.mode !== null)
      ? current.filter((sample) => sample.mode === "transcode").length : null,
    playedMs: played.length ? played.reduce((total, play) => total + play, 0) : null,
    peakBandwidthKbps: peakBandwidth(history.polls),
    current: current.slice(0, PAGE_SIZE).map(currentSession),
    currentCount: current.length,
    chart: concurrencyChart(history.polls, data.gaps, data.fromMs, now),
    recentLogs: readOperationsLogs({ limit: 5 }),
  };
}

type PlaybackFilters = Pick<ReturnType<typeof readActivityQuery>, "viewer" | "device">;

export function filterPlayback(sessions: PlaybackActivity[], { viewer, device }: PlaybackFilters): PlaybackActivity[] {
  return sessions.filter(({ sample }) => (viewer === null || sample.plexUserId === viewer) &&
    (device === null || sample.deviceId === device));
}

export function sessionsOf(history: ActivityHistory, query: ReturnType<typeof readActivityQuery>) {
  const viewerNames = new Map<number, string>();
  const deviceNames = new Map<string, string>();
  for (const { sample } of history.sessions) {
    if (sample.plexUserId !== null) viewerNames.set(sample.plexUserId, sample.userName ?? `Plex user ${sample.plexUserId}`);
    if (sample.deviceId) deviceNames.set(sample.deviceId, sample.client ?? sample.platform ?? "Plex Client");
  }
  const recent = filterPlayback(history.sessions, query).sort((first, second) => second.lastObservedAtMs - first.lastObservedAtMs);
  const pages = Math.max(1, Math.ceil(recent.length / PAGE_SIZE));
  const page = Math.min(query.page, pages);
  const viewers = [...viewerNames].map(([id, label]) => ({ id, label })).sort((a, b) => a.label.localeCompare(b.label));
  const devices = [...deviceNames].map(([id, label]) => ({ id, label: `${label} (${id.slice(0, 6)})` }))
    .sort((a, b) => a.label.localeCompare(b.label));
  return {
    page, pages, total: recent.length, viewers, devices,
    rows: recent.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE).map(historySession),
  };
}

export function logsOf({ search, level, correlationId, beforeId }: ReturnType<typeof readActivityQuery>) {
  const rows = readOperationsLogs({ limit: PAGE_SIZE + 1, search, level: level ?? undefined, correlationId: correlationId ?? undefined, beforeId: beforeId ?? undefined });
  return {
    rows: rows.slice(0, PAGE_SIZE),
    nextBeforeId: rows.length > PAGE_SIZE ? rows[PAGE_SIZE - 1].id : null,
  };
}
