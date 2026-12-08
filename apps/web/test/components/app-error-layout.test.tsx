import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import AppLayout, { ErrorBoundary } from "~/routes/app";
import WatchPage from "~/routes/app.watch.$ratingKey";
vi.mock("@remix-run/react", async () => await import("react-router-dom"));
beforeEach(() => { vi.stubGlobal("matchMedia", () => ({matches:false,addEventListener(){},removeEventListener(){}})); vi.stubGlobal("fetch", vi.fn(async () => Response.json({ sessions: [] }))); });
afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.unstubAllGlobals(); });
it("retains the validated app header when a child route fails", async () => {
  const router = createMemoryRouter([
    {id:"routes/app", path:"/app", element:<AppLayout/>, errorElement:<ErrorBoundary/>, loader:()=>({ user:{id:1,username:"Tester",title:"Tester"}, discoveryDisabled:false }),children:[{path:"broken",element:<p>Unreachable</p>,loader:()=>{throw new Response("Missing",{status:404});}}]},
    {path:"/api/notifications",loader:()=>({unread:0})},
  ], {initialEntries:["/app/broken"]});
  render(<RouterProvider router={router}/>);
  expect(await screen.findByRole("heading",{name:"Page not found"})).toBeVisible();
  expect(screen.getByRole("link",{name:"Watchtower* Home"})).toBeVisible();
});
it("does not render authenticated navigation after a failed parent loader", async () => {
  const router = createMemoryRouter([{id:"routes/app",path:"/app",element:<AppLayout/>,errorElement:<ErrorBoundary/>,loader:()=>{throw new Error("unavailable");}}],{initialEntries:["/app"]});
  render(<RouterProvider router={router}/>);
  expect(await screen.findByRole("heading",{name:"Something went wrong"})).toBeVisible();
  expect(screen.queryByRole("link",{name:/Watchtower\*? Home/})).toBeNull();
});
it("removes covered browse controls from fullscreen playback", async () => {
  const router = createMemoryRouter([{id:"routes/app",path:"/app",element:<AppLayout/>,loader:()=>({user:{id:1,username:"Tester"},discoveryDisabled:false}),children:[{
    id:"routes/app.watch.$ratingKey",path:"watch/:ratingKey",element:<div data-player-page><button>Player Back</button></div>,
  }]}],{initialEntries:["/app/watch/42"]});
  render(<RouterProvider router={router}/>);
  expect(await screen.findByRole("button",{name:"Player Back"})).toBeVisible();
  expect(screen.queryByRole("link",{name:/Watchtower\*? Home/})).toBeNull();
  expect(screen.queryByRole("button",{name:"Open Menu"})).toBeNull();
  expect(screen.queryByRole("navigation", { name: "Mobile Navigation" })).toBeNull();
});

it("preserves a paused player's position, mute and volume when switching audio reloads the stream", async () => {
  vi.stubGlobal("navigator", Object.assign(Object.create(navigator), { sendBeacon: vi.fn() }));
  const play = vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  vi.spyOn(HTMLMediaElement.prototype, "load").mockImplementation(() => {});
  vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(() => {});
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute("open", ""); };
  HTMLDialogElement.prototype.close = function () { this.removeAttribute("open"); };
  const router = createMemoryRouter([{
    id: "routes/app", path: "/app", element: <AppLayout />,
    loader: () => ({ user: { id: 1, username: "Tester", title: "Tester" } }),
    children: [{
      id: "routes/app.watch.$ratingKey", path: "watch/:ratingKey", element: <WatchPage />,
      loader: ({ request }) => {
        const time = new URL(request.url).searchParams.get("t");
        return { streamUrl: `/api/plex/stream/42?session=${time ? 2 : 1}`, title: "Fixture", ratingKey: "42",
          durationMs: 60_000, resumePositionSeconds: Number(time ?? 0) / 1000, partId: 500,
          audioTracks: [{ id: 1, displayTitle: "English", selected: !time }, { id: 2, displayTitle: "French", selected: !!time }] };
      },
    }],
  }], { initialEntries: ["/app/watch/42"] });
  render(<RouterProvider router={router} />);
  const first = await screen.findByLabelText<HTMLVideoElement>("Video player: Fixture");
  fireEvent.canPlay(first);
  fireEvent.playing(first);
  first.currentTime = 25;
  first.volume = 0.45;
  first.muted = true;
  fireEvent.pause(first);
  play.mockClear();
  fireEvent.click(screen.getByRole("button", { name: "Audio & Subtitles" }));
  fireEvent.click(screen.getByRole("button", { name: "French" }));
  await waitFor(() => expect(screen.getByLabelText("Video player: Fixture")).not.toBe(first));
  const replacement = screen.getByLabelText<HTMLVideoElement>("Video player: Fixture");
  fireEvent.canPlay(replacement);
  expect(replacement.currentTime).toBe(25);
  expect(replacement.volume).toBe(0.45);
  expect(replacement.muted).toBe(true);
  expect(play).not.toHaveBeenCalled();
});

