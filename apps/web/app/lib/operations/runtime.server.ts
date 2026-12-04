import type { AppLoadContext } from "@remix-run/node";
import { getDataPath, getServerConfig } from "../config/server-config.server";
import { PlexClient } from "../plex/client.server";
import { RETAIN_MS, startPlexCollector } from "./collector.server";
import { httpLog, operationCorrelationId, writeOperationsLog, type OperationsLog } from "./log.server";
import { deriveActivity, normalizeTimeline } from "./session.server";
import { createOperationsStore, type OperationsStore } from "./store.server";
import type { AlertPreferences, AlertRuleId, JobOutcome } from "./alerts";
import { PROFILE_WATCH_DAYS, type ViewingProfile } from "./profile.server";

let store: OperationsStore | undefined;
let stopCollector: (() => void) | undefined;
let lastStorageErrorAtMs = -Infinity;

function reportStorageError(): void {
  const now = Date.now();
  if (now - lastStorageErrorAtMs < 60_000) return;
  lastStorageErrorAtMs = now;
  writeOperationsLog({
    timestampMs: now, level: "error", subsystem: "storage",
    event: "operations.unavailable", correlationId: operationCorrelationId(),
  });
}

function getStore(): OperationsStore {
  store ??= createOperationsStore(getDataPath());
  return store;
}

function log(event: OperationsLog): void {
  try {
    writeOperationsLog(event, stopCollector ? getStore : undefined);
  } catch {
    reportStorageError();
  }
}

export function startOperations(): () => void {
  if (stopCollector) return stopOperations;

  stopCollector = startPlexCollector({
    fetchSessions() {
      const config = getServerConfig();
      if (!config) return null;
      const client = new PlexClient({
        serverUrl: config.serverUrl,
        token: config.token,
        clientId: process.env.PLEX_CLIENT_ID ?? "watchtower-001",
      });
      return { serverId: config.machineIdentifier, fetch: () => client.getSessions() };
    },
    store: getStore,
    onCoverage(coverage, previous) {
      if (coverage === "observed" && !previous) return;
      log({
        timestampMs: Date.now(),
        level: coverage === "observed" ? "info" : "warn",
        subsystem: "plex",
        event: coverage === "observed" ? "collector.recovered"
          : coverage === "incomplete" ? "collector.incomplete" : "collector.unavailable",
        correlationId: operationCorrelationId(),
      });
    },
    onStorageError: reportStorageError,
  });
  return stopOperations;
}

function stopOperations(): void {
  stopCollector?.();
  stopCollector = undefined;
  store?.close();
  store = undefined;
}

export function recordOperationsHttp(details: Parameters<typeof httpLog>[0]): void {
  log(httpLog(details));
}

export function recordOperationsStartup(): void {
  log({
    timestampMs: Date.now(), level: "info", subsystem: "server",
    event: "server.started", correlationId: operationCorrelationId(),
  });
}

export function recordOperationsTimeline(
  context: AppLoadContext,
  input: Omit<Parameters<typeof normalizeTimeline>[0], "observedAtMs" | "correlationId" | "serverId">,
  viewing?: { profile: ViewingProfile; observedAtMs: number },
): void {
  if (!stopCollector) return;
  const config = getServerConfig();
  if (!config) return;
  const timestampMs = Date.now();
  const correlationId = operationCorrelationId(
    typeof context.operationsCorrelationId === "string" ? context.operationsCorrelationId : undefined,
  );
  const event = normalizeTimeline({ ...input, serverId: config.machineIdentifier, observedAtMs: timestampMs, correlationId });
  try {
    const storage = getStore();
    if (storage.recordTimeline(event)) {
      log({
        timestampMs, level: "debug", subsystem: "playback",
        event: "timeline.accepted", source: event.source, state: event.state, correlationId,
      });
      if (viewing) storage.profileTime.observe(viewing.profile, { ...event, observedAtMs: viewing.observedAtMs });
    }
  } catch {
    reportStorageError();
  }
}

export function readProfileWatchTime(profile: ViewingProfile, throughMs = Date.now()): number | null {
  try {
    return getStore().profileTime.read(profile, throughMs - PROFILE_WATCH_DAYS * 86_400_000, throughMs);
  } catch {
    reportStorageError();
    return null;
  }
}

// Server-wide history is private. Route callers must verify the server owner.
export function readOperationsActivity(serverMachineId: string, fromMs: number, throughMs: number) {
  const storage = getStore();
  const retainedFrom = Math.max(fromMs, throughMs - RETAIN_MS);
  const polls = storage.readPolls(serverMachineId, retainedFrom, throughMs);
  const events = storage.readTimeline(serverMachineId, retainedFrom, throughMs);
  return deriveActivity(polls, events, fromMs, throughMs);
}

export function readOperationsLogs(query: Parameters<OperationsStore["readLogs"]>[0]) {
  return getStore().readLogs(query);
}

export function readOperationsAlerts(serverMachineId: string) {
  return getStore().alerts.read(serverMachineId);
}

export function readOperationsAlertWindow(serverMachineId: string, fromMs: number, throughMs: number) {
  return getStore().alerts.readWindow(serverMachineId, fromMs, throughMs);
}

export function configureOperationsAlert(serverMachineId: string, ruleId: AlertRuleId, settings: AlertPreferences, actorId: number) {
  getStore().alerts.configure(serverMachineId, ruleId, settings, actorId, Date.now());
}

export function recordOperationsFulfillmentUnavailable(): void {
  log({ timestampMs: Date.now(), level: "error", subsystem: "requests",
    event: "fulfillment.unavailable", correlationId: operationCorrelationId() });
}

export function recordOperationsJobOutcome({ serverMachineId, attemptId, result }: {
  serverMachineId: string;
  attemptId: string;
  result: JobOutcome;
}): boolean {
  try {
    getStore().alerts.recordJobOutcome(serverMachineId, attemptId, result, Date.now());
    return true;
  } catch {
    reportStorageError();
    return false;
  }
}
