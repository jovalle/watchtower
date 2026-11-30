import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { PlaybackPrincipal } from "~/lib/rooms/principal.server";

const accessMocks = vi.hoisted(() => ({
  authorizeMedia: vi.fn(),
  resolveNextMedia: vi.fn(),
}));

vi.mock("~/lib/config/server-config.server", () => ({
  getServerConfig: () => ({ machineIdentifier: "srv-1" }),
}));
vi.mock("~/lib/env.server", () => ({
  env: { PLEX_SERVER_URL: "http://plex.test", PLEX_CLIENT_ID: "watchtower-test" },
}));
vi.mock("~/lib/rooms/media-access.server", () => accessMocks);

import { RoomCoordinator } from "~/lib/rooms/coordinator.server";

const principal = (userId: string, displayName: string, serverMachineId = "srv-1"): PlaybackPrincipal => ({
  kind: "native",
  userId,
  displayName,
  deviceSessionId: `dev-${userId}`,
  identityVersion: 1,
  serverMachineId,
  serverToken: `tok-${userId}`,
});

describe("Watch Together active rooms lobby", () => {
  beforeEach(() => {
    accessMocks.authorizeMedia.mockReset();
  });

  afterEach(() => {
    delete process.env.WATCH_TOGETHER;
  });

  it("lists only active rooms on the same server whose media the viewer can access", async () => {
    const coordinator = new RoomCoordinator({ now: () => 1_000, startSweep: false });
    const host = principal("u1", "Jay");
    const friend = principal("u2", "Alex");
    const otherServer = principal("u3", "Other", "srv-2");

    accessMocks.authorizeMedia.mockResolvedValue({
      ok: true,
      value: {
        media: { serverMachineId: "srv-1", ratingKey: "501", mediaId: "101", partId: "102" },
        durationMs: 7_200_000,
        metadata: { ratingKey: "501", type: "movie", title: "Dune", year: 2021 },
      },
    });

    const created = await coordinator.create(host, {
      requestId: "11111111-1111-4111-8111-111111111111",
      epoch: coordinator.epoch,
      expiresAtMs: 31_000,
      media: { ratingKey: "501", mediaId: "101", partId: "102" },
      startPositionMs: 0,
      autoAdvance: true,
      openToServer: true,
    });
    expect(created.status).toBe(201);

    const visible = await coordinator.listActive(friend);
    expect(visible.status).toBe(200);
    expect((visible.body as { items: unknown[] }).items).toMatchObject([
      {
        ratingKey: "501",
        title: "Dune",
        subtitle: "2021",
        hostName: "Jay",
        memberCount: 1,
      },
    ]);

    const isolated = await coordinator.listActive(otherServer);
    expect(isolated.status).toBe(200);
    expect((isolated.body as { items: unknown[] }).items).toEqual([]);

    accessMocks.authorizeMedia.mockResolvedValueOnce({ ok: false, code: "media_forbidden", message: "Forbidden" });
    const denied = await coordinator.listActive(friend);
    expect(denied.status).toBe(200);
    expect((denied.body as { items: unknown[] }).items).toEqual([]);
  });
});
