import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
vi.mock("@remix-run/react", () => ({ useNavigate: () => navigate }));
const navigate = vi.hoisted(() => vi.fn());
import { VideoPlayer } from "~/components/player/VideoPlayer";
import type { RoomEnvelope } from "~/lib/rooms/protocol";
import roomFixtures from "../fixtures/rooms/v1/fixtures.json";

const hls = vi.hoisted(() => ({
  handlers: new Map<string, (event: string, data: unknown) => void>(),
  configure: vi.fn(),
  startLoad: vi.fn(), recoverMediaError: vi.fn(), destroy: vi.fn(), stopLoad: vi.fn(),
}));
vi.mock("hls.js", () => ({
  default: class {
    constructor(config: unknown) { hls.configure(config); }
    static isSupported() { return true; }
    attachMedia() {}
    loadSource() {}
    on(event: string, handler: (event: string, data: unknown) => void) { hls.handlers.set(event, handler); }
    startLoad = hls.startLoad;
    recoverMediaError = hls.recoverMediaError;
    destroy = hls.destroy;
    stopLoad = hls.stopLoad;
  },
  Events: { MEDIA_ATTACHED: "attached", ERROR: "error" },
  ErrorTypes: { NETWORK_ERROR: "networkError", MEDIA_ERROR: "mediaError" },
}));

beforeEach(() => {
  vi.clearAllMocks();
  vi.stubGlobal("navigator", Object.create(navigator, {
    sendBeacon: { configurable: true, value: vi.fn(() => true) },
    userAgent: { configurable: true, value: navigator.userAgent },
  }));
  hls.handlers.clear();
  vi.spyOn(HTMLMediaElement.prototype, "load").mockImplementation(() => {});
  vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(() => {});
  vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(null, { status: 200 })));
});
afterEach(() => { cleanup(); vi.useRealTimers(); vi.restoreAllMocks(); vi.unstubAllGlobals(); });

it("stops after HLS exhausts its network retries instead of restarting them forever", async () => {
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8?session=test-session" title="Example" ratingKey="42" playbackMethod="transcode" />);
  await waitFor(() => expect(hls.handlers.has("error")).toBe(true));
  act(() => hls.handlers.get("error")!("error", { fatal: true, type: "networkError", details: "fragLoadError" }));
  expect(screen.getByText(/Failed to load video/)).toBeInTheDocument();
  expect(hls.startLoad).not.toHaveBeenCalled();
  expect(hls.destroy).toHaveBeenCalled();
});

it("stops the specific Plex session when the player unmounts", async () => {
  const { unmount } = render(<VideoPlayer src="/api/plex/hls/42/start.m3u8?session=test-session" title="Example" ratingKey="42" />);
  await waitFor(() => expect(hls.handlers.has("error")).toBe(true));
  unmount();
  expect(fetch).toHaveBeenCalledWith("/api/plex/hls/42/stop?session=test-session", { keepalive: true });
});

it("allows one media recovery, then exposes an error instead of looping", async () => {
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8?session=test-session" title="Example" ratingKey="42" playbackMethod="transcode" />);
  await waitFor(() => expect(hls.handlers.has("error")).toBe(true));
  const fail = () => hls.handlers.get("error")!("error", { fatal: true, type: "mediaError", details: "bufferAppendError" });
  act(fail);
  expect(screen.queryByText(/Failed to load video/)).not.toBeInTheDocument();
  act(fail);
  expect(screen.getByText(/Failed to load video/)).toBeInTheDocument();
  expect(hls.recoverMediaError).toHaveBeenCalledTimes(1);
});

