import { afterEach, expect, it, vi } from "vitest";
import { loader } from "~/routes/app.watch.$ratingKey";
import { action } from "~/routes/api.plex.scrobble";
import { getMemberPlaybackContext } from "~/lib/rooms/coordinator.server";

vi.mock("~/lib/auth/session.server", () => ({ requireServerToken: async () => "user-token" }));
vi.mock("~/lib/auth/user.server", () => ({ getCurrentUser: async () => null }));
vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "http://plex.test:32400", PLEX_CLIENT_ID: "wt", SESSION_SECRET: "test-secret", SECURE_COOKIES: false } }));
vi.mock("~/lib/rooms/coordinator.server", () => ({ getMemberPlaybackContext: vi.fn() }));
vi.mock("~/lib/rooms/principal.server", async (importOriginal) => ({
  ...await importOriginal<typeof import("~/lib/rooms/principal.server")>(),
  resolveRoomPrincipal: async () => ({ ok: true, principal: { deviceSessionId: "member" }, setCookie: null }),
}));
afterEach(() => vi.unstubAllGlobals());

it.each([["?t=0", 0], ["", 125], ["?t=5000", 5], ["?t=broken", 125], ["?t=-1", 125], ["?t=5junk", 125]])(
  "resolves resume position for %s without treating zero as absent", async (query, expected) => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ MediaContainer: {
      Metadata: [{ ratingKey: "42", type: "movie", title: "Example", viewOffset: 125000, duration: 600000 }],
    } })));
    const response = await loader({ request: new Request(`http://watchtower.test/app/watch/42${query}`), params: { ratingKey: "42" }, context: {} });
    const data = await response.json();
    expect(data.resumePositionSeconds).toBe(expected);
    expect(new URL(data.streamUrl, "http://watchtower.test").searchParams.get("offset") ?? "0").toBe(String(expected));
  }
);

it.each([[true, 5.125, "5"], [false, 60, "60"]])(
  "resolves room replacement position when holding=%j", async (holdingPosition, expected, offset) => {
    const roomId = "8e2f7a64-5b1c-4d3e-9f80-1a2b3c4d5e6f";
    vi.mocked(getMemberPlaybackContext).mockReturnValue({
      roomId, holdingPosition, ratingKey: "42", mediaId: "31", partId: "32",
      targetPositionMs: 60_000, phase: "preparing", isHost: true,
    });
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ MediaContainer: {
      Metadata: [{ ratingKey: "42", type: "movie", title: "Example", duration: 600000 }],
    } })));
    const request = new Request(`http://watchtower.test/app/watch/42?room=${roomId}&t=5125`);
    const response = await loader({ request, params: { ratingKey: "42" }, context: {} });
    const data = await response.json();
    expect(data.roomId).toBe(roomId);
    expect(data.resumePositionSeconds).toBe(expected);
    expect(new URL(data.streamUrl, request.url).searchParams.get("offset")).toBe(offset);
  }
);

it.each([null, [], {}, { ratingKey: 42 }])("rejects invalid scrobble body %j before contacting Plex", async (body) => {
  const upstream = vi.fn();
  vi.stubGlobal("fetch", upstream);
  const response = await action({ request: new Request("http://watchtower.test/api/plex/scrobble", { method: "POST", body: JSON.stringify(body) }), params: {}, context: {} });
  expect(response.status).toBe(400);
  expect(upstream).not.toHaveBeenCalled();
});


it.each(["room=old-room", "together=1"])("rejects removed room playback option %s instead of starting solo playback", async (query) => {
  const upstream = vi.fn().mockResolvedValue(Response.json({ MediaContainer: { Metadata: [{ ratingKey: "42", type: "movie", title: "Example", duration: 600000 }] } }));
  vi.stubGlobal("fetch", upstream);
  await expect(loader({ request: new Request(`http://watchtower.test/app/watch/42?${query}`), params: { ratingKey: "42" }, context: {} })).rejects.toMatchObject({ status: 404 });
  expect(upstream).not.toHaveBeenCalled();
});
