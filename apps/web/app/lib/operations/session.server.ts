import { createHash } from "node:crypto";
import type { PlaybackMethod, PlexActiveSession } from "../plex/types";

export const POLL_INTERVAL_MS = 15_000;
const MAX_INTERVAL_MS = 2 * POLL_INTERVAL_MS;
const playbackStates = ["playing", "paused", "buffering", "stopped"] as const;
export type PlaybackState = typeof playbackStates[number];

export interface SessionSample {
  id: string;
  deviceId: string | null;
  plexUserId: number | null;
  userName: string | null;
  ratingKey: string;
  title: string | null;
  client: string | null;
  platform: string | null;
  state: PlaybackState | null;
  mode: PlaybackMethod | null;
  positionMs: number | null;
  durationMs: number | null;
  bandwidthKbps: number | null;
}

export interface PollSnapshot {
  source: "plex_poll";
  serverId: string;
  observedAtMs: number;
  coverage: "observed" | "incomplete" | "unavailable";
  sessions: SessionSample[];
}

interface TimelineInput {
  serverId: string;
  playerId: string;
  ratingKey: string;
  source: "watchtower_web" | "watchtower_native";
  observedAtMs: number;
  state: PlaybackState;
  positionMs: number;
  durationMs: number;
  sequence?: number;
  correlationId: string;
}

export type TimelineEvent = Omit<TimelineInput, "playerId"> & { deviceId: string };
export type ActivitySource = PollSnapshot["source"] | TimelineEvent["source"];

export interface PlaybackActivity {
  id: string;
  sample: SessionSample;
  firstObservedAtMs: number;
  lastObservedAtMs: number;
  endedAtMs: number | null;
  playedMs: number | null;
  sources: ActivitySource[];
  correlationIds: string[];
}

export interface ActivityHistory {
  polls: PollSnapshot[];
  sessions: PlaybackActivity[];
  gaps: Array<{ fromMs: number; throughMs: number }>;
}

export function telemetryId(...identity: unknown[]): string {
  return createHash("sha256").update(JSON.stringify(identity)).digest("hex");
}

function label(value: unknown): string | null {
  return typeof value === "string" && value.trim()
    ? value.trim().slice(0, 200)
    : null;
}

function id(value: unknown): string | null {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0
    ? String(value)
    : label(value);
}

function count(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ? value : null;
}

function mode(item: PlexActiveSession): PlaybackMethod | null {
  const transcode = item.TranscodeSession;
  const { audioDecision, videoDecision, subtitleDecision } = transcode ?? {};
  if (audioDecision === "transcode" || videoDecision === "transcode" || subtitleDecision === "burn") {
    return "transcode";
  }
  if (audioDecision === "copy" || videoDecision === "copy") return "direct_stream";
  if (audioDecision === "directplay" && videoDecision === "directplay") return "direct_play";
  const media = (Array.isArray(item.Media) ? item.Media : []).filter(Boolean);
  const selected = media.find(({ selected }) => selected) ?? (media.length === 1 ? media[0] : undefined);
  const parts = (Array.isArray(selected?.Part) ? selected.Part : []).filter(Boolean);
  const decisions = parts.flatMap(({ Stream }) => (Array.isArray(Stream) ? Stream : []).map((stream) => stream?.decision));
  if (decisions.includes("transcode") || decisions.includes("burn")) return "transcode";
  if (decisions.includes("copy")) return "direct_stream";
  return parts.length > 0 && parts.every(({ decision }) => decision === "directplay") ? "direct_play" : null;
}

export function normalizePoll(
  serverMachineId: string,
  observedAtMs: number,
  items: PlexActiveSession[] | null,
): PollSnapshot {
  const serverId = telemetryId(serverMachineId);
  const sessions = new Map<string, SessionSample>();
  let coverage: PollSnapshot["coverage"] = items ? "observed" : "unavailable";
  for (const item of items ?? []) {
    const key = id(item?.Session?.id) ?? id(item?.sessionKey);
    const ratingKey = id(item?.ratingKey);
    if (!key || !ratingKey) {
      coverage = "incomplete";
      continue;
    }

    const sessionId = telemetryId(serverId, key, ratingKey);
    const playerId = id(item.Player?.machineIdentifier);
    const userId = Number(item.User?.id);
    const state = item.Player?.state;
    if (sessions.has(sessionId)) continue;
    sessions.set(sessionId, {
      id: sessionId,
      deviceId: playerId === null ? null : telemetryId(serverId, playerId),
      plexUserId: Number.isSafeInteger(userId) && userId > 0 ? userId : null,
      userName: label(item.User?.title),
      ratingKey,
      title: label(item.title),
      client: label(item.Player?.product),
      platform: label(item.Player?.platform),
      state: state && playbackStates.includes(state) ? state : null,
      mode: mode(item),
      positionMs: count(item.viewOffset),
      durationMs: count(item.duration),
      bandwidthKbps: count(item.Session?.bandwidth),
    });
  }
  return { source: "plex_poll", serverId, observedAtMs, coverage, sessions: [...sessions.values()] };
}

