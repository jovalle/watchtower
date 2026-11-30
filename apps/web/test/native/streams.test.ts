import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { NativeError } from "~/lib/native/http.server";
import { loader } from "~/routes/api.v1.streams";

const mocks = vi.hoisted(() => ({
  principal: vi.fn(),
  recheck: vi.fn(),
}));
vi.mock("~/lib/native/principal.server", () => ({
  requireNativePrincipal: mocks.principal,
  recheckPrincipal: mocks.recheck,
}));
vi.mock("~/lib/config/server-config.server", () => ({
  getServerConfig: () => ({
    token: "pms-owner-token",
    serverUrl: "http://pms.test:32400",
    machineIdentifier: "test-pms",
    adminUserId: 99,
  }),
}));

const stream = (id: number, title: string) => ({
  title, sessionKey: String(id),
  User: { id, title: "Private username" },
  Player: { state: "buffering", title: "Living Room", address: "192.0.2.10" },
  Session: { location: "lan", bandwidth: 4200 },
  Media: [{ videoCodec: "hevc", audioCodec: "aac", height: 2160, Part: [{ file: "/private/media.mkv" }] }],
  TranscodeSession: { videoDecision: "transcode", videoCodec: "h264", height: 1080, key: "/private/transcode" },
});
const request = (query = "") =>
  loader({ request: new Request(`https://watchtower.test/api/v1/streams${query}`), params: {}, context: {} });
const profile = { userId: "42", accountUserId: "99", serverMachineId: "test-pms", profile: { owner: false } };

beforeEach(() => {
  vi.resetAllMocks();
  mocks.principal.mockResolvedValue(profile);
  mocks.recheck.mockResolvedValue(undefined);
  vi.stubGlobal("fetch", vi.fn().mockImplementation(async () => Response.json({
    MediaContainer: { Metadata: [
      stream(1, "Server owner's stream"),
      stream(42, "Current profile's stream"),
      stream(99, "Account owner's stream"),
      { ...stream(55, "Unidentified stream"), User: undefined },
    ] },
  })));
});
afterEach(() => vi.unstubAllGlobals());

it("returns diagnostics for the active profile only, ignoring a requested user ID", async () => {
  const response = await request("?userId=99");
  expect(response.headers.get("Cache-Control")).toBe("private, no-store");
  const body = await response.json();
  expect(body.canViewAll).toBe(false);
  expect(body.items).toHaveLength(1);
  expect(body.items[0]).toMatchObject({
    title: "Current profile's stream", player: "Living Room", state: "buffering",
    bandwidthKbps: 4200, location: "lan", videoDecision: "transcode",
    sourceVideoCodec: "hevc", videoCodec: "h264", height: 1080,
  });
  expect(JSON.stringify(body)).not.toMatch(/192\.0\.2|\/private\/|Private username|pms-owner-token/);
  expect(mocks.recheck).toHaveBeenCalledWith(profile);
});

it("recognizes the PMS-local owner ID only for the active configured owner", async () => {
  mocks.principal.mockResolvedValue({ ...profile, userId: "99", profile: { owner: true } });
  const body = await (await request()).json();
  expect(body.canViewAll).toBe(true);
  expect(body.items.map((item: { title: string }) => item.title)).toEqual([
    "Server owner's stream", "Account owner's stream",
  ]);
});

it("allows the active configured owner to see all streams with viewer names and safe diagnostics", async () => {
  mocks.principal.mockResolvedValue({ ...profile, userId: "99", profile: { owner: true } });
  const response = await request("?scope=all");
  expect(response.status).toBe(200);
  const body = await response.json();
  expect(body.canViewAll).toBe(true);
  expect(body.items).toMatchObject([
    { title: "Server owner's stream", viewer: "Private username" },
    { title: "Current profile's stream", viewer: "Private username" },
    { title: "Account owner's stream", viewer: "Private username" },
    { title: "Unidentified stream" },
  ]);
  expect(JSON.stringify(body)).not.toMatch(/192\.0\.2|\/private\/|pms-owner-token/);
});

it.each([
  profile,
  { ...profile, userId: "42", accountUserId: "42", profile: { owner: true } },
])("rejects all-stream access from a profile other than the configured server owner", async (caller) => {
  mocks.principal.mockResolvedValue(caller);
  expect((await request("?scope=all")).status).toBe(403);
  expect(fetch).not.toHaveBeenCalled();
});

it("requires device authentication before requesting Plex sessions", async () => {
  mocks.principal.mockRejectedValue(new NativeError(401, "unauthenticated", "Pair first."));
  expect((await request()).status).toBe(401);
  expect(fetch).not.toHaveBeenCalled();
});

it("discards the snapshot if the active profile changes during the read", async () => {
  mocks.principal.mockResolvedValue({ ...profile, userId: "99", profile: { owner: true } });
  mocks.recheck.mockRejectedValue(new NativeError(409, "identity_version_mismatch", "Profile changed."));
  const response = await request("?scope=all");
  expect(response.status).toBe(409);
  expect(await response.json()).not.toHaveProperty("items");
});

it("returns a retryable failure when Plex cannot report streams", async () => {
  vi.mocked(fetch).mockResolvedValue(new Response("Private upstream error", { status: 403 }));
  const response = await request();
  expect(response.status).toBe(503);
  expect(await response.text()).not.toContain("Private upstream error");
});