function mockRoom(envelope = roomFixtures.createResponse as RoomEnvelope) {
  const roomId = envelope.snapshot.roomId;
  const commands: unknown[] = [];
  const presences: unknown[] = [];
  vi.stubGlobal("EventSource", class { addEventListener() {} close() {} });
  vi.stubGlobal("fetch", vi.fn(async (url: string, init?: RequestInit) => {
    if (url.endsWith("/clock")) return Response.json({
      ...roomFixtures.clock, sentAtMs: roomFixtures.clock.receivedAtMs,
    });
    if (url.endsWith("/commands")) {
      commands.push(JSON.parse(String(init?.body)));
      return Response.json({ accepted: true, snapshot: envelope.snapshot });
    }
    if (url.endsWith("/presence")) {
      presences.push(JSON.parse(String(init?.body)));
      return Response.json({ ack: { ignored: false }, snapshot: envelope.snapshot });
    }
    if (url.endsWith(`/rooms/${roomId}`)) return Response.json(envelope);
    return new Response(null, { status: 404 });
  }));
  return { roomId, commands, presences };
}

it("shares the centered transport with native playback and the existing next-episode action", async () => {
  const play = vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={100_000}
    nextEpisode={{ ratingKey: "43", title: "Next", label: "S1:E2" }} />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  fireEvent.canPlay(video);
  fireEvent.play(video);
  const transport = screen.getByRole("group", { name: "Playback Transport" });
  const pause = screen.getByRole("button", { name: "Pause" });
  expect(transport).toContainElement(pause);
  pause.focus();
  expect(pause).toHaveFocus();
  fireEvent.pause(video);
  const resume = screen.getByRole("button", { name: "Play" });
  expect(resume).toHaveFocus();
  play.mockClear();
  fireEvent.click(resume);
  expect(play).toHaveBeenCalledOnce();

  video.currentTime = 5;
  fireEvent.click(screen.getByRole("button", { name: "Rewind 10 Seconds" }));
  expect(video.currentTime).toBe(0);
  video.currentTime = 95;
  fireEvent.click(screen.getByRole("button", { name: "Forward 10 Seconds" }));
  expect(video.currentTime).toBe(100);
  expect(screen.getByRole("slider", { name: "Video Progress" })).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Next Episode" }));
  expect(navigate).toHaveBeenCalledWith("/app/watch/43", { replace: true });
  await act(async () => {});
});

it("hands off transport to the native fullscreen surface and restores it on return", async () => {
  vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" />);
  const video = screen.getByLabelText("Video player: Example");
  fireEvent.canPlay(video);
  expect(screen.getByRole("group", { name: "Playback Transport" })).toBeInTheDocument();
  fireEvent(video, new Event("webkitbeginfullscreen"));
  expect(screen.queryByRole("group", { name: "Playback Transport" })).toBeNull();
  fireEvent(video, new Event("webkitendfullscreen"));
  expect(screen.getByRole("group", { name: "Playback Transport" })).toBeInTheDocument();
  await act(async () => {});
});

it("offers Play when mobile Safari loads metadata and waits for a gesture before buffering", async () => {
  const play = vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  vi.spyOn(video, "readyState", "get").mockReturnValue(HTMLMediaElement.HAVE_METADATA);
  Object.defineProperty(video, "webkitEnterFullscreen", { value: vi.fn() });

  fireEvent.loadedMetadata(video);

  expect(screen.queryByRole("status", { name: "Loading Video" })).not.toBeInTheDocument();
  const button = screen.getByRole("button", { name: "Play" });
  expect(button.closest("[inert]")).toBeNull();
  fireEvent.click(button);
  expect(play).toHaveBeenCalledOnce();
  await act(async () => {});
});

it("routes a centered seek through Watch Together and leaves episode changes to the room", async () => {
  const { roomId, commands } = mockRoom();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={100_000} roomId={roomId}
    nextEpisode={{ ratingKey: "43", title: "Next", label: "S1:E2" }} />);
  await screen.findByRole("button", { name: "Start Playing" });
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  fireEvent.canPlay(video);
  const transport = screen.getByRole("group", { name: "Playback Transport" });
  const forward = screen.getByRole("button", { name: "Forward 10 Seconds" });
  expect(transport).toContainElement(forward);
  fireEvent.click(forward);
  await waitFor(() => expect(commands).toContainEqual(expect.objectContaining({ type: "seek", payload: { positionMs: 10_000 } })));
  expect(screen.queryByRole("button", { name: "Next Episode" })).toBeNull();
});