it.each(["video", "document return", "document close", "inactive"])("handles the same stream across browse navigation (%s PiP)", async (pip) => {
  const documentPip = pip.startsWith("document");
  vi.spyOn(HTMLMediaElement.prototype, "canPlayType").mockReturnValue("maybe");
  const play = vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue();
  const pause = vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(() => {});
  const mediaActions = new Map<MediaSessionAction, MediaSessionActionHandler | null>();
  vi.stubGlobal("navigator", Object.assign(Object.create(navigator), {
    sendBeacon: vi.fn(),
    mediaSession: { setActionHandler: mediaActions.set.bind(mediaActions) },
  }));
  const floating = Object.assign(new EventTarget(), {
    document: document.implementation.createHTMLDocument(),
    close() { floating.dispatchEvent(new Event("pagehide")); },
  });
  if (documentPip) {
    vi.stubGlobal("documentPictureInPicture", { requestWindow: vi.fn().mockResolvedValue(floating) });
    vi.spyOn(window, "focus").mockImplementation(() => {});
  }
  const src = "/api/plex/hls/42/start.m3u8?session=pip-test";
  const stop = "/api/plex/hls/42/stop?session=pip-test";
  const router = createMemoryRouter([{
    id: "routes/app", path: "/app", element: <AppLayout />,
    loader: () => ({ user: { id: 1, username: "Tester", title: "Tester" } }),
    children: [
      { index: true, element: <h1>Browse</h1> },
      { id: "routes/app.watch.$ratingKey", path: "watch/:ratingKey", element: <WatchPage />,
        loader: () => ({ streamUrl: src, title: "Fixture", ratingKey: "42", durationMs: 60000 }) },
    ],
  }, { path: "/api/notifications", loader: () => ({ unread: 0 }) }], { initialEntries: ["/app/watch/42"] });
  render(<RouterProvider router={router} />);
  const video = await screen.findByLabelText<HTMLVideoElement>("Video player: Fixture");
  fireEvent.playing(video);
  if (pip === "video") fireEvent(video, new Event("enterpictureinpicture"));
  if (documentPip) {
    await act(async () => { fireEvent.click(screen.getByRole("button", { name: "Picture-in-Picture" })); });
    expect(floating.document.querySelector("video")).toBe(video);
    expect(video.controls).toBe(true);
  }
  fireEvent.click(screen.getByRole("button", { name: "Back" }));
  expect(await screen.findByRole("heading", { name: "Browse" })).toBeVisible();

  if (pip === "video") {
    expect(video.isConnected).toBe(true);
    expect(video).toHaveAttribute("src", src);
    expect(video).not.toBeVisible();
    expect(fetch).not.toHaveBeenCalledWith(stop, { keepalive: true });
    fireEvent.keyDown(document.body, { key: "k" });
    expect(play).not.toHaveBeenCalled();
    expect(pause).not.toHaveBeenCalled();
    await act(async () => {
      mediaActions.get("pause")?.({ action: "pause" });
      fireEvent.pause(video);
    });
    expect(pause).toHaveBeenCalledOnce();
    expect(fetch).toHaveBeenCalledWith("/api/plex/timeline", expect.objectContaining({ body: expect.stringContaining('"state":"paused"') }));
    await act(async () => { mediaActions.get("play")?.({ action: "play" }); });
    expect(play).toHaveBeenCalledOnce();
    fireEvent(video, new Event("leavepictureinpicture"));
    expect(mediaActions.get("play")).toBeNull();
    expect(mediaActions.get("pause")).toBeNull();
  }

  if (documentPip) {
    expect(floating.document.querySelector("video")).toBe(video);
    expect(fetch).not.toHaveBeenCalledWith(stop, { keepalive: true });
  }
  if (pip === "document close") act(() => { floating.close(); });
  if (pip === "document return") {
    video.currentTime = 12;
    expect(floating.document.querySelector("button")?.textContent).toBe("Return to Player");
    act(() => { floating.document.querySelector("button")!.click(); });
    expect(screen.getByLabelText("Video player: Fixture")).toBe(video);
    expect(video).toBeVisible();
    expect(video.controls).toBe(false);
    expect(video.currentTime).toBe(12);
    expect(fetch).not.toHaveBeenCalledWith(stop, { keepalive: true });
    fireEvent.click(screen.getByRole("button", { name: "Back" }));
  }

  expect(video.isConnected).toBe(false);
  expect(fetch).toHaveBeenCalledWith(stop, { keepalive: true });
});
