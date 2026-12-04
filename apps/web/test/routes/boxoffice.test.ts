import { afterEach, beforeEach, expect, it, vi } from "vitest";
import chart from "../fixtures/boxoffice/chart.json";

const mocks = vi.hoisted(() => ({
  requireUser: vi.fn(), getUserSettings: vi.fn(), resolveRequestPrincipal: vi.fn(),
  createTMDBClient: vi.fn(), nativePlexClient: vi.fn(), chartHistory: vi.fn(),
  getRequestAvailability: vi.fn(), requireSeerrUser: vi.fn(),
}));
vi.mock("~/lib/auth/user.server", () => ({ requireUser: mocks.requireUser }));
vi.mock("~/lib/settings/storage.server", () => ({ getUserSettings: mocks.getUserSettings }));
vi.mock("~/lib/native/principal.server", () => ({ resolveRequestPrincipal: mocks.resolveRequestPrincipal }));
vi.mock("~/lib/tmdb/client.server", () => ({ createTMDBClient: mocks.createTMDBClient }));
vi.mock("~/lib/native/catalog.server", () => ({ nativePlexClient: mocks.nativePlexClient }));
vi.mock("~/lib/boxoffice/chart.server", async (original) => ({
  ...await original<typeof import("~/lib/boxoffice/chart.server")>(), chartHistory: mocks.chartHistory,
}));
vi.mock("~/lib/requests/service.server", async (original) => ({
  ...await original<typeof import("~/lib/requests/service.server")>(), getRequestAvailability: mocks.getRequestAvailability,
}));
vi.mock("~/lib/native/requests.server", () => ({ requireSeerrUser: mocks.requireSeerrUser }));

import { loader } from "~/routes/app.discover_.boxoffice";

const principal = { userId: "7", serverMachineId: "shared", serverToken: "profile-token", isOwner: false };
const request = new Request("https://watchtower.test/app/discover/boxoffice?market=US&week=2026-11-27");
const load = () => loader({ request, context: {}, params: {} });
const ok = <T,>(data: T) => ({ success: true as const, data });

beforeEach(() => {
  vi.resetAllMocks();
  vi.stubEnv("WATCHTOWER_BOX_OFFICE_FILE", "/fixture/market.json");
  vi.stubEnv("WATCHTOWER_REQUEST_BACKEND", "native");
  mocks.requireUser.mockResolvedValue({ id: 7 });
  mocks.getUserSettings.mockResolvedValue({ preferences: {} });
  mocks.resolveRequestPrincipal.mockResolvedValue(principal);
  mocks.chartHistory.mockResolvedValue({ charts: chart.charts.map((value) => ({ ...value, entries: [...value.entries].sort((a, b) => a.rank - b.rank) })), refreshFailed: false });
  mocks.createTMDBClient.mockReturnValue({
    movieMatchesByImdb: vi.fn(async (id: string) => ok([id === "tt0000017" ? 17 : 42])),
    getRequestTitle: vi.fn(async (_: string, id: number) => ok({
      id, title: id === 17 ? "Night Signal" : "Blue Meridian", release_date: "2026-11-01", poster_path: "/proof.jpg",
    })),
    searchExactMovie: vi.fn().mockResolvedValue(ok([])),
  });
  mocks.nativePlexClient.mockReturnValue({
    findByTmdbId: vi.fn(async (_: string, id: number) => ok(id === 42 ? [{ type: "movie", ratingKey: "42-mobile", Guid: [{ id: "tmdb://42" }] }] : [])),
    findByImdbId: vi.fn().mockResolvedValue(ok([])),
  });
  mocks.getRequestAvailability.mockResolvedValue({ canRequest: true, requests: [] });
});
afterEach(() => vi.unstubAllEnvs());

it("uses the viewer's Plex scope and the shared eligibility rule for Play, Quick Request, and View Request", async () => {
  const first = await load();
  expect(first.headers.get("Cache-Control")).toBe("private, no-store");
  const body = await first.json();
  expect(body.rows).toMatchObject([
    { rank: 1, movie: { tmdbId: 17, action: { kind: "request" } } },
    { rank: 2, movie: { tmdbId: 42, action: { kind: "play", ratingKey: "42-mobile" } } },
    { rank: 3, movie: null },
  ]);
  expect(mocks.nativePlexClient).toHaveBeenCalledWith(principal);
  expect(mocks.getRequestAvailability).toHaveBeenCalledExactlyOnceWith(principal, { type: "movie", tmdbId: 17 }, expect.anything());
  mocks.getRequestAvailability.mockResolvedValue({ canRequest: false, requests: [{ mine: true, status: "pending" }] });
  expect((await (await load()).json()).rows[0]).toMatchObject({ movie: { action: { kind: "view" } } });
});

it("returns no Quick Request action for unlinked Seerr profiles and respects the Discovery setting", async () => {
  vi.stubEnv("WATCHTOWER_REQUEST_BACKEND", "seerr");
  mocks.requireSeerrUser.mockRejectedValue(new Error("Plex profile is not linked"));
  expect((await (await load()).json()).rows[0]).toMatchObject({ movie: { action: { kind: "none" } } });
  expect(mocks.requireSeerrUser).toHaveBeenCalledWith(7);
  mocks.getUserSettings.mockResolvedValue({ preferences: { discoveryDisabled: true } });
  mocks.chartHistory.mockClear();
  await expect(load()).rejects.toMatchObject({ status: 302, headers: expect.any(Headers) });
  expect(mocks.chartHistory).not.toHaveBeenCalled();
});
