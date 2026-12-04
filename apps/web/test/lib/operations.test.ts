// @vitest-environment node
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { randomUUID } from "node:crypto";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { PlexActiveSession } from "~/lib/plex/types";
import { PlexClient } from "~/lib/plex/client.server";
import { startPlexCollector } from "~/lib/operations/collector.server";
import { createOperationsStore } from "~/lib/operations/store.server";
import { deriveActivity, normalizePoll, normalizeTimeline } from "~/lib/operations/session.server";
import { httpLog, writeOperationsLog } from "~/lib/operations/log.server";

function sample(overrides: Partial<PlexActiveSession> = {}): PlexActiveSession {
  return {
    key: "/library/metadata/42",
    guid: "plex://movie/42",
    ratingKey: "42",
    title: "Example Movie",
    type: "movie",
    duration: 9_000_000,
    viewOffset: 3_000,
    Session: { id: "plex-session", bandwidth: 0 },
    User: { id: "95", title: "Viewer" },
    Media: [{ id: 1, Part: [{ id: 1, key: "/library/parts/1", decision: "directplay" }] }],
    Player: {
      machineIdentifier: "client-id",
      state: "playing",
      address: "192.0.2.10",
      product: "Plex for Android",
      platform: "Android",
    },
    ...overrides,
  };
}

