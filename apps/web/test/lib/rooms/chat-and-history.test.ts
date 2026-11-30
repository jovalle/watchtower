import * as fs from "node:fs/promises";
import * as os from "node:os";
import * as path from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const state = vi.hoisted(() => ({
  dataPath: "",
  authorizeMedia: vi.fn(),
  resolveNextMedia: vi.fn(),
}));

vi.mock("~/lib/env.server", () => ({
  env: {
    get DATA_PATH() {
      return state.dataPath;
    },
    PLEX_SERVER_URL: "http://plex.internal:32400",
    PLEX_CLIENT_ID: "watchtower-test",
    SESSION_SECRET: "test-secret",
    SECURE_COOKIES: false,
  },
}));

vi.mock("~/lib/config/server-config.server", () => ({
  getServerConfig: () => ({ machineIdentifier: "machine-1", serverName: "Home" }),
}));

vi.mock("~/lib/rooms/media-access.server", () => ({
  authorizeMedia: state.authorizeMedia,
  resolveNextMedia: state.resolveNextMedia,
}));

vi.mock("~/lib/native/device-store.server", () => ({
  onDeviceIdentityEnded: () => {},
}));

vi.mock("~/lib/plex/playback-session.server", () => ({
  ownedPlaybackSession: () => ({ scope: "dev-host", generation: 1 }),
}));

import { RoomCoordinator } from "~/lib/rooms/coordinator.server";
import {
  deleteArchivedRoom,
  getArchivedRoom,
  listArchivedRooms,
} from "~/lib/rooms/history.server";
import type { ChatIdentity } from "~/lib/rooms/chat.server";
import type { PlaybackPrincipal } from "~/lib/rooms/principal.server";
import type { ArchivedRoomDetail, ChatBootstrap, RoomEnvelope } from "~/lib/rooms/protocol";

const HOST: PlaybackPrincipal = {
  kind: "web",
  userId: "100",
  displayName: "Jay",
  serverMachineId: "machine-1",
  serverToken: "tok-host",
  deviceSessionId: "dev-host",
  identityVersion: 0,
};

const FRIEND: PlaybackPrincipal = {
  kind: "web",
  userId: "200",
  displayName: "Sam",
  serverMachineId: "machine-1",
  serverToken: "tok-friend",
  deviceSessionId: "dev-friend",
  identityVersion: 0,
};

const GUEST: ChatIdentity = {
  senderId: "guest:11111111-1111-4111-8111-111111111111",
  kind: "guest",
  displayName: "Guest",
  avatarUrl: null,
  accentColor: "#10b981",
  serverMachineId: "machine-1",
  isOwner: false,
};

const HOST_CHAT: ChatIdentity = {
  senderId: "plex:100",
  kind: "plex",
  plexUserId: "100",
  displayName: "Jay",
  avatarUrl: null,
  accentColor: "#f59e0b",
  serverMachineId: "machine-1",
  isOwner: true,
};

const FRIEND_CHAT: ChatIdentity = {
  senderId: "plex:200",
  kind: "plex",
  plexUserId: "200",
  displayName: "Sam",
  avatarUrl: "/avatars/sam.webp",
  accentColor: "#38bdf8",
  serverMachineId: "machine-1",
  isOwner: false,
};

