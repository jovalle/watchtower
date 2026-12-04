import { randomUUID } from "node:crypto";
import type { OperationsStore } from "./store.server";
import type { PlaybackState } from "./session.server";

const targets = ["plex_hls", "plex_timeline", "plex_sessions", "native", "plex", "api", "page"] as const;
const levels = ["debug", "info", "warn", "error"] as const;
const methods = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "OTHER"] as const;
const sources = ["watchtower_web", "watchtower_native"] as const;
const timelineStates: PlaybackState[] = ["playing", "paused", "stopped"];

type RequestFields = {
  target: typeof targets[number];
  method: typeof methods[number];
  status: number;
  durationMs: number;
  bytes?: number;
};
type LogEvent =
  | ({ subsystem: "http"; event: "request.completed" } & RequestFields)
  | { subsystem: "plex"; event: "collector.unavailable" | "collector.recovered" | "collector.incomplete" }
  | { subsystem: "storage"; event: "operations.unavailable" }
  | { subsystem: "requests"; event: "fulfillment.unavailable" }
  | { subsystem: "server"; event: "server.started" | "server.failed" }
  | { subsystem: "playback"; event: "timeline.accepted"; source: typeof sources[number]; state: PlaybackState };

export type OperationsLog = LogEvent & {
  timestampMs: number;
  level: typeof levels[number];
  correlationId: string;
};

export function operationCorrelationId(candidate?: string): string {
  return candidate && /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(candidate)
    ? candidate
    : randomUUID();
}

function requestTarget(path: string): RequestFields["target"] {
  if (path.startsWith("/api/plex/hls/")) return "plex_hls";
  if (path === "/api/plex/timeline") return "plex_timeline";
  if (path === "/api/plex/sessions" || path.startsWith("/api/plex/sessions/")) return "plex_sessions";
  if (path.startsWith("/api/v1/")) return "native";
  if (path.startsWith("/api/plex/")) return "plex";
  if (path.startsWith("/api/")) return "api";
  return "page";
}

export function httpLog({ method, path, status, durationMs, bytes, correlationId }: {
  method: string;
  path: string;
  status: number;
  durationMs: number;
  bytes?: number;
  correlationId: string;
}): OperationsLog {
  const target = requestTarget(path);
  const noisy = target === "plex_timeline" || target === "plex_sessions" ||
    (target === "plex_hls" && !path.endsWith("/start.m3u8")) ||
    (target === "native" && path.startsWith("/api/v1/playback/"));
  return {
    timestampMs: Date.now(),
    level: status >= 500 ? "error" : status >= 400 ? "warn" : noisy ? "debug" : "info",
    subsystem: "http",
    event: "request.completed",
    correlationId,
    target,
    method: methods.find((known) => known === method) ?? "OTHER",
    status,
    durationMs,
    bytes,
  };
}

function nonnegative(value: unknown): number | undefined {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ? value : undefined;
}

// Reconstruct a fixed record instead of sanitizing arbitrary URLs, headers, or messages.
function allowlisted(entry: OperationsLog): OperationsLog {
  const base = {
    timestampMs: nonnegative(entry.timestampMs) ?? Date.now(),
    level: levels.includes(entry.level) ? entry.level : "info" as const,
    correlationId: operationCorrelationId(entry.correlationId),
  };
  if (entry.event === "request.completed") {
    return {
      ...base, subsystem: "http", event: "request.completed",
      target: targets.includes(entry.target) ? entry.target : "page",
      method: methods.includes(entry.method) ? entry.method : "OTHER",
      status: nonnegative(entry.status) ?? 0,
      durationMs: nonnegative(entry.durationMs) ?? 0,
      bytes: nonnegative(entry.bytes),
    };
  }
  if (entry.event === "timeline.accepted") {
    return {
      ...base, subsystem: "playback", event: entry.event,
      source: sources.includes(entry.source) ? entry.source : "watchtower_web",
      state: timelineStates.includes(entry.state) ? entry.state : "playing",
    };
  }
  if (entry.event === "collector.unavailable" || entry.event === "collector.recovered" || entry.event === "collector.incomplete") {
    return { ...base, subsystem: "plex", event: entry.event };
  }
  if (entry.event === "server.started" || entry.event === "server.failed") {
    return { ...base, subsystem: "server", event: entry.event };
  }
  if (entry.event === "fulfillment.unavailable") return { ...base, subsystem: "requests", event: entry.event };
  return { ...base, subsystem: "storage", event: "operations.unavailable" };
}

export function writeOperationsLog(
  event: OperationsLog,
  getStore?: () => Pick<OperationsStore, "recordLog">,
  sink?: (message: string) => void,
): void {
  const entry = allowlisted(event);
  const output = sink ?? (entry.level === "error" ? console.error : console.log);
  output(JSON.stringify(entry));
  if (entry.level !== "debug" || entry.event === "timeline.accepted") getStore?.().recordLog(entry);
}
