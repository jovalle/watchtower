import { readOperationsActivity, readOperationsAlertWindow } from "./runtime.server";

export function evidenceWindow(url: URL, now: number, defaultStartMs: number) {
  const from = url.searchParams.get("from");
  const through = url.searchParams.get("through");
  if (from === null && through === null) return { fromMs: defaultStartMs, throughMs: now };
  const parse = (date: string | null) =>
    date && /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z$/.test(date) ? Date.parse(date) : NaN;
  const fromMs = parse(from);
  const throughMs = parse(through);
  if (!Number.isFinite(fromMs) || !Number.isFinite(throughMs) || fromMs >= throughMs ||
      throughMs > now || throughMs - fromMs > 7 * 86_400_000 ||
      new Date(fromMs).toISOString() !== from || new Date(throughMs).toISOString() !== through) return null;
  return { fromMs, throughMs };
}

export function readRehearsalEvidence(machineId: string, fromMs: number, throughMs: number) {
  const history = readOperationsActivity(machineId, fromMs, throughMs);
  return {
    version: 1,
    fromMs,
    throughMs,
    polls: history.polls.map(({ observedAtMs, coverage, sessions }) => ({
      observedAtMs, coverage,
      activeStreams: coverage === "observed" ? sessions.length : null,
      transcodes: coverage === "observed" && sessions.every((session) => session.mode !== null)
        ? sessions.filter((session) => session.mode === "transcode").length : null,
      bandwidthKbps: coverage === "observed" && sessions.every((session) => session.bandwidthKbps !== null)
        ? sessions.reduce((sum, session) => sum + (session.bandwidthKbps ?? 0), 0) : null,
    })),
    playback: history.sessions.map((session) => ({
      firstObservedAtMs: session.firstObservedAtMs,
      lastObservedAtMs: session.lastObservedAtMs,
      endedAtMs: session.endedAtMs,
      ratingKey: session.sample.ratingKey,
      plexUserId: session.sample.plexUserId,
      deviceId: session.sample.deviceId,
      mode: session.sample.mode,
      playedMs: session.playedMs,
      sources: session.sources,
    })),
    gaps: history.gaps,
    alerts: readOperationsAlertWindow(machineId, fromMs, throughMs).map((event) => ({
      ruleId: event.ruleId, kind: event.kind, atMs: event.atMs,
      observed: event.observed, threshold: event.threshold, cooldownMinutes: event.cooldownMinutes,
    })),
  };
}
