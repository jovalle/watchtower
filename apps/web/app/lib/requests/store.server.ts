import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { env } from "~/lib/env.server";
import type { RequestNotification } from "~/lib/integrations/notifications.server";
import type { ServicePage } from "~/lib/native/contract";
import { NativeError } from "~/lib/native/http.server";
import { requestLabels, type ReviewAction, type State } from "./state";

export interface RequestActor {
  serverMachineId: string;
  userId: string;
  isOwner: boolean;
  profile?: { title: string };
}

export interface RequestTarget {
  type: "movie" | "tv";
  tmdbId: number;
}

interface RequestInput extends RequestTarget {
  is4k: boolean;
  allSeasons: boolean;
  seasons: number[];
  title: string;
  posterUrl: string | null;
}

interface RequestRow extends Omit<RequestInput, "is4k" | "allSeasons" | "seasons"> {
  id: number;
  requester: string;
  requesterTitle: string;
  is4k: number;
  allSeasons: number;
  seasons: string;
  state: State;
  createdAt: number;
}

interface Transition {
  status: State;
  createdAt: number;
}

export interface QueueRequest extends RequestInput {
  id: number;
  mine: boolean;
  requestedBy?: string;
  state: State;
  createdAt: string;
  history: Transition[];
}

const schema = `
  CREATE TABLE IF NOT EXISTS requests (
    id INTEGER PRIMARY KEY,
    server TEXT NOT NULL,
    requester TEXT NOT NULL,
    requesterTitle TEXT NOT NULL,
    type TEXT NOT NULL,
    tmdbId INTEGER NOT NULL,
    is4k INTEGER NOT NULL,
    allSeasons INTEGER NOT NULL,
    seasons TEXT NOT NULL,
    title TEXT NOT NULL,
    posterUrl TEXT,
    state TEXT NOT NULL,
    createdAt INTEGER NOT NULL
  ) STRICT;
  CREATE INDEX IF NOT EXISTS request_inbox ON requests(server, requester, id);
  CREATE INDEX IF NOT EXISTS request_title ON requests(server, type, tmdbId, requester);
  CREATE TABLE IF NOT EXISTS jobs (
    id INTEGER PRIMARY KEY,
    server TEXT NOT NULL,
    type TEXT NOT NULL,
    tmdbId INTEGER NOT NULL,
    is4k INTEGER NOT NULL,
    season INTEGER NOT NULL,
    state TEXT NOT NULL DEFAULT 'queued',
    attempt INTEGER NOT NULL DEFAULT 1,
    UNIQUE(server, type, tmdbId, is4k, season)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS request_jobs (
    requestId INTEGER NOT NULL REFERENCES requests(id),
    jobId INTEGER NOT NULL REFERENCES jobs(id),
    PRIMARY KEY (requestId, jobId)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS transitions (
    id INTEGER PRIMARY KEY,
    requestId INTEGER NOT NULL REFERENCES requests(id),
    actor TEXT NOT NULL,
    status TEXT NOT NULL,
    createdAt INTEGER NOT NULL
  ) STRICT;
  CREATE INDEX IF NOT EXISTS transition_history ON transitions(requestId, id);
  CREATE TABLE IF NOT EXISTS notification_reads (
    eventId INTEGER PRIMARY KEY REFERENCES transitions(id)
  ) STRICT;
`;

function withQueue<T>(read: (db: DatabaseSync) => T): T {
  const dir = join(env.DATA_PATH, "requests");
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  const db = new DatabaseSync(join(dir, "queue.sqlite"), { timeout: 1000 });
  try {
    db.exec(schema);
    return read(db);
  } finally {
    db.close();
  }
}

function transaction<T>(write: (db: DatabaseSync) => T): T {
  return withQueue((db) => {
    db.exec("BEGIN IMMEDIATE");
    try {
      const result = write(db);
      db.exec("COMMIT");
      return result;
    } catch (error) {
      db.exec("ROLLBACK");
      throw error;
    }
  });
}

function queueRequest(row: RequestRow, actor: RequestActor, history?: Transition[]): QueueRequest {
  return {
    id: row.id, type: row.type, tmdbId: row.tmdbId, title: row.title, posterUrl: row.posterUrl,
    mine: row.requester === actor.userId, is4k: row.is4k === 1, allSeasons: row.allSeasons === 1,
    seasons: JSON.parse(row.seasons) as number[], state: row.state,
    createdAt: new Date(row.createdAt).toISOString(), history: history ?? [],
    ...(history ? { requestedBy: row.requesterTitle } : {}),
  };
}