it("denies centered seeks for room participants in Host Only mode", async () => {
  const envelope = structuredClone(roomFixtures.createResponse) as RoomEnvelope;
  envelope.snapshot.policy.controlMode = "host_only";
  if (envelope.membership) envelope.membership.participantId = "other-member";
  const { roomId, commands } = mockRoom(envelope);
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={100_000} roomId={roomId} />);
  await screen.findByText("Waiting for Host Viewer to sync…");
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  fireEvent.canPlay(video);
  fireEvent.click(screen.getByRole("button", { name: "Forward 10 Seconds" }));
  expect(await screen.findByText("Only the host can control playback.")).toBeVisible();
  expect(commands).toEqual([]);
  expect(video.currentTime).toBe(0);
});

it("seeks once for a pair of touch taps on the same outer side and ignores a swipe", async () => {
  const play = vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={100_000} />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  vi.spyOn(video, "getBoundingClientRect").mockReturnValue(new DOMRect(0, 0, 400, 220));
  fireEvent.canPlay(video);
  fireEvent.play(video);
  video.currentTime = 25;
  const tap = (x: number, end = x) => {
    const options = { pointerId: 1, pointerType: "touch", isPrimary: true, clientY: 100 };
    fireEvent.pointerDown(video, { ...options, clientX: x });
    fireEvent.pointerUp(video, { ...options, clientX: end });
    fireEvent.click(video);
  };
  play.mockClear();
  tap(370);
  expect(video.currentTime).toBe(25);
  tap(370);
  expect(video.currentTime).toBe(35);
  tap(370, 190);
  tap(370);
  expect(video.currentTime).toBe(35);
  tap(370);
  expect(video.currentTime).toBe(45);
  expect(play).not.toHaveBeenCalled();
  await act(async () => {});
});

it("keeps playback inline when mobile fullscreen is denied", async () => {
  const requestFullscreen = vi.fn().mockRejectedValue(new Error("Activation expired"));
  vi.stubGlobal("navigator", Object.create(navigator, { userActivation: { value: { isActive: true } } }));
  vi.stubGlobal("matchMedia", () => ({ matches: true }));
  Object.defineProperty(document, "fullscreenEnabled", { configurable: true, value: true });
  Object.defineProperty(HTMLElement.prototype, "requestFullscreen", { configurable: true, value: requestFullscreen });
  try {
    vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
    render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" autoFullscreen />);
    await act(async () => {});
    expect(requestFullscreen).toHaveBeenCalledOnce();
    const video = screen.getByLabelText("Video player: Example");
    fireEvent.canPlay(video);
    expect(screen.getByRole("group", { name: "Playback Transport" })).toBeVisible();
  } finally {
    Reflect.deleteProperty(document, "fullscreenEnabled");
    Reflect.deleteProperty(HTMLElement.prototype, "requestFullscreen");
  }
});

it.each([
  ["mediaError", "media_error", 1],
  ["networkError", "network_error", 0],
])("reports fatal %s from HLS to the room", async (type, error, recoveryAttempts) => {
  const { roomId, presences } = mockRoom();
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8" title="Example" ratingKey="42" playbackMethod="transcode" roomId={roomId} />);
  await waitFor(() => expect(hls.handlers.has("error")).toBe(true));
  await waitFor(() => expect(fetch).toHaveBeenCalledWith("/api/v1/clock", expect.anything()));
  await act(async () => {});
  act(() => hls.handlers.get("error")!("error", { fatal: true, type }));
  await waitFor(() => expect(presences).toContainEqual(expect.objectContaining({ replacingSource: true, error })));
  expect(hls.recoverMediaError).toHaveBeenCalledTimes(recoveryAttempts);
});

it.each([" ", "k"])("routes the %j play shortcut to the Watch Together coordinator", async (key) => {
  const { roomId, commands } = mockRoom();
  const localPlay = vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" roomId={roomId} />);

  await screen.findByText("Waiting for Host Viewer to sync…");
  await waitFor(() => expect(fetch).toHaveBeenCalledWith("/api/v1/clock", expect.anything()));
  // Let the clock probes complete without a local play gesture.
  await act(async () => {});
  fireEvent.keyDown(window, { key });
  await waitFor(() => expect(commands).toEqual([expect.objectContaining({ type: "play" })]));
  expect(localPlay).not.toHaveBeenCalled();
});

