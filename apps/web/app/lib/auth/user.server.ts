/**
 * User context helpers for getting the current authenticated Plex user.
 * Provides convenient access to user identity for settings and personalization.
 */

import { redirect } from "@remix-run/node";
import { LRUCache } from "lru-cache";
import { getPlexToken } from "./session.server";
import { getPlexUser, type PlexUser } from "./plex.server";
import { getUserSettings } from "~/lib/settings/storage.server";
import {
  resolveUserProfile,
  type UserProfileSettings,
} from "~/lib/profile";

export type { PlexUser };

// Avoids a plex.tv round trip on every loader that needs the user's ID.
const userCache = new LRUCache<string, PlexUser>({
  max: 500,
  ttl: 5 * 60 * 1000,
});

/**
 * Apply Watchtower nickname and avatar overrides onto a raw PlexUser while
 * preserving the original Plex-derived values in plexTitle and plexThumb.
 */
export function applyUserProfile(
  user: PlexUser,
  profile?: Partial<UserProfileSettings> | null
): PlexUser {
  const plexTitle = user.plexTitle ?? user.title;
  const plexThumb = user.plexThumb ?? user.thumb;
  const resolved = resolveUserProfile(
    { title: plexTitle, username: user.username, thumb: plexThumb },
    profile
  );
  return {
    ...user,
    title: resolved.displayName,
    thumb: resolved.thumb,
    plexTitle,
    plexThumb,
    nickname: resolved.nickname,
    avatarId: resolved.avatarId,
  };
}

/**
 * Enrich a PlexUser with any saved Watchtower nickname/avatar overrides.
 */
export async function resolveUserWithProfile(
  user: PlexUser
): Promise<PlexUser> {
  const settings = await getUserSettings(user.id);
  return applyUserProfile(user, settings?.profile);
}

export async function getPlexUserForToken(token: string): Promise<PlexUser | null> {
  const cached = userCache.get(token);
  if (cached) return cached;
  const user = await getPlexUser(token);
  if (user) userCache.set(token, user);
  return user;
}

/**
 * Get the current authenticated Plex user from session, with Watchtower
 * nickname and avatar overrides applied.
 * Returns null if not authenticated or token is invalid.
 */
export async function getCurrentUser(
  request: Request
): Promise<PlexUser | null> {
  const token = await getPlexToken(request);
  if (!token) return null;
  const user = await getPlexUserForToken(token);
  return user ? resolveUserWithProfile(user) : null;
}

/**
 * Require authenticated user, redirect to login if not present.
 * Use in loaders that need user identity.
 */
export async function requireUser(request: Request): Promise<PlexUser> {
  const user = await getCurrentUser(request);
  if (!user) {
    throw redirect("/auth/redirect");
  }
  return user;
}
