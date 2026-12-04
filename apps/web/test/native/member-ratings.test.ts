import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { canonicalMediaKeys, getMemberRatings, recordMemberRating } from "~/lib/ratings/store.server";

describe("synced Plex member ratings store", () => {
  let prevDataPath: string | undefined;
  let dir: string;

  beforeEach(() => {
    prevDataPath = process.env.DATA_PATH;
    dir = mkdtempSync(join(tmpdir(), "watchtower-ratings-"));
    process.env.DATA_PATH = dir;
  });

  afterEach(() => {
    vi.restoreAllMocks();
    if (prevDataPath === undefined) delete process.env.DATA_PATH;
    else process.env.DATA_PATH = prevDataPath;
    rmSync(dir, { recursive: true, force: true });
  });

  it("shares member ratings across canonical keys and isolates by server", async () => {
    const clock = vi.spyOn(Date, "now").mockReturnValue(Date.now());
    const editionA = canonicalMediaKeys({
      ratingKey: "101",
      guid: "plex://movie/abc",
      Guid: [{ id: "tmdb://550" }, { id: "imdb://tt0137523" }],
    });
    const editionB = canonicalMediaKeys({
      ratingKey: "202",
      guid: "plex://movie/abc",
      Guid: [{ id: "tmdb://550" }],
    });

    await recordMemberRating("server-1", editionA, { userId: "u1", userTitle: "Alex" }, 8);
    clock.mockReturnValue(Date.now() + 1000);
    await recordMemberRating("server-1", editionB, { userId: "u2", userTitle: "Sam" }, 9);
    await recordMemberRating("server-2", editionA, { userId: "u3", userTitle: "OtherServer" }, 10);

    const ratings = await getMemberRatings("server-1", editionA);
    expect(ratings.map((r) => ({ userId: r.userId, userTitle: r.userTitle, rating: r.rating }))).toEqual([
      { userId: "u2", userTitle: "Sam", rating: 9 },
      { userId: "u1", userTitle: "Alex", rating: 8 },
    ]);

    // Unrating removes the user across all canonical keys
    await recordMemberRating("server-1", editionA, { userId: "u1", userTitle: "Alex" }, null);
    const afterUnrate = await getMemberRatings("server-1", editionB);
    expect(afterUnrate.map((r) => r.userId)).toEqual(["u2"]);
  });
});