it("restores the previous position during a native fullscreen scrub and sends a room seek", async () => {
  const { roomId, commands } = mockRoom();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={120_000} roomId={roomId} />);
  await screen.findByRole("button", { name: "Start Playing" });
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  Object.defineProperty(video, "webkitDisplayingFullscreen", { value: true });
  fireEvent.canPlay(video);
  video.currentTime = 5;
  fireEvent.timeUpdate(video);

  video.currentTime = 80;
  fireEvent.seeking(video);
  expect(video.currentTime).toBe(5);
  fireEvent.seeking(video);
  await waitFor(() => expect(commands).toEqual([expect.objectContaining({ type: "seek", payload: { positionMs: 80_000 } })]));
});

it("routes native Play from a held player without echoing the corrective Pause", async () => {
  const { roomId, commands } = mockRoom();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" roomId={roomId} />);
  await screen.findByRole("button", { name: "Start Playing" });
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  let paused = true;
  Object.defineProperties(video, {
    paused: { get: () => paused },
    webkitDisplayingFullscreen: { value: true },
    pause: { value: () => { paused = true; fireEvent.pause(video); } },
  });
  fireEvent.canPlay(video);

  paused = false;
  fireEvent.play(video);
  expect(video.paused).toBe(true);
  await waitFor(() => expect(commands).toEqual([expect.objectContaining({ type: "play" })]));
});

it("routes media-session seek to the room before Picture-in-Picture is opened", async () => {
  const { roomId, commands } = mockRoom();
  const handlers = new Map<MediaSessionAction, MediaSessionActionHandler | null>();
  Object.defineProperty(navigator, "mediaSession", {
    value: { setActionHandler: (action: MediaSessionAction, handler: MediaSessionActionHandler | null) => handlers.set(action, handler) },
  });
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={120_000} roomId={roomId} />);
  await screen.findByRole("button", { name: "Start Playing" });
  handlers.get("seekto")?.({ action: "seekto", seekTime: 40 });
  await waitFor(() => expect(commands).toEqual([expect.objectContaining({ type: "seek", payload: { positionMs: 40_000 } })]));
});

it("keeps the loaded HLS stream when Watch Together attaches", async () => {
  const { roomId } = mockRoom();
  const player = (roomId?: string) => <VideoPlayer src="/api/plex/hls/42/start.m3u8?offset=10" title="Example" ratingKey="42" roomId={roomId} />;
  const { rerender } = render(player());
  await waitFor(() => expect(hls.configure).toHaveBeenCalledOnce());
  rerender(player(roomId));
  await screen.findByRole("button", { name: "Start Playing" });
  expect(hls.destroy).not.toHaveBeenCalled();
  expect(hls.configure).toHaveBeenCalledOnce();
});

it("keeps the Watch Together room on a quality replacement", async () => {
  const roomId = roomFixtures.createResponse.snapshot.roomId;
  const original = { id: "original", label: "Original", isOriginal: true };
  const lower = { id: "720p", label: "720p", isOriginal: false };
  render(<VideoPlayer
    src="/api/plex/stream/42" title="Example" ratingKey="42" roomId={roomId}
    quality={original} availableQualities={[original, lower]}
  />);
  fireEvent.click(screen.getByLabelText("Settings"));
  fireEvent.click(screen.getByRole("button", { name: "720p" }));
  expect(navigate).toHaveBeenCalledWith(
    `/app/watch/42?t=0&quality=720p&transcode=1&room=${roomId}`, { replace: true }
  );
  await act(async () => {});
});

it("limits HLS buffer growth before browsers reject segment appends", async () => {
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8" title="Example" ratingKey="42" playbackMethod="transcode" />);
  await waitFor(() => expect(hls.configure).toHaveBeenCalledWith(
    expect.objectContaining({
      backBufferLength: 12,
      maxBufferLength: 10,
      maxBufferSize: 32_000_000,
      maxMaxBufferLength: 24,
    })
  ));
});

