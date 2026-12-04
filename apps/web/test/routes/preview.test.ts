import { afterEach, beforeEach, expect, it, vi } from "vitest";

const mock = vi.hoisted(() => ({ token: vi.fn(), metadata: vi.fn() }));
vi.mock("~/lib/auth/session.server", () => ({ requireServerToken: mock.token }));
vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "https://plex.test", PLEX_CLIENT_ID: "fixture" } }));
vi.mock("~/lib/plex/client.server", () => ({ PlexClient: class { getMetadata = mock.metadata; } }));
import { loader } from "~/routes/api.plex.preview.$ratingKey";

const call = (query: string) => loader({
  request: new Request(`https://watchtower.test/api/plex/preview/42?${query}`),
  params: { ratingKey: "42" }, context: {},
});

beforeEach(() => {
  vi.resetAllMocks();
  mock.token.mockResolvedValue("scoped");
  mock.metadata.mockResolvedValue({ success: true, data: {
    ratingKey: "42", Media: [{ Part: [{ id: 1 }] }, { Part: [{ id: 2, duration: 60_000 }] }],
  } });
});
afterEach(() => vi.unstubAllGlobals());

it("serves a timestamp bucket from the requested accessible part with private caching", async () => {
  const fetch = vi.fn().mockResolvedValue(new Response(new Uint8Array([255, 216, 255]), { headers: { "Content-Type": "image/jpeg" } }));
  vi.stubGlobal("fetch", fetch);
  const response = await call("part=2&time=16789");
  expect(response.status).toBe(200);
  expect(response.headers.get("cache-control")).toMatch(/^private/);
  expect(response.headers.get("vary")).toBe("Cookie");
  expect(fetch.mock.calls[0][0].pathname).toBe("/library/parts/2/indexes/sd/15000");
  expect(fetch.mock.calls[0][1].headers).toMatchObject({ "X-Plex-Token": "scoped" });
});

it("leaves inaccessible parts and unavailable frames to the timestamp fallback", async () => {
  const fetch = vi.fn().mockResolvedValue(new Response("<html>", { headers: { "Content-Type": "text/html" } }));
  vi.stubGlobal("fetch", fetch);
  expect((await call("part=999&time=10")).status).toBe(404);
  expect((await call("part=2&time=90000")).status).toBe(404);
  expect(fetch).not.toHaveBeenCalled();
  expect((await call("part=2&time=12000")).status).toBe(404);
  mock.token.mockRejectedValue(new Response(null, { status: 401 }));
  await expect(call("part=2&time=12000")).rejects.toMatchObject({ status: 401 });
  expect(fetch).toHaveBeenCalledTimes(1);
});
