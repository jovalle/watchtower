import { createHash, randomUUID } from "node:crypto";
import { mkdir, readFile, rename, unlink, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { env } from "~/lib/env.server";
import type {
  ExternalId,
  ListVisibility,
  WatchtowerListDetail,
  WatchtowerListItem,
  WatchtowerListSummary,
} from "~/lib/native/contract";
import { NativeError } from "~/lib/native/http.server";

interface StoredList {
  listId: string;
  title: string;
  description: string | null;
  visibility: ListVisibility;
  ownerUserId: string;
  ownerTitle: string;
  createdAtMs: number;
  updatedAtMs: number;
  items: WatchtowerListItem[];
}

interface ListsFile {
  version: 1;
  lists: StoredList[];
}

const locks = new Map<string, Promise<unknown>>();
const MAX_LISTS_PER_SERVER = 500;
const MAX_ITEMS_PER_LIST = 500;

function filePath(serverMachineId: string): { dir: string; file: string } {
  const hash = createHash("sha256").update(serverMachineId).digest("hex").slice(0, 24);
  const dir = join(env.DATA_PATH, "lists");
  return { dir, file: join(dir, `${hash}.json`) };
}

async function readStore(file: string): Promise<ListsFile> {
  try {
    const parsed = JSON.parse(await readFile(file, "utf8")) as ListsFile;
    if (parsed.version === 1 && Array.isArray(parsed.lists)) return parsed;
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") {
      return { version: 1, lists: [] };
    }
    throw error;
  }
  return { version: 1, lists: [] };
}

async function mutateStore<T>(
  serverMachineId: string,
  fn: (store: ListsFile) => T | Promise<T>,
): Promise<T> {
  const { dir, file } = filePath(serverMachineId);
  const previous = locks.get(file) ?? Promise.resolve();
  let result!: T;
  const operation = previous.catch(() => {}).then(async () => {
    const store = await readStore(file);
    result = await fn(store);
    await mkdir(dir, { recursive: true });
    const temp = `${file}.${randomUUID()}.tmp`;
    try {
      await writeFile(temp, JSON.stringify(store), { mode: 0o600 });
      await rename(temp, file);
    } finally {
      await unlink(temp).catch((error: NodeJS.ErrnoException) => {
        if (error.code !== "ENOENT") throw error;
      });
    }
  });
  locks.set(file, operation);
  try {
    await operation;
    return result;
  } finally {
    if (locks.get(file) === operation) locks.delete(file);
  }
}

function toSummary(list: StoredList, viewerUserId: string): WatchtowerListSummary {
  const isOwner = list.ownerUserId === viewerUserId;
  return {
    listId: list.listId,
    title: list.title,
    description: list.description,
    visibility: list.visibility,
    ownerUserId: list.ownerUserId,
    ownerTitle: list.ownerTitle,
    itemCount: list.items.length,
    thumbUrls: list.items.map((item) => item.posterUrl).filter((url): url is string => Boolean(url)).slice(0, 4),
    canEdit: isOwner,
    canContribute: isOwner || list.visibility === "collaborative",
    createdAtMs: list.createdAtMs,
    updatedAtMs: list.updatedAtMs,
  };
}

function toDetail(list: StoredList, viewerUserId: string): WatchtowerListDetail {
  return {
    ...toSummary(list, viewerUserId),
    items: list.items,
  };
}

function canView(list: StoredList, viewerUserId: string): boolean {
  return list.ownerUserId === viewerUserId || list.visibility !== "private";
}

export function validateVisibility(value: unknown): ListVisibility {
  if (value === "private" || value === "shared" || value === "collaborative") return value;
  throw new NativeError(400, "invalid_request", "visibility must be private, shared, or collaborative.");
}

export async function listVisibleLists(
  serverMachineId: string,
  viewerUserId: string,
): Promise<WatchtowerListSummary[]> {
  const { file } = filePath(serverMachineId);
  const store = await readStore(file);
  return store.lists
    .filter((list) => canView(list, viewerUserId))
    .sort((a, b) => b.updatedAtMs - a.updatedAtMs)
    .map((list) => toSummary(list, viewerUserId));
}

export async function getVisibleList(
  serverMachineId: string,
  listId: string,
  viewerUserId: string,
): Promise<WatchtowerListDetail> {
  const { file } = filePath(serverMachineId);
  const store = await readStore(file);
  const found = store.lists.find((list) => list.listId === listId);
  if (!found || !canView(found, viewerUserId)) {
    throw new NativeError(404, "not_found", "List not found.");
  }
  return toDetail(found, viewerUserId);
}

export async function createWatchtowerList(
  serverMachineId: string,
  owner: { userId: string; title: string },
  input: { title: string; description?: string | null; visibility?: ListVisibility },
): Promise<WatchtowerListDetail> {
  const title = input.title.trim();
  if (!title || title.length > 80) {
    throw new NativeError(400, "invalid_request", "List title must be 1 to 80 characters.");
  }
  const description = input.description?.trim().slice(0, 300) || null;
  const visibility = input.visibility ?? "private";
  return mutateStore(serverMachineId, (store) => {
    if (store.lists.length >= MAX_LISTS_PER_SERVER) {
      throw new NativeError(409, "conflict", "Server list limit has been reached.");
    }
    const now = Date.now();
    const created: StoredList = {
      listId: randomUUID(),
      title,
      description,
      visibility,
      ownerUserId: owner.userId,
      ownerTitle: owner.title,
      createdAtMs: now,
      updatedAtMs: now,
      items: [],
    };
    store.lists.unshift(created);
    return toDetail(created, owner.userId);
  });
}

