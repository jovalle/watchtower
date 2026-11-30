/**
 * Companion Chat Identity & Auth Boundary.
 *
 * Resolves either:
 * 1. An authenticated Plex web user (cookie session) or Android TV native principal (Bearer), OR
 * 2. A room-code guest identity backed by a signed HttpOnly cookie.
 *
 * Guests can never enumerate active rooms; they can only join a room when they
 * possess its active 6-character code or invite secret.
 */

import { createCookie } from "@remix-run/node";
import { randomUUID } from "node:crypto";
import { env } from "~/lib/env.server";
import { getSession } from "~/lib/auth/session.server";
import { getCurrentUser } from "~/lib/auth/user.server";
import { getServerConfig } from "~/lib/config/server-config.server";
import { buildPlexImageUrl } from "~/lib/plex/images";
import { getAvatarSrc } from "~/lib/profile";
import { resolveRoomPrincipal } from "./principal.server";
import {
  CHAT_ACCENT_COLORS,
  isUuid,
  ROOM_POLICY,
  type ChatAccentColor,
} from "./protocol";

export type ChatIdentity = {
  senderId: string;
  kind: "plex" | "guest";
  plexUserId?: string;
  displayName: string;
  avatarUrl: string | null;
  accentColor: ChatAccentColor;
  serverMachineId: string | null;
  isOwner: boolean;
};

let guestCookie: ReturnType<typeof createCookie> | undefined;
function getChatGuestCookie() {
  guestCookie ??= createCookie("__wt_chat_guest", {
    httpOnly: true,
    path: "/",
    sameSite: "lax",
    secure: env.SECURE_COOKIES,
    secrets: [env.SESSION_SECRET],
    maxAge: 60 * 60 * 24 * 30,
  });
  return guestCookie;
}

export function defaultAccentColorFor(seed: string): ChatAccentColor {
  let hash = 0;
  for (let i = 0; i < seed.length; i++) {
    hash = (hash * 31 + seed.charCodeAt(i)) >>> 0;
  }
  return CHAT_ACCENT_COLORS[hash % CHAT_ACCENT_COLORS.length];
}

export async function resolveChatIdentity(request: Request): Promise<{
  identity: ChatIdentity;
  setCookie: string | null;
}> {
  if (request.headers.has("Authorization")) {
    const native = await resolveRoomPrincipal(request, { includeAvatar: true });
    if (native.ok) {
      const senderId = `plex:${native.principal.userId}`;
      return {
        identity: {
          senderId,
          kind: "plex",
          plexUserId: native.principal.userId,
          displayName: native.principal.displayName.slice(0, ROOM_POLICY.maxChatNicknameLength),
          avatarUrl: native.principal.avatarUrl ?? null,
          accentColor: defaultAccentColorFor(senderId),
          serverMachineId: native.principal.serverMachineId,
          isOwner: false,
        },
        setCookie: native.setCookie,
      };
    }
  }

  const session = await getSession(request);
  const config = getServerConfig();
  if (
    session.get("plexToken") &&
    session.get("serverToken") &&
    config &&
    session.get("serverMachineId") === config.machineIdentifier
  ) {
    const user = await getCurrentUser(request);
    if (user) {
      const plexUserId = String(user.id);
      const senderId = `plex:${plexUserId}`;
      return {
        identity: {
          senderId,
          kind: "plex",
          plexUserId,
          displayName: (user.title || user.username || "Viewer").slice(0, ROOM_POLICY.maxChatNicknameLength),
          avatarUrl: getAvatarSrc(user.avatarId) || buildPlexImageUrl(user.thumb, { width: 96, height: 96 }) || null,
          accentColor: defaultAccentColorFor(senderId),
          serverMachineId: config.machineIdentifier,
          isOwner: session.get("isOwner") === true,
        },
        setCookie: null,
      };
    }
  }

  const cookie = getChatGuestCookie();
  const parsed = await cookie.parse(request.headers.get("Cookie"));
  const guestId = isUuid(parsed) ? parsed : randomUUID();
  const setCookie = isUuid(parsed) ? null : await cookie.serialize(guestId);
  const senderId = `guest:${guestId}`;

  return {
    identity: {
      senderId,
      kind: "guest",
      displayName: "Guest",
      avatarUrl: null,
      accentColor: defaultAccentColorFor(senderId),
      serverMachineId: config?.machineIdentifier ?? null,
      isOwner: false,
    },
    setCookie,
  };
}
