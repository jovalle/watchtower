// @vitest-environment node
import { mkdtempSync, rmSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { afterAll, beforeAll, describe, expect, it, vi } from "vitest";
import { saveServerConfig } from "~/lib/config/server-config.server";
import { createOperationsStore } from "~/lib/operations/store.server";
import { normalizeTimeline } from "~/lib/operations/session.server";

const machineId = "fixture-pms";
type FixtureTotal = [total: number, unwatched: number];
const counts = {
  "alpha-profile": {
    sections: [{ key: "1", type: "movie" }, { key: "2", type: "show" }],
    totals: { "1:1": [2, 1], "2:2": [1, 0], "2:4": [3, 1] },
  },
  "beta-profile": {
    sections: [{ key: "1", type: "movie" }, { key: "3", type: "movie" }],
    totals: { "1:1": [1, 1], "3:1": [2, 2] },
  },
  "gamma-profile": {
    sections: [{ key: "1", type: "movie" }, { key: "3", type: "movie" }],
    totals: { "1:1": [2, 1], "3:1": [3, 2] },
  },
  "delta-profile": {
    sections: [{ key: "1", type: "movie" }],
    totals: { "1:1": [2, 1] },
  },
} satisfies Record<string, { sections: Array<{ key: string; type: string }>; totals: Record<string, FixtureTotal> }>;
type Profile = keyof typeof counts;

describe("Private Viewing Stats", () => {
  let directory: string;
  let load: typeof import("~/routes/app.stuff.stats")["loader"];
  let sessions: typeof import("~/lib/auth/session.server");
  const plexTokens: string[] = [];
  const plex = vi.fn<typeof fetch>(async (input, init) => {
    const url = new URL(String(input));
    const token = new Headers(init?.headers).get("X-Plex-Token");
    if (url.hostname === "plex.tv" && url.pathname === "/api/v2/user") {
      return Response.json({ id: token === "alpha-account" ? 1 : token === "beta-account" ? 2 : 3, username: token });
    }
    if (url.hostname !== "fixtures.test" || !token || !(token in counts)) throw new Error("Stats must use the viewer's Plex token");
    plexTokens.push(token);
    const profile = token as Profile;
    const current = counts[profile];
    if (url.pathname === "/library/sections") return Response.json({ MediaContainer: { Directory: current.sections } });
    const section = url.pathname.split("/")[3];
    if (!current.sections.some(({ key }) => key === section)) throw new Error("Stats requested a private library from another profile");
    const type = url.searchParams.get("type");
    const isRecent = url.searchParams.has("lastViewedAt>>");
    const totals = current.totals as Record<string, FixtureTotal>;
    const [total, unwatched] = totals[`${section}:${type}`];
    if (profile === "gamma-profile" && section === "3" && !url.searchParams.has("unwatched")) {
      return new Response("fixture unavailable", { status: 503 });
    }
    const item = (title: string, key: string, lastViewedAt: number, itemType = "movie") => ({
      ratingKey: key, title, type: itemType, lastViewedAt,
      ...(itemType === "episode" ? { grandparentTitle: "Alpha Series" } : {}),
    });
    const metadata = isRecent
      ? profile === "alpha-profile" ? section === "2"
        ? [item("Alpha Episode", "42", 2000, "episode")]
        : [item("Alpha Movie", "41", 1000)]
      : profile === "beta-profile" && section === "3" ? [item("Beta Movie", "55", 3000)] : []
      : [item("A Plex Item", "100", 0)];
    const watchFilter = url.searchParams.get("unwatched");
    const count = isRecent ? metadata.length : watchFilter === "1" ? unwatched :
      watchFilter === "0" ? (profile === "delta-profile" ? total : total - unwatched) : total;
    return Response.json({ MediaContainer: { size: count ? metadata.length : 0, offset: 0, totalSize: count, Metadata: count ? metadata : [] } });
  });

  beforeAll(async () => {
    directory = mkdtempSync(join(tmpdir(), "watchtower-viewing-stats-"));
    vi.stubEnv("DATA_PATH", directory);
    vi.stubEnv("SESSION_SECRET", "viewing-stats-test-secret");
    vi.stubGlobal("fetch", plex);
    saveServerConfig({
      serverUrl: "http://fixtures.test:32400", machineIdentifier: machineId, serverName: "Fixture Plex",
      token: "owner-token", adminUserId: 99, adminUsername: "Fixture Owner",
    });
    const store = createOperationsStore(directory);
    const now = Date.now();
    const scope = { serverMachineId: machineId, accountUserId: 1, profileUserId: 1 };
    for (const [sequence, elapsed] of [[1, 0], [2, 10_000]]) {
      store.profileTime.observe(scope, normalizeTimeline({
        serverId: machineId, playerId: "alpha-session", ratingKey: "42", source: "watchtower_web",
        observedAtMs: now - 20_000 + elapsed, sequence, positionMs: elapsed, durationMs: 60_000,
        state: "playing", correlationId: "fixture",
      }));
    }
    store.close();
    sessions = await import("~/lib/auth/session.server");
    ({ loader: load } = await import("~/routes/app.stuff.stats"));
  });

  afterAll(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    rmSync(directory, { recursive: true, force: true });
  });

  async function request(profile?: string, machine = machineId) {
    const url = "https://watchtower.test/app/stuff/stats";
    const headers = new Headers();
    if (profile) {
      const session = await sessions.getSession(new Request(url));
      session.set("plexToken", `${profile}-account`);
      session.set("serverToken", `${profile}-profile`);
      session.set("serverMachineId", machine);
      headers.set("Cookie", (await sessions.commitSession(session)).split(";")[0]);
    }
    try {
      return await load({ request: new Request(url, { headers }), context: {}, params: {} });
    } catch (error) {
      if (error instanceof Response) return error;
      throw error;
    }
  }

  it("requires a signed-in viewer scoped to the current Plex server", async () => {
    expect((await request()).status).toBe(302);
    expect((await request("alpha", "previous-server")).status).toBe(302);
  });

  it("keeps counts and history scoped to two different profiles with differently visible libraries", async () => {
    const alpha = await request("alpha");
    const beta = await request("beta");
    expect(alpha.headers.get("Cache-Control")).toBe("private, no-store");
    const one = await alpha.json();
    const two = await beta.json();
    expect(one.counts).toMatchObject({
      movies: { count: 2, watched: 1, unwatched: 1 }, series: { count: 1, watched: 1, unwatched: 0 },
      episodes: { count: 3, watched: 2, unwatched: 1 },
    });
    expect(two.counts).toMatchObject({
      movies: { count: 3, watched: 0, unwatched: 3 }, series: { count: 0, watched: 0, unwatched: 0 },
      episodes: { count: 0, watched: 0, unwatched: 0 },
    });
    expect(one.recent.map((item: { title: string }) => item.title)).toEqual(["Alpha Episode", "Alpha Movie"]);
    expect(two.recent.map((item: { title: string }) => item.title)).toEqual(["Beta Movie"]);
    expect(one.watchTimeMs).toBe(10_000);
    expect(two.watchTimeMs).toBeNull();
    expect(new Set(plexTokens)).toEqual(new Set(["alpha-profile", "beta-profile"]));
    const before = plexTokens.length;
    expect((await (await request("alpha")).json()).counts).toEqual(one.counts);
    expect(plexTokens).toHaveLength(before);
  });

  it("keeps partial totals and history unavailable when Plex cannot read one library", async () => {
    const data = await (await request("gamma")).json();
    expect(data.counts.movies).toEqual({ count: null, watched: null, unwatched: null });
    expect(data.catalogCoverage).toBe("partial");
    expect(data.recentCoverage).toBe("partial");
    expect(data.recent).toEqual([]);
  });

  it("keeps catalog totals when reported watch counts do not reconcile", async () => {
    const data = await (await request("delta")).json();
    expect(data.counts.movies).toEqual({ count: 2, watched: null, unwatched: null });
    expect(data.catalogCoverage).toBe("complete");
    expect(data.recentCoverage).toBe("complete");
  });

});
