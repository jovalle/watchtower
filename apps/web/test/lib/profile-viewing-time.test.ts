// @vitest-environment node
import { mkdtempSync, rmSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { normalizeTimeline, type TimelineEvent } from "~/lib/operations/session.server";
import { createOperationsStore, type OperationsStore } from "~/lib/operations/store.server";

const viewer = { serverMachineId: "fixture-plex", accountUserId: "10", profileUserId: "10" };
const managed = { ...viewer, profileUserId: "21" };

function report(atMs: number, sequence: number, positionMs: number, fields: Partial<TimelineEvent> = {}) {
  return {
    ...normalizeTimeline({
      serverId: viewer.serverMachineId, playerId: "owned-player", ratingKey: "42", source: "watchtower_web",
      observedAtMs: atMs, state: "playing", positionMs, durationMs: 150_000,
      sequence, correlationId: "fixture-correlation",
    }),
    ...fields,
  };
}

describe("profile viewing time", () => {
  let path: string;
  let store: OperationsStore;
  beforeEach(() => {
    path = mkdtempSync(join(tmpdir(), "watchtower-profile-time-"));
    vi.stubEnv("SESSION_SECRET", "synthetic-private-test-key");
    store = createOperationsStore(path);
  });
  afterEach(() => {
    store.close();
    vi.unstubAllEnvs();
    rmSync(path, { recursive: true, force: true });
  });

  function read(scope = viewer) {
    return store.profileTime.read(scope, 0, 2_000_000);
  }

  it("uses only authenticated consecutive reports from the same account, profile, and server", () => {
    store.profileTime.observe(viewer, report(10_000, 1, 5_000));
    store.profileTime.observe(viewer, report(20_000, 2, 15_000));
    store.profileTime.observe(viewer, report(20_000, 2, 15_000));
    store.profileTime.observe(managed, report(30_000, 3, 25_000));
    store.profileTime.observe(viewer, report(40_000, 4, 35_000));
    expect(read()).toBe(10_000);
    expect(read(managed)).toBeNull();
    expect(read({ ...viewer, serverMachineId: "other" })).toBeNull();
    expect(read({ ...viewer, accountUserId: "99" })).toBeNull();
    expect(store.readTimeline(viewer.serverMachineId, 0, 2_000_000)).toEqual([]);
  });

  it("keeps unavailable distinct from verified zero and never bridges a gap, transition, seek, or missed sequence", () => {
    store.profileTime.observe(viewer, report(10_000, 1, 0));
    store.profileTime.observe(viewer, report(25_000, 3, 15_000));
    store.profileTime.observe(viewer, report(35_000, 4, 65_000));
    store.profileTime.observe(viewer, report(45_000, 5, 64_000));
    store.profileTime.observe(viewer, report(80_000, 6, 99_000));
    store.profileTime.observe(viewer, report(85_000, 7, 99_000, { state: "paused" }));
    expect(read()).toBeNull();
    store.profileTime.observe(viewer, report(95_000, 8, 99_000, { state: "paused" }));
    expect(read()).toBe(0);
    expect(store.profileTime.read(viewer, 90_000, 2_000_000)).toBeNull();
  });

  it("persists verified evidence across restart and avoids overlapping playback time", () => {
    store.profileTime.observe(viewer, report(10_000, 1, 0));
    store.profileTime.observe(viewer, report(20_000, 2, 10_000));
    store.close();
    store = createOperationsStore(path);
    const native = { source: "watchtower_native", deviceId: "isolated-native-playback" } as const;
    store.profileTime.observe(viewer, report(15_000, 1, 0, native));
    store.profileTime.observe(viewer, report(25_000, 2, 10_000, native));
    expect(read()).toBe(15_000);
    store.prune(30_000);
    expect(read()).toBeNull();
  });
});
