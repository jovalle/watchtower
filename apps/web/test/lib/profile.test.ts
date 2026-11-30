import { existsSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import {
  AVATAR_PRESETS,
  MAX_NICKNAME_LENGTH,
  getAvatarSrc,
  normalizeAvatarId,
  normalizeNickname,
  resolveUserProfile,
} from "~/lib/profile";
import { applyUserProfile } from "~/lib/auth/user.server";
import type { PlexUser } from "~/lib/auth/plex.server";

describe("profile helpers", () => {
  it("normalizes nicknames and enforces length and control-character rules", () => {
    expect(normalizeNickname(null)).toEqual({ ok: true, value: null });
    expect(normalizeNickname("")).toEqual({ ok: true, value: null });
    expect(normalizeNickname("   ")).toEqual({ ok: true, value: null });
    expect(normalizeNickname("  Raymond  ")).toEqual({ ok: true, value: "Raymond" });
    expect(normalizeNickname("🎬 Movie Buff 日本語")).toEqual({
      ok: true,
      value: "🎬 Movie Buff 日本語",
    });

    const exact = "a".repeat(MAX_NICKNAME_LENGTH);
    expect(normalizeNickname(exact)).toEqual({ ok: true, value: exact });

    const tooLong = "a".repeat(MAX_NICKNAME_LENGTH + 1);
    expect(normalizeNickname(tooLong).ok).toBe(false);
    expect(normalizeNickname("Bad\nName").ok).toBe(false);
    expect(normalizeNickname(123).ok).toBe(false);
  });

  it("validates preset avatar IDs and rejects arbitrary paths or URLs", () => {
    expect(normalizeAvatarId(null)).toEqual({ ok: true, value: null });
    expect(normalizeAvatarId("")).toEqual({ ok: true, value: null });
    expect(normalizeAvatarId("mfdoom")).toEqual({ ok: true, value: "mfdoom" });
    expect(normalizeAvatarId("../etc/passwd").ok).toBe(false);
    expect(normalizeAvatarId("https://evil.test/a.png").ok).toBe(false);
    expect(normalizeAvatarId("nonexistent").ok).toBe(false);
  });

  it("resolves Watchtower overrides while keeping Plex defaults intact", () => {
    const plex = {
      title: "PlexUser",
      username: "plex_handle",
      thumb: "https://plex.tv/users/123/avatar",
    };

    expect(resolveUserProfile(plex, null)).toMatchObject({
      displayName: "PlexUser",
      thumb: "https://plex.tv/users/123/avatar",
      isCustomNickname: false,
      isCustomAvatar: false,
    });

    expect(resolveUserProfile(plex, { nickname: "Raymond", avatarId: null })).toMatchObject({
      displayName: "Raymond",
      thumb: "https://plex.tv/users/123/avatar",
      isCustomNickname: true,
      isCustomAvatar: false,
    });

    expect(resolveUserProfile(plex, { nickname: null, avatarId: "batman" })).toMatchObject({
      displayName: "PlexUser",
      thumb: "/avatars/batman.png",
      isCustomNickname: false,
      isCustomAvatar: true,
    });

    expect(resolveUserProfile(plex, { nickname: "Raymond", avatarId: "daftgold" })).toMatchObject({
      displayName: "Raymond",
      thumb: "/avatars/daftgold.png",
      plexDisplayName: "PlexUser",
      plexThumb: "https://plex.tv/users/123/avatar",
      isCustomNickname: true,
      isCustomAvatar: true,
    });
  });

  it("applies overrides to PlexUser while preserving plexTitle and plexThumb", () => {
    const raw: PlexUser = {
      id: 42,
      uuid: "uuid-42",
      username: "jay",
      email: "jay@example.com",
      title: "Jay",
      thumb: "https://plex.tv/users/42/avatar",
    };
    const overridden = applyUserProfile(raw, {
      nickname: "Cinema Boss",
      avatarId: "shiba",
    });
    expect(overridden).toMatchObject({
      title: "Cinema Boss",
      thumb: "/avatars/shiba.png",
      plexTitle: "Jay",
      plexThumb: "https://plex.tv/users/42/avatar",
      nickname: "Cinema Boss",
      avatarId: "shiba",
    });

    const reset = applyUserProfile(overridden, { nickname: null, avatarId: null });
    expect(reset).toMatchObject({
      title: "Jay",
      thumb: "https://plex.tv/users/42/avatar",
      nickname: null,
      avatarId: null,
    });
  });

  it("ships an image asset in public/avatars for every preset", () => {
    expect(AVATAR_PRESETS.length).toBeGreaterThanOrEqual(16);
    for (const preset of AVATAR_PRESETS) {
      expect(getAvatarSrc(preset.id)).toBe(`/avatars/${preset.id}.png`);
      expect(existsSync(join(process.cwd(), "public", preset.src))).toBe(true);
    }
  });
});