it("keeps a buffered session alive and cancels keepalives after leaving", async () => {
  vi.useFakeTimers();
  const { unmount } = render(<VideoPlayer src="/api/plex/hls/42/start.m3u8?session=test-session" title="Example" ratingKey="42" />);
  await act(async () => {});
  fireEvent.playing(screen.getByLabelText("Video player: Example"));
  await act(async () => { vi.advanceTimersByTime(30000); });
  expect(fetch).toHaveBeenCalledWith("/api/plex/hls/42/ping?session=test-session");
  unmount();
  vi.mocked(fetch).mockClear();
  await act(async () => { vi.advanceTimersByTime(30000); });
  expect(fetch).not.toHaveBeenCalled();
});

it.each([
  ["native HLS", "/api/plex/hls/42/start.m3u8?offset=163", "direct_stream", "maybe", 163, 163],
  ["HLS.js", "/api/plex/hls/42/start.m3u8?offset=163", "direct_stream", "", 0, 0],
  ["direct file", "/api/plex/stream/42", "direct_play", "", 0, 163],
] as const)("starts at the saved position without a startup reload (%s)", async (_, src, playbackMethod, native, initialTime, expectedTime) => {
  vi.useFakeTimers();
  vi.spyOn(HTMLMediaElement.prototype, "canPlayType").mockReturnValue(native);
  const play = vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src={src} title="Example" ratingKey="42" playbackMethod={playbackMethod} resumePositionSeconds={163} />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  expect(video.currentTime).toBe(initialTime);
  fireEvent.seeking(video);
  fireEvent.canPlay(video);
  expect(video.currentTime).toBe(expectedTime);
  expect(play).toHaveBeenCalledOnce();
  await act(async () => { vi.advanceTimersByTime(500); });
  expect(navigate).not.toHaveBeenCalled();
});

it("starts a replacement HLS stream at the seek offset in Chromium", async () => {
  Object.defineProperty(navigator, "userAgent", {
    value: "Mozilla/5.0 Chrome/142.0.0.0 Safari/537.36",
  });
  vi.spyOn(HTMLMediaElement.prototype, "canPlayType").mockReturnValue("maybe");
  const player = (offset: number) => (
    <VideoPlayer
      src={`/api/plex/hls/42/start.m3u8?offset=${offset}`}
      title="Example"
      ratingKey="42"
      playbackMethod="transcode"
      resumePositionSeconds={offset}
    />
  );
  const { rerender } = render(player(0));
  expect(screen.getByLabelText("Video player: Example")).toHaveAttribute(
    "src", "/api/plex/hls/42/start.m3u8?offset=0"
  );

  rerender(player(2258));
  await waitFor(() => expect(hls.configure).toHaveBeenCalledWith(
    expect.objectContaining({ startPosition: 2258 })
  ));
});

it("reloads an unbuffered seek without sending a stopped timeline that can kill the replacement stream", async () => {
  vi.useFakeTimers();
  const beacon = vi.fn();
  Object.defineProperty(navigator, "sendBeacon", { configurable: true, value: beacon });
  vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8?session=test-session" title="Example" ratingKey="42" playbackMethod="direct_stream" />);
  await act(async () => {});
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  Object.defineProperty(video, "duration", { configurable: true, value: 1595 });
  fireEvent.canPlay(video);
  video.currentTime = 600;
  fireEvent.seeking(video);
  await act(async () => { vi.advanceTimersByTime(500); });
  expect(navigate).toHaveBeenCalledWith("/app/watch/42?t=600000", { replace: true });
  expect(beacon).not.toHaveBeenCalled();
});

it("uses the item's duration when Plex exposes a padded HLS timeline", async () => {
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8?session=test-session" title="Example" ratingKey="42" durationMs={1594240} playbackMethod="transcode" />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  Object.defineProperty(video, "duration", { configurable: true, value: 7200 });
  fireEvent.loadedMetadata(video);
  expect(screen.getByText("26:34")).toBeInTheDocument();
  expect(screen.queryByText("2:00:00")).not.toBeInTheDocument();
  fireEvent.playing(video);
  expect(screen.getByRole("slider", { name: "Video Progress" })).toHaveAttribute("aria-disabled", "false");
});

