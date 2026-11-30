import { mkdir, readFile, rename, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { env } from "~/lib/env.server";
import { sha256 } from "~/lib/native/crypto.server";
import type { MemberRating } from "~/lib/native/contract";
import type { PlexMetadata } from "~/lib/plex/types";

interface RatingsStoreFile {
  version: 1;
  byMediaKey: Record<string, Record<string, MemberRating>>;
}

const writeLocks = new Map<string, Promise<void>>();

function storePath(machineId: string): string {
  return join(env.DATA_PATH, "ratings", `${sha256(machineId)}.json`);
}

async function withStoreLock<T>(path: string, work: () => Promise<T>): Promise<T> {
  const prev = writeLocks.get(path) ?? Promise.resolve();
  let release!: () => void;
  const next = new Promise<void>((resolve) => {
    release = resolve;
  });
  const chained = prev.then(() => next);
  writeLocks.set(path, chained);
  await prev;
  try {
    return await work();
  } finally {
    release();
    if (writeLocks.get(path) === chained) {
      writeLocks.delete(path);
    }
  }
}

async function readStore(path: string): Promise<RatingsStoreFile> {
  try {
    const raw = await readFile(path, "utf8");
    const parsed = JSON.parse(raw) as Partial<RatingsStoreFile>;
    if (parsed && parsed.version === 1 && parsed.byMediaKey && typeof parsed.byMediaKey === "object") {
      return { version: 1, byMediaKey: parsed.byMediaKey };
    }
  } catch (error) {
    if ((error as NodeJS.ErrnoException)?.code !== "ENOENT") {
      // Fall back to empty store on corrupt data rather than breaking media pages.
    }
  }
  return { version: 1, byMediaKey: {} };
}

async function writeStore(path: string, store: RatingsStoreFile): Promise<void> {
  await mkdir(dirname(path), { recursive: true });
  const tempPath = `${path}.${process.pid}.${Date.now()}.${Math.random().toString(36).slice(2)}.tmp`;
  await writeFile(tempPath, JSON.stringify(store), "utf8");
  await rename(tempPath, path);
}

export function canonicalMediaKeys(metadata: Pick<PlexMetadata, "ratingKey" | "guid" | "Guid">): string[] {
  const keys = new Set<string>();
  if (metadata.ratingKey) keys.add(`ratingKey:${metadata.ratingKey}`);
  if (metadata.guid) keys.add(`plex:${metadata.guid}`);
  for (const entry of metadata.Guid ?? []) {
    const id = entry?.id;
    if (typeof id !== "string") continue;
    if (/^(imdb|tmdb|tvdb):\/\/\S+$/.test(id)) {
      keys.add(id.replace("://", ":"));
    }
  }
  return [...keys];
}

export async function recordMemberRating(
  machineId: string,
  keys: string[],
  user: { userId: string; userTitle: string },
  rating: number | null,
): Promise<void> {
  if (!machineId || keys.length === 0 || !user.userId) return;
  const normalized = rating !== null && Number.isFinite(rating) && rating > 0 ? Math.min(10, Math.max(0, rating)) : null;
  const path = storePath(machineId);
  await withStoreLock(path, async () => {
    const store = await readStore(path);
    let dirty = false;

    if (normalized === null) {
      for (const key of keys) {
        const bucket = store.byMediaKey[key];
        if (bucket && user.userId in bucket) {
          delete bucket[user.userId];
          if (Object.keys(bucket).length === 0) {
            delete store.byMediaKey[key];
          }
          dirty = true;
        }
      }
    } else {
      const now = Date.now();
      const title = user.userTitle.trim() || "Member";
      for (const key of keys) {
        const existing = store.byMediaKey[key]?.[user.userId];
        if (existing && existing.rating === normalized && existing.userTitle === title) {
          continue;
        }
        store.byMediaKey[key] ??= {};
        store.byMediaKey[key][user.userId] = {
          userId: user.userId,
          userTitle: title,
          rating: normalized,
          updatedAtMs: now,
        };
        dirty = true;
      }
    }

    if (dirty) {
      await writeStore(path, store);
    }
  });
}

export async function getMemberRatings(machineId: string, keys: string[]): Promise<MemberRating[]> {
  if (!machineId || keys.length === 0) return [];
  const path = storePath(machineId);
  const store = await readStore(path);
  const merged = new Map<string, MemberRating>();

  for (const key of keys) {
    const bucket = store.byMediaKey[key];
    if (!bucket) continue;
    for (const entry of Object.values(bucket)) {
      if (!entry || typeof entry.rating !== "number" || !Number.isFinite(entry.rating) || entry.rating <= 0) {
        continue;
      }
      const prev = merged.get(entry.userId);
      if (!prev || entry.updatedAtMs >= prev.updatedAtMs) {
        merged.set(entry.userId, entry);
      }
    }
  }

  return [...merged.values()].sort((a, b) => b.updatedAtMs - a.updatedAtMs || a.userTitle.localeCompare(b.userTitle));
}
