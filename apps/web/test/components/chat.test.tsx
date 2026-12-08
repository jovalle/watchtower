import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { ChatPanel } from "~/components/rooms/ChatPanel";
import { FloatingReactions } from "~/components/rooms/FloatingReactions";
import { PlayerWatchTogetherSidebar } from "~/components/rooms/PlayerWatchTogether";
import type { ChatBootstrap } from "~/lib/rooms/protocol";
import ChatLayout from "~/routes/chat";
import ChatRoomPage from "~/routes/chat.$code";

vi.mock("@remix-run/react", async () => await import("react-router-dom"));
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

const sam = { displayName: "Sam", avatarUrl: "/avatars/sam.webp", accentColor: "#38bdf8" };
const alex = { displayName: "Alex", avatarUrl: null, accentColor: "#10b981" };

function renderSidebar() {
  return render(<PlayerWatchTogetherSidebar
    snapshot={null} invitation={null} isHost={false} connected
    chatSelf={{ ...sam, senderId: "plex:200", kind: "plex", isHost: false }}
    messages={[]} roster={[]} hideReactions={false}
    onToggleHideReactions={() => {}} onSendMessage={() => {}}
    onToggleReaction={() => {}} onFloatingReaction={() => {}}
    onUpdateProfile={() => {}} onDeleteMessage={() => {}}
    onLeave={() => {}} onClose={() => {}}
  />);
}

it("opens only one Watch Together drawer and collapses it on a second press", () => {
  renderSidebar();
  const participants = screen.getByRole("button", { name: "Participants (0)" });
  const appearance = screen.getByRole("button", { name: "Customize Profile" });
  const share = screen.getByRole("button", { name: "Share & Room Controls" });

  fireEvent.click(appearance);
  expect(appearance).toHaveAttribute("aria-expanded", "true");
  fireEvent.click(share);
  expect(appearance).toHaveAttribute("aria-expanded", "false");
  expect(screen.queryByRole("textbox", { name: "Display Name" })).not.toBeInTheDocument();
  expect(share).toHaveAttribute("aria-expanded", "true");

  fireEvent.click(participants);
  expect(share).toHaveAttribute("aria-expanded", "false");
  expect(screen.queryByRole("button", { name: "Close Invite Panel" })).not.toBeInTheDocument();
  expect(participants).toHaveAttribute("aria-expanded", "true");
  fireEvent.click(participants);
  expect(participants).toHaveAttribute("aria-expanded", "false");
});

it("returns focus to the drawer trigger after dismissal", () => {
  renderSidebar();
  const share = screen.getByRole("button", { name: "Share & Room Controls" });
  fireEvent.click(share);
  const close = screen.getByRole("button", { name: "Close Invite Panel" });
  close.focus();
  fireEvent.click(close);
  expect(share).toHaveFocus();

  const appearance = screen.getByRole("button", { name: "Customize Profile" });
  fireEvent.click(appearance);
  const name = screen.getByRole("textbox", { name: "Display Name" });
  name.focus();
  fireEvent.keyDown(name, { key: "Escape" });
  expect(appearance).toHaveAttribute("aria-expanded", "false");
  expect(appearance).toHaveFocus();
});

it("reopens Appearance with the saved profile after a draft is dismissed", () => {
  renderSidebar();
  const appearance = screen.getByRole("button", { name: "Customize Profile" });
  fireEvent.click(appearance);
  fireEvent.change(screen.getByRole("textbox", { name: "Display Name" }), { target: { value: "Draft" } });
  fireEvent.click(screen.getByRole("button", { name: "Share & Room Controls" }));
  fireEvent.click(appearance);
  expect(screen.getByRole("textbox", { name: "Display Name" })).toHaveValue("Sam");
});

it("shows each viewer's icon for a shared chat reaction after they leave the roster", () => {
  const toggle = vi.fn();
  const message = {
    id: "m1",
    seq: 1,
    kind: "text" as const,
    sender: { ...sam, kind: "plex" as const, senderId: "plex:200" },
    body: "What a scene",
    mediaPositionMs: null,
    createdAtMs: 0,
    reactions: { "🔥": ["plex:200", "guest:alex"] },
    reactionSenders: { "plex:200": sam, "guest:alex": alex },
  };

  render(<ChatPanel messages={[message]} roster={[]} self={null} connected
    onSendMessage={() => {}} onToggleReaction={toggle} onFloatingReaction={() => {}} />);

  const reaction = screen.getByRole("button", { name: /Toggle 🔥 Reaction/ });
  expect(reaction).toHaveAccessibleName(/Sam, Alex/);
  expect(within(reaction).getByTitle("Sam").querySelector("img")).toHaveAttribute("src", "/avatars/sam.webp");
  expect(within(reaction).getByTitle("Alex")).toHaveTextContent("A");
  fireEvent.click(reaction);
  expect(toggle).toHaveBeenCalledWith("m1", "🔥");
});

it("shows the sender's icon alongside each floating reaction", () => {
  const reactions = [
    { id: "r1", emoji: "🔥", senderId: "plex:200", senderName: "Sam", senderAvatarUrl: sam.avatarUrl, atMs: 0 },
    { id: "r2", emoji: "👏", senderId: "guest:alex", senderName: "Alex", senderAccentColor: alex.accentColor, atMs: 0 },
  ];
  render(<FloatingReactions reactions={reactions} />);

  expect(screen.getByTitle("Sam").querySelector("img")).toHaveAttribute("src", "/avatars/sam.webp");
  expect(screen.getByTitle("Alex")).toHaveTextContent("A");
});

