import type { DatabaseSync } from "node:sqlite";
import { alertRuleIds, defaultAlerts, type AlertPreferences, type AlertRuleId, type JobOutcome } from "./alerts";
import { POLL_INTERVAL_MS, telemetryId, type PollSnapshot } from "./session.server";

const JOB_WINDOW_MS = 15 * 60_000;

interface AlertState extends AlertPreferences {
  ruleId: AlertRuleId;
  observed: number | null;
  observedAtMs: number | null;
  active: boolean;
  lastTriggeredAtMs: number | null;
}

interface AuditEvent {
  ruleId: AlertRuleId;
  kind: "configured" | "triggered" | "recovered";
  atMs: number;
  threshold: number;
  observed: number | null;
  cooldownMinutes: number;
  enabled: boolean;
  changedBy?: number;
}

export function createAlertStore(db: DatabaseSync) {
  db.exec(`
    CREATE TABLE IF NOT EXISTS alert_rules (
      server_id TEXT NOT NULL,
      rule_id TEXT NOT NULL,
      payload TEXT NOT NULL,
      PRIMARY KEY (server_id, rule_id)
    ) WITHOUT ROWID;
    CREATE TABLE IF NOT EXISTS alert_audit (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      server_id TEXT NOT NULL,
      at_ms INTEGER NOT NULL,
      payload TEXT NOT NULL
    );
    CREATE INDEX IF NOT EXISTS alert_audit_server ON alert_audit (server_id, id);
    CREATE TRIGGER IF NOT EXISTS cap_alert_audit AFTER INSERT ON alert_audit
    WHEN NEW.id > 5000
    BEGIN
      DELETE FROM alert_audit WHERE id <= NEW.id - 5000;
    END;
    CREATE TABLE IF NOT EXISTS job_outcomes (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      server_id TEXT NOT NULL,
      attempt_id TEXT NOT NULL,
      at_ms INTEGER NOT NULL,
      failed INTEGER NOT NULL,
      UNIQUE (server_id, attempt_id)
    );
    CREATE INDEX IF NOT EXISTS job_outcomes_window ON job_outcomes (server_id, at_ms);
    CREATE TRIGGER IF NOT EXISTS cap_job_outcomes AFTER INSERT ON job_outcomes
    WHEN NEW.id > 20000
    BEGIN
      DELETE FROM job_outcomes WHERE id <= NEW.id - 20000;
    END;
  `);

  const readRule = db.prepare("SELECT payload FROM alert_rules WHERE server_id = ? AND rule_id = ?");
  const writeRule = db.prepare(`
    INSERT INTO alert_rules VALUES (?, ?, ?)
    ON CONFLICT (server_id, rule_id) DO UPDATE SET payload = excluded.payload
  `);
  const addAudit = db.prepare("INSERT INTO alert_audit (server_id, at_ms, payload) VALUES (?, ?, ?)");
  const readAudit = db.prepare("SELECT id, payload FROM alert_audit WHERE server_id = ? ORDER BY id DESC LIMIT 100");
  const readAuditWindow = db.prepare("SELECT id, payload FROM alert_audit WHERE server_id = ? AND at_ms BETWEEN ? AND ? ORDER BY at_ms, id");
  const writeOutcome = db.prepare(`
    INSERT INTO job_outcomes (server_id, attempt_id, at_ms, failed)
    SELECT ?, ?, ?, ? WHERE NOT EXISTS (
      SELECT 1 FROM job_outcomes WHERE server_id = ? AND attempt_id = ?
    )
  `);
  const latestOutcome = db.prepare("SELECT at_ms FROM job_outcomes WHERE server_id = ? AND at_ms <= ? ORDER BY at_ms DESC LIMIT 1");
  const countFailures = db.prepare("SELECT count(*) AS count FROM job_outcomes WHERE server_id = ? AND at_ms BETWEEN ? AND ? AND failed = 1");
  const expireAudit = db.prepare("DELETE FROM alert_audit WHERE at_ms < ?");
  const expireOutcomes = db.prepare("DELETE FROM job_outcomes WHERE at_ms < ?");

  function transaction(write: () => void): void {
    db.exec("BEGIN IMMEDIATE");
    try {
      write();
      db.exec("COMMIT");
    } catch (error) {
      db.exec("ROLLBACK");
      throw error;
    }
  }

  function rule(serverId: string, ruleId: AlertRuleId): AlertState {
    const stored = readRule.get(serverId, ruleId);
    if (stored) return JSON.parse(String(stored.payload)) as AlertState;
    return { ...defaultAlerts[ruleId], ruleId, observed: null, observedAtMs: null, active: false, lastTriggeredAtMs: null };
  }

  function audit(serverId: string, state: AlertState, kind: AuditEvent["kind"], atMs: number, changedBy?: number): void {
    const { ruleId, threshold, observed, cooldownMinutes, enabled } = state;
    addAudit.run(serverId, atMs, JSON.stringify({ ruleId, kind, atMs, threshold, observed, cooldownMinutes, enabled, changedBy }));
  }

  function observe(serverId: string, state: AlertState, observed: number | null, atMs: number): void {
    if (!state.enabled || (state.observedAtMs !== null && state.observedAtMs > atMs)) return;
    state.observed = observed;
    state.observedAtMs = atMs;
    if (observed !== null) {
      const cooledDown = state.lastTriggeredAtMs === null || atMs - state.lastTriggeredAtMs >= state.cooldownMinutes * 60_000;
      if (observed >= state.threshold && cooledDown) {
        state.active = true;
        state.lastTriggeredAtMs = atMs;
        audit(serverId, state, "triggered", atMs);
      } else if (observed < state.threshold && state.active) {
        state.active = false;
        audit(serverId, state, "recovered", atMs);
      }
    }
    writeRule.run(serverId, state.ruleId, JSON.stringify(state));
  }

  function observeJobs(serverId: string, atMs: number): void {
    const found = latestOutcome.get(serverId, atMs);
    const value = found ? Number(countFailures.get(serverId, atMs - JOB_WINDOW_MS + 1, atMs)?.count) : null;
    observe(serverId, rule(serverId, "job_failures"), value, atMs);
  }

  return {
    observePoll(machineId: string, snapshot: PollSnapshot) {
      const serverId = telemetryId(machineId);
      const atMs = snapshot.observedAtMs;
      transaction(() => {
        const health = rule(serverId, "plex_health");
        if (health.observedAtMs !== atMs) {
          const recent = health.observedAtMs !== null && atMs - health.observedAtMs <= 2 * POLL_INTERVAL_MS;
          const failures = snapshot.coverage === "observed" ? 0
            : snapshot.coverage === "incomplete" ? null
            : 1 + (recent ? health.observed ?? 0 : 0);
          observe(serverId, health, failures, atMs);
        }
        const complete = snapshot.coverage === "observed";
        const knownModes = complete && snapshot.sessions.every((session) => session.mode !== null);
        const transcodes = knownModes ? snapshot.sessions.filter((session) => session.mode === "transcode").length : null;
        observe(serverId, rule(serverId, "transcodes"), transcodes, atMs);
        observe(serverId, rule(serverId, "concurrency"), complete ? snapshot.sessions.length : null, atMs);
        observeJobs(serverId, atMs);
      });
    },
    recordJobOutcome(machineId: string, attemptId: string, result: JobOutcome, atMs: number) {
      const serverId = telemetryId(machineId);
      const attempt = telemetryId(serverId, attemptId);
      transaction(() => {
        if (writeOutcome.run(serverId, attempt, atMs, result === "failed" ? 1 : 0, serverId, attempt).changes) {
          observeJobs(serverId, atMs);
        }
      });
    },
    configure(machineId: string, ruleId: AlertRuleId, next: AlertPreferences, actorId: number, atMs: number) {
      const serverId = telemetryId(machineId);
      transaction(() => {
        const current = rule(serverId, ruleId);
        if (current.threshold === next.threshold && current.enabled === next.enabled && current.cooldownMinutes === next.cooldownMinutes) return;
        const state = { ...current, ...next, observed: null, active: next.enabled && current.active };
        writeRule.run(serverId, ruleId, JSON.stringify(state));
        audit(serverId, state, "configured", atMs, actorId);
      });
    },
    read(machineId: string) {
      const serverId = telemetryId(machineId);
      return {
        rules: alertRuleIds.map((id) => rule(serverId, id)),
        audit: readAudit.all(serverId).map(({ id, payload }) => ({ ...JSON.parse(String(payload)) as AuditEvent, id: Number(id) })),
      };
    },
    readWindow(machineId: string, fromMs: number, throughMs: number) {
      return readAuditWindow.all(telemetryId(machineId), fromMs, throughMs)
        .map(({ payload }) => JSON.parse(String(payload)) as AuditEvent);
    },
    prune(beforeMs: number) {
      expireAudit.run(beforeMs);
      expireOutcomes.run(beforeMs);
    },
  };
}
