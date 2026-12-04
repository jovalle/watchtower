import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
vi.mock("@remix-run/react", () => ({ useNavigate: () => navigate }));
const navigate = vi.hoisted(() => vi.fn());
import { VideoPlayer } from "~/components/player/VideoPlayer";

vi.mock("hls.js", () => ({
  default: class {
    static isSupported() {
      return true;
    }
    attachMedia() {}
    loadSource() {}
    on() {}
    destroy() {}
  },
  Events: { MEDIA_ATTACHED: "attached", ERROR: "error" },
  ErrorTypes: { NETWORK_ERROR: "networkError", MEDIA_ERROR: "mediaError" },
}));

const audioTracks = [
  { id: 11, displayTitle: "English (AAC Stereo)", selected: true },
  { id: 12, displayTitle: "Japanese (AC3 5.1)" },
];
const subtitleTracks = [
  {
    id: 21,
    displayTitle: "English (SRT External)",
    languageCode: "eng",
    sidecarUrl: "/api/plex/subtitles/21",
  },
  { id: 22, displayTitle: "English (PGS)", languageCode: "eng" },
];

function renderPlayer(fetchStatus = 200, preservePlayback = vi.fn()) {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockResolvedValue(new Response("{}", { status: fetchStatus }))
  );
  render(
    <VideoPlayer
      src="/api/plex/hls/42/start.m3u8?session=s"
      title="Example"
      ratingKey="42"
      partId={500}
      audioTracks={audioTracks}
      subtitleTracks={subtitleTracks}
      onBeforeTrackReload={preservePlayback}
    />
  );
  const button = screen.getByRole("button", { name: "Audio & Subtitles" });
  button.focus();
  fireEvent.click(button);
}

const streamCalls = () =>
  vi.mocked(fetch).mock.calls.filter(([url]) => url === "/api/plex/streams");

beforeEach(() => {
  vi.clearAllMocks();
  vi.spyOn(HTMLMediaElement.prototype, "load").mockImplementation(() => {});
  vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(() => {});
  HTMLDialogElement.prototype.showModal = function () {
    this.setAttribute("open", "");
  };
  HTMLDialogElement.prototype.close = function () {
    this.removeAttribute("open");
  };
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it("saves an audio pick on Plex and restarts the stream at the current position", async () => {
  const preserve = vi.fn();
  renderPlayer(200, preserve);
  const video = screen.getByLabelText("Video player: Example") as HTMLVideoElement;
  video.currentTime = 125;
  video.volume = 0.4;
  video.muted = true;
  await act(async () => {
    fireEvent.click(screen.getByText("Japanese (AC3 5.1)"));
  });

  expect(JSON.parse(String(streamCalls()[0][1]!.body))).toEqual({
    partId: 500,
    audioStreamID: 12,
  });
  expect(navigate).toHaveBeenCalledWith("/app/watch/42?t=125000", {
    replace: true,
  });
  expect(preserve).toHaveBeenCalledWith("42", expect.any(String), { paused: true, volume: 0.4, muted: true });
});

it("switches an external SRT in place as a sidecar track without restarting", async () => {
  renderPlayer();
  await act(async () => {
    fireEvent.click(screen.getByText("English (SRT External)"));
  });

  expect(JSON.parse(String(streamCalls()[0][1]!.body))).toEqual({
    partId: 500,
    subtitleStreamID: 21,
  });
  expect(navigate).not.toHaveBeenCalled();
  expect(document.querySelector("video track")).toHaveAttribute(
    "src",
    "/api/plex/subtitles/21"
  );
  await act(async () => fireEvent.click(screen.getByRole("button", { name: "Off" })));
  expect(document.querySelector("video track")).toBeNull();
  expect(JSON.parse(String(streamCalls()[1][1]!.body))).toMatchObject({ subtitleStreamID: 0 });
});

it("restarts the stream so Plex can burn in an image subtitle", async () => {
  renderPlayer();
  await act(async () => {
    fireEvent.click(screen.getByText("English (PGS)"));
  });

  expect(JSON.parse(String(streamCalls()[0][1]!.body))).toEqual({
    partId: 500,
    subtitleStreamID: 22,
  });
  expect(navigate).toHaveBeenCalledOnce();
});

it("keeps the previous track and says so when Plex rejects the change", async () => {
  renderPlayer(500);
  await act(async () => {
    fireEvent.click(screen.getByText("Japanese (AC3 5.1)"));
  });

  expect(screen.getByRole("alert")).toHaveTextContent(
    "Couldn't change the track"
  );
  expect(navigate).not.toHaveBeenCalled();
  expect(screen.getByRole("button", { name: "English (AAC Stereo)", pressed: true })).toBeInTheDocument();
});

it("restores focus after closing the track picker", () => {
  renderPlayer();
  expect(screen.getByRole("dialog", { name: "Audio & Subtitles" })).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Done" }));
  expect(screen.getByRole("button", { name: "Audio & Subtitles" })).toHaveFocus();
});
