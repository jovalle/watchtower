import { afterEach, expect, it, vi } from "vitest";
import { action } from "~/routes/api.plex.timeline";
import { registerPlaybackSession } from "~/lib/plex/playback-session.server";
import { getCurrentUser } from "~/lib/auth/user.server";
import { recordOperationsTimeline } from "~/lib/operations/runtime.server";
vi.mock("~/lib/auth/session.server", () => ({
  requireServerToken: async () => "session-token",
  getSession: async () => ({ get: () => "verified-machine" }),
}));
vi.mock("~/lib/auth/user.server", () => ({ getCurrentUser: vi.fn(async () => null) }));
vi.mock("~/lib/operations/runtime.server", () => ({ recordOperationsTimeline: vi.fn() }));
vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "http://plex.test:32400", PLEX_CLIENT_ID: "watchtower-test" } }));
afterEach(() => {
  vi.unstubAllGlobals();
  vi.clearAllMocks();
});
const report = (body: unknown) => action({ request: new Request("http://watchtower.test/api/plex/timeline", { method: "POST", body: JSON.stringify(body) }), params: {}, context: {} });

it("reports to the same isolated Plex client identity that owns the stream", async () => {
  const session = "00000000-0000-4000-8000-000000000001";
  registerPlaybackSession(session, "42", "http://plex.test:32400", "session-token", `watchtower-test-${session}`);
  const upstream = vi.fn().mockResolvedValue(new Response(null, { status: 200 }));
  vi.stubGlobal("fetch", upstream);
  const response = await report({ ratingKey: "42", state: "playing", time: 351000, duration: 1594240, session });
  expect(await response.json()).toEqual({ success: true });
  const [url, options] = upstream.mock.calls[0];
  expect(new URL(url).searchParams.get("time")).toBe("351000");
  expect(new Headers(options.headers).get("X-Plex-Client-Identifier")).toBe(`watchtower-test-${session}`);
});

it("cannot advance another user's session", async () => {
  const session = "00000000-0000-4000-8000-000000000002";
  registerPlaybackSession(session, "42", "http://plex.test:32400", "other-user", "other-client");
  const upstream = vi.fn();
  vi.stubGlobal("fetch", upstream);
  expect((await report({ ratingKey: "42", state: "playing", time: 1000, duration: 2000, session })).status).toBe(403);
  expect(upstream).not.toHaveBeenCalled();
});

it.each([
  ["null JSON", null],
  ["invalid session identity", { ratingKey: "42", state: "playing", time: 0, duration: 1000, session: "another-client" }],
  ["non-finite duration", { ratingKey: "42", state: "playing", time: 0, duration: Infinity }],
])("rejects %s before contacting Plex", async (_, body) => {
  const upstream = vi.fn();
  vi.stubGlobal("fetch", upstream);
  expect((await report(body)).status).toBe(400);
  expect(upstream).not.toHaveBeenCalled();
});

it("serializes progress and ignores late reports after seeking backwards or replacing a session", async () => {
  const session = "00000000-0000-4000-8000-000000000003";
  const replacement = "00000000-0000-4000-8000-000000000004";
  registerPlaybackSession(session, "42", "http://plex.test:32400/", "session-token", "first-client");
  let finishFirst!: () => void;
  let started!: () => void;
  const firstStarted = new Promise<void>((resolve) => { started = resolve; });
  const upstream = vi.fn().mockImplementationOnce(async () => {
    started();
    await new Promise<void>((resolve) => { finishFirst = resolve; });
    return new Response(null, { status: 200 });
  }).mockImplementation(async () => new Response(null, { status: 200 }));
  vi.stubGlobal("fetch", upstream);
  const body = { ratingKey: "42", state: "playing", time: 90000, duration: 200000, session, sequence: 1 };
  const first = report(body);
  await firstStarted;
  const backward = report({ ...body, time: 10000, sequence: 3 });
  finishFirst();
  await Promise.all([first, backward]);
  expect(await (await report({ ...body, sequence: 2 })).json()).toEqual({ success: true, ignored: true });
  registerPlaybackSession(replacement, "42", "http://plex.test:32400", "session-token", "second-client");
  await report({ ...body, session: replacement, time: 11000 });
  expect(await (await report({ ...body, state: "stopped", sequence: 4 })).json()).toEqual({ success: true, ignored: true });
  expect(upstream.mock.calls.map(([url]) => new URL(url).searchParams.get("time"))).toEqual(["90000", "10000", "11000"]);
});

it("keeps same-account devices independent while ordering replacements within a device", async () => {
  const [tv, browser, browserReplacement] = ["00000000-0000-4000-8000-000000000011", "00000000-0000-4000-8000-000000000012", "00000000-0000-4000-8000-000000000013"];
  registerPlaybackSession(tv, "77", "http://plex.test:32400", "session-token", "tv-client", "device-tv");
  registerPlaybackSession(browser, "77", "http://plex.test:32400", "session-token", "browser-client", "device-browser");
  const upstream = vi.fn().mockImplementation(async () => new Response(null, { status: 200 }));
  vi.stubGlobal("fetch", upstream);
  const body = { ratingKey: "77", state: "playing", time: 5000, duration: 200000, sequence: 1 };
  expect(await (await report({ ...body, session: browser })).json()).toEqual({ success: true });
  // The newer browser registration must not silence the other device's own progress.
  expect(await (await report({ ...body, session: tv, time: 7000 })).json()).toEqual({ success: true });
  registerPlaybackSession(browserReplacement, "77", "http://plex.test:32400", "session-token", "browser-client-2", "device-browser");
  expect(await (await report({ ...body, session: browserReplacement, time: 9000 })).json()).toEqual({ success: true });
  expect(await (await report({ ...body, session: browser, state: "stopped", sequence: 2 })).json()).toEqual({ success: true, ignored: true });
  expect(upstream.mock.calls.map(([url]) => new URL(url).searchParams.get("time"))).toEqual(["5000", "7000", "9000"]);
});

it("attributes sequenced evidence to the authenticated viewer and ignores caller-supplied identity", async () => {
  const session = "00000000-0000-4000-8000-000000000031";
  registerPlaybackSession(session, "42", "http://plex.test:32400", "session-token", "profile-client");
  vi.mocked(getCurrentUser).mockResolvedValueOnce({ id: 12 } as NonNullable<Awaited<ReturnType<typeof getCurrentUser>>>);
  vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(null, { status: 200 })));
  const body = { ratingKey: "42", state: "playing", time: 5_000, duration: 20_000, session, sequence: 1,
    accountUserId: 44, profileUserId: 88, serverMachineId: "forged-machine" };
  expect((await report(body)).status).toBe(200);
  expect(recordOperationsTimeline).toHaveBeenCalledWith({}, expect.objectContaining({
    playerId: "profile-client", ratingKey: "42", source: "watchtower_web", sequence: 1,
  }), {
    profile: { serverMachineId: "verified-machine", accountUserId: 12, profileUserId: 12 },
    observedAtMs: expect.any(Number),
  });
});