it("shows rapid taps before the server responds and skips their broadcast echoes", async () => {
  const bootstrap: ChatBootstrap = {
    roomId: "room",
    epoch: "epoch",
    self: { ...sam, senderId: "plex:200", kind: "plex", isHost: false },
    nowPlaying: {
      roomId: "room", shortCode: "K7M4NP", phase: "lobby", ratingKey: "42",
      title: "Dune", subtitle: null, posterUrl: null, durationMs: 100_000,
      anchor: { positionMs: 0, effectiveAtMs: 0, rate: 1 }, serverNowMs: 0,
      hostName: "Sam", watchingCount: 1, chatCount: 1, privateShowingId: null,
    },
    messages: [], roster: [], canWatchOnDevice: true, joinPath: null,
  };
  const events = new EventTarget();
  vi.stubGlobal("EventSource", class {
    addEventListener(type: string, listener: EventListener) { events.addEventListener(type, listener); }
    close() {}
  });
  const post = vi.fn().mockResolvedValueOnce(Response.json(bootstrap)).mockImplementation(() => new Promise(() => {}));
  vi.stubGlobal("fetch", post);
  const router = createMemoryRouter([{
    path: "/chat",
    element: <Outlet context={{ signedIn: true }} />,
    children: [{ path: ":code", element: <ChatRoomPage /> }],
  }], { initialEntries: ["/chat/K7M4NP"] });
  render(<RouterProvider router={router} />);

  const button = await screen.findByRole("button", { name: "Send 🔥 Reaction" });
  fireEvent.click(button);
  fireEvent.click(button);
  fireEvent.click(button);

  expect(screen.getAllByTitle("Sam")).toHaveLength(3);
  expect(post).toHaveBeenCalledTimes(4);
  const { originId } = JSON.parse(post.mock.calls[1][1].body);
  expect(typeof originId).toBe("string");

  const broadcast = (id: string, origin?: string) => events.dispatchEvent(new MessageEvent("floating_reaction", {
    data: JSON.stringify({ id, emoji: "🔥", senderId: "plex:200", senderName: "Sam", originId: origin, atMs: 0 }),
  }));
  act(() => { broadcast("own-echo", originId); });
  expect(screen.getAllByTitle("Sam")).toHaveLength(3);
  act(() => { broadcast("another-device"); });
  expect(screen.getAllByTitle("Sam")).toHaveLength(4);

  post.mockRejectedValueOnce(new Error("Reaction did not send."));
  fireEvent.click(button);
  expect(screen.getAllByTitle("Sam")).toHaveLength(5);
  expect(await screen.findByRole("alert")).toHaveTextContent("Reaction did not send.");
  expect(screen.getAllByTitle("Sam")).toHaveLength(4);
});

it("returns to the open room after Plex sign-in", async () => {
  const router = createMemoryRouter([{
    path: "/chat",
    loader: () => ({ signedIn: false, activeRooms: [] }),
    element: <ChatLayout />,
    children: [{ path: ":code", element: <p>Room</p> }],
  }], { initialEntries: ["/chat/K7M4NP"] });
  render(<RouterProvider router={router} />);

  const signIn = await screen.findByRole("button", { name: "Sign In with Plex" });
  expect(signIn.closest("form")).toHaveAttribute("action", "/auth/redirect?redirectTo=%2Fchat%2FK7M4NP");
  expect(signIn.closest("form")).toHaveAttribute("method", "post");
});

it("lets a returning guest sign in directly from live chat", async () => {
  const bootstrap: ChatBootstrap = {
    roomId: "room",
    epoch: "epoch",
    self: { ...alex, senderId: "guest:alex", kind: "guest", isHost: false },
    nowPlaying: {
      roomId: "room", shortCode: "K7M4NP", phase: "lobby", ratingKey: "42",
      title: "Dune", subtitle: null, posterUrl: null, durationMs: 100_000,
      anchor: { positionMs: 0, effectiveAtMs: 0, rate: 1 }, serverNowMs: 0,
      hostName: "Sam", watchingCount: 1, chatCount: 1, privateShowingId: null,
    },
    messages: [], roster: [], canWatchOnDevice: false, joinPath: null,
  };
  vi.stubGlobal("localStorage", { getItem: (key: string) => key.endsWith("name") ? "Alex" : null, setItem: vi.fn() });
  vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json(bootstrap)));
  vi.stubGlobal("EventSource", class {
    addEventListener() {}
    close() {}
  });
  const router = createMemoryRouter([{
    path: "/chat",
    element: <Outlet context={{ signedIn: false }} />,
    children: [{ path: ":code", element: <ChatRoomPage /> }],
  }], { initialEntries: ["/chat/K7M4NP"] });
  render(<RouterProvider router={router} />);

  expect(await screen.findByRole("heading", { name: "Dune" })).toBeVisible();
  const signIn = screen.getByRole("button", { name: "Sign In with Plex" });
  expect(signIn.closest("form")).toHaveAttribute("action", "/auth/redirect?redirectTo=%2Fchat%2FK7M4NP");
});

it("lets signed-in viewers retry joining chat after a temporary failure", async () => {
  vi.stubGlobal("fetch", vi.fn()
    .mockResolvedValueOnce(Response.json({ error: { message: "Try again shortly." } }, { status: 503 }))
    .mockResolvedValueOnce(Response.json({ error: { message: "The host closed the room." } }, { status: 410 })));
  const router = createMemoryRouter([{
    path: "/chat",
    element: <Outlet context={{ signedIn: true }} />,
    children: [{ path: ":code", element: <ChatRoomPage /> }],
  }], { initialEntries: ["/chat/K7M4NP"] });
  render(<RouterProvider router={router} />);

  expect(await screen.findByRole("alert")).toHaveTextContent("Try again shortly.");
  fireEvent.click(screen.getByRole("button", { name: "Try Again" }));

  expect(await screen.findByRole("heading", { name: "Session ended" })).toBeVisible();
});
