import { beforeEach, expect, it, vi } from "vitest";

const mocks = vi.hoisted(() => ({
  requireServerToken: vi.fn(),
  createTMDBClient: vi.fn(),
  getRegionalOffers: vi.fn(),
}));
vi.mock("~/lib/auth/session.server", () => ({ requireServerToken: mocks.requireServerToken }));
vi.mock("~/lib/tmdb/client.server", () => ({ createTMDBClient: mocks.createTMDBClient }));
vi.mock("~/lib/tmdb/offers.server", () => ({ getRegionalOffers: mocks.getRegionalOffers }));
import { loader } from "~/routes/api.tmdb.offers";

function call(query: string) {
  return loader({ request: new Request(`https://watchtower.test/api/tmdb/offers?${query}`), params: {}, context: {} });
}

beforeEach(() => {
  vi.resetAllMocks();
  mocks.requireServerToken.mockResolvedValue("viewer-token");
  mocks.createTMDBClient.mockReturnValue("tmdb");
});

it("requires authentication before looking up a TMDB-only title's selected region", async () => {
  mocks.getRegionalOffers.mockResolvedValue({ region: "CA", link: null, providers: [] });
  const data = await (await call("type=show&id=22&region=ca")).json();
  expect(data).toEqual({ region: "CA", availability: { region: "CA", link: null, providers: [] } });
  expect(mocks.getRegionalOffers).toHaveBeenCalledWith("tmdb", "show", 22, "CA");
  mocks.requireServerToken.mockRejectedValue(new Response(null, { status: 401 }));
  await expect(call("type=show&id=22&region=ca")).rejects.toMatchObject({ status: 401 });
  expect(mocks.getRegionalOffers).toHaveBeenCalledTimes(1);
});

it("reports an unavailable service separately from an empty market", async () => {
  mocks.createTMDBClient.mockReturnValue(null);
  const unavailable = await call("type=movie&id=22&region=GB");
  expect(await unavailable.json()).toEqual({ region: "GB", availability: null });
  expect(mocks.getRegionalOffers).not.toHaveBeenCalled();
  expect((await call("type=episode&id=22&region=GB")).status).toBe(400);
  expect((await call("type=movie&id=22&region=GBR")).status).toBe(400);
});
