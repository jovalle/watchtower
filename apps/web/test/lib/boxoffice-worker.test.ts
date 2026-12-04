import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { expect, it, vi } from "vitest";
import fixture from "../fixtures/boxoffice/chart.json";

const mocks = vi.hoisted(() => ({
  config: {
    version: 1, adminUserId: 7, machineIdentifier: "fixture-server", adminUsername: "owner",
    serverName: "Fixture Plex", serverUrl: "https://plex.example.invalid", token: "fixture-token", configuredAt: 0,
  } as const,
  libraries: vi.fn(),
  movies: vi.fn(),
  tmdb: vi.fn(),
}));
vi.mock("~/lib/config/server-config.server", async (original) => ({
  ...await original<typeof import("~/lib/config/server-config.server")>(), getServerConfig: () => mocks.config,
}));
vi.mock("~/lib/plex/client.server", () => ({
  PlexClient: class {
    getLibraries = mocks.libraries;
    getTitlesWithExternalGuids = mocks.movies;
  },
}));
vi.mock("~/lib/tmdb/client.server", () => ({
  createTMDBClient: mocks.tmdb,
}));

import { previewBoxOfficeRule, startBoxOfficeRules } from "~/lib/boxoffice/rules.server";
import { listRequests } from "~/lib/requests/store.server";

it("queues newly eligible titles on successive current chart fixtures through the scheduled worker", async () => {
  const titles = new Map([[17, "Night Signal"], [42, "Blue Meridian"]]);
  mocks.tmdb.mockReturnValue({
    async movieMatchesByImdb(id: string) {
      return { success: true, data: [id === "tt0000017" ? 17 : 42] };
    },
    async getRequestTitle(_type: string, id: number) {
      return { success: true, data: { id, title: titles.get(id), release_date: "2026-11-01" } };
    },
  });
  const dir = mkdtempSync(join(tmpdir(), "watchtower-boxoffice-worker-"));
  const owner = { isOwner: true, userId: "7", serverMachineId: mocks.config.machineIdentifier };
  const file = join(dir, "chart.json");
  const ruleFile = join(dir, "rule.json");
  const fulfillmentFile = join(dir, "fulfillment.json");
  const staging = join(dir, "staging");
  const library = join(dir, "library");
  mkdirSync(staging);
  mkdirSync(library);
  const rootId = "movies-4k";
  const profileId = "UHD Movies";
  const rule = { version: 1, serverMachineId: owner.serverMachineId, market: "US", currency: "USD", maxRank: 2,
    minimumGrossMinor: 2_000_000_000, is4k: true, rootId, profileId, profileRevision: 1 };
  vi.stubEnv("DATA_PATH", dir);
  vi.stubEnv("WATCHTOWER_REQUEST_BACKEND", "native");
  vi.stubEnv("WATCHTOWER_BOX_OFFICE_FILE", file);
  vi.stubEnv("WATCHTOWER_BOX_OFFICE_RULE_FILE", ruleFile);
  vi.stubEnv("WATCHTOWER_FULFILLMENT_CONFIG", fulfillmentFile);
  vi.stubEnv("WATCHTOWER_IMPORT_STAGING", staging);
  vi.stubEnv("WATCHTOWER_IMPORT_ROOTS", JSON.stringify([{ type: "movie", id: rootId, sectionKey: "2", path: library, plexPath: "/media/uhd" }]));
  mocks.libraries.mockResolvedValue({ success: true, data: [{ key: "2", type: "movie", Location: [{ path: "/media/uhd" }] }] });
  mocks.movies.mockResolvedValue({ success: true, data: [] });
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-12-03T17:00:00Z"));
  const jobs = () => listRequests(owner, 1, "all", true).items.map(({ tmdbId }) => tmdbId).sort();
  const original = fixture.charts[0];
  writeFileSync(file, JSON.stringify({ version: 1, charts: [original] }));
  writeFileSync(ruleFile, JSON.stringify(rule));
  writeFileSync(fulfillmentFile, JSON.stringify({
    manifest: join(dir, "unused-catalog.json"), inbox: join(dir, "unused-inbox"),
    scopes: [{ type: "movie", is4k: true, rootId, profile: {
      version: 1, id: profileId, revision: 1, name: "Fixture UHD", tiers: [["WEBDL-2160p"]], minimumScore: 0, formats: [],
      upgrade: { allowed: false, qualityCutoff: "WEBDL-2160p", scoreCutoff: 0, minimumGain: 1 },
    } }],
  }));
  let stop = () => {};
  try {
    await expect(previewBoxOfficeRule(mocks.config)).resolves.toMatchObject({
      rule: { enabled: false }, rows: [{ status: "eligible" }, { status: "gross" }, { status: "rank" }], message: null,
    });
    expect(jobs()).toEqual([]);
    writeFileSync(ruleFile, JSON.stringify({ ...rule, enabled: true }));
    stop = startBoxOfficeRules();
    await vi.waitFor(() => expect(jobs()).toEqual([17]));
    stop();
    vi.setSystemTime(new Date("2026-12-08T17:00:00Z"));
    writeFileSync(file, JSON.stringify({ version: 1, charts: [{
      ...original, start: "2026-12-04", end: "2026-12-06", publishedAt: "2026-12-07T17:00:00Z",
      entries: original.entries.map((row) => row.tmdbId === 42 ? { ...row, grossMinor: 2_100_000_000 } : row),
    }] }));
    stop = startBoxOfficeRules();
    await vi.waitFor(() => expect(jobs()).toEqual([17, 42]));
    await expect(previewBoxOfficeRule(mocks.config)).resolves.toMatchObject({
      rows: [{ status: "already_added" }, { status: "already_added" }, { status: "rank" }],
    });
  } finally {
    stop();
    vi.useRealTimers();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
    rmSync(dir, { recursive: true, force: true });
  }
});
