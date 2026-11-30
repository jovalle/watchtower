/**
 * Watchtower user profile customization (nickname and avatar presets).
 * Overrides Plex-derived identity across Watchtower while allowing users
 * to select or reset back to their Plex-derived profile at any time.
 */

export const MAX_NICKNAME_LENGTH = 40;

export interface UserProfileSettings {
  /** Custom Watchtower nickname. null uses the Plex-derived display name. */
  nickname: string | null;
  /** Preset avatar ID from AVATAR_PRESETS. null uses the Plex-derived avatar. */
  avatarId: string | null;
}

export const DEFAULT_PROFILE: UserProfileSettings = {
  nickname: null,
  avatarId: null,
};

export interface AvatarPreset {
  id: string;
  label: string;
  src: string;
}

export const AVATAR_PRESETS: readonly AvatarPreset[] = [
  // Cute animals
  { id: "cat", label: "Black Cat", src: "/avatars/cat.png" },
  { id: "fox", label: "Orange Fox", src: "/avatars/fox.png" },
  { id: "penguin", label: "Penguin", src: "/avatars/penguin.png" },
  { id: "shiba", label: "Shiba Inu", src: "/avatars/shiba.png" },
  { id: "panda", label: "Panda", src: "/avatars/panda.png" },
  { id: "redpanda", label: "Red Panda", src: "/avatars/redpanda.png" },
  // Superhero(ine)s
  { id: "batman", label: "Batman", src: "/avatars/batman.png" },
  { id: "spiderman", label: "Spider-Man", src: "/avatars/spiderman.png" },
  { id: "ironman", label: "Iron Man", src: "/avatars/ironman.png" },
  { id: "captain", label: "Captain America", src: "/avatars/captain.png" },
  { id: "wonderwoman", label: "Wonder Woman", src: "/avatars/wonderwoman.png" },
  { id: "panther", label: "Black Panther", src: "/avatars/panther.png" },
  { id: "wolverine", label: "Wolverine", src: "/avatars/wolverine.png" },
  { id: "deadpool", label: "Deadpool", src: "/avatars/deadpool.png" },
  { id: "scarletwitch", label: "Scarlet Witch", src: "/avatars/scarletwitch.png" },
  { id: "agatha", label: "Agatha", src: "/avatars/agatha.png" },
  { id: "vision", label: "Vision", src: "/avatars/vision.png" },
  // Musicians with iconic masks
  { id: "daftsilver", label: "Daft Punk (Silver)", src: "/avatars/daftsilver.png" },
  { id: "daftgold", label: "Daft Punk (Gold)", src: "/avatars/daftgold.png" },
  { id: "mfdoom", label: "MF DOOM", src: "/avatars/mfdoom.png" },
  { id: "marshmello", label: "Marshmello", src: "/avatars/marshmello.png" },
  { id: "deadmau5", label: "deadmau5", src: "/avatars/deadmau5.png" },
] as const;

const AVATAR_PRESET_MAP = new Map<string, AvatarPreset>(
  AVATAR_PRESETS.map((preset) => [preset.id, preset])
);

function hasControlChars(value: string): boolean {
  for (let i = 0; i < value.length; i += 1) {
    const code = value.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) return true;
  }
  return false;
}

export function isAvatarPresetId(id: string): boolean {
  return AVATAR_PRESET_MAP.has(id);
}

export function getAvatarPreset(
  id: string | null | undefined
): AvatarPreset | null {
  if (!id) return null;
  return AVATAR_PRESET_MAP.get(id) ?? null;
}

export function getAvatarSrc(
  avatarId: string | null | undefined
): string | null {
  return getAvatarPreset(avatarId)?.src ?? null;
}

export function normalizeNickname(
  raw: unknown
): { ok: true; value: string | null } | { ok: false; error: string } {
  if (raw === null) return { ok: true, value: null };
  if (typeof raw !== "string") {
    return { ok: false, error: "Nickname must be text or empty." };
  }
  const trimmed = raw.trim();
  if (!trimmed) return { ok: true, value: null };
  if (hasControlChars(trimmed)) {
    return { ok: false, error: "Nickname cannot contain control characters." };
  }
  if ([...trimmed].length > MAX_NICKNAME_LENGTH) {
    return {
      ok: false,
      error: `Nickname must be ${MAX_NICKNAME_LENGTH} characters or fewer.`,
    };
  }
  return { ok: true, value: trimmed };
}

export function normalizeAvatarId(
  raw: unknown
): { ok: true; value: string | null } | { ok: false; error: string } {
  if (raw === null || raw === "") return { ok: true, value: null };
  if (typeof raw !== "string") {
    return { ok: false, error: "Avatar selection must be a valid preset or Plex profile." };
  }
  if (!isAvatarPresetId(raw)) {
    return { ok: false, error: "Choose one of the available profile pictures." };
  }
  return { ok: true, value: raw };
}

export interface ResolvedProfile {
  displayName: string;
  thumb: string;
  plexDisplayName: string;
  plexThumb: string;
  nickname: string | null;
  avatarId: string | null;
  isCustomNickname: boolean;
  isCustomAvatar: boolean;
}

export function resolveUserProfile(
  plex: {
    title?: string | null;
    username?: string | null;
    thumb?: string | null;
  },
  profile?: Partial<UserProfileSettings> | null
): ResolvedProfile {
  const plexDisplayName =
    plex.title?.trim() || plex.username?.trim() || "Viewer";
  const plexThumb = plex.thumb ?? "";
  const nicknameResult =
    profile?.nickname !== undefined
      ? normalizeNickname(profile.nickname)
      : { ok: true as const, value: null };
  const nickname = nicknameResult.ok ? nicknameResult.value : null;
  const avatarId =
    profile?.avatarId && isAvatarPresetId(profile.avatarId)
      ? profile.avatarId
      : null;

  return {
    displayName: nickname ?? plexDisplayName,
    thumb: avatarId ? getAvatarSrc(avatarId)! : plexThumb,
    plexDisplayName,
    plexThumb,
    nickname,
    avatarId,
    isCustomNickname: nickname !== null,
    isCustomAvatar: avatarId !== null,
  };
}
