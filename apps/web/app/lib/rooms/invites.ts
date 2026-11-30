import { isInviteSecret, isRoomCode, normalizeRoomCode, type RoomEnvelope } from "./protocol";

export type RoomInvite = { invite: string } | { code: string };
const ACTIVE_ROOM_KEY = "wt:active-room";

export function activeBrowserRoom() {
  try {
    const shared = window.localStorage?.getItem(ACTIVE_ROOM_KEY);
    if (shared) return shared;
  } catch {
    // Tab storage can still be available when shared storage is blocked.
  }
  return sessionStorage.getItem(ACTIVE_ROOM_KEY);
}

export function updateActiveBrowserRoom(roomId: string, active: boolean) {
  for (const name of ["localStorage", "sessionStorage"] as const) {
    try {
      const storage = window[name];
      if (active) storage?.setItem(ACTIVE_ROOM_KEY, roomId);
      else if (storage?.getItem(ACTIVE_ROOM_KEY) === roomId) storage.removeItem(ACTIVE_ROOM_KEY);
    } catch {
      // Browsers may block storage.
    }
  }
}

export function parseRoomInvite(code: string | undefined, fragment: string): RoomInvite | null {
  if (code !== undefined) {
    const normalized = normalizeRoomCode(code);
    return isRoomCode(normalized) ? { code: normalized } : null;
  }
  const invite = new URLSearchParams(fragment.slice(1)).get("i");
  return isInviteSecret(invite) ? { invite } : null;
}

export function watchtowerInviteUrl(origin: string, payload: RoomInvite): string {
  const url = new URL("watchtower://join");
  url.searchParams.set("origin", origin);
  if ("code" in payload) url.searchParams.set("code", payload.code);
  else url.hash = new URLSearchParams({ i: payload.invite }).toString();
  return url.toString();
}

export function matchesRoomInvite(payload: RoomInvite, room: { secret: string; shortCode?: string | null }): boolean {
  return "code" in payload ? room.shortCode === payload.code : room.secret === payload.invite;
}

export function storeRoomInvite(payload: RoomInvite) {
  if ("invite" in payload) {
    sessionStorage.setItem("wt:invite", payload.invite);
    sessionStorage.removeItem("wt:code");
  } else {
    sessionStorage.setItem("wt:code", payload.code);
    sessionStorage.removeItem("wt:invite");
  }
}

export function pendingRoomInvite(): RoomInvite | null {
  const invite = sessionStorage.getItem("wt:invite");
  const code = sessionStorage.getItem("wt:code");
  if (isInviteSecret(invite)) return { invite };
  return isRoomCode(code) ? { code: normalizeRoomCode(code) } : null;
}

export function clearRoomInvite(payload: RoomInvite) {
  const [key, value] = "invite" in payload ? ["wt:invite", payload.invite] : ["wt:code", payload.code];
  if (sessionStorage.getItem(key) === value) sessionStorage.removeItem(key);
}

export function joinedRoomPath(envelope: RoomEnvelope): string {
  const roomId = encodeURIComponent(envelope.snapshot.roomId);
  return envelope.snapshot.phase === "lobby"
    ? `/app/rooms/${roomId}`
    : `/app/watch/${encodeURIComponent(envelope.snapshot.media.ratingKey)}?room=${roomId}`;
}