export function normalizeTimeline({ serverId: machineId, playerId, ...event }: TimelineInput): TimelineEvent {
  const serverId = telemetryId(machineId);
  return { ...event, serverId, deviceId: telemetryId(serverId, playerId) };
}

function playedBetween(previous: SessionSample, next: SessionSample, elapsedMs: number): number | null {
  if (previous.state === "playing" && next.state === "playing" &&
      previous.positionMs !== null && next.positionMs !== null && next.positionMs > previous.positionMs) {
    return Math.min(elapsedMs, next.positionMs - previous.positionMs);
  }
  if (previous.state === "paused" && next.state === "paused") return 0;
  return null;
}

/** Reopens a briefly absent Plex session by exact ID and never fills an unobserved interval. */
export function deriveActivity(
  polls: PollSnapshot[],
  events: TimelineEvent[],
  fromMs: number,
  throughMs: number,
): ActivityHistory {
  const sessions: PlaybackActivity[] = [];
  const active = new Map<string, PlaybackActivity>();
  const gaps: ActivityHistory["gaps"] = [];
  let previous: PollSnapshot | undefined;
  let lastCoveredAtMs = fromMs;
  let hasCoverage = false;
  for (const poll of polls) {
    const seenAtMs = poll.observedAtMs;
    if (poll.coverage === "unavailable") {
      previous = poll;
      continue;
    }
    const contiguous = previous?.coverage === "observed" && poll.coverage === "observed" &&
      seenAtMs - previous.observedAtMs <= MAX_INTERVAL_MS;
    if (seenAtMs > lastCoveredAtMs && (!hasCoverage || !contiguous)) {
      gaps.push({ fromMs: lastCoveredAtMs, throughMs: seenAtMs });
    }

    const visible = new Set<string>();
    for (const sample of poll.sessions) {
      visible.add(sample.id);
      let session = active.get(sample.id);
      if (!session || (session.endedAtMs !== null && seenAtMs - session.lastObservedAtMs > MAX_INTERVAL_MS)) {
        session = {
          id: `${sample.id}@${seenAtMs}`,
          sample,
          firstObservedAtMs: seenAtMs,
          lastObservedAtMs: seenAtMs,
          endedAtMs: null,
          playedMs: null,
          sources: ["plex_poll"],
          correlationIds: [],
        };
        sessions.push(session);
        active.set(sample.id, session);
      } else {
        if (contiguous && session.endedAtMs === null && session.lastObservedAtMs === previous?.observedAtMs) {
          const playedMs = playedBetween(session.sample, sample, seenAtMs - session.lastObservedAtMs);
          if (playedMs !== null) session.playedMs = (session.playedMs ?? 0) + playedMs;
        }
        session.lastObservedAtMs = seenAtMs;
        session.endedAtMs = null;
        session.sample = sample;
      }
    }

    if (poll.coverage === "observed") {
      for (const [key, session] of active) {
        if (visible.has(key)) continue;
        session.endedAtMs ??= seenAtMs;
        if (seenAtMs - session.lastObservedAtMs > MAX_INTERVAL_MS) active.delete(key);
      }
      hasCoverage = true;
    }
    lastCoveredAtMs = seenAtMs;
    previous = poll;
  }
  if (throughMs > lastCoveredAtMs) gaps.push({ fromMs: lastCoveredAtMs, throughMs });

  const eventIndex = new Map<string, TimelineEvent[]>();
  for (const event of events) {
    const key = JSON.stringify([event.ratingKey, event.deviceId]);
    const matching = eventIndex.get(key);
    if (matching) matching.push(event);
    else eventIndex.set(key, [event]);
  }
  for (const session of sessions) {
    const matching = eventIndex.get(JSON.stringify([session.sample.ratingKey, session.sample.deviceId])) ?? [];
    for (const event of matching) {
      if (event.observedAtMs < session.firstObservedAtMs - MAX_INTERVAL_MS ||
          event.observedAtMs >= (session.endedAtMs ?? session.lastObservedAtMs + MAX_INTERVAL_MS)) continue;
      if (!session.sources.includes(event.source)) session.sources.push(event.source);
      if (!session.correlationIds.includes(event.correlationId)) session.correlationIds.push(event.correlationId);
    }
  }
  return { polls, sessions, gaps };
}
