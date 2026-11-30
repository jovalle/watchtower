import { StrictMode } from "react";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { RoomInviteLanding } from "~/components/rooms/RoomInviteLanding";
import type { RoomEnvelope } from "~/lib/rooms/protocol";
import JoinRoomPage from "~/routes/app.rooms.join";

const { navigate, join, leave, list, recover } = vi.hoisted(() => ({
  navigate: vi.fn(), join: vi.fn(), leave: vi.fn(), list: vi.fn(), recover: vi.fn(),
}));
vi.mock("@remix-run/react", async (importOriginal) => ({
  ...await importOriginal<typeof import("@remix-run/react")>(),
  useNavigate: () => navigate,
}));
vi.mock("~/lib/rooms/client", async (importOriginal) => ({
  ...await importOriginal<typeof import("~/lib/rooms/client")>(),
  joinRoom: join, leaveRoomMembership: leave, listActiveRooms: list, recoverRoom: recover,
}));

const invite = "abcdefghijklmno_pqrstuvwxyz0123456789AZ-_bc";

function room(roomId: string, phase: "lobby" | "playing"): RoomEnvelope {
  return {
    snapshot: { roomId, phase, media: { ratingKey: "42" } },
    membership: { membershipVersion: 1 },
    invitation: null,
  } as RoomEnvelope;
}

beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  const shared = new Map<string, string>();
  vi.stubGlobal("localStorage", {
    getItem: (key: string) => shared.get(key) ?? null,
    setItem: (key: string, value: string) => shared.set(key, value),
    removeItem: (key: string) => shared.delete(key),
  });
  window.history.replaceState(null, "", "/");
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

it("offers Android handoff, scrubs the fragment, and retains it through browser sign-in", async () => {
  vi.spyOn(navigator, "userAgent", "get").mockReturnValue("Chrome Android");
  window.history.replaceState(null, "", `/join#i=${invite}`);
  render(<StrictMode><RoomInviteLanding signedIn={false} /></StrictMode>);

  const handoff = await screen.findByRole("link", { name: "Open in Watchtower" });
  expect(handoff.getAttribute("href")).toBe(`watchtower://join?origin=${encodeURIComponent(location.origin)}#i=${invite}`);
  expect(location.hash).toBe("");
  expect(navigate).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Continue in Browser" }));
  expect(sessionStorage.getItem("wt:invite")).toBe(invite);
  expect(navigate).toHaveBeenCalledWith("/auth/redirect?redirectTo=%2Fapp%2Frooms%2Fjoin", { replace: true });
});

it("continues automatically with the normalized code on desktop", async () => {
  vi.spyOn(navigator, "userAgent", "get").mockReturnValue("Desktop Chrome");
  render(<RoomInviteLanding signedIn code="abc234" />);
  await waitFor(() => expect(navigate).toHaveBeenCalledWith("/app/rooms/join", { replace: true }));
  expect(sessionStorage.getItem("wt:code")).toBe("ABC234");
});

it("retains current membership and waits for approval before switching", async () => {
  const current = room("old", "playing");
  recover.mockResolvedValue(current);
  list.mockResolvedValue([]);
  window.localStorage.setItem("wt:active-room", "old");
  sessionStorage.setItem("wt:code", "ABC234");
  render(<JoinRoomPage />);

  fireEvent.click(await screen.findByRole("button", { name: "Stay in Current Room" }));
  expect(join).not.toHaveBeenCalled();
  expect(leave).not.toHaveBeenCalled();
  expect(sessionStorage.getItem("wt:active-room")).toBe("old");
  expect(navigate).toHaveBeenCalledWith("/app/watch/42?room=old", { replace: true });
});

it("joins the target successfully before leaving the current room", async () => {
  const current = room("old", "playing");
  const target = room("new", "lobby");
  recover.mockResolvedValue(current);
  list.mockResolvedValue([]);
  let resolveJoin!: (target: RoomEnvelope) => void;
  join.mockReturnValue(new Promise<RoomEnvelope>((resolve) => { resolveJoin = resolve; }));
  leave.mockResolvedValue(undefined);
  sessionStorage.setItem("wt:active-room", "old");
  sessionStorage.setItem("wt:code", "ABC234");
  render(<JoinRoomPage />);

  fireEvent.click(await screen.findByRole("button", { name: "Leave and Join" }));
  expect(join).toHaveBeenCalledWith({ code: "ABC234" });
  expect(leave).not.toHaveBeenCalled();
  resolveJoin(target);
  await waitFor(() => expect(navigate).toHaveBeenCalledWith("/app/rooms/new", { replace: true }));
  expect(leave).toHaveBeenCalledWith(current);
  expect(sessionStorage.getItem("wt:active-room")).toBe("new");
});

it("returns directly when an invitation matches the room of an existing guest", async () => {
  recover.mockResolvedValue(room("old", "playing"));
  list.mockResolvedValue([{ roomId: "old", joinSecret: invite, shortCode: "ABC234" }]);
  sessionStorage.setItem("wt:active-room", "old");
  sessionStorage.setItem("wt:invite", invite);
  render(<JoinRoomPage />);

  await waitFor(() => expect(navigate).toHaveBeenCalledWith("/app/watch/42?room=old", { replace: true }));
  expect(join).not.toHaveBeenCalled();
  expect(leave).not.toHaveBeenCalled();
});

it("retains the current room when a different invitation fails", async () => {
  recover.mockResolvedValue(room("old", "playing"));
  list.mockResolvedValue([]);
  join.mockRejectedValue(new Error("network"));
  sessionStorage.setItem("wt:active-room", "old");
  sessionStorage.setItem("wt:code", "ABC234");
  render(<JoinRoomPage />);

  fireEvent.click(await screen.findByRole("button", { name: "Leave and Join" }));
  expect(await screen.findByRole("button", { name: "Return to Current Room" })).toBeInTheDocument();
  expect(leave).not.toHaveBeenCalled();
  expect(sessionStorage.getItem("wt:active-room")).toBe("old");
});
