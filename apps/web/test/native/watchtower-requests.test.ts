import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { PlexClient } from "~/lib/plex/client.server";
import fixture from "../../../../contracts/native/v1/request-availability-native.json";

const mocks = vi.hoisted(() => ({
  requireNativePrincipal: vi.fn(),
  recheckPrincipal: vi.fn(),
  resolveRequestPrincipal: vi.fn(),
  requireUser: vi.fn(),
  getRequestTitle: vi.fn(),
  findByTmdbId: vi.fn(),
  getAllLeaves: vi.fn(),
}));

vi.mock("~/lib/native/principal.server", () => mocks);
vi.mock("~/lib/auth/user.server", () => ({ requireUser: mocks.requireUser }));
vi.mock("~/lib/settings/storage.server", () => ({ getUserSettings: vi.fn() }));
vi.mock("~/lib/tmdb/client.server", () => ({ createTMDBClient: () => mocks }));
vi.mock("~/lib/native/catalog.server", async (original) => ({
  ...await original<typeof import("~/lib/native/catalog.server")>(), nativePlexClient: () => mocks,
}));

import { externalTitle } from "~/lib/title.server";
import { action as submit, loader as inbox } from "~/routes/api.v1.requests";
import { loader as availability } from "~/routes/api.v1.requests.availability";
import { action as review, loader as queue } from "~/routes/app.requests";
import { action as requestFromWeb } from "~/routes/api.seerr";

const member = { userId: "2", serverMachineId: "server", isOwner: false, profile: { title: "Jamie" } };
const owner = { ...member, userId: "1", isOwner: true };
const params = { params: {}, context: {} };

let directory: string;
beforeEach(() => {
  directory = mkdtempSync(join(tmpdir(), "watchtower-request-contract-"));
  vi.stubEnv("DATA_PATH", directory);
  vi.stubEnv("WATCHTOWER_REQUEST_BACKEND", "native");
  vi.resetAllMocks();
  mocks.requireNativePrincipal.mockResolvedValue(member);
  mocks.requireUser.mockResolvedValue({ id: 2 });
  mocks.resolveRequestPrincipal.mockResolvedValue(member);
  mocks.getRequestTitle.mockResolvedValue({
    success: true,
    data: { id: 42, name: "Example Series", seasons: [1, 2, 3].map((season_number) => ({ season_number, episode_count: 2 })) },
  });
  mocks.findByTmdbId.mockResolvedValue({ success: true, data: [{ ratingKey: "show-42", type: "show" }] });
  mocks.getAllLeaves.mockResolvedValue({
    success: true,
    data: [
      { type: "episode", parentIndex: 1, index: 1 },
      { type: "episode", parentIndex: 1, index: 2 },
      { type: "episode", parentIndex: 2, index: 1 },
    ],
  });
});
afterEach(() => {
  vi.unstubAllEnvs();
  rmSync(directory, { recursive: true, force: true });
});

function get(path: string) {
  return { ...params, request: new Request(`https://watchtower.test${path}`) };
}
function post(path: string, body: object) {
  return { ...params, request: new Request(`https://watchtower.test${path}`, {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body),
  }) };
}

it("returns the shared Android contract and lets web reuse the same request", async () => {
  const body = { tmdbId: 42, type: "tv", seasons: [3] };
  const submitted = await submit(post("/api/v1/requests", body));
  expect(submitted.status).toBe(201);
  expect(await submitted.json()).toEqual(fixture);
  expect(await (await availability(get("/api/v1/requests/availability?type=tv&tmdbId=42"))).json()).toEqual(fixture);

  const retried = await requestFromWeb(post("/api/seerr", body));
  expect(retried.status).toBe(200);
  expect(await retried.json()).toMatchObject({ ok: true, native: true, requests: [{ id: 1, state: "Awaiting approval" }] });

  mocks.requireNativePrincipal.mockResolvedValue({ ...member, userId: "3" });
  const differentViewer = await inbox(get("/api/v1/requests"));
  expect(await differentViewer.json()).toMatchObject({ items: [] });
});

it("checks availability before writing and enforces owner-only review on the HTTP boundary", async () => {
  const available = await submit(post("/api/v1/requests", { type: "tv", tmdbId: 42, seasons: [1] }));
  expect(available.status).toBe(409);
  const missing = await submit(post("/api/v1/requests", { type: "tv", tmdbId: 42, seasons: [3] }));
  expect(missing.status).toBe(201);
  const decide = () => review({
    ...params,
    request: new Request("https://watchtower.test/app/requests?view=queue", {
      method: "POST", body: new URLSearchParams({ id: "1", intent: "approve" }),
    }),
  });
  await expect(queue(get("/app/requests?view=queue"))).rejects.toMatchObject({ status: 403 });
  expect((await decide()).status).toBe(403);
  mocks.resolveRequestPrincipal.mockResolvedValue(owner);
  expect((await decide()).status).toBe(200);
  expect(await (await queue(get("/app/requests?view=queue"))).json()).toMatchObject({
    items: [{ id: 1, requestedBy: "Jamie", state: "approved", history: [{ status: "pending" }, { status: "approved" }] }],
  });
});


it("offers requests from an external title even without a Seerr connection", async () => {
  mocks.findByTmdbId.mockResolvedValue({ success: true, data: [] });
  const { request } = get("/app/media/show/tmdb-42");
  const response = await externalTitle(request, mocks as unknown as PlexClient, "show", 42);
  expect(await response.json()).toMatchObject({
    external: { title: "Example Series", requestEnabled: true, status: 1, requests: [], error: null },
  });
});
