/**
 * User settings API endpoint.
 * GET /api/settings - Get current user's settings
 * PUT /api/settings - Update current user's settings
 */

import {
  json,
  type LoaderFunctionArgs,
  type ActionFunctionArgs,
} from "@remix-run/node";
import { requireUser } from "~/lib/auth/user.server";
import { creditsChoices, isCreditsPreference, type CreditsPreferences } from "~/lib/settings/credits";
import {
  getUserSettings,
  setUserSettings,
  getDefaultSettings,
  getValidationCache,
  getDefaultValidationCache,
  DEFAULT_PREFERENCES,
  DEFAULT_PROFILE,
} from "~/lib/settings/storage.server";
import type {
  UserPreferences,
  UserProfileSettings,
  UserSettings,
} from "~/lib/settings/types";
import { normalizeAvatarId, normalizeNickname } from "~/lib/profile";

/**
 * GET /api/settings
 * Returns the current user's settings and validation cache.
 */
export async function loader({
  request,
}: LoaderFunctionArgs): Promise<Response> {
  const user = await requireUser(request);
  const settings = await getUserSettings(user.id);
  const validationCache = await getValidationCache(user.id);

  return json({
    settings: settings ?? getDefaultSettings(),
    validationCache: validationCache ?? getDefaultValidationCache(),
  });
}

/**
 * PUT /api/settings
 * Updates the current user's settings.
 */
export async function action({
  request,
}: ActionFunctionArgs): Promise<Response> {
  if (request.method !== "PUT") {
    return json({ error: "Method not allowed" }, { status: 405 });
  }

  const user = await requireUser(request);

  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return json({ error: "Invalid JSON body" }, { status: 400 });
  }

  // Validate body structure
  if (typeof body !== "object" || body === null) {
    return json({ error: "Request body must be an object" }, { status: 400 });
  }

  const { traktUsername, imdbWatchlistIds, preferences, profile } = body as Record<
    string,
    unknown
  >;

  // Validate traktUsername - must be string or null
  if (
    traktUsername !== undefined &&
    traktUsername !== null &&
    typeof traktUsername !== "string"
  ) {
    return json(
      { error: "traktUsername must be a string or null" },
      { status: 400 }
    );
  }

  // Validate imdbWatchlistIds - must be array of strings
  if (imdbWatchlistIds !== undefined) {
    if (!Array.isArray(imdbWatchlistIds)) {
      return json(
        { error: "imdbWatchlistIds must be an array" },
        { status: 400 }
      );
    }
    if (!imdbWatchlistIds.every((id) => typeof id === "string")) {
      return json(
        { error: "imdbWatchlistIds must contain only strings" },
        { status: 400 }
      );
    }
  }

  // Build update object with only provided fields
  const updates: Partial<
    Pick<
      UserSettings,
      "traktUsername" | "imdbWatchlistIds" | "preferences" | "profile"
    >
  > = {};
  if (traktUsername !== undefined) {
    updates.traktUsername = traktUsername as string | null;
  }
  if (imdbWatchlistIds !== undefined) {
    updates.imdbWatchlistIds = imdbWatchlistIds as string[];
  }

  if (preferences !== undefined) {
    if (typeof preferences !== "object" || preferences === null) {
      return json({ error: "preferences must be an object" }, { status: 400 });
    }
    const current =
      (await getUserSettings(user.id))?.preferences ?? DEFAULT_PREFERENCES;
    const next: UserPreferences = { ...current };
    for (const [key, value] of Object.entries(preferences)) {
      if (isCreditsPreference(key) && typeof value === "number" && creditsChoices[key].includes(value)) {
        next[key] = value;
        continue;
      }
      if (!(key in DEFAULT_PREFERENCES) || typeof value !== "boolean") {
        return json({ error: `Invalid preference: ${key}` }, { status: 400 });
      }
      next[key as Exclude<keyof UserPreferences, keyof CreditsPreferences>] = value;
    }
    updates.preferences = next;
  }

  if (profile !== undefined) {
    if (
      typeof profile !== "object" ||
      profile === null ||
      Array.isArray(profile)
    ) {
      return json({ error: "profile must be an object" }, { status: 400 });
    }
    const entries = profile as Record<string, unknown>;
    const allowedKeys = new Set(["nickname", "avatarId"]);
    for (const key of Object.keys(entries)) {
      if (!allowedKeys.has(key)) {
        return json({ error: `Invalid profile field: ${key}` }, { status: 400 });
      }
    }
    const current =
      (await getUserSettings(user.id))?.profile ?? { ...DEFAULT_PROFILE };
    const next: UserProfileSettings = { ...current };
    if ("nickname" in entries) {
      const normalized = normalizeNickname(entries.nickname);
      if (!normalized.ok) {
        return json({ error: normalized.error }, { status: 400 });
      }
      next.nickname = normalized.value;
    }
    if ("avatarId" in entries) {
      const normalized = normalizeAvatarId(entries.avatarId);
      if (!normalized.ok) {
        return json({ error: normalized.error }, { status: 400 });
      }
      next.avatarId = normalized.value;
    }
    updates.profile = next;
  }

  await setUserSettings(user.id, updates);

  // Return updated settings
  const updatedSettings = await getUserSettings(user.id);
  return json({ settings: updatedSettings ?? getDefaultSettings() });
}
