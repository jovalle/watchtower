// @vitest-environment node
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createOperationsStore, type OperationsStore } from "~/lib/operations/store.server";
import { startPlexCollector } from "~/lib/operations/collector.server";
import { normalizePoll, type PollSnapshot, type SessionSample } from "~/lib/operations/session.server";

describe("operations alert rules", () => {
  const serverId = "fixture-server";
  let dir: string;
  let alerts: OperationsStore["alerts"];
  let storage: OperationsStore;

  beforeEach(() => {
    dir = mkdtempSync(join(tmpdir(), "watchtower-alerts-"));
    storage = createOperationsStore(dir);
    alerts = storage.alerts;
  });
  afterEach(() => {
    vi.useRealTimers();
    storage.close();
    rmSync(dir, { recursive: true, force: true });
  });

  function restart() {
    storage.close();
    storage = createOperationsStore(dir);
    alerts = storage.alerts;
  }

  function poll(atMs: number, coverage: PollSnapshot["coverage"], modes: SessionSample["mode"][] = []) {
    const snapshot = normalizePoll(serverId, atMs, coverage === "unavailable" ? null : []);
    alerts.observePoll(serverId, {
      ...snapshot,
      coverage,
      sessions: modes.map((mode) => ({ mode } as SessionSample)),
    });
  }

  it("fires a background Plex health alert without reading the dashboard", async () => {
    vi.useFakeTimers();
    vi.setSystemTime(15_000);
    const fetch = vi.fn(async () => ({ success: false as const, error: { code: 503, message: "fixture failure" } }));
    const stop = startPlexCollector({ fetchSessions: () => ({ serverId, fetch }), store: () => storage });
    try {
      await vi.advanceTimersByTimeAsync(30_000);
      expect(fetch).toHaveBeenCalledTimes(3);
    } finally {
      stop();
    }
    restart();
    expect(alerts.read(serverId).audit).toMatchObject([{ ruleId: "plex_health", kind: "triggered", observed: 3 }]);
  });

  it("persists consecutive Plex failures, respects cooldown through restart, and audits recovery", () => {
    poll(15_000, "unavailable");
    poll(30_000, "unavailable");
    expect(alerts.read(serverId).audit).toEqual([]);
    restart();
    poll(45_000, "unavailable");
    restart();
    poll(60_000, "unavailable");
    poll(75_000, "observed");
    expect(alerts.read(serverId).audit).toMatchObject([
      { ruleId: "plex_health", kind: "recovered", observed: 0 },
      { ruleId: "plex_health", kind: "triggered", observed: 3 },
    ]);
    expect(alerts.read("other-server").audit).toEqual([]);
  });

  it("retains configured thresholds and leaves unknown samples unresolved", () => {
    const applied = { threshold: 1, enabled: true, cooldownMinutes: 1 };
    alerts.configure(serverId, "transcodes", applied, 99, 1_000);
    alerts.configure(serverId, "transcodes", applied, 99, 2_000);
    poll(15_000, "observed", ["transcode"]);
    poll(30_000, "observed", [null]);
    restart();
    const { rules, audit } = alerts.read(serverId);
    expect(rules).toContainEqual(expect.objectContaining({ ruleId: "transcodes", ...applied, observed: null, active: true }));
    expect(audit).toMatchObject([
      { ruleId: "transcodes", kind: "triggered", observed: 1 },
      { ruleId: "transcodes", kind: "configured", changedBy: 99, threshold: 1 },
    ]);
    poll(45_000, "observed", ["direct_play"]);
    poll(60_000, "observed", ["transcode"]);
    expect(alerts.read(serverId).audit.filter((event) => event.kind === "triggered")).toHaveLength(1);
    poll(75_000, "observed", ["transcode"]);
    expect(alerts.read(serverId).audit.filter((event) => event.kind === "triggered")).toHaveLength(2);
  });

  it("deduplicates fulfillment attempts and evaluates the rolling failure window", () => {
    for (const [attemptId, result] of [["a", "failed"], ["a", "failed"], ["b", "succeeded"], ["c", "failed"], ["d", "failed"]] as const) {
      alerts.recordJobOutcome(serverId, attemptId, result, 15_000);
    }
    expect(alerts.read(serverId).audit).toMatchObject([
      { ruleId: "job_failures", kind: "triggered", observed: 3 },
    ]);
    restart();
    poll(15_000 + 15 * 60_000 + 1, "observed");
    expect(alerts.read(serverId).audit[0]).toMatchObject({ ruleId: "job_failures", kind: "recovered", observed: 0 });
    storage.prune(30 * 60_000);
    expect(alerts.read(serverId).audit).toEqual([]);
  });

  it("uses only complete concurrency samples and does not alert when a rule is disabled", () => {
    alerts.configure(serverId, "concurrency", { threshold: 2, enabled: true, cooldownMinutes: 5 }, 99, 1_000);
    poll(15_000, "incomplete", ["direct_play", "direct_play"]);
    expect(alerts.read(serverId).audit).toHaveLength(1);
    poll(30_000, "observed", ["direct_play", "direct_play"]);
    expect(alerts.read(serverId).audit[0]).toMatchObject({ ruleId: "concurrency", kind: "triggered" });
    alerts.configure(serverId, "concurrency", { threshold: 2, enabled: false, cooldownMinutes: 5 }, 99, 31_000);
    poll(500_000, "observed", ["direct_play", "direct_play"]);
    expect(alerts.read(serverId).audit.filter((event) => event.kind === "triggered")).toHaveLength(1);
  });
});
