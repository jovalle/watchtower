import { beforeEach, expect, it, vi } from "vitest";
import { commitSession, getSession } from "~/lib/auth/session.server";
import { action as joinChat } from "~/routes/api.v1.chat.join";
import { loader as callback } from "~/routes/auth.callback";
import { action as signIn } from "~/routes/auth.redirect";
import { loader as chatPage } from "~/routes/chat";

const mocks = vi.hoisted(() => ({
  checkServerAccessDetailed: vi.fn(),
  listActive: vi.fn(),
  joinChat: vi.fn(),
}));

vi.mock("~/lib/auth/plex.server", () => ({
  initiateLogin: async () => ({ hostedUrl: "https://app.plex.tv/auth", pinId: 12 }),
  completeLogin: async () => "plex-account-token",
  getPlexUser: async () => ({ id: 24, title: "Alex" }),
  checkServerAccessDetailed: mocks.checkServerAccessDetailed,
}));
vi.mock("~/lib/config/server-config.server", () => ({
  getServerConfig: () => ({ machineIdentifier: "watchtower-server" }),
  getSessionSecret: () => "chat-auth-test-secret",
}));
vi.mock("~/lib/settings/storage.server", () => ({ getUserSettings: async () => null }));
vi.mock("~/lib/rooms/coordinator.server", () => ({ getRoomCoordinator: () => mocks }));

const origin = "https://watchtower.test";
const roomCode = "K7M4NP";
const roomPath = `/chat/${roomCode}`;

function args(path: string, init?: RequestInit) {
  return { request: new Request(`${origin}${path}`, init), params: {}, context: {} };
}

function cookie(response: Response) {
  const header = response.headers.get("Set-Cookie");
  if (!header) throw new Error("Expected a Set-Cookie header");
  return header.split(";", 1)[0];
}

async function signInForChat(previousCookie?: string) {
  const response = await signIn(args(`/auth/redirect?redirectTo=${encodeURIComponent(roomPath)}`, {
    method: "POST",
    headers: previousCookie ? { Cookie: previousCookie } : {},
  }));
  expect(response.headers.get("Location")).toBe("https://app.plex.tv/auth");
  const result = await callback(args("/auth/callback", { headers: { Cookie: cookie(response) } }));
  expect(result.headers.get("Location")).toBe(roomPath);
  return cookie(result);
}

beforeEach(() => {
  mocks.checkServerAccessDetailed.mockReset();
  mocks.listActive.mockReset().mockResolvedValue({ status: 200, body: { items: [{ shortCode: roomCode }] } });
  mocks.joinChat.mockReset().mockResolvedValue({ status: 200, body: { roomId: "room" } });
});

it("verifies a fresh Plex session and uses it to join chat without visiting the main app", async () => {
  mocks.checkServerAccessDetailed.mockResolvedValue({ status: "granted", serverToken: "shared-server-token", isOwner: false });
  const plexCookie = await signInForChat();
  const verification = await chatPage(args(roomPath, { headers: { Cookie: plexCookie } }));

  expect(verification.headers.get("Location")).toBe(roomPath);
  const verifiedCookie = cookie(verification);
  const page = await chatPage(args(roomPath, { headers: { Cookie: verifiedCookie } }));
  expect(await page.json()).toMatchObject({ signedIn: true, activeRooms: [{ shortCode: roomCode }] });
  expect(mocks.checkServerAccessDetailed).toHaveBeenCalledExactlyOnceWith("plex-account-token");

  const joined = await joinChat(args("/api/v1/chat/join", {
    method: "POST",
    headers: { Cookie: verifiedCookie, Origin: origin, "Content-Type": "application/json" },
    body: JSON.stringify({ code: roomCode }),
  }));
  expect(joined.status).toBe(200);
  expect(mocks.joinChat).toHaveBeenCalledWith(expect.objectContaining({
    kind: "plex",
    plexUserId: "24",
    displayName: "Alex",
    isOwner: false,
  }), { code: roomCode }, "plex:24");
});

it("keeps guest chat available when the Plex account lacks server access", async () => {
  mocks.checkServerAccessDetailed.mockResolvedValue({ status: "denied" });
  const plexCookie = await signInForChat();
  const page = await chatPage(args(roomPath, { headers: { Cookie: plexCookie } }));

  expect(await page.json()).toMatchObject({
    signedIn: false,
    activeRooms: [],
    authError: expect.stringContaining("access"),
  });
  expect(mocks.listActive).not.toHaveBeenCalled();
  expect(cookie(page)).toMatch(/^__wt_chat_guest=/);
});

it("discards the previous account's server access when Plex sign-in changes accounts", async () => {
  const previous = await getSession(args(roomPath).request);
  previous.set("plexToken", "previous-plex-token");
  previous.set("serverToken", "previous-server-token");
  previous.set("serverMachineId", "watchtower-server");
  previous.set("isOwner", true);
  const plexCookie = await signInForChat((await commitSession(previous)).split(";", 1)[0]);
  const session = await getSession(args(roomPath, { headers: { Cookie: plexCookie } }).request);

  expect(session.get("plexToken")).toBe("plex-account-token");
  expect(session.has("serverToken")).toBe(false);
  expect(session.has("serverMachineId")).toBe(false);
  expect(session.has("isOwner")).toBe(false);
});
