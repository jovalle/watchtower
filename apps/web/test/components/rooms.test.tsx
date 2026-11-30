import { act, cleanup, renderHook } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { useWatchTogether } from "~/hooks/useWatchTogether";
import { BrowserRoomClient, type RoomClientState } from "~/lib/rooms/client";
import { ROOM_POLICY, type RoomEnvelope, type RoomSnapshot } from "~/lib/rooms/protocol";
import fixtures from "../fixtures/rooms/v1/fixtures.json";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function observeRoom(snapshot: RoomSnapshot = fixtures.playingSnapshot as RoomSnapshot) {
  vi.useFakeTimers({ toFake: ["setInterval", "clearInterval", "performance"] });
  const state: RoomClientState = {
    status: "connected",
    snapshot,
    membership: null,
    invitation: null,
    clock: {
      epoch: snapshot.epoch,
      offsetMs: snapshot.serverNowMs,
      rttMs: 0,
      uncertaintyMs: 0,
      sampledAtClientMs: 0,
    },
    endedReason: null,
    lastErrorCode: null,
    reconnects: 0,
  };
  vi.spyOn(BrowserRoomClient.prototype, "getState").mockReturnValue(state);
  vi.spyOn(BrowserRoomClient.prototype, "start").mockResolvedValue();
  const report = vi.spyOn(BrowserRoomClient.prototype, "reportPresence").mockResolvedValue(true);
  vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new Error("Chat unavailable")));
  return { snapshot, state, report };
}

it("keeps a brief browser stall local and reports sustained buffering to the room", () => {
  const { snapshot, report } = observeRoom();
  const video = document.createElement("video");
  let readyState = 3;
  Object.defineProperties(video, {
    paused: { value: false },
    readyState: { get: () => readyState },
  });
  video.currentTime = 61;

  renderHook(() => useWatchTogether({ roomId: snapshot.roomId, videoRef: { current: video } }));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({ ready: true, buffering: false }));

  readyState = 2;
  act(() => vi.advanceTimersByTime(700));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({ ready: false, buffering: false }));

  readyState = 3;
  video.currentTime = 62.05;
  act(() => vi.advanceTimersByTime(350));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({ ready: true, buffering: false }));

  readyState = HTMLMediaElement.HAVE_METADATA;
  video.currentTime = 0;
  act(() => vi.advanceTimersByTime(ROOM_POLICY.bufferingReportDelayMs + 350));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({ ready: false, buffering: false }));
  act(() => vi.advanceTimersByTime(350));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({
    ready: false,
    buffering: true,
    positionMs: 62_050,
    positionObservedAtMs: snapshot.serverNowMs + 1050,
  }));
});

it("captures the paused absolute position once even when current frame is all that is buffered", () => {
  const { snapshot, report, state } = observeRoom();
  const video = document.createElement("video");
  let paused = false;
  let readyState: number = HTMLMediaElement.HAVE_FUTURE_DATA;
  Object.defineProperties(video, {
    paused: { get: () => paused },
    pause: { value: () => { paused = true; } },
    readyState: { get: () => readyState },
  });
  video.currentTime = 61;

  renderHook(() => useWatchTogether({
    roomId: snapshot.roomId,
    videoRef: { current: video },
    playbackSessionId: "42d36045-c62f-4fe1-aa78-4006c46d176a",
  }));
  state.snapshot = {
    ...snapshot,
    phase: "preparing",
    preparationGeneration: 12,
    sync: { stage: "capturing", missingParticipantIds: [], canContinue: false, needsPosition: false },
  };
  video.currentTime = 61.234;
  readyState = HTMLMediaElement.HAVE_CURRENT_DATA;
  act(() => vi.advanceTimersByTime(700));

  expect(video.paused).toBe(true);
  expect(video.currentTime).toBeCloseTo(61.234);
  expect(report.mock.calls.map(([input]) => input).filter((input) => input.captureGeneration !== undefined))
    .toEqual([expect.objectContaining({
      positionMs: 61_234,
      positionObservedAtMs: snapshot.serverNowMs + 350,
      captureGeneration: 12,
      ready: false,
    })]);
});

it("waits for future data before declaring readiness for alignment", () => {
  const { snapshot, report } = observeRoom({
    ...fixtures.playingSnapshot as RoomSnapshot,
    phase: "preparing",
    sync: { stage: "aligning", missingParticipantIds: [], canContinue: false, needsPosition: false },
  });
  const video = document.createElement("video");
  let readyState: number = HTMLMediaElement.HAVE_CURRENT_DATA;
  Object.defineProperty(video, "readyState", { get: () => readyState });
  video.currentTime = snapshot.anchor.positionMs / 1000;

  renderHook(() => useWatchTogether({ roomId: snapshot.roomId, videoRef: { current: video } }));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({ ready: false }));

  readyState = HTMLMediaElement.HAVE_FUTURE_DATA;
  act(() => vi.advanceTimersByTime(350));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({ ready: true }));
});

it("keeps a ready blocking viewer from hard-seeking immediately after a scheduled start", () => {
  const playing = fixtures.playingSnapshot as RoomSnapshot;
  const { state, report } = observeRoom({ ...playing, phase: "preparing", resumeAfterPrepare: true });
  state.membership = (fixtures.createResponse as RoomEnvelope).membership;
  const video = document.createElement("video");
  let paused = true;
  Object.defineProperties(video, {
    readyState: { value: HTMLMediaElement.HAVE_FUTURE_DATA },
    paused: { get: () => paused },
  });
  video.currentTime = 60;
  renderHook(() => useWatchTogether({ roomId: playing.roomId, videoRef: { current: video } }));
  expect(report).toHaveBeenLastCalledWith(expect.objectContaining({ ready: true }));

  state.snapshot = playing;
  paused = false;
  video.currentTime = 55;
  act(() => vi.advanceTimersByTime(350));

  expect(video.currentTime).toBe(55);
  expect(video.playbackRate).toBeGreaterThan(1);
});

it("does not block the next room start after an interrupted play request", async () => {
  const { snapshot } = observeRoom();
  const video = document.createElement("video");
  let paused = true;
  Object.defineProperties(video, {
    readyState: { value: HTMLMediaElement.HAVE_FUTURE_DATA },
    paused: { get: () => paused },
  });
  video.currentTime = 61;
  const play = vi.spyOn(video, "play").mockRejectedValueOnce(new DOMException("Interrupted by pause", "AbortError"))
    .mockImplementation(async () => { paused = false; });
  const videoRef = { current: video };
  const { result } = renderHook(() => useWatchTogether({ roomId: snapshot.roomId, videoRef }));
  await act(async () => {});
  expect(result.current.autoplayBlocked).toBe(false);
  await act(async () => { vi.advanceTimersByTime(350); });
  expect(play).toHaveBeenCalledTimes(2);
});
