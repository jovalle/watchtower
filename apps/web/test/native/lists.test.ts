import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import {
  addWatchtowerListItem,
  createWatchtowerList,
  deleteWatchtowerList,
  getVisibleList,
  listVisibleLists,
  removeWatchtowerListItem,
  updateWatchtowerList,
} from "~/lib/lists/store.server";

describe("Watchtower Lists store", () => {
  const originalDataPath = process.env.DATA_PATH;
  let tempDir: string;

  beforeEach(async () => {
    tempDir = await mkdtemp(join(tmpdir(), "wt-lists-"));
    process.env.DATA_PATH = tempDir;
  });

  afterEach(async () => {
    if (originalDataPath === undefined) delete process.env.DATA_PATH;
    else process.env.DATA_PATH = originalDataPath;
    await rm(tempDir, { recursive: true, force: true });
  });

  it("enforces private, shared, and collaborative permissions and supports reordering", async () => {
    const server = "machine-watchtower-1";
    const owner = { userId: "100", title: "Jay" };
    const friend = { userId: "200", title: "Alex" };

    const priv = await createWatchtowerList(server, owner, { title: "Private Queue", visibility: "private" });
    const collab = await createWatchtowerList(server, owner, { title: "Friday Sci-Fi", visibility: "collaborative" });

    // Friend sees collaborative list, not private list
    const friendVisible = await listVisibleLists(server, friend.userId);
    expect(friendVisible.map((l) => l.title)).toEqual(["Friday Sci-Fi"]);
    await expect(getVisibleList(server, priv.listId, friend.userId)).rejects.toThrow("List not found.");

    // Owner and friend add items (local and external)
    const after1 = await addWatchtowerListItem(server, collab.listId, owner, {
      ratingKey: "501", external: null, type: "movie", title: "Arrival", year: 2016, posterUrl: null,
    });
    const after2 = await addWatchtowerListItem(server, collab.listId, friend, {
      ratingKey: null, external: { provider: "tmdb", id: "693134", type: "movie" },
      type: "movie", title: "Dune: Part Two", year: 2024, posterUrl: null,
    });
    expect(after2.items.map((i) => i.title)).toEqual(["Arrival", "Dune: Part Two"]);

    // Reorder items
    const reordered = await updateWatchtowerList(server, collab.listId, friend.userId, {
      orderedItemIds: [after2.items[1].itemId, after1.items[0].itemId],
    });
    expect(reordered.items.map((i) => i.title)).toEqual(["Dune: Part Two", "Arrival"]);

    // Friend cannot edit list metadata or delete list, nor remove owner's item
    await expect(updateWatchtowerList(server, collab.listId, friend.userId, { title: "Hijacked" })).rejects.toThrow();
    await expect(deleteWatchtowerList(server, collab.listId, friend.userId)).rejects.toThrow();
    await expect(removeWatchtowerListItem(server, collab.listId, after1.items[0].itemId, friend.userId)).rejects.toThrow();

    // Friend CAN remove their own added item
    const afterRemove = await removeWatchtowerListItem(server, collab.listId, after2.items[1].itemId, friend.userId);
    expect(afterRemove.items.map((i) => i.title)).toEqual(["Arrival"]);

    // Owner deletes list cleanly
    await deleteWatchtowerList(server, collab.listId, owner.userId);
    expect(await listVisibleLists(server, friend.userId)).toEqual([]);
  });
});
