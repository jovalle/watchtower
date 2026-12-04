// @vitest-environment node
import { mkdirSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { randomUUID } from "node:crypto";
import { afterAll, beforeAll, describe, expect, it, vi } from "vitest";
import { normalizePoll, normalizeTimeline } from "~/lib/operations/session.server";
import { createOperationsStore } from "~/lib/operations/store.server";
import { saveServerConfig } from "~/lib/config/server-config.server";

describe("Server Activity loader", () => {
  const now = 1_800_000_000_000;
  const plexMachineId = "fixture-plex";
  const correlationId = randomUUID();
  let dataPath: string;
  let loader: typeof import("~/routes/app.activity")["loader"];
  let session: typeof import("~/lib/auth/session.server");
  const getAccount = vi.fn<typeof fetch>((_input, opts) => Promise.resolve(Response.json({
    id: new Headers(opts?.headers).get("X-Plex-Token") === "owner-account" ? 99 : 42,
    username: "fixture-account",
    title: "Fixture Account",
  })));

  beforeAll(async () => {
    dataPath = mkdtempSync(join(tmpdir(), "watchtower-activity-"));
    mkdirSync(join(dataPath, "config"));
    vi.stubEnv("DATA_PATH", dataPath);
    vi.stubEnv("SESSION_SECRET", "activity-fixture-secret");
    vi.stubGlobal("fetch", getAccount);
    vi.spyOn(Date, "now").mockReturnValue(now);
    saveServerConfig({
      serverUrl: "http://fixture.test:32400", machineIdentifier: plexMachineId,
      serverName: "Test Plex", token: "secret-server-fixture",
      adminUserId: 99, adminUsername: "fixture-admin",
    });
    const store = createOperationsStore(dataPath);
    const playback = {
      ratingKey: "42", guid: "plex://movie/fixture", key: "/library/metadata/42", title: "Example Movie",
      type: "movie" as const, viewOffset: 30_000,
      Session: { id: "test-plex-session" },
      Player: {
        machineIdentifier: "fixture-device", state: "playing" as const, product: "Plex for Android",
        address: "192.0.2.22",
      },
      User: { id: "42", title: "Sample Viewer" },
    };
    store.recordPoll(normalizePoll(plexMachineId, now - 60_000, [playback]));
    store.recordPoll(normalizePoll(plexMachineId, now - 45_000, null));
    store.recordPoll(normalizePoll(plexMachineId, now - 30_000, [playback]));
    store.recordPoll(normalizePoll(plexMachineId, now - 15_000, [{ ...playback, viewOffset: 45_000 }]));
    store.recordTimeline(normalizeTimeline({
      serverId: plexMachineId, playerId: "fixture-device", ratingKey: "42", source: "watchtower_native",
      observedAtMs: now - 11_000, state: "playing", positionMs: 46_000, durationMs: 90_000,
      correlationId, sequence: 1,
    }));
    for (let i = 0; i < 55; i++) {
      store.recordLog({
        timestampMs: now - 12_000 + i, level: "warn", subsystem: "plex",
        event: "collector.unavailable", correlationId: randomUUID(),
      });
    }
    store.recordLog({
      timestampMs: now - 11_000, level: "debug", subsystem: "playback",
      event: "timeline.accepted", source: "watchtower_native", state: "playing", correlationId,
    });
    store.close();
    session = await import("~/lib/auth/session.server");
    ({ loader } = await import("~/routes/app.activity"));
  });

  afterAll(() => {
    vi.restoreAllMocks();
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    rmSync(dataPath, { recursive: true, force: true });
  });

  async function open(query: string, account?: { id: "owner" | "member"; owner: boolean; machine?: string }) {
    const url = `http://watchtower.test/app/activity${query}`;
    let cookie = "";
    if (account) {
      const signed = await session.getSession(new Request(url));
      signed.set("plexToken", `${account.id}-account`);
      signed.set("serverToken", "fixture-access");
      signed.set("isOwner", account.owner);
      signed.set("serverMachineId", account.machine ?? plexMachineId);
      cookie = (await session.commitSession(signed)).split(";")[0];
    }
    const args = { request: new Request(url, { headers: { Cookie: cookie } }), context: {}, params: {} };
    try {
      return await loader(args);
    } catch (error) {
      if (error instanceof Response) return error;
      throw error;
    }
  }

  const owner = { id: "owner", owner: true } as const;

  it.each(["overview", "sessions", "logs"])("requires a signed-in owner on the %s view", async (view) => {
    expect((await open(`?view=${view}`)).status).toBe(302);
    expect((await open(`?view=${view}`, { id: "member", owner: false })).status).toBe(403);
    expect((await open(`?view=${view}`, { ...owner, machine: "previous-plex" })).status).toBe(403);
    expect((await open(`?view=${view}`, { id: "member", owner: true })).status).toBe(403);
  });

  it("reports observed playback, coverage gaps, and unknown bandwidth separately", async () => {
    const response = await open("", owner);
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("private, no-store");
    const data = await response.json();
    expect(data).toMatchObject({
      view: "overview", coverage: { state: "connected", lastObservedAtMs: now - 15_000 },
      overview: {
        activeStreams: 1, transcodes: null, playedMs: 15_000, peakBandwidthKbps: null,
        current: [expect.objectContaining({ title: "Example Movie", bandwidthKbps: null })],
      },
    });
    expect(data.coverage.gaps).toContainEqual({ fromMs: now - 60_000, throughMs: now - 30_000 });
    expect(JSON.stringify(data)).not.toMatch(/192\.0\.2\.22|secret-server-fixture|test-plex-session|fixture-device/);
  });

  it("shows a single Plex play with its latest correlated event", async () => {
    const response = await open("?view=sessions&range=hour", owner);
    const data = await response.json();
    expect(data.sessions.rows).toEqual([expect.objectContaining({
      playedMs: 15_000, correlationId, sources: ["plex_poll", "watchtower_native"],
    })]);
  });

  it("searches and paginates a bounded log view by level and correlation", async () => {
    const filtered = await open("?view=logs&q=unavailable&level=warn", owner);
    const { logs } = await filtered.json();
    expect(logs.rows).toHaveLength(50);
    expect(logs.nextBeforeId).toBeTypeOf("number");
    const older = await open(`?view=logs&q=unavailable&level=warn&before=${logs.nextBeforeId}`, owner);
    expect((await older.json()).logs.rows).toHaveLength(5);
    const related = await open(`?view=logs&correlation=${correlationId}`, owner);
    expect((await related.json()).logs.rows).toMatchObject([{ correlationId, event: "timeline.accepted" }]);
  });
});