function appendTransition(db: DatabaseSync, id: number, actor: RequestActor, status: State, createdAt: number) {
  db.prepare("INSERT INTO transitions (requestId, actor, status, createdAt) VALUES (?, ?, ?, ?)")
    .run(id, actor.userId, status, createdAt);
}

export function submitRequest(actor: RequestActor, input: RequestInput): QueueRequest {
  return transaction((db) => {
    const { serverMachineId, userId } = actor;
    const { type, tmdbId, title, posterUrl } = input;
    const is4k = Number(input.is4k);
    const allSeasons = Number(input.allSeasons);
    const seasons = JSON.stringify([...new Set(input.seasons)].sort((a, b) => a - b));
    const keys = [serverMachineId, userId, type, tmdbId, is4k, allSeasons, seasons] as const;
    const existing = db.prepare(`
      SELECT * FROM requests WHERE server = ? AND requester = ? AND type = ? AND tmdbId = ?
      AND is4k = ? AND allSeasons = ? AND seasons = ? AND state IN ('pending', 'approved')
      ORDER BY id DESC LIMIT 1
    `).get(...keys) as RequestRow | undefined;
    if (existing) return queueRequest(existing, actor);
    const createdAt = Date.now();
    const requesterTitle = actor.profile?.title || userId;
    const { lastInsertRowid } = db.prepare(`
      INSERT INTO requests (server, requester, type, tmdbId, is4k, allSeasons, seasons, title, posterUrl, state, createdAt, requesterTitle)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?, ?)
    `).run(...keys, title, posterUrl, createdAt, requesterTitle);
    const id = Number(lastInsertRowid);
    appendTransition(db, id, actor, "pending", createdAt);
    return queueRequest({ id, requester: userId, requesterTitle, type, tmdbId, is4k, allSeasons, seasons, title, posterUrl, state: "pending", createdAt }, actor);
  });
}

export function titleRequests(actor: RequestActor, target: RequestTarget): QueueRequest[] {
  return withQueue((db) => {
    const rows = db.prepare(`
      SELECT * FROM requests WHERE server = ? AND requester = ? AND type = ? AND tmdbId = ?
      AND state != 'cancelled' ORDER BY id DESC
    `).all(actor.serverMachineId, actor.userId, target.type, target.tmdbId) as unknown as RequestRow[];
    return rows.map((row) => queueRequest(row, actor));
  });
}

export function listRequests(actor: RequestActor, page: number, filter: string, admin = false): ServicePage<QueueRequest> {
  if (admin && !actor.isOwner) throw new NativeError(403, "forbidden", "Only the server owner can open the request queue.");
  return withQueue((db) => {
    const pagination = 20;
    const scope = admin ? "server = ?" : "server = ? AND requester = ? AND state != 'cancelled'";
    const states: Record<string, string[]> = { pending: ["pending"], processing: ["approved"], failed: ["failed", "declined"] };
    const status = states[filter] ?? (filter === "available" ? ["available"] : []);
    const where = scope + (status.length ? ` AND state IN (${status.map(() => "?").join(",")})` : "");
    const values = admin ? [actor.serverMachineId, ...status] : [actor.serverMachineId, actor.userId, ...status];
    const { count } = db.prepare(`SELECT count(*) as count FROM requests WHERE ${where}`).get(...values) as { count: number };
    const rows = db.prepare(`SELECT * FROM requests WHERE ${where} ORDER BY id DESC LIMIT ? OFFSET ?`)
      .all(...values, pagination, (page - 1) * pagination) as unknown as RequestRow[];
    const history = db.prepare("SELECT status, createdAt FROM transitions WHERE requestId = ? ORDER BY id");
    return {
      items: rows.map((row) => queueRequest(row, actor, admin ? history.all(row.id) as unknown as Transition[] : undefined)),
      page, pages: Math.ceil(count / pagination), totalResults: count,
    };
  });
}

const decisions = {
  approve: { allowed: ["pending"], state: "approved" },
  decline: { allowed: ["pending"], state: "declined" },
  cancel: { allowed: ["pending", "approved", "failed"], state: "cancelled" },
  retry: { allowed: ["failed"], state: "approved" },
} satisfies Record<ReviewAction, { allowed: State[]; state: State }>;

