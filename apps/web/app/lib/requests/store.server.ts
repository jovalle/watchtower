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

export interface ImportFilePlan {
  rootId: string;
  localRoot: string;
  plexRoot: string;
  sectionKey: string;
  stagingRoot: string;
  source: string;
  relativePath: string;
  episode: number;
  size: number;
  digest: string;
}

export interface ImportFile extends ImportFilePlan {
  id: number;
  state: "planned" | "published" | "verified";
}

interface ImportJobRow extends RequestTarget {
  id: number;
  title: string;
  season: number;
  state: string;
  is4k: number;
}

export interface ImportJob extends Omit<ImportJobRow, "is4k"> {
  is4k: boolean;
  files: ImportFile[];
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
  CREATE TABLE IF NOT EXISTS import_files (
    id INTEGER PRIMARY KEY,
    jobId INTEGER NOT NULL REFERENCES jobs(id),
    rootId TEXT NOT NULL,
    localRoot TEXT NOT NULL,
    plexRoot TEXT NOT NULL,
    sectionKey TEXT NOT NULL,
    stagingRoot TEXT NOT NULL,
    source TEXT NOT NULL,
    relativePath TEXT NOT NULL,
    episode INTEGER NOT NULL,
    size INTEGER NOT NULL,
    digest TEXT NOT NULL,
    state TEXT NOT NULL DEFAULT 'planned',
    UNIQUE(jobId, episode)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS import_events (
    id INTEGER PRIMARY KEY,
    fileId INTEGER NOT NULL REFERENCES import_files(id),
    actor TEXT NOT NULL,
    state TEXT NOT NULL,
    createdAt INTEGER NOT NULL
  ) STRICT;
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


function requireImportOwner(actor: RequestActor) {
  if (!actor.isOwner) throw new NativeError(403, "forbidden", "Only the server owner can import request files.");
}

function lookupImportJobs(db: DatabaseSync, actor: RequestActor, requestId: number): ImportJob[] {
  requireImportOwner(actor);
  const r = db.prepare("SELECT state FROM requests WHERE id = ? AND server = ?").get(requestId, actor.serverMachineId);
  if (!r) throw new NativeError(404, "not_found", "Request not found.");
  if (r.state !== "approved" && r.state !== "available") {
    throw new NativeError(409, "conflict", "Approve this request before importing media.");
  }
  const rows = db.prepare(`
    SELECT j.*, r.title FROM requests r JOIN request_jobs link ON link.requestId = r.id
    JOIN jobs j ON j.id = link.jobId AND j.server = r.server
    WHERE r.id = ? AND r.server = ? ORDER BY j.season
  `).all(requestId, actor.serverMachineId) as unknown as ImportJobRow[];
  const files = db.prepare("SELECT * FROM import_files WHERE jobId = ? ORDER BY episode");
  return rows.map((row) => ({ ...row, is4k: row.is4k === 1, files: files.all(row.id) as unknown as ImportFile[] }));
}

export function importJobs(actor: RequestActor, requestId: number): ImportJob[] {
  return withQueue((db) => lookupImportJobs(db, actor, requestId));
}

function importJob(db: DatabaseSync, actor: RequestActor, requestId: number, jobId: number): ImportJob {
  const job = lookupImportJobs(db, actor, requestId).find(({ id }) => id === jobId);
  if (!job) throw new NativeError(404, "not_found", "Import job not found for this request.");
  return job;
}

function importEvent(db: DatabaseSync, actor: RequestActor, fileId: number, state: ImportFile["state"]) {
  db.prepare("INSERT INTO import_events (fileId, actor, state, createdAt) VALUES (?, ?, ?, ?)")
    .run(fileId, actor.userId, state, Date.now());
}

export function planImport(actor: RequestActor, requestId: number, jobId: number, plan: ImportFilePlan): ImportFile {
  return transaction((db) => {
    const job = importJob(db, actor, requestId, jobId);
    if (job.files.some((file) => file.rootId !== plan.rootId || file.localRoot !== plan.localRoot
      || file.plexRoot !== plan.plexRoot || file.sectionKey !== plan.sectionKey)) {
      throw new NativeError(409, "conflict", "This job is already assigned to another library destination.");
    }
    const previous = job.files.find((file) => file.episode === plan.episode);
    if (previous) {
      if (previous.source === plan.source && previous.stagingRoot === plan.stagingRoot && previous.digest === plan.digest
        && previous.relativePath === plan.relativePath && previous.size === plan.size) return previous;
      throw new NativeError(409, "conflict", "This movie or episode already has an import plan. Resume the original import.");
    }
    if (job.state === "available") throw new NativeError(409, "conflict", "This fulfillment job is already complete.");
    const id = Number(db.prepare(`
      INSERT INTO import_files (jobId, rootId, localRoot, plexRoot, sectionKey, stagingRoot, source, relativePath, episode, size, digest)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `).run(jobId, plan.rootId, plan.localRoot, plan.plexRoot, plan.sectionKey, plan.stagingRoot, plan.source, plan.relativePath, plan.episode, plan.size, plan.digest).lastInsertRowid);
    importEvent(db, actor, id, "planned");
    return { ...plan, id, state: "planned" };
  });
}

export function markImportPublished(actor: RequestActor, requestId: number, jobId: number, fileId: number): ImportFile {
  return transaction((db) => {
    const file = importJob(db, actor, requestId, jobId).files.find(({ id }) => id === fileId);
    if (!file) throw new NativeError(404, "not_found", "Import file not found in this job.");
    if (file.state !== "planned") return file;
    db.prepare("UPDATE import_files SET state = 'published' WHERE id = ?").run(fileId);
    importEvent(db, actor, fileId, "published");
    return { ...file, state: "published" };
  });
}

export function confirmImportedFile(actor: RequestActor, requestId: number, jobId: number, fileId: number, scopeComplete: boolean) {
  return transaction((db) => {
    const job = importJob(db, actor, requestId, jobId);
    const file = job.files.find(({ id }) => id === fileId);
    if (!file || file.state === "planned") throw new NativeError(409, "conflict", "Publish the import before verifying it in Plex.");
    if (file.state !== "verified") {
      db.prepare("UPDATE import_files SET state = 'verified' WHERE id = ?").run(fileId);
      importEvent(db, actor, fileId, "verified");
    }
    const canComplete = scopeComplete && job.files.every((other) => other.id === fileId || other.state === "verified");
    if (canComplete) {
      db.prepare("UPDATE jobs SET state = 'available' WHERE id = ?").run(jobId);
      const linked = db.prepare(`
        SELECT requests.id FROM requests JOIN request_jobs link ON link.requestId = requests.id
        WHERE link.jobId = ? AND requests.server = ? AND requests.state = 'approved'
        AND NOT EXISTS (
          SELECT 1 FROM request_jobs required JOIN jobs j ON required.jobId = j.id
          WHERE required.requestId = requests.id AND j.state != 'available'
        )
      `).all(jobId, actor.serverMachineId) as Array<{ id: number }>;
      const update = db.prepare("UPDATE requests SET state = 'available' WHERE id = ?");
      for (const { id } of linked) {
        update.run(id);
        appendTransition(db, id, actor, "available", Date.now());
      }
    }
    return { fileId, state: "verified" as const, jobAvailable: canComplete || job.state === "available" };
  });
}