describe("Plex operations", () => {
  let dir: string;
  beforeEach(() => {
    dir = mkdtempSync(join(tmpdir(), "watchtower-operations-"));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    rmSync(dir, { recursive: true, force: true });
  });

  it("polls without a request, persists coverage, and deduplicates session snapshots after restart", async () => {
    vi.useFakeTimers();
    vi.setSystemTime(30_000);
    let store = createOperationsStore(dir);
    const fetchSessions = vi.fn()
      .mockResolvedValueOnce({ success: true, data: [sample(), sample()] })
      .mockResolvedValueOnce({ success: false, error: { message: "http://plex?X-Plex-Token=secret" } })
      .mockResolvedValueOnce({ success: true, data: [sample()] });
    const stop = startPlexCollector({ fetchSessions: () => ({ serverId: "server", fetch: fetchSessions }), store: () => store });
    await vi.advanceTimersByTimeAsync(0);
    expect(fetchSessions).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(15_000);
    await vi.advanceTimersByTimeAsync(15_000);
    stop();

    store.close();
    store = createOperationsStore(dir);
    store.recordPoll(normalizePoll("server", 30_000, [sample()]));
    const polls = store.readPolls("server", 0, 60_000);
    expect(polls.map(({ coverage, sessions }) => [coverage, sessions.length])).toEqual([
      ["observed", 1], ["unavailable", 0], ["observed", 1],
    ]);
    expect(polls[0].sessions[0]).toMatchObject({ durationMs: 9_000_000, positionMs: 3_000, bandwidthKbps: 0 });
    expect(polls[0].sessions[0].deviceId).not.toBe("client-id");
    expect(JSON.stringify(polls)).not.toMatch(/192\.0\.2\.10|X-Plex-Token|plex-session/);
    expect(deriveActivity(polls, [], 30_000, 60_000).sessions[0].playedMs).toBeNull();
    store.close();
  });

  it("distinguishes an empty Plex response from missing or malformed metadata", async () => {
    vi.stubGlobal("fetch", vi.fn()
      .mockResolvedValueOnce(Response.json({ MediaContainer: { size: 0 } }))
      .mockResolvedValueOnce(Response.json({ MediaContainer: { size: 1 } }))
      .mockResolvedValueOnce(Response.json({ MediaContainer: { size: 1, Metadata: [] } }))
      .mockResolvedValueOnce(Response.json({ MediaContainer: { size: 0, Metadata: {} } })));
    const plex = new PlexClient({ serverUrl: "http://plex.test", token: "fixture-token", clientId: "fixture-client" });
    expect(await plex.getSessions()).toEqual({ success: true, data: [] });
    expect(await plex.getSessions()).toMatchObject({ success: false });
    expect(await plex.getSessions()).toMatchObject({ success: false });
    expect(await plex.getSessions()).toMatchObject({ success: false });
  });

  it("retains true zero bandwidth, keeps absent data unknown, and normalizes Plex playback modes", () => {
    const directPlay = normalizePoll("server", 0, [sample()]).sessions[0];
    const directStream = normalizePoll("server", 0, [sample({
      Session: { id: "session" },
      TranscodeSession: { key: "/transcode/abc?X-Plex-Token=secret", videoDecision: "copy", audioDecision: "copy" },
    })]).sessions[0];
    const transcode = normalizePoll("server", 0, [sample({
      TranscodeSession: { key: "/transcode/abc", videoDecision: "copy", audioDecision: "transcode" },
    })]).sessions[0];
    expect(directPlay).toMatchObject({ bandwidthKbps: 0, mode: "direct_play" });
    expect(directStream).toMatchObject({ bandwidthKbps: null, mode: "direct_stream" });
    expect(transcode.mode).toBe("transcode");
    expect(normalizePoll("server", 0, [sample({ Media: undefined })]).sessions[0].mode).toBeNull();
    expect(normalizePoll("server", 0, [sample({ Media: [{
      id: 1, Part: [{ id: 1, key: "/library/parts/1", decision: "transcode", Stream: [
        { id: 1, streamType: 1, decision: "copy" }, { id: 2, streamType: 2, decision: "copy" },
      ] }],
    }] })]).sessions[0].mode).toBe("direct_stream");
    expect(JSON.stringify(directStream)).not.toContain("secret");
  });

  it("closes plays at observed stops, accounts for time only while playing, and marks unobserved ranges", () => {
    const paused = sample();
    paused.Player!.state = "paused";
    const restarted = sample({ viewOffset: 0 });
    const polls = [
      normalizePoll("server", 15_000, [sample()]),
      normalizePoll("server", 30_000, [sample({ viewOffset: 18_000 })]),
      normalizePoll("server", 45_000, [paused]),
      normalizePoll("server", 60_000, []),
      normalizePoll("server", 120_000, [restarted]),
    ];
    const activity = deriveActivity(polls, [], 0, 150_000);
    expect(activity.sessions).toHaveLength(2);
    expect(activity.sessions[0]).toMatchObject({ firstObservedAtMs: 15_000, lastObservedAtMs: 45_000, endedAtMs: 60_000, playedMs: 15_000 });
    expect(activity.sessions[1]).toMatchObject({ firstObservedAtMs: 120_000, endedAtMs: null, playedMs: null });
    expect(activity.gaps).toEqual([
      { fromMs: 0, throughMs: 15_000 },
      { fromMs: 60_000, throughMs: 120_000 },
      { fromMs: 120_000, throughMs: 150_000 },
    ]);
  });

  it("reopens a briefly absent session with the same Plex identity without counting the gap", () => {
    const polls = [
      normalizePoll("server", 15_000, [sample()]),
      normalizePoll("server", 30_000, []),
      normalizePoll("server", 45_000, [sample({ viewOffset: 30_000 })]),
    ];
    const history = deriveActivity(polls, [], 15_000, 45_000);
    expect(history.sessions).toEqual([expect.objectContaining({
      firstObservedAtMs: 15_000, lastObservedAtMs: 45_000, endedAtMs: null, playedMs: null,
    })]);
  });

  it("correlates matching Watchtower events without counting another play or merging different clients", () => {
    const store = createOperationsStore(dir);
    const event = normalizeTimeline({
      serverId: "server", playerId: "client-id", ratingKey: "42", source: "watchtower_web",
      observedAtMs: 30_000, state: "playing", positionMs: 3_000, durationMs: 9_000_000, sequence: 1, correlationId: randomUUID(),
    });
    store.recordTimeline(event);
    store.recordTimeline({ ...event, observedAtMs: 35_000 });
    store.recordTimeline({ ...event, deviceId: "different-device" });
    store.recordPoll(normalizePoll("server", 30_000, [sample()]));
    const events = store.readTimeline("server", 0, 30_000);
    expect(events).toHaveLength(2);
    expect(deriveActivity(store.readPolls("server", 0, 30_000), events, 0, 30_000).sessions)
      .toEqual([expect.objectContaining({ sources: ["plex_poll", "watchtower_web"], correlationIds: [event.correlationId] })]);
    store.close();
  });

  it("redacts untrusted log data before stdout or persistence and removes records past retention", () => {
    const store = createOperationsStore(dir);
    const sink = vi.fn();
    const requestLog = httpLog({
      method: "Authorization: Bearer secret",
      path: "/api/plex/hls/authToken/something?token=secret&ip=192.0.2.1",
      status: 500,
      durationMs: 12,
      bytes: 15,
      correlationId: "https://example.com/?apiKey=secret",
    });
    expect(requestLog).toMatchObject({ level: "error", subsystem: "http", event: "request.completed", target: "plex_hls" });
    writeOperationsLog({
      ...requestLog,
      timestampMs: 100,
      ...{ cookie: "session=secret", ip: "192.0.2.1", message: "secret" },
    }, () => store, sink);
    expect(sink).toHaveBeenCalledWith(expect.not.stringMatching(/secret|192\.0\.2\.1|authToken|Authorization|cookie|https:\/\//));
    const [persisted] = store.readLogs({ limit: 10, search: "plex_hls" });
    expect(persisted).toMatchObject({ timestampMs: 100, level: "error" });
    expect(persisted).not.toHaveProperty("ip");
    expect(readFileSync(join(dir, "operations", "activity.sqlite")).includes(Buffer.from("secret"))).toBe(false);
    store.prune(200);
    expect(store.readLogs({ limit: 10 })).toEqual([]);
    store.close();
  });
});
