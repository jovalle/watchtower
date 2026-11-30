import { describe, expect, it } from "vitest";
import fixtures from "../fixtures/rooms/v1/fixtures.json";
import {
  estimateClock,
  parseChatAction,
  parseCommand,
  parseCreateRoom,
  parseInvitation,
  parseJoinRoom,
  parseLeave,
  parsePresence,
  parseSnapshot,
  targetPositionMs,
  type RoomSnapshot,
} from "~/lib/rooms/protocol";

it("validates the optional origin of a floating reaction", () => {
  const reaction = { action: "floating-reaction", emoji: "🔥" };
  const withOrigin = { ...reaction, originId: "10000000000040008000000000000003" };
  expect(parseChatAction(reaction)).toEqual({ ok: true, value: reaction });
  expect(parseChatAction(withOrigin)).toEqual({ ok: true, value: withOrigin });
  expect(parseChatAction({ ...reaction, originId: "malformed" }).ok).toBe(false);
});

describe("room protocol v1 golden fixtures", () => {
  it.each([
    ["createRequest", parseCreateRoom],
    ["joinRequest", parseJoinRoom],
    ["takeoverRequest", parseJoinRoom],
    ["invitationRequest", parseInvitation],
    ["leaveRequest", parseLeave],
    ["seekCommand", parseCommand],
    ["selectNextCommand", parseCommand],
    ["presenceReady", parsePresence],
    ["presenceReplacingSource", parsePresence],
    ["playingSnapshot", parseSnapshot],
  ] as const)("%s round-trips through its parser unchanged", (name, parse) => {
    const result = parse(fixtures[name]);
    expect(result).toEqual({ ok: true, value: fixtures[name] });
  });

  it("parses the create response snapshot", () => {
    expect(parseSnapshot(fixtures.createResponse.snapshot).ok).toBe(true);
  });

  it("accepts v1 room defaults, optional visibility policy, and in-lobby presence", () => {
    const { autoAdvance: _autoAdvance, ...usingDefaults } = fixtures.createRequest;
    expect(parseCreateRoom(usingDefaults)).toEqual({ ok: true, value: usingDefaults });
    const command = { ...fixtures.seekCommand, type: "set-policy", payload: { autoAdvance: false, controlMode: "everyone", openToServer: true } };
    expect(parseCommand(command)).toEqual({ ok: true, value: command });
    expect(parseCommand({ ...command, payload: { ...command.payload, openToServer: "true" } }).ok).toBe(false);
    expect(parseCommand({ ...command, payload: { ...command.payload, futurePolicy: true } }).ok).toBe(false);

    const presence = { ...fixtures.presenceReady, inLobby: true, ready: false, playbackSessionId: null, positionMs: null };
    expect(parsePresence(presence)).toEqual({ ok: true, value: presence });
    expect(parsePresence({ ...presence, inLobby: "true" }).ok).toBe(false);
    const participants = fixtures.playingSnapshot.participants.map((participant) => ({ ...participant, inLobby: true }));
    expect(parseSnapshot({ ...fixtures.playingSnapshot, participants }).ok).toBe(true);
    expect(parseSnapshot({ ...fixtures.playingSnapshot, participants: [{ ...participants[0], inLobby: "true" }] }).ok).toBe(false);
  });

  it("accepts sync status, capture claims, and host playback recovery commands in v1", () => {
    const sync = {
      stage: "decision",
      missingParticipantIds: [fixtures.playingSnapshot.participants[0].participantId],
      canContinue: true,
      needsPosition: false,
      lastConfirmedPositionMs: 40_000,
    };
    const state = { ...fixtures.playingSnapshot, phase: "paused", sync };
    expect(parseSnapshot(state)).toEqual({ ok: true, value: state });
    expect(parseSnapshot({ ...state, sync: { ...sync, missingParticipantIds: ["invalid-id"] } }).ok).toBe(false);

    const captured = { ...fixtures.presenceReady, captureGeneration: 3, positionObservedAtMs: 50_000 };
    expect(parsePresence(captured)).toEqual({ ok: true, value: captured });
    expect(parsePresence({ ...captured, captureGeneration: -1 }).ok).toBe(false);

    for (const type of ["resync", "continue-without"]) {
      const command = { ...fixtures.seekCommand, type, payload: {} };
      expect(parseCommand(command)).toEqual({ ok: true, value: command });
      expect(parseCommand({ ...command, payload: { positionMs: 1000 } }).ok).toBe(false);
    }
  });

  it.each([
    ["numeric ratingKey", { ...fixtures.playingSnapshot, media: { ...fixtures.playingSnapshot.media, ratingKey: 4242 } }],
    ["missing media", { ...fixtures.playingSnapshot, media: null }],
    ["forged host id", { ...fixtures.playingSnapshot, hostParticipantId: "host" }],
    ["participant without flags", { ...fixtures.playingSnapshot, participants: [{ participantId: fixtures.playingSnapshot.participants[0].participantId, displayName: "X" }] }],
  ])("rejects a snapshot with %s", (_, snapshot) => {
    expect(parseSnapshot(snapshot).ok).toBe(false);
  });

  it.each([
    ["NaN position", { ...fixtures.seekCommand, payload: { positionMs: Number.NaN } }],
    ["fractional sequence", { ...fixtures.seekCommand, commandSequence: 1.5 }],
    ["negative revision", { ...fixtures.seekCommand, expectedRevision: -1 }],
    ["extra payload field", { ...fixtures.seekCommand, payload: { positionMs: 1, actor: "host" } }],
    ["unknown command", { ...fixtures.seekCommand, type: "select-media" }],
    ["forged play payload", { ...fixtures.seekCommand, type: "play", payload: { participantId: "x" } }],
    ["huge next delay", { ...fixtures.selectNextCommand, payload: { delayMs: 3_600_000 } }],
  ])("rejects a command with %s", (_, body) => {
    expect(parseCommand(body).ok).toBe(false);
  });

  it.each([
    ["an unknown error enum", { ...fixtures.presenceReady, error: "<script>" }],
    ["a caller-chosen session id", { ...fixtures.presenceReady, playbackSessionId: "not-a-session" }],
    ["a string ready flag", { ...fixtures.presenceReady, ready: "true" }],
  ])("rejects presence with %s", (_, body) => {
    expect(parsePresence(body).ok).toBe(false);
  });

  it("rejects join with both invite and room id, and future protocol snapshots", () => {
    expect(parseJoinRoom({ ...fixtures.joinRequest, roomId: fixtures.takeoverRequest.roomId }).ok).toBe(false);
    expect(parseSnapshot({ ...fixtures.playingSnapshot, protocolVersion: 2 }).ok).toBe(false);
  });
});

describe("shared time helpers", () => {
  const playing = fixtures.playingSnapshot as RoomSnapshot;

  it("advances only while playing and never before the scheduled anchor", () => {
    // anchor 60 000 ms effective at server 129 000 ms
    expect(targetPositionMs(playing, 130_000)).toBe(61_000);
    expect(targetPositionMs(playing, 128_000)).toBe(60_000);
    expect(targetPositionMs({ ...playing, phase: "paused" }, 200_000)).toBe(60_000);
    expect(targetPositionMs(playing, 129_000 + 10_000_000)).toBe(playing.durationMs);
  });

  it("estimates offset and RTT from four timestamps", () => {
    // client sends at 1 000, server receives at 120 000, replies at 120 002, client receives at 1 042
    expect(estimateClock(fixtures.clock, 1000, 1042)).toEqual({ offsetMs: 118_980, rttMs: 40, uncertaintyMs: 20 });
    expect(estimateClock(fixtures.clock, 1042, 1000)).toBeNull();
  });
});
