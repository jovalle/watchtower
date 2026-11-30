import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const auth = vi.hoisted(() => ({
  requireNativePrincipal: vi.fn(),
  recheckPrincipal: vi.fn(),
  markPrincipalForVerification: vi.fn(),
}));
vi.mock("~/lib/native/principal.server", () => auth);
import { loader } from "~/routes/api.v1.media.$ratingKey.extras";

const call = (region = "US") => loader({
  request: new Request(`https://watchtower.test/api/v1/media/3/extras?region=${region}`),
  params: { ratingKey: "3" }, context: {},
});
const movie = { ratingKey: "3", type: "movie", title: "A Film", Guid: [{ id: "tmdb://123" }] };

beforeEach(() => {
  auth.requireNativePrincipal.mockResolvedValue({ serverUrl: "https://plex.test", serverToken: "profile" });
  vi.stubEnv("TMDB_API_KEY", "test");
});
afterEach(() => { vi.unstubAllGlobals(); vi.unstubAllEnvs(); vi.clearAllMocks(); });

describe("native title extras", () => {
  it("prefers the standard official trailer and sends only providers for the requested region", async () => {
    vi.stubGlobal("fetch", vi.fn(async (input: string) => {
      const path = new URL(input).pathname;
      if (path === "/library/metadata/3") return Response.json({ MediaContainer: { Metadata: [movie] } });
      if (path === "/3/movie/123/videos") return Response.json({ results: [
        { key: "l2h2lC0vlX4", name: "Black American Sign Language Official Trailer", site: "YouTube", type: "Trailer", official: true },
        { key: "h-zFEZkoALI", name: "Tickets On Sale", site: "YouTube", type: "Trailer", official: true },
        { key: "7joulECTx_U", name: "Official Trailer 2", site: "YouTube", type: "Trailer", official: true },
        { key: "ABCDEFGHIJK", name: "Official Trailer", site: "YouTube", type: "Teaser", official: true },
        { key: "bKGxHflevuk", name: "Official Trailer", site: "YouTube", type: "Trailer", official: true },
      ] });
      return Response.json({ results: {
        US: { rent: [{ provider_id: 7, provider_name: "US Store", display_priority: 1 }] },
        CA: { flatrate: [{ provider_id: 9, provider_name: "CA Service", display_priority: 1 }] },
      } });
    }));
    expect(await (await call("CA")).json()).toEqual({
      trailerId: "bKGxHflevuk", providers: [{ id: 9, name: "CA Service", offer: "flatrate" }],
      providersUnavailable: false, region: "CA",
    });
    expect(auth.recheckPrincipal).toHaveBeenCalledTimes(1);
  });

  it("rejects invalid regions before requesting upstream data", async () => {
    const response = await call("USA");
    expect(response.status).toBe(400);
    expect(auth.requireNativePrincipal).not.toHaveBeenCalled();
  });
});