describe("Watch Together live chat and private history archival", () => {
  let tmpDir: string;

  beforeEach(async () => {
    tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), "wt-room-chat-"));
    state.dataPath = tmpDir;
    state.authorizeMedia.mockResolvedValue({
      ok: true,
      value: {
        media: {
          serverMachineId: "machine-1",
          ratingKey: "501",
          mediaId: "11",
          partId: "22",
        },
        durationMs: 7_200_000,
        metadata: {
          ratingKey: "501",
          title: "Dune: Part Two",
          type: "movie",
          year: 2024,
          thumb: "/library/metadata/501/thumb",
        },
      },
    });
  });

  afterEach(async () => {
    await fs.rm(tmpDir, { recursive: true, force: true });
  });

  it("supports guest room-code chat, reactions, host moderation, immediate close on end, and ACL-enforced archives", async () => {
    let now = 10_000;
    const saved: ArchivedRoomDetail[] = [];
    const coordinator = new RoomCoordinator({
      now: () => now,
      wallNow: () => 1_700_000_000_000 + now,
      startSweep: false,
      persistArchive: async (detail) => {
        saved.push(detail);
        const { saveArchivedRoom } = await import("~/lib/rooms/history.server");
        await saveArchivedRoom(detail);
      },
    });

    const created = await coordinator.create(HOST, {
      requestId: "10000000-0000-4000-8000-000000000001",
      epoch: coordinator.epoch,
      expiresAtMs: now + 30_000,
      media: { ratingKey: "501", mediaId: "11", partId: "22" },
      startPositionMs: 120_000,
      autoAdvance: true,
      controlMode: "everyone",
      openToServer: true,
      privateShowingId: "showing-movie-night",
    });
    expect(created.status).toBe(201);
    const env = created.body as RoomEnvelope;
    const shortCode = env.invitation!.shortCode!;
    const roomId = env.snapshot.roomId;

    // Guest cannot join without a display name
    const missingName = await coordinator.joinChat(GUEST, { code: shortCode });
    expect(missingName.status).toBe(400);

    // Guest joins chat with 6-char code and custom nickname + color
    const joinedGuest = await coordinator.joinChat(GUEST, {
      code: shortCode,
      displayName: "Couch Alex",
      accentColor: "#10b981",
    });
    expect(joinedGuest.status).toBe(200);
    const guestBoot = joinedGuest.body as ChatBootstrap;
    expect(guestBoot.canWatchOnDevice).toBe(false);
    expect(guestBoot.nowPlaying.title).toBe("Dune: Part Two");
    expect(guestBoot.nowPlaying.privateShowingId).toBe("showing-movie-night");

    // Friend joins playback room
    const joinedFriend = await coordinator.join(FRIEND, {
      requestId: "10000000-0000-4000-8000-000000000002",
      epoch: coordinator.epoch,
      expiresAtMs: now + 30_000,
      code: shortCode,
    });
    expect(joinedFriend.status).toBe(200);

    // Guest sends a chat message with playback timestamp
    const sent = await coordinator.chatAction(GUEST, roomId, {
      action: "send",
      body: "That sandworm scene is wild!",
    });
    expect(sent.status).toBe(201);
    const msgId = (sent.body as { message: { id: string; mediaPositionMs: number } }).message.id;
    expect((sent.body as { message: { mediaPositionMs: number } }).message.mediaPositionMs).toBe(120_000);

    // Friend toggles an emoji reaction on guest's message
    const reacted = await coordinator.chatAction(FRIEND_CHAT, roomId, {
      action: "react",
      messageId: msgId,
      emoji: "🔥",
    });
    expect(reacted.status).toBe(200);
    expect((reacted.body as { reactions: Record<string, string[]> }).reactions["🔥"]).toEqual(["plex:200"]);
    expect(reacted.body).toMatchObject({
      reactionSenders: {
        "plex:200": { displayName: "Sam", avatarUrl: "/avatars/sam.webp", accentColor: "#38bdf8" },
      },
    });

    const originId = "10000000000040008000000000000003";
    const burst = await Promise.all(Array.from({ length: 21 }, () =>
      coordinator.chatAction(GUEST, roomId, { action: "floating-reaction", emoji: "👏", originId })
    ));
    expect(burst.slice(0, 20).every((result) => result.status === 201)).toBe(true);
    expect(burst[20].status).toBe(429);
    expect(burst[0].body).toMatchObject({
      reaction: { senderName: "Couch Alex", senderAvatarUrl: null, senderAccentColor: "#10b981", originId },
    });
    now += 1000;
    const nextReaction = await coordinator.chatAction(GUEST, roomId, { action: "floating-reaction", emoji: "👏" });
    expect(nextReaction.status).toBe(201);

    // Guest sends another message, host deletes it
    const toDelete = await coordinator.chatAction(GUEST, roomId, {
      action: "send",
      body: "Oops spoiler",
    });
    const delId = (toDelete.body as { message: { id: string } }).message.id;
    const deleted = await coordinator.chatAction(HOST_CHAT, roomId, {
      action: "delete",
      messageId: delId,
    });
    expect(deleted.status).toBe(200);

    // Host ends room -> immediately closes chat & persists archive
    const ended = await coordinator.command(HOST, roomId, {
      commandId: "20000000-0000-4000-8000-000000000001",
      commandSequence: 1,
      membershipVersion: env.membership.membershipVersion,
      epoch: coordinator.epoch,
      mediaGeneration: 1,
      expectedRevision: env.snapshot.revision,
      type: "end",
      payload: {},
    });
    expect(ended.status).toBe(200);

    // Immediately after end, /chat join via code fails and exposes nothing
    const afterEnd = await coordinator.joinChat(GUEST, {
      code: shortCode,
      displayName: "Couch Alex",
    });
    expect(afterEnd.status).toBe(404);

    // Wait briefly for async archive write
    await new Promise((r) => setTimeout(r, 40));
    expect(saved).toHaveLength(1);
    expect(saved[0].messageCount).toBe(1);
    expect(saved[0].privateShowingId).toBe("showing-movie-night");
    expect(saved[0].titles[0].title).toBe("Dune: Part Two");
    expect(saved[0].messages.find((message) => message.id === msgId)).toMatchObject({
      reactionSenders: { "plex:200": { displayName: "Sam", avatarUrl: "/avatars/sam.webp" } },
    });

    // Archive ACLs: participant (Sam) and owner (Jay) can read; non-participant ("999") cannot
    const samList = await listArchivedRooms("200", false);
    expect(samList).toHaveLength(1);
    const strangerList = await listArchivedRooms("999", false);
    expect(strangerList).toHaveLength(0);

    const strangerDetail = await getArchivedRoom(roomId, "999", false);
    expect(strangerDetail).toEqual({ ok: false, status: 403 });

    const samDetail = await getArchivedRoom(roomId, "200", false);
    expect(samDetail.ok).toBe(true);
    if (samDetail.ok) {
      expect(samDetail.room.messages.some((m) => m.body === "That sandworm scene is wild!")).toBe(true);
    }

    // Participant (non-host, non-owner) cannot delete archive; host/owner can
    const samDelete = await deleteArchivedRoom(roomId, "200", false);
    expect(samDelete).toEqual({ ok: false, status: 403 });

    const hostDelete = await deleteArchivedRoom(roomId, "100", true);
    expect(hostDelete).toEqual({ ok: true });
    expect(await listArchivedRooms("100", true)).toHaveLength(0);
  });
});