export function reviewRequest(actor: RequestActor, id: number, action: ReviewAction, admin = action !== "cancel"): void {
  if (admin && !actor.isOwner) throw new NativeError(403, "forbidden", "Only the server owner can review requests.");
  if (!admin && action !== "cancel") throw new NativeError(403, "forbidden", "Only the server owner can review requests.");
  transaction((db) => {
    const row = db.prepare("SELECT * FROM requests WHERE server = ? AND id = ?").get(actor.serverMachineId, id) as RequestRow | undefined;
    if (!row || (!admin && row.requester !== actor.userId)) throw new NativeError(404, "not_found", "Request not found.");
    const { state, allowed }: { state: State; allowed: State[] } = decisions[action];
    if (row.state === state) return;
    if (!allowed.includes(row.state) || (!admin && row.state !== "pending")) {
      throw new NativeError(409, "conflict", "This action is unavailable for the current request status.");
    }

    db.prepare("UPDATE requests SET state = ? WHERE id = ?").run(state, id);
    appendTransition(db, id, actor, state, Date.now());
    if (state === "approved") {
      const upsert = db.prepare(`
        INSERT INTO jobs (server, type, tmdbId, is4k, season) VALUES (?, ?, ?, ?, ?)
        ON CONFLICT (server, type, tmdbId, is4k, season) DO UPDATE SET
          state = CASE WHEN jobs.state IN ('cancelled', 'failed') THEN 'queued' ELSE jobs.state END,
          attempt = jobs.attempt + (jobs.state IN ('cancelled', 'failed'))
        RETURNING id
      `);
      const link = db.prepare("INSERT INTO request_jobs (requestId, jobId) VALUES (?, ?) ON CONFLICT DO NOTHING");
      const seasons = row.type === "movie" ? [-1] : JSON.parse(row.seasons) as number[];
      for (const season of seasons) {
        const job = upsert.get(actor.serverMachineId, row.type, row.tmdbId, row.is4k, season) as { id: number };
        link.run(id, job.id);
      }
    }
    if (state === "cancelled") {
      db.prepare(`
        UPDATE jobs SET state = 'cancelled' WHERE state = 'queued'
        AND id IN (SELECT jobId FROM request_jobs WHERE requestId = ?)
        AND NOT EXISTS (
          SELECT 1 FROM request_jobs AS link JOIN requests AS r ON link.requestId = r.id
          WHERE link.jobId = jobs.id AND r.state = 'approved'
        )
      `).run(id);
    }
  });
}

export function requestNotifications(actor: RequestActor, markRead?: string) {
  const load = (db: DatabaseSync) => {
    if (markRead) {
      db.prepare(`
        INSERT INTO notification_reads (eventId)
        SELECT t.id FROM transitions t JOIN requests r ON r.id = t.requestId
        WHERE r.server = ? AND r.requester = ? AND t.status != 'pending' AND (? = 'all' OR CAST(t.id AS TEXT) = ?)
        ON CONFLICT DO NOTHING
      `).run(actor.serverMachineId, actor.userId, markRead, markRead);
    }
    const rows = db.prepare(`
      SELECT t.id, r.title, r.type, r.tmdbId, r.posterUrl, r.is4k, t.status, t.createdAt, n.eventId IS NOT NULL AS read
      FROM transitions t JOIN requests r ON r.id = t.requestId
      LEFT JOIN notification_reads n ON n.eventId = t.id
      WHERE r.server = ? AND r.requester = ? AND t.status != 'pending'
      ORDER BY t.id DESC LIMIT 201
    `).all(actor.serverMachineId, actor.userId) as unknown as Array<Transition & {
      id: number; title: string; type: "movie" | "tv"; tmdbId: number; posterUrl: string | null; is4k: number; read: number;
    }>;
    const notifications: RequestNotification[] = rows.slice(0, 200).map((row) => ({
      id: String(row.id),
      title: row.title,
      state: `${row.is4k ? "4K " : ""}${requestLabels[row.status]}`,
      href: `/app/media/${row.type === "tv" ? "show" : "movie"}/tmdb-${row.tmdbId}`,
      posterUrl: row.posterUrl,
      createdAt: row.createdAt,
      read: row.read === 1,
    }));
    return { notifications, error: null, limited: rows.length > 200 };
  };
  return markRead ? transaction(load) : withQueue(load);
}