it("stops the session on document exit even when React does not unmount", async () => {
  const { unmount } = render(<VideoPlayer src="/api/plex/hls/42/start.m3u8?session=test-session" title="Example" ratingKey="42" />);
  await act(async () => {});
  window.dispatchEvent(new Event("pagehide"));
  expect(fetch).toHaveBeenCalledWith("/api/plex/hls/42/stop?session=test-session", { keepalive: true });
  unmount();
  expect(fetch).toHaveBeenCalledTimes(1);
});

it("covers the browser's native buffering indicator with one opaque loading status", () => {
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8" title="Example" ratingKey="42" />);
  const loading = screen.getByRole("status", { name: "Loading Video" });
  expect(loading).toHaveClass("bg-black");
  fireEvent.playing(screen.getByLabelText("Video player: Example"));
  expect(screen.queryByRole("status", { name: "Loading Video" })).not.toBeInTheDocument();
  fireEvent.waiting(screen.getByLabelText("Video player: Example"));
  expect(screen.getAllByRole("status", { name: "Loading Video" })).toHaveLength(1);
});

it("retries a rejected watched report on the next completion event and stops after success", async () => {
  let attempts = 0;
  vi.stubGlobal("fetch", vi.fn(async (url) => new Response(null, {
    status: url === "/api/plex/scrobble" && ++attempts === 1 ? 503 : 200,
  })));
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={100000} />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  video.currentTime = 95;
  await act(async () => { fireEvent.timeUpdate(video); });
  await act(async () => { fireEvent.ended(video); });
  await act(async () => { fireEvent.timeUpdate(video); });
  expect(attempts).toBe(2);
});

it.each([undefined, "/app/tv/100"])("Back exits playback to %s instead of traversing timestamp history", (backTo) => {
  render(<VideoPlayer src="/api/plex/hls/42/start.m3u8" title="Example" ratingKey="42" backTo={backTo} />);
  fireEvent.click(screen.getAllByRole("button", { name: "Back" })[0]);
  expect(navigate).toHaveBeenCalledWith(backTo ?? "/app", { replace: true });
});

it.each([true, false])("honors next-episode autoplay=%s at completion", async (autoPlayNextEpisode) => {
  vi.useFakeTimers();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" autoPlayNextEpisode={autoPlayNextEpisode} nextEpisode={{ ratingKey: "43", title: "Next", label: "S1:E2" }} />);
  await act(async () => { fireEvent.ended(screen.getByLabelText("Video player: Example")); });
  for (let second = 0; second < 10; second++) {
    await act(async () => { await vi.advanceTimersByTimeAsync(1000); });
  }
  if (autoPlayNextEpisode) {
    expect(navigate).toHaveBeenCalledWith("/app/watch/43", { replace: true });
    expect(navigate).toHaveBeenCalledTimes(1);
  } else {
    expect(navigate).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Play Now" }));
    expect(navigate).toHaveBeenCalledWith("/app/watch/43", { replace: true });
  }
});

it("cancels the next-episode countdown", async () => {
  vi.useFakeTimers();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" nextEpisode={{ ratingKey: "43", title: "Next", label: "S1:E2" }} />);
  await act(async () => { fireEvent.ended(screen.getByLabelText("Video player: Example")); });
  fireEvent.click(screen.getByRole("button", { name: "Watch Credits" }));
  for (let second = 0; second < 10; second++) {
    await act(async () => { await vi.advanceTimersByTimeAsync(1000); });
  }
  expect(navigate).not.toHaveBeenCalled();
  expect(screen.queryByRole("button", { name: "Watch Credits" })).not.toBeInTheDocument();
});

