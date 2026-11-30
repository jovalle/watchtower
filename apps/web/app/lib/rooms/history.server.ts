/**
 * Watch Together Showing & Chat History — File-based archive storage.
 *
 * Persists ended Watch Together rooms and their chat transcripts under
 * `DATA_PATH/rooms/history/` with atomic writes and participant/owner ACLs.
 */

import * as fsSync from "node:fs";
import * as fs from "node:fs/promises";
import * as path from "node:path";
import { randomUUID } from "node:crypto";
import { env } from "~/lib/env.server";
import {
  isUuid,
  type ArchivedRoomDetail,
  type ArchivedRoomSummary,
} from "./protocol";

interface HistoryIndex {
  version: 1;
  rooms: ArchivedRoomSummary[];
}

let writeQueue: Promise<void> = Promise.resolve();

function getHistoryDir(): string | null {
  if (!env?.DATA_PATH || typeof env.DATA_PATH !== "string") return null;
  return path.join(env.DATA_PATH, "rooms", "history");
}

function getIndexPath(): string | null {
  const dir = getHistoryDir();
  return dir ? path.join(dir, "index.json") : null;
}

function getRoomPath(roomId: string): string | null {
  const dir = getHistoryDir();
  return dir ? path.join(dir, `room-${roomId}.json`) : null;
}

async function ensureHistoryDir(): Promise<boolean> {
  const dir = getHistoryDir();
  if (!dir) return false;
  await fs.mkdir(dir, { recursive: true });
  return true;
}

async function atomicWriteJson(filePath: string, data: unknown): Promise<void> {
  if (!(await ensureHistoryDir())) return;
  const tmpPath = `${filePath}.tmp-${randomUUID()}`;
  await fs.writeFile(tmpPath, JSON.stringify(data, null, 2), "utf-8");
  await fs.rename(tmpPath, filePath);
}

function withWriteLock<T>(work: () => Promise<T>): Promise<T> {
  const run = writeQueue.then(work, work);
  writeQueue = run.then(
    () => undefined,
    () => undefined
  );
  return run;
}

async function readIndex(): Promise<HistoryIndex> {
  const indexPath = getIndexPath();
  if (!indexPath) return { version: 1, rooms: [] };
  try {
    const raw = await fs.readFile(indexPath, "utf-8");
    const parsed = JSON.parse(raw) as Partial<HistoryIndex>;
    if (Array.isArray(parsed.rooms)) {
      return { version: 1, rooms: parsed.rooms };
    }
  } catch {
    // Missing or unreadable index starts empty.
  }
  return { version: 1, rooms: [] };
}

function toSummary(detail: ArchivedRoomDetail): ArchivedRoomSummary {
  return {
    roomId: detail.roomId,
    startedAtMs: detail.startedAtMs,
    endedAtMs: detail.endedAtMs,
    endReason: detail.endReason,
    hostUserId: detail.hostUserId,
    hostName: detail.hostName,
    privateShowingId: detail.privateShowingId,
    titles: detail.titles,
    participantUserIds: detail.participantUserIds,
    participants: detail.participants,
    messageCount: detail.messageCount,
  };
}

export function canAccessArchivedRoom(
  room: Pick<ArchivedRoomSummary, "hostUserId" | "participantUserIds">,
  userId: string,
  isOwner: boolean
): boolean {
  if (isOwner) return true;
  if (room.hostUserId === userId) return true;
  return room.participantUserIds.includes(userId);
}

export function canDeleteArchivedRoom(
  room: Pick<ArchivedRoomSummary, "hostUserId">,
  userId: string,
  isOwner: boolean
): boolean {
  return isOwner || room.hostUserId === userId;
}

export function saveArchivedRoom(detail: ArchivedRoomDetail): void {
  if (!isUuid(detail.roomId)) return;
  const dir = getHistoryDir();
  const roomPath = getRoomPath(detail.roomId);
  const indexPath = getIndexPath();
  if (!dir || !roomPath || !indexPath) return;

  fsSync.mkdirSync(dir, { recursive: true });
  const writeAtomicSync = (target: string, data: unknown) => {
    const tmp = `${target}.tmp-${randomUUID()}`;
    fsSync.writeFileSync(tmp, JSON.stringify(data, null, 2), "utf-8");
    fsSync.renameSync(tmp, target);
  };

  writeAtomicSync(roomPath, detail);
  let rooms: ArchivedRoomSummary[] = [];
  try {
    const raw = fsSync.readFileSync(indexPath, "utf-8");
    const parsed = JSON.parse(raw) as Partial<HistoryIndex>;
    if (Array.isArray(parsed.rooms)) rooms = parsed.rooms;
  } catch {
    // Missing or unreadable index starts empty.
  }
  const summary = toSummary(detail);
  const filtered = rooms.filter((item) => item.roomId !== detail.roomId);
  filtered.unshift(summary);
  filtered.sort((a, b) => b.endedAtMs - a.endedAtMs);
  writeAtomicSync(indexPath, { version: 1, rooms: filtered } satisfies HistoryIndex);
}

export async function listArchivedRooms(
  userId: string,
  isOwner: boolean
): Promise<ArchivedRoomSummary[]> {
  const index = await readIndex();
  return index.rooms
    .filter((room) => canAccessArchivedRoom(room, userId, isOwner))
    .sort((a, b) => b.endedAtMs - a.endedAtMs);
}

export async function getArchivedRoom(
  roomId: string,
  userId: string,
  isOwner: boolean
): Promise<{ ok: true; room: ArchivedRoomDetail } | { ok: false; status: 403 | 404 }> {
  if (!isUuid(roomId)) return { ok: false, status: 404 };
  const roomPath = getRoomPath(roomId);
  if (!roomPath) return { ok: false, status: 404 };
  let detail: ArchivedRoomDetail;
  try {
    const raw = await fs.readFile(roomPath, "utf-8");
    detail = JSON.parse(raw) as ArchivedRoomDetail;
  } catch {
    return { ok: false, status: 404 };
  }
  if (!canAccessArchivedRoom(detail, userId, isOwner)) {
    return { ok: false, status: 403 };
  }
  return { ok: true, room: detail };
}

export async function deleteArchivedRoom(
  roomId: string,
  userId: string,
  isOwner: boolean
): Promise<{ ok: true } | { ok: false; status: 403 | 404 }> {
  if (!isUuid(roomId)) return { ok: false, status: 404 };
  const roomPath = getRoomPath(roomId);
  const indexPath = getIndexPath();
  if (!roomPath || !indexPath) return { ok: false, status: 404 };
  return withWriteLock(async () => {
    let detail: ArchivedRoomDetail | null = null;
    try {
      const raw = await fs.readFile(roomPath, "utf-8");
      detail = JSON.parse(raw) as ArchivedRoomDetail;
    } catch {
      return { ok: false, status: 404 };
    }
    if (!canDeleteArchivedRoom(detail, userId, isOwner)) {
      return { ok: false, status: 403 };
    }
    try {
      await fs.unlink(roomPath);
    } catch {
      // Ignore if already removed.
    }
    const index = await readIndex();
    const rooms = index.rooms.filter((item) => item.roomId !== roomId);
    await atomicWriteJson(indexPath, { version: 1, rooms } satisfies HistoryIndex);
    return { ok: true };
  });
}
