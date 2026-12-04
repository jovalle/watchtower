import { afterEach, expect, it, vi } from "vitest";
import { loader } from "~/routes/app.watch_.series.$ratingKey.play";

vi.mock("~/lib/auth/session.server", () => ({ requireServerToken: async () => "viewer-token" }));
vi.mock("~/lib/env.server", () => ({ env: { PLEX_SERVER_URL: "https://plex.test", PLEX_CLIENT_ID: "fixture" } }));
afterEach(() => vi.unstubAllGlobals());

const open = () => loader({
  request: new Request("https://watchtower.test/app/watch/series/42/play"),
  params: { ratingKey: "42" }, context: {},
});
const metadata = (...rows: object[]) => Response.json({ MediaContainer: { Metadata: rows } });

it("opens the series's in-progress episode through the viewer's Plex token", async () => {
  vi.stubGlobal("fetch", async (input: RequestInfo | URL, init?: RequestInit) => {
    expect(new Headers(init?.headers).get("X-Plex-Token")).toBe("viewer-token");
    switch (new URL(String(input)).pathname) {
      case "/library/metadata/42": return metadata({ type: "show", ratingKey: "42" });
      case "/library/metadata/42/children": return metadata({ type: "season", ratingKey: "43", index: 1, leafCount: 2 });
      case "/library/metadata/43/children": return metadata(
        { type: "episode", ratingKey: "44", index: 1 },
        { type: "episode", ratingKey: "45", index: 2, viewOffset: 60000 },
      );
      default: throw new Error("Unexpected Plex lookup");
    }
  });
  expect((await open()).headers.get("Location")).toBe("/app/watch/45");
});

it("rejects an inaccessible series and sends an empty series back to its details", async () => {
  vi.stubGlobal("fetch", async () => new Response(null, { status: 404 }));
  await expect(open()).rejects.toMatchObject({ status: 404 });
  vi.stubGlobal("fetch", async (input: RequestInfo | URL) =>
    new URL(String(input)).pathname.endsWith("/children") ? metadata() : metadata({ type: "show", ratingKey: "42" }));
  expect((await open()).headers.get("Location")).toBe("/app/media/show/42");
});
