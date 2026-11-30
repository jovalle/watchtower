import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { PlexUser } from "~/lib/auth/plex.server";

const testState = vi.hoisted(() => ({
  dataPath: "",
  user: {
    id: 777,
    uuid: "uuid-777",
    username: "raymond_plex",
    email: "raymond@example.com",
    title: "Raymond Plex",
    thumb: "https://plex.tv/users/777/avatar",
  } as PlexUser,
}));

vi.mock("~/lib/env.server", () => ({
  env: {
    get DATA_PATH() {
      return testState.dataPath;
    },
    SESSION_SECRET: "test-secret",
    SECURE_COOKIES: false,
  },
}));

vi.mock("~/lib/auth/user.server", () => ({
  requireUser: vi.fn(async () => testState.user),
}));

vi.mock("~/lib/native/principal.server", () => ({
  requireNativePrincipal: vi.fn(async () => ({
    userId: "777",
    profile: { userId: "777", thumbUrl: "/api/v1/images?src=plex-avatar" },
  })),
  recheckPrincipal: vi.fn(async () => {}),
}));

import { action, loader } from "~/routes/api.settings";
import { action as selectNativeAvatar, loader as loadNativeAvatars } from "~/routes/api.v1.profile";
import { action as changeNativePreferences } from "~/routes/api.v1.preferences";
import { getUserSettings } from "~/lib/settings/storage.server";
import { meResponse } from "~/lib/native/resources.server";

beforeEach(() => {
  testState.dataPath = mkdtempSync(join(tmpdir(), "wt-profile-test-"));
});

afterEach(() => {
  if (testState.dataPath) {
    rmSync(testState.dataPath, { recursive: true, force: true });
  }
  vi.clearAllMocks();
});

function putSettings(body: unknown) {
  return action({
    request: new Request("http://watchtower.test/api/settings", {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    }),
    params: {},
    context: {},
  });
}

describe("profile settings API and native projection", () => {
  it("lists Plex and preset pictures and keeps a simultaneous preference change", async () => {
    await putSettings({ profile: { nickname: "Raymond" } });
    const call = (route: string, body?: unknown) => ({
      request: new Request(`http://watchtower.test/api/v1/${route}`, body === undefined ? undefined : {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      }),
      params: {},
      context: {},
    });
    const initial = await loadNativeAvatars(call("profile"));
    expect(await initial.json()).toMatchObject({
      avatarId: null,
      plexThumbUrl: "/api/v1/images?src=plex-avatar",
      presets: expect.arrayContaining([{ id: "cat", label: "Black Cat", src: "/avatars/cat.png" }]),
    });
    const [selected, preference] = await Promise.all([
      selectNativeAvatar(call("profile", { avatarId: "cat" })),
      changeNativePreferences(call("preferences", { autoSkipIntro: true })),
    ]);
    expect(await selected.json()).toMatchObject({ avatarId: "cat" });
    expect(preference.status).toBe(200);
    expect(await getUserSettings(777)).toMatchObject({
      profile: { nickname: "Raymond", avatarId: "cat" },
      preferences: { autoSkipIntro: true },
    });
    expect((await selectNativeAvatar(call("profile", { avatarId: "invalid" }))).status).toBe(400);
    const reset = await selectNativeAvatar(call("profile", { avatarId: null }));
    expect(await reset.json()).toMatchObject({ avatarId: null });
  });

  it("saves, merges, validates, and resets Watchtower nickname and avatar", async () => {
    const initialRes = await loader({
      request: new Request("http://watchtower.test/api/settings"),
      params: {},
      context: {},
    });
    expect(initialRes.status).toBe(200);
    const initialData = await initialRes.json();
    expect(initialData.settings.profile).toEqual({
      nickname: null,
      avatarId: null,
    });

    // Save nickname only
    const nickRes = await putSettings({ profile: { nickname: "  Raymond  " } });
    expect(nickRes.status).toBe(200);
    expect((await nickRes.json()).settings.profile).toEqual({
      nickname: "Raymond",
      avatarId: null,
    });

    // Save avatar without clobbering nickname
    const avatarRes = await putSettings({ profile: { avatarId: "mfdoom" } });
    expect(avatarRes.status).toBe(200);
    expect((await avatarRes.json()).settings.profile).toEqual({
      nickname: "Raymond",
      avatarId: "mfdoom",
    });

    // Reject invalid avatar preset
    const badAvatarRes = await putSettings({ profile: { avatarId: "hacked" } });
    expect(badAvatarRes.status).toBe(400);

    // Reject over-long nickname
    const badNickRes = await putSettings({ profile: { nickname: "x".repeat(41) } });
    expect(badNickRes.status).toBe(400);

    // Verify native /api/v1/me reflects Watchtower overrides
    const me = await meResponse(
      {
        deviceSessionId: "dev-1",
        identityVersion: 1,
        serverMachineId: "machine-1",
        userId: "777",
        profile: {
          userId: "777",
          title: "Raymond Plex",
          restricted: false,
          owner: false,
          protected: false,
          thumbUrl: "/api/v1/images?src=https%3A%2F%2Fplex.tv%2Fusers%2F777%2Favatar&w=128&h=128",
        },
      },
      {
        expiresAtMs: Date.now() + 60_000,
        serverName: "Home Plex",
        account: { userId: "777", title: "Raymond Plex" },
      } as never
    );
    expect(me.profile.title).toBe("Raymond");
    expect(me.profile.thumbUrl).toBe("/avatars/mfdoom.png");

    // Reset back to Plex-derived profile
    const resetRes = await putSettings({
      profile: { nickname: null, avatarId: null },
    });
    expect(resetRes.status).toBe(200);
    expect((await getUserSettings(777))?.profile).toEqual({
      nickname: null,
      avatarId: null,
    });

    const meAfterReset = await meResponse(
      {
        deviceSessionId: "dev-1",
        identityVersion: 1,
        serverMachineId: "machine-1",
        userId: "777",
        profile: {
          userId: "777",
          title: "Raymond Plex",
          restricted: false,
          owner: false,
          protected: false,
          thumbUrl: "/api/v1/images?src=https%3A%2F%2Fplex.tv%2Fusers%2F777%2Favatar&w=128&h=128",
        },
      },
      {
        expiresAtMs: Date.now() + 60_000,
        serverName: "Home Plex",
        account: { userId: "777", title: "Raymond Plex" },
      } as never
    );
    expect(meAfterReset.profile.title).toBe("Raymond Plex");
    expect(meAfterReset.profile.thumbUrl).toBe(
      "/api/v1/images?src=https%3A%2F%2Fplex.tv%2Fusers%2F777%2Favatar&w=128&h=128"
    );
  });
});