export async function updateWatchtowerList(
  serverMachineId: string,
  listId: string,
  viewerUserId: string,
  patch: {
    title?: string;
    description?: string | null;
    visibility?: ListVisibility;
    orderedItemIds?: string[];
  },
): Promise<WatchtowerListDetail> {
  return mutateStore(serverMachineId, (store) => {
    const found = store.lists.find((list) => list.listId === listId);
    if (!found || !canView(found, viewerUserId)) {
      throw new NativeError(404, "not_found", "List not found.");
    }
    const isOwner = found.ownerUserId === viewerUserId;
    const modifyingMeta = patch.title !== undefined || patch.description !== undefined || patch.visibility !== undefined;
    if (modifyingMeta && !isOwner) {
      throw new NativeError(403, "forbidden", "Only the list owner can edit list details.");
    }
    if (patch.orderedItemIds !== undefined && !isOwner && found.visibility !== "collaborative") {
      throw new NativeError(403, "forbidden", "You do not have permission to reorder this list.");
    }
    if (patch.title !== undefined) {
      const nextTitle = patch.title.trim();
      if (!nextTitle || nextTitle.length > 80) {
        throw new NativeError(400, "invalid_request", "List title must be 1 to 80 characters.");
      }
      found.title = nextTitle;
    }
    if (patch.description !== undefined) {
      found.description = patch.description?.trim().slice(0, 300) || null;
    }
    if (patch.visibility !== undefined) {
      found.visibility = patch.visibility;
    }
    if (patch.orderedItemIds !== undefined) {
      const byId = new Map(found.items.map((item) => [item.itemId, item]));
      const reordered: WatchtowerListItem[] = [];
      const seen = new Set<string>();
      for (const id of patch.orderedItemIds) {
        const item = byId.get(id);
        if (item && !seen.has(id)) {
          reordered.push(item);
          seen.add(id);
        }
      }
      for (const item of found.items) {
        if (!seen.has(item.itemId)) reordered.push(item);
      }
      found.items = reordered;
    }
    found.updatedAtMs = Date.now();
    return toDetail(found, viewerUserId);
  });
}

export async function deleteWatchtowerList(
  serverMachineId: string,
  listId: string,
  viewerUserId: string,
): Promise<void> {
  return mutateStore(serverMachineId, (store) => {
    const index = store.lists.findIndex((list) => list.listId === listId);
    if (index === -1 || !canView(store.lists[index], viewerUserId)) {
      throw new NativeError(404, "not_found", "List not found.");
    }
    if (store.lists[index].ownerUserId !== viewerUserId) {
      throw new NativeError(403, "forbidden", "Only the list owner can delete this list.");
    }
    store.lists.splice(index, 1);
  });
}

export async function addWatchtowerListItem(
  serverMachineId: string,
  listId: string,
  actor: { userId: string; title: string },
  input: {
    ratingKey: string | null;
    external: ExternalId | null;
    type: "movie" | "show" | "episode";
    title: string;
    year: number | null;
    posterUrl: string | null;
  },
): Promise<WatchtowerListDetail> {
  if (!input.ratingKey && !input.external) {
    throw new NativeError(400, "invalid_request", "A ratingKey or external title ID is required.");
  }
  const title = input.title.trim();
  if (!title) throw new NativeError(400, "invalid_request", "Item title is required.");
  return mutateStore(serverMachineId, (store) => {
    const found = store.lists.find((list) => list.listId === listId);
    if (!found || !canView(found, actor.userId)) {
      throw new NativeError(404, "not_found", "List not found.");
    }
    if (found.ownerUserId !== actor.userId && found.visibility !== "collaborative") {
      throw new NativeError(403, "forbidden", "Only the list owner can add items to this list.");
    }
    const duplicate = found.items.some((existing) =>
      (input.ratingKey && existing.ratingKey === input.ratingKey) ||
      (input.external && existing.external?.provider === input.external.provider && existing.external?.type === input.external.type && existing.external?.id === input.external.id),
    );
    if (duplicate) return toDetail(found, actor.userId);
    if (found.items.length >= MAX_ITEMS_PER_LIST) {
      throw new NativeError(409, "conflict", "This list has reached its maximum item count.");
    }
    found.items.push({
      itemId: randomUUID(),
      ratingKey: input.ratingKey,
      external: input.external,
      type: input.type,
      title: title.slice(0, 160),
      year: input.year,
      posterUrl: input.posterUrl,
      addedByUserId: actor.userId,
      addedByTitle: actor.title,
      addedAtMs: Date.now(),
    });
    found.updatedAtMs = Date.now();
    return toDetail(found, actor.userId);
  });
}

export async function removeWatchtowerListItem(
  serverMachineId: string,
  listId: string,
  itemId: string,
  viewerUserId: string,
): Promise<WatchtowerListDetail> {
  return mutateStore(serverMachineId, (store) => {
    const found = store.lists.find((list) => list.listId === listId);
    if (!found || !canView(found, viewerUserId)) {
      throw new NativeError(404, "not_found", "List not found.");
    }
    const itemIndex = found.items.findIndex((item) => item.itemId === itemId);
    if (itemIndex === -1) {
      throw new NativeError(404, "not_found", "List item not found.");
    }
    const item = found.items[itemIndex];
    const allowed = found.ownerUserId === viewerUserId ||
      (found.visibility === "collaborative" && item.addedByUserId === viewerUserId);
    if (!allowed) {
      throw new NativeError(403, "forbidden", "You do not have permission to remove this item.");
    }
    found.items.splice(itemIndex, 1);
    found.updatedAtMs = Date.now();
    return toDetail(found, viewerUserId);
  });
}