it.each([true, false])("prefers a Plex credits marker over the fallback window (marker=%s)", async (hasMarker) => {
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" durationMs={100_000}
    markers={hasMarker ? [{ type: "credits", start: 92, end: 100 }] : []}
    creditsFallbackSeconds={30} autoPlayNextEpisode={false}
    nextEpisode={{ ratingKey: "43", title: "Next", label: "S1:E2" }} />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  const tick = (time: number) => { video.currentTime = time; fireEvent.timeUpdate(video); };
  tick(84);
  expect(screen.queryByRole("button", { name: "Play Now" })).toBeNull();
  tick(88);
  expect(Boolean(screen.queryByRole("button", { name: "Play Now" }))).toBe(!hasMarker);
  tick(94);
  expect(screen.getByRole("button", { name: "Play Now" })).toBeVisible();
  tick(81);
  expect(screen.queryByRole("button", { name: "Play Now" })).toBeNull();
  tick(94);
  fireEvent.click(screen.getByRole("button", { name: "Watch Credits" }));
  tick(95);
  expect(screen.queryByRole("button", { name: "Play Now" })).toBeNull();
  expect(navigate).not.toHaveBeenCalled();
  await act(async () => {});
});

it("persists the last observed position once when source teardown resets the video", async () => {
  const { unmount } = render(<VideoPlayer src="/api/plex/stream/42?session=test-session" title="Example" ratingKey="42" durationMs={200000} />);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  video.currentTime = 64;
  fireEvent.timeUpdate(video);
  video.currentTime = 0;
  window.dispatchEvent(new Event("pagehide"));
  unmount();
  expect(navigator.sendBeacon).toHaveBeenCalledTimes(1);
  expect(JSON.parse(vi.mocked(navigator.sendBeacon).mock.calls[0][1] as string)).toMatchObject({ time: 64000, state: "stopped", session: "test-session", sequence: 1 });
});

it("offers the native receiver picker only after the browser reports availability", async () => {
  const picker = vi.fn();
  Object.defineProperty(HTMLVideoElement.prototype, "webkitShowPlaybackTargetPicker", { configurable: true, value: picker });
  try {
    render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" />);
    expect(screen.queryByRole("button", { name: "Cast" })).not.toBeInTheDocument();
    const video = screen.getByLabelText("Video player: Example");
    fireEvent(video, Object.assign(new Event("webkitplaybacktargetavailabilitychanged"), { availability: "available" }));
    fireEvent.click(screen.getByRole("button", { name: "Cast" }));
    expect(picker).toHaveBeenCalledOnce();
    expect(video).toHaveAttribute("src", "/api/plex/stream/42");
  } finally { Reflect.deleteProperty(HTMLVideoElement.prototype, "webkitShowPlaybackTargetPicker"); }
});

it("keeps the closed episode drawer out of keyboard navigation and restores focus on Escape", () => {
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42" episodes={[{ ratingKey:"9", title:"Other Episode", index:2 }]} />);
  vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  const video = screen.getByLabelText("Video player: Example");
  fireEvent.canPlay(video);
  expect(screen.queryByRole("button", {name:/Other Episode/})).toBeNull();
  const trigger = screen.getByRole("button", {name:/episode list/i});
  trigger.focus();
  fireEvent.click(trigger);
  const close = screen.getByRole("button", {name:"Close Episode List"});
  expect(close).toHaveFocus();
  fireEvent.keyDown(close, {key:"Escape"});
  expect(trigger).toHaveFocus();
  expect(screen.queryByRole("button", {name:/Other Episode/})).toBeNull();
});

it.each([
  ["intro", "Skip Intro"],
  ["credits", "Play Now"],
] as const)("keeps the %s action out of the open episode drawer", (type, label) => {
  vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  render(<VideoPlayer src="/api/plex/stream/42" title="Example" ratingKey="42"
    markers={[{ type, start:0, end:30 }]} autoPlayNextEpisode={false}
    nextEpisode={{ ratingKey:"43", title:"Next", label:"S1:E2" }}
    episodes={[{ ratingKey:"43", title:"Next", index:2 }]} />);
  fireEvent.playing(screen.getByLabelText("Video player: Example"));
  expect(screen.getByRole("button", {name:label})).toBeEnabled();
  fireEvent.click(screen.getByRole("button", {name:"Episode List"}));
  expect(screen.queryByRole("button", {name:label})).toBeNull();
  fireEvent.click(screen.getByRole("button", {name:"Close Episode List"}));
  expect(screen.getByRole("button", {name:label})).toBeEnabled();
});
