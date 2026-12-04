import { createHmac } from "node:crypto";
import type { DatabaseSync } from "node:sqlite";
import { getSessionSecret } from "../config/server-config.server";
import { telemetryId, type TimelineEvent } from "./session.server";

export const PROFILE_WATCH_DAYS = 7;

export interface ViewingProfile {
  serverMachineId: string;
  accountUserId: number | string;
  profileUserId: number | string;
}

interface Point {
  time: number;
  sequence: number;
  position: number;
  duration: number;
  state: TimelineEvent["state"];
}

function profileKey(scope: ViewingProfile): string | null {
  const account = String(scope.accountUserId);
  const profile = String(scope.profileUserId);
  if (!scope.serverMachineId || !/^[1-9]\d{0,19}$/.test(account) || !/^[1-9]\d{0,19}$/.test(profile)) return null;
  return createHmac("sha256", getSessionSecret())
    .update(JSON.stringify([scope.serverMachineId, account, profile]))
    .digest("hex");
}

function boundedTime(before: Point, after: Point): number | null {
  const elapsed = after.time - before.time;
  if (after.sequence !== before.sequence + 1 || elapsed < 1_000 || elapsed > 20_000 ||
      after.duration !== before.duration) return null;
  const advance = after.position - before.position;
  if (before.state === "paused" && after.state === "paused" && advance === 0) return 0;
  if (before.state !== "playing" || after.state !== "playing" || advance <= 0 || advance > elapsed * 1.25 + 500) {
    return null;
  }
  return Math.min(elapsed, advance);
}

export function createProfileTimeStore(db: DatabaseSync) {
  db.exec(`
    CREATE TABLE IF NOT EXISTS profile_playback_points (
      profile TEXT NOT NULL,
      playback TEXT NOT NULL,
      at_ms INTEGER NOT NULL,
      sequence INTEGER NOT NULL,
      position_ms INTEGER NOT NULL,
      duration_ms INTEGER NOT NULL,
      state TEXT NOT NULL,
      PRIMARY KEY (profile, playback)
    ) WITHOUT ROWID;
    CREATE TABLE IF NOT EXISTS profile_playback_intervals (
      profile TEXT NOT NULL,
      playback TEXT NOT NULL,
      sequence INTEGER NOT NULL,
      from_ms INTEGER NOT NULL,
      through_ms INTEGER NOT NULL,
      played_ms INTEGER NOT NULL,
      PRIMARY KEY (profile, playback, sequence)
    ) WITHOUT ROWID;
    CREATE INDEX IF NOT EXISTS profile_playback_range ON profile_playback_intervals (profile, from_ms, through_ms);
  `);
  const previousPoint = db.prepare(`
    SELECT at_ms AS time, sequence, position_ms AS position, duration_ms AS duration, state
    FROM profile_playback_points WHERE profile = ? AND playback = ?
  `);
  const writePoint = db.prepare(`
    INSERT INTO profile_playback_points VALUES (?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT (profile, playback) DO UPDATE SET
      at_ms = excluded.at_ms, sequence = excluded.sequence, position_ms = excluded.position_ms,
      duration_ms = excluded.duration_ms, state = excluded.state
  `);
  const writeInterval = db.prepare("INSERT OR IGNORE INTO profile_playback_intervals VALUES (?, ?, ?, ?, ?, ?)");
  const readIntervals = db.prepare(`
    SELECT from_ms AS start, through_ms AS finish, played_ms AS played
    FROM profile_playback_intervals WHERE profile = ? AND from_ms >= ? AND through_ms <= ?
    ORDER BY from_ms, played_ms DESC
  `);
  const expirePoints = db.prepare("DELETE FROM profile_playback_points WHERE at_ms < ?");
  const expireIntervals = db.prepare("DELETE FROM profile_playback_intervals WHERE through_ms < ?");

  return {
    observe(scope: ViewingProfile, event: TimelineEvent) {
      const sequence = event.sequence;
      if (event.serverId !== telemetryId(scope.serverMachineId) ||
          sequence === undefined || !Number.isSafeInteger(sequence) || sequence < 0 ||
          !Number.isSafeInteger(event.observedAtMs) || event.observedAtMs < 0 ||
          !Number.isSafeInteger(event.durationMs) || event.durationMs <= 0 ||
          !Number.isSafeInteger(event.positionMs) || event.positionMs < 0 || event.positionMs > event.durationMs) return;
      const profile = profileKey(scope);
      if (!profile) return;
      const playback = telemetryId(event.source, event.deviceId, event.ratingKey);
      const after: Point = { time: event.observedAtMs, sequence, position: event.positionMs, duration: event.durationMs, state: event.state };
      db.exec("BEGIN IMMEDIATE");
      try {
        const before = previousPoint.get(profile, playback) as Point | undefined;
        if (!before || (after.sequence > before.sequence && after.time >= before.time)) {
          const played = before ? boundedTime(before, after) : null;
          if (before && played !== null) writeInterval.run(profile, playback, sequence, before.time, after.time, played);
          writePoint.run(profile, playback, after.time, sequence, after.position, after.duration, after.state);
        }
        db.exec("COMMIT");
      } catch (error) {
        db.exec("ROLLBACK");
        throw error;
      }
    },
    read(scope: ViewingProfile, fromMs: number, throughMs: number): number | null {
      const profile = profileKey(scope);
      if (!profile) return null;
      const intervals = readIntervals.iterate(profile, fromMs, throughMs) as Iterable<{
        start: number; finish: number; played: number;
      }>;
      let total: number | null = null;
      let coveredThrough = fromMs;
      for (const { start, finish, played } of intervals) {
        // Credit no more than the new evidence proves when multiple devices overlap.
        const overlap = Math.max(0, Math.min(coveredThrough, finish) - start);
        total = (total ?? 0) + Math.max(0, played - overlap);
        if (played > 0) coveredThrough = Math.max(coveredThrough, finish);
      }
      return total;
    },
    prune(beforeMs: number) {
      expirePoints.run(beforeMs);
      expireIntervals.run(beforeMs);
    },
  };
}
