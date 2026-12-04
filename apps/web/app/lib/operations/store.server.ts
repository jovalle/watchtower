import { chmodSync, mkdirSync } from "node:fs";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { telemetryId, type PollSnapshot, type TimelineEvent } from "./session.server";
import type { OperationsLog } from "./log.server";
import { createAlertStore } from "./alerts.server";
import { createProfileTimeStore } from "./profile.server";

const MAX_LOGS = 20_000;

interface PayloadRow {
  payload: string;
}

function payloads<T>(rows: unknown[]): T[] {
  return (rows as PayloadRow[]).map(({ payload }) => JSON.parse(payload) as T);
}

export function createOperationsStore(dataPath: string) {
  const directory = join(dataPath, "operations");
  mkdirSync(directory, { mode: 0o700, recursive: true });
  const file = join(directory, "activity.sqlite");
  const db = new DatabaseSync(file);
  let alerts: ReturnType<typeof createAlertStore>;
  let profileTime: ReturnType<typeof createProfileTimeStore>;
  try {
    chmodSync(file, 0o600);
    db.exec(`
      PRAGMA busy_timeout = 50;
      PRAGMA journal_mode = WAL;
      CREATE TABLE IF NOT EXISTS plex_polls (
        server_id TEXT NOT NULL,
        at_ms INTEGER NOT NULL,
        payload TEXT NOT NULL,
        PRIMARY KEY (server_id, at_ms)
      ) WITHOUT ROWID;
      CREATE TABLE IF NOT EXISTS watchtower_timeline (
        id TEXT PRIMARY KEY,
        server_id TEXT NOT NULL,
        at_ms INTEGER NOT NULL,
        payload TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS timeline_range ON watchtower_timeline (server_id, at_ms);
      CREATE TABLE IF NOT EXISTS operations_logs (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        at_ms INTEGER NOT NULL,
        level TEXT NOT NULL,
        correlation_id TEXT NOT NULL,
        payload TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS log_correlation ON operations_logs (correlation_id, id);
      CREATE TRIGGER IF NOT EXISTS cap_operations_logs AFTER INSERT ON operations_logs
      WHEN NEW.id > ${MAX_LOGS}
      BEGIN
        DELETE FROM operations_logs WHERE id <= NEW.id - ${MAX_LOGS};
      END;
    `);
    alerts = createAlertStore(db);
    profileTime = createProfileTimeStore(db);
  } catch (error) {
    db.close();
    throw error;
  }

  const addPoll = db.prepare("INSERT OR IGNORE INTO plex_polls VALUES (?, ?, ?)");
  const addTimeline = db.prepare("INSERT OR IGNORE INTO watchtower_timeline VALUES (?, ?, ?, ?)");
  const addLog = db.prepare("INSERT INTO operations_logs (at_ms, level, correlation_id, payload) VALUES (?, ?, ?, ?)");
  const pollsInRange = db.prepare("SELECT payload FROM plex_polls WHERE server_id = ? AND at_ms BETWEEN ? AND ? ORDER BY at_ms");
  const timelineInRange = db.prepare("SELECT payload FROM watchtower_timeline WHERE server_id = ? AND at_ms BETWEEN ? AND ? ORDER BY at_ms");
  const expirePolls = db.prepare("DELETE FROM plex_polls WHERE at_ms < ?");
  const expireTimeline = db.prepare("DELETE FROM watchtower_timeline WHERE at_ms < ?");
  const expireLogs = db.prepare("DELETE FROM operations_logs WHERE at_ms < ?");

  return {
    alerts,
    profileTime,
    close() { db.close(); },
    recordPoll(snapshot: PollSnapshot) {
      return addPoll.run(snapshot.serverId, snapshot.observedAtMs, JSON.stringify(snapshot)).changes !== 0;
    },
    recordTimeline(event: TimelineEvent) {
      const eventId = telemetryId(
        event.source, event.serverId, event.deviceId, event.ratingKey,
        event.sequence ?? event.correlationId,
      );
      return addTimeline.run(eventId, event.serverId, event.observedAtMs, JSON.stringify(event)).changes !== 0;
    },
    recordLog(entry: OperationsLog) {
      addLog.run(entry.timestampMs, entry.level, entry.correlationId, JSON.stringify(entry));
    },
    readPolls(serverMachineId: string, fromMs: number, throughMs: number) {
      return payloads<PollSnapshot>(pollsInRange.all(telemetryId(serverMachineId), fromMs, throughMs));
    },
    readTimeline(serverMachineId: string, fromMs: number, throughMs: number) {
      return payloads<TimelineEvent>(timelineInRange.all(telemetryId(serverMachineId), fromMs, throughMs));
    },
    readLogs({ limit, beforeId, level, search, correlationId }: {
      limit: number;
      beforeId?: number;
      level?: OperationsLog["level"];
      search?: string;
      correlationId?: string;
    }): Array<OperationsLog & { id: number }> {
      const rows = db.prepare(`
        SELECT id, payload FROM operations_logs
        WHERE (? IS NULL OR id < ?)
          AND (? IS NULL OR level = ?)
          AND (? IS NULL OR correlation_id = ?)
          AND instr(lower(payload), lower(?)) > 0
        ORDER BY id DESC LIMIT ?
      `).all(
        beforeId ?? null, beforeId ?? null,
        level ?? null, level ?? null,
        correlationId ?? null, correlationId ?? null,
        search?.slice(0, 120) || "{", Math.min(200, Math.max(1, Math.floor(limit))),
      ) as Array<{ id: number; payload: string }>;
      return rows.map(({ id, payload }) => ({ ...JSON.parse(payload) as OperationsLog, id }));
    },
    prune(beforeMs: number) {
      expirePolls.run(beforeMs);
      expireTimeline.run(beforeMs);
      expireLogs.run(beforeMs);
      alerts.prune(beforeMs);
      profileTime.prune(beforeMs);
    },
  };
}

export type OperationsStore = ReturnType<typeof createOperationsStore>;
