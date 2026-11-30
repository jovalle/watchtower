import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const mocks = vi.hoisted(() => ({
  getTrending: vi.fn(),
  getBrowseList: vi.fn(),
  getUserSettings: vi.fn(),
}));

vi.mock("~/lib/native/principal.server", () => ({
  requireNativePrincipal: vi.fn(async () => ({ userId: "7" })),
  recheckPrincipal: vi.fn(async () => {}),
}));
vi.mock("~/lib/native/catalog.server", () => ({
  imageUrl: (source: string | undefined) => source ?? null,
  nativePlexClient: vi.fn(),
}));
vi.mock("~/lib/native/requests.server", () => ({ requireSeerrUser: vi.fn(async () => null) }));
vi.mock("~/lib/settings/storage.server", () => ({ getUserSettings: mocks.getUserSettings }));
vi.mock("~/lib/tmdb/client.server", () => ({ createTMDBClient: () => mocks }));

import { loader } from "~/routes/api.v1.discover";

const title = { id: 44, type: "movie", title: "Fixture Film", releaseDate: "2026-11-10", posterUrl: "poster" };

async function browse(query = "") {
  const response = await loader({ request: new Request(`https://watchtower.test/api/v1/discover${query}`), params: {}, context: {} });
  expect(response.status).toBe(200);
  return response.json();
}

describe("expanded native discovery", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.setSystemTime(new Date("2026-11-27T14:00:00Z"));
    mocks.getUserSettings.mockResolvedValue(null);
    mocks.getTrending.mockResolvedValue({ success: true, data: [title] });
    mocks.getBrowseList.mockResolvedValue({ success: true, data: [title] });
  });

  afterEach(() => vi.useRealTimers());

  it("adds current and seasonal feeds while preserving the default response", async () => {
    expect((await browse()).rows.map(({ id }: { id: string }) => id)).toEqual(["trending"]);
    expect(mocks.getBrowseList).not.toHaveBeenCalled();

    const expanded = await browse("?feeds=expanded");
    expect(expanded.rows.map(({ id }: { id: string }) => id)).toContain("in-theaters");
    expect(expanded.rows.map(({ id }: { id: string }) => id)).toContain("on-the-air");
    expect(mocks.getBrowseList).toHaveBeenCalledWith("tv", "season", { start: "2026-10-01", end: "2026-12-31" });
  });

  it("honors discovery and trending preferences for the expanded feed", async () => {
    mocks.getUserSettings.mockResolvedValueOnce({ preferences: { discoveryDisabled: true } });
    expect(await browse("?feeds=expanded")).toEqual({ rows: [], errors: [] });
    expect(mocks.getBrowseList).not.toHaveBeenCalled();

    mocks.getUserSettings.mockResolvedValueOnce({ preferences: { showTrending: false } });
    const expanded = await browse("?feeds=expanded");
    expect(expanded.rows.map(({ id }: { id: string }) => id)).not.toContain("trending");
    expect(mocks.getTrending).not.toHaveBeenCalled();
    expect(mocks.getBrowseList).toHaveBeenCalled();
  });
});
