import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { listRequests, requestNotifications, reviewRequest, submitRequest } from "~/lib/requests/store.server";

let directory: string;
const member = { serverMachineId: "test-server", userId: "7", isOwner: false };
const other = { ...member, userId: "8" };
const owner = { ...member, userId: "1", isOwner: true };
const series = { type: "tv" as const, tmdbId: 42, is4k: false, title: "A Series", posterUrl: null, allSeasons: false };

beforeEach(() => {
  directory = mkdtempSync(join(tmpdir(), "watchtower-requests-"));
  vi.stubEnv("DATA_PATH", directory);
});
afterEach(() => {
  vi.unstubAllEnvs();
  rmSync(directory, { recursive: true, force: true });
});

describe("native request queue", () => {
  it("keeps requester visibility private and deduplicates fulfillment for overlapping approved scopes", () => {
    const a = submitRequest(member, { ...series, seasons: [2, 1, 2] });
    expect(submitRequest(member, { ...series, seasons: [1, 2] }).id).toBe(a.id);
    const b = submitRequest(other, { ...series, seasons: [2, 3] });
    const c = submitRequest(member, { ...series, seasons: [2], is4k: true });
    expect(listRequests(member, 1, "all").items.map(({ id }) => id)).toEqual([c.id, a.id]);
    expect(() => listRequests(member, 1, "all", true)).toThrow(/owner/i);
    expect(() => reviewRequest(member, a.id, "approve")).toThrow(/owner/i);
    expect(() => reviewRequest(other, a.id, "cancel")).toThrow(/not found/i);

    reviewRequest(owner, a.id, "approve");
    reviewRequest(owner, b.id, "approve");
    reviewRequest(owner, c.id, "approve");
    reviewRequest(owner, b.id, "approve");
    expect(listRequests(owner, 1, "all", true).items.map(({ history }) => history.map(({ status }) => status))).toEqual([
      ["pending", "approved"], ["pending", "approved"], ["pending", "approved"],
    ]);
    const db = new DatabaseSync(join(directory, "requests", "queue.sqlite"));
    try {
      expect(db.prepare("SELECT season, is4k FROM jobs ORDER BY is4k, season").all()).toEqual([
        { season: 1, is4k: 0 }, { season: 2, is4k: 0 }, { season: 3, is4k: 0 }, { season: 2, is4k: 1 },
      ]);
    } finally { db.close(); }
  });

  it("writes one private notification per state transition and scopes read marks", () => {
    const request = submitRequest(member, { ...series, allSeasons: true, seasons: [1, 2] });
    reviewRequest(owner, request.id, "decline");
    const notices = requestNotifications(member).notifications;
    expect(notices).toMatchObject([{ state: "Declined", read: false }]);
    expect(requestNotifications(other, notices[0].id).notifications).toEqual([]);
    expect(requestNotifications(member).notifications[0].read).toBe(false);
    expect(requestNotifications(member, notices[0].id).notifications[0].read).toBe(true);
    expect(requestNotifications({ ...member, serverMachineId: "another-server" }).notifications).toEqual([]);
  });

  it("allows members to cancel their own pending requests and preserves their history for owners", () => {
    const request = submitRequest(member, { ...series, seasons: [1] });
    reviewRequest(member, request.id, "cancel");
    expect(listRequests(member, 1, "all").items).toEqual([]);
    expect(listRequests(owner, 1, "all", true).items[0].history.map(({ status }) => status)).toEqual(["pending", "cancelled"]);
    expect(submitRequest(member, { ...series, seasons: [1] }).id).not.toBe(request.id);
  });

  it("keeps shared work queued when one operator cancellation occurs and retries a failure once", () => {
    const a = submitRequest(member, { ...series, seasons: [1] });
    const b = submitRequest(other, { ...series, seasons: [1] });
    reviewRequest(owner, a.id, "approve");
    reviewRequest(owner, b.id, "approve");
    reviewRequest(owner, a.id, "cancel", true);
    const db = new DatabaseSync(join(directory, "requests", "queue.sqlite"));
    try {
      const jobs = db.prepare("SELECT state, attempt FROM jobs");
      expect(jobs.all()).toEqual([{ state: "queued", attempt: 1 }]);
      db.prepare("UPDATE requests SET state = 'failed' WHERE id = ?").run(b.id);
      db.exec("UPDATE jobs SET state = 'failed'");
      reviewRequest(owner, b.id, "retry");
      reviewRequest(owner, b.id, "retry");
      expect(jobs.all()).toEqual([{ state: "queued", attempt: 2 }]);
      reviewRequest(owner, b.id, "cancel", true);
      expect(jobs.all()).toEqual([{ state: "cancelled", attempt: 2 }]);
    } finally { db.close(); }
  });
});
