import type { QualityCandidate, QualityProfile } from "~/lib/quality/profile";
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
  knownSeasons?: number[];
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

export interface FulfillmentScope {
  type: RequestTarget["type"];
  is4k: boolean;
  upgrades?: boolean;
}

export interface FulfillmentPolicy extends FulfillmentScope {
  rootId: string;
  profile: QualityProfile;
  monitor?: boolean;
}

export interface FulfillmentClaim extends FulfillmentScope {
  requestId: number;
  jobId: number;
  attemptId: number;
  failures: number;
  available: boolean;
  recoveredCompletion: boolean;
}

export interface FulfillmentBinding {
  rootId: string;
  episode: number;
  stagedSource: string;
  candidate: QualityCandidate & { path: string; transfer?: { size: number; digest: string } };
  profile: { id: string; revision: number; localRevision: number | null };
  decision: unknown;
}

export interface FulfillmentUpgradePlan {
  previous: ImportFile;
  binding: FulfillmentBinding;
  replacement: { size: number; digest: string };
}

export interface FulfillmentUpgrade extends FulfillmentUpgradePlan {
  id: number;
  state: "planned" | "published" | "verified" | "reverted" | "skipped";
  startedAt: number;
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
  CREATE TABLE IF NOT EXISTS series_checks (
    requestId INTEGER PRIMARY KEY REFERENCES requests(id),
    seen TEXT,
    claimedAt INTEGER,
    nextAt INTEGER NOT NULL DEFAULT 0
  ) STRICT;
  CREATE TABLE IF NOT EXISTS fulfillment_policies (
    jobId INTEGER PRIMARY KEY REFERENCES jobs(id),
    policy TEXT NOT NULL
  ) STRICT;
  CREATE TABLE IF NOT EXISTS fulfillment_inputs (
    jobId INTEGER NOT NULL REFERENCES jobs(id),
    episode INTEGER NOT NULL,
    stagedSource TEXT NOT NULL,
    binding TEXT NOT NULL,
    PRIMARY KEY (jobId, episode)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS fulfillment_upgrades (
    id INTEGER PRIMARY KEY,
    jobId INTEGER NOT NULL REFERENCES jobs(id),
    episode INTEGER NOT NULL,
    candidate TEXT NOT NULL,
    state TEXT NOT NULL,
    startedAt INTEGER NOT NULL,
    finishedAttempt INTEGER,
    plan TEXT NOT NULL,
    UNIQUE (jobId, episode, candidate)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS fulfillment_upgrade_events (
    id INTEGER PRIMARY KEY, upgradeId INTEGER NOT NULL REFERENCES fulfillment_upgrades(id),
    state TEXT NOT NULL, createdAt INTEGER NOT NULL
  ) STRICT;
  CREATE TABLE IF NOT EXISTS fulfillment_attempts (
    id INTEGER PRIMARY KEY,
    jobId INTEGER NOT NULL REFERENCES jobs(id),
    state TEXT NOT NULL,
    createdAt INTEGER NOT NULL,
    finishedAt INTEGER,
    reportedAt INTEGER
  ) STRICT;
  CREATE INDEX IF NOT EXISTS fulfillment_outcomes ON fulfillment_attempts(state, reportedAt, id);
  CREATE TABLE IF NOT EXISTS fulfillment_work (
    jobId INTEGER PRIMARY KEY REFERENCES jobs(id),
    jobRevision INTEGER NOT NULL,
    attemptId INTEGER REFERENCES fulfillment_attempts(id),
    leaseUntil INTEGER NOT NULL,
    nextAt INTEGER NOT NULL,
    failures INTEGER NOT NULL
  ) STRICT;
  CREATE TABLE IF NOT EXISTS notification_reads (
    eventId INTEGER PRIMARY KEY REFERENCES transitions(id)
  ) STRICT;
  CREATE TABLE IF NOT EXISTS boxoffice_requests (
    server TEXT NOT NULL,
    tmdbId INTEGER NOT NULL,
    requestId INTEGER NOT NULL UNIQUE REFERENCES requests(id),
    PRIMARY KEY (server, tmdbId)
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
    if (input.allSeasons && input.knownSeasons) {
      const known = [...new Set(input.knownSeasons.filter((season) => Number.isSafeInteger(season) && season > 0))].sort((a, b) => a - b);
      db.prepare("INSERT INTO series_checks (requestId, seen) VALUES (?, ?)").run(id, JSON.stringify(known));
    }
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

type BoxOfficeBlock = "already_added" | "already_requested";

function boxOfficeBlock(db: DatabaseSync, server: string, tmdbId: number): BoxOfficeBlock | undefined {
  if (db.prepare("SELECT 1 FROM boxoffice_requests WHERE server = ? AND tmdbId = ?").get(server, tmdbId)) return "already_added";
  if (db.prepare("SELECT 1 FROM requests WHERE server = ? AND type = 'movie' AND tmdbId = ? AND state != 'cancelled'").get(server, tmdbId)
    || db.prepare("SELECT 1 FROM jobs WHERE server = ? AND type = 'movie' AND tmdbId = ?").get(server, tmdbId)) return "already_requested";
}

function requireBoxOfficeOwner(actor: RequestActor) {
  if (!actor.isOwner) throw new NativeError(403, "forbidden", "Only the server owner can use automatic box office adds.");
}

export function boxOfficeRequestBlocks(actor: RequestActor, tmdbIds: number[]) {
  requireBoxOfficeOwner(actor);
  return withQueue((db) => new Map(tmdbIds.map((id) => [id, boxOfficeBlock(db, actor.serverMachineId, id)])));
}

function enqueueApprovedJobs(db: DatabaseSync, server: string, request: Pick<RequestRow, "id" | "type" | "tmdbId" | "is4k" | "seasons">): number[] {
  const upsert = db.prepare(`
    INSERT INTO jobs (server, type, tmdbId, is4k, season) VALUES (?, ?, ?, ?, ?)
    ON CONFLICT (server, type, tmdbId, is4k, season) DO UPDATE SET
      state = CASE WHEN jobs.state IN ('cancelled', 'failed') THEN 'queued' ELSE jobs.state END,
      attempt = jobs.attempt + (jobs.state IN ('cancelled', 'failed'))
    RETURNING id
  `);
  const link = db.prepare("INSERT INTO request_jobs (requestId, jobId) VALUES (?, ?) ON CONFLICT DO NOTHING");
  const seasons = request.type === "movie" ? [-1] : JSON.parse(request.seasons) as number[];
  return seasons.map((season) => {
    const job = upsert.get(server, request.type, request.tmdbId, request.is4k, season) as { id: number };
    link.run(request.id, job.id);
    return job.id;
  });
}

export function submitBoxOfficeMovie(
  actor: RequestActor,
  movie: Pick<RequestInput, "tmdbId" | "title" | "posterUrl">,
  policy: FulfillmentPolicy,
): number | null {
  requireBoxOfficeOwner(actor);
  if (policy.type !== "movie") throw new NativeError(400, "invalid_request", "Choose a movie fulfillment policy.");
  return transaction((db) => {
    const server = actor.serverMachineId;
    if (boxOfficeBlock(db, server, movie.tmdbId)) return null;
    const now = Date.now();
    const is4k = Number(policy.is4k);
    const { lastInsertRowid } = db.prepare(`
      INSERT INTO requests (server, requester, requesterTitle, type, tmdbId, is4k, allSeasons, seasons, title, posterUrl, state, createdAt)
      VALUES (?, ?, 'Box Office Rule', 'movie', ?, ?, 0, '[]', ?, ?, 'approved', ?)
    `).run(server, actor.userId, movie.tmdbId, is4k, movie.title, movie.posterUrl, now);
    const id = Number(lastInsertRowid);
    appendTransition(db, id, actor, "pending", now);
    appendTransition(db, id, actor, "approved", now);
    const [jobId] = enqueueApprovedJobs(db, server, { id, type: "movie", tmdbId: movie.tmdbId, is4k, seasons: "[]" });
    db.prepare("INSERT INTO fulfillment_policies (jobId, policy) VALUES (?, ?)").run(jobId, JSON.stringify(policy));
    db.prepare("INSERT INTO boxoffice_requests (server, tmdbId, requestId) VALUES (?, ?, ?)").run(server, movie.tmdbId, id);
    return id;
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
      enqueueApprovedJobs(db, actor.serverMachineId, row);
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

export function planImport(actor: RequestActor, requestId: number, jobId: number, plan: ImportFilePlan, attemptId?: number): ImportFile {
  return transaction((db) => {
    assertImportLease(db, jobId, attemptId);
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

export function markImportPublished(actor: RequestActor, requestId: number, jobId: number, fileId: number, attemptId?: number): ImportFile {
  return transaction((db) => {
    assertImportLease(db, jobId, attemptId);
    const file = importJob(db, actor, requestId, jobId).files.find(({ id }) => id === fileId);
    if (!file) throw new NativeError(404, "not_found", "Import file not found in this job.");
    if (file.state !== "planned") return file;
    db.prepare("UPDATE import_files SET state = 'published' WHERE id = ?").run(fileId);
    importEvent(db, actor, fileId, "published");
    return { ...file, state: "published" };
  });
}

export function confirmImportedFile(actor: RequestActor, requestId: number, jobId: number, fileId: number, scopeComplete: boolean, attemptId?: number) {
  return transaction((db) => {
    assertImportLease(db, jobId, attemptId);
    const job = importJob(db, actor, requestId, jobId);
    const file = job.files.find(({ id }) => id === fileId);
    if (!file || file.state === "planned") throw new NativeError(409, "conflict", "Publish the import before verifying it in Plex.");
    if (file.state !== "verified") {
      db.prepare("UPDATE import_files SET state = 'verified' WHERE id = ?").run(fileId);
      importEvent(db, actor, fileId, "verified");
    }
    const canComplete = scopeComplete && job.files.every((other) => other.id === fileId || other.state === "verified");
    if (canComplete) updateVerifiedJob(db, actor, jobId);
    return { fileId, state: "verified" as const, jobAvailable: canComplete || job.state === "available" };
  });
}


function updateVerifiedJob(db: DatabaseSync, actor: RequestActor, jobId: number) {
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

export function confirmVerifiedJob(actor: RequestActor, claim: FulfillmentClaim) {
  return transaction((db) => {
    assertImportLease(db, claim.jobId, claim.attemptId);
    const job = importJob(db, actor, claim.requestId, claim.jobId);
    if (job.files.some((file) => file.state !== "verified")) return false;
    updateVerifiedJob(db, actor, job.id);
    return true;
  });
}

function assertImportLease(db: DatabaseSync, jobId: number, attemptId?: number) {
  const work = db.prepare("SELECT attemptId FROM fulfillment_work WHERE jobId = ? AND leaseUntil > ?").get(jobId, Date.now());
  if ((work?.attemptId ?? undefined) !== attemptId) {
    throw new NativeError(409, "conflict", "The import is reserved for another fulfillment attempt.");
  }
}

export function claimFulfillment(actor: RequestActor, scopes: FulfillmentScope[], now: number, duration: number): FulfillmentClaim | null {
  requireImportOwner(actor);
  if (!scopes.length) return null;
  return transaction((db) => {
    const configured = scopes.map(() => "(j.type = ? AND j.is4k = ?)").join(" OR ");
    const upgradeScopes = scopes.filter(({ upgrades }) => upgrades);
    const upgrading = upgradeScopes.map(() => "(j.type = ? AND j.is4k = ?)").join(" OR ") || "0";
    const row = db.prepare(`
      SELECT j.id AS jobId, j.type, j.is4k, j.attempt AS jobRevision, w.attemptId AS previous,
        j.state = 'available' AS available,
        (j.state = 'available' AND w.attemptId IS NOT NULL AND (
          NOT EXISTS (SELECT 1 FROM fulfillment_attempts a WHERE a.jobId = j.id AND a.state = 'succeeded')
          OR EXISTS (SELECT 1 FROM fulfillment_upgrades u WHERE u.jobId = j.id AND u.state = 'verified' AND u.finishedAttempt = w.attemptId)
        )) AS recoveredCompletion,
        CASE WHEN w.jobRevision = j.attempt THEN w.failures ELSE 0 END AS failures,
        (SELECT MIN(r.id) FROM request_jobs x JOIN requests r ON r.id = x.requestId
         WHERE x.jobId = j.id AND r.state IN ('approved', 'available')) AS requestId
      FROM jobs j LEFT JOIN fulfillment_work w ON w.jobId = j.id
      WHERE j.server = ? AND (${configured})
        AND (j.state = 'queued' OR (j.state = 'available' AND (
          w.attemptId IS NOT NULL
          OR EXISTS (SELECT 1 FROM fulfillment_upgrades u WHERE u.jobId = j.id AND u.state IN ('planned', 'published'))
          OR ((${upgrading}) AND EXISTS (SELECT 1 FROM fulfillment_inputs b JOIN import_files f USING (jobId, episode)
            WHERE b.jobId = j.id AND f.state = 'verified' AND f.source = b.stagedSource))
        )))
        AND (w.leaseUntil IS NULL OR w.leaseUntil <= ?)
        AND (w.nextAt IS NULL OR w.nextAt <= ? OR w.jobRevision != j.attempt)
        AND EXISTS (
          SELECT 1 FROM request_jobs x JOIN requests r ON r.id = x.requestId
          WHERE x.jobId = j.id AND r.state IN ('approved', 'available')
        )
        AND NOT EXISTS (
          SELECT 1 FROM import_files f LEFT JOIN fulfillment_inputs b
            ON b.jobId = f.jobId AND b.episode = f.episode AND b.stagedSource = f.source
          WHERE f.jobId = j.id AND b.jobId IS NULL
        )
      ORDER BY COALESCE(w.nextAt, 0), j.id LIMIT 1
    `).get(actor.serverMachineId, ...scopes.flatMap((scope) => [scope.type, Number(scope.is4k)]),
      ...upgradeScopes.flatMap((scope) => [scope.type, Number(scope.is4k)]), now, now) as
      { jobId: number; type: RequestTarget["type"]; is4k: number; jobRevision: number; previous: number | null; requestId: number; failures: number; available: number; recoveredCompletion: number } | undefined;
    if (!row) return null;
    if (row.previous !== null) db.prepare("UPDATE fulfillment_attempts SET state = 'expired', finishedAt = ? WHERE id = ? AND state = 'leased'").run(now, row.previous);
    const attemptId = Number(db.prepare("INSERT INTO fulfillment_attempts (jobId, state, createdAt) VALUES (?, 'leased', ?)").run(row.jobId, now).lastInsertRowid);
    db.prepare(`
      INSERT INTO fulfillment_work (jobId, jobRevision, attemptId, leaseUntil, nextAt, failures)
      VALUES (?, ?, ?, ?, ?, ?)
      ON CONFLICT (jobId) DO UPDATE SET jobRevision = excluded.jobRevision, attemptId = excluded.attemptId,
        leaseUntil = excluded.leaseUntil, nextAt = excluded.nextAt, failures = excluded.failures
    `).run(row.jobId, row.jobRevision, attemptId, now + duration, now, row.failures);
    return { jobId: row.jobId, type: row.type, is4k: row.is4k === 1, requestId: row.requestId, attemptId,
      failures: row.failures, available: row.available === 1, recoveredCompletion: row.recoveredCompletion === 1 };
  });
}

function activeFulfillment(db: DatabaseSync, actor: RequestActor, claim: FulfillmentClaim, now: number): boolean {
  requireImportOwner(actor);
  return Boolean(db.prepare(`
    SELECT 1 FROM fulfillment_work w JOIN jobs j ON j.id = w.jobId
    JOIN request_jobs x ON x.jobId = j.id JOIN requests r ON r.id = x.requestId
    WHERE w.jobId = ? AND w.attemptId = ? AND w.leaseUntil > ? AND j.server = ?
      AND x.requestId = ? AND j.state IN ('queued', 'available') AND r.state IN ('approved', 'available')
  `).get(claim.jobId, claim.attemptId, now, actor.serverMachineId, claim.requestId));
}

export function assertFulfillment(actor: RequestActor, claim: FulfillmentClaim, now: number): void {
  if (!withQueue((db) => activeFulfillment(db, actor, claim, now))) {
    throw new NativeError(409, "conflict", "This fulfillment lease is no longer active.");
  }
}

export function renewFulfillment(actor: RequestActor, claim: FulfillmentClaim, now: number, duration: number): void {
  transaction((db) => {
    if (activeFulfillment(db, actor, claim, now)) {
      db.prepare("UPDATE fulfillment_work SET leaseUntil = ? WHERE jobId = ? AND attemptId = ?").run(now + duration, claim.jobId, claim.attemptId);
    }
  });
}

export function bindFulfillmentPolicy(actor: RequestActor, claim: FulfillmentClaim, now: number, policy: FulfillmentPolicy): FulfillmentPolicy {
  return transaction((db) => {
    if (!activeFulfillment(db, actor, claim, now)) throw new NativeError(409, "conflict", "This fulfillment lease is no longer active.");
    const old = db.prepare("SELECT policy FROM fulfillment_policies WHERE jobId = ?").get(claim.jobId);
    if (old) return JSON.parse(String(old.policy)) as FulfillmentPolicy;
    db.prepare("INSERT INTO fulfillment_policies (jobId, policy) VALUES (?, ?)").run(claim.jobId, JSON.stringify(policy));
    return policy;
  });
}

export function fulfillmentInputs(actor: RequestActor, claim: FulfillmentClaim, now: number): FulfillmentBinding[] {
  return withQueue((db) => {
    if (!activeFulfillment(db, actor, claim, now)) throw new NativeError(409, "conflict", "This fulfillment lease is no longer active.");
    const rows = db.prepare("SELECT binding FROM fulfillment_inputs WHERE jobId = ?").all(claim.jobId);
    return rows.map((row) => JSON.parse(String(row.binding)) as FulfillmentBinding);
  });
}

export function bindFulfillmentInput(actor: RequestActor, claim: FulfillmentClaim, now: number, binding: FulfillmentBinding): FulfillmentBinding {
  return transaction((db) => {
    if (!activeFulfillment(db, actor, claim, now)) throw new NativeError(409, "conflict", "This fulfillment lease is no longer active.");
    const old = db.prepare("SELECT binding FROM fulfillment_inputs WHERE jobId = ? AND episode = ?").get(claim.jobId, binding.episode);
    if (old) return JSON.parse(String(old.binding)) as FulfillmentBinding;
    db.prepare("INSERT INTO fulfillment_inputs (jobId, episode, stagedSource, binding) VALUES (?, ?, ?, ?)")
      .run(claim.jobId, binding.episode, binding.stagedSource, JSON.stringify(binding));
    return binding;
  });
}

export function finishFulfillment(
  actor: RequestActor, claim: FulfillmentClaim, outcome: "waiting" | "retry" | "succeeded" | "failed", now: number, nextAt: number,
): boolean {
  return transaction((db) => {
    if (!activeFulfillment(db, actor, claim, now)) return false;
    const failures = outcome === "retry" || outcome === "failed" ? claim.failures + 1 : 0;
    db.prepare("UPDATE fulfillment_attempts SET state = ?, finishedAt = ? WHERE id = ?").run(outcome, now, claim.attemptId);
    db.prepare("UPDATE fulfillment_work SET attemptId = NULL, leaseUntil = 0, nextAt = ?, failures = ? WHERE jobId = ?")
      .run(nextAt, failures, claim.jobId);
    if (outcome === "failed" && !claim.available) {
      const jobUpdate = db.prepare("UPDATE jobs SET state = 'failed' WHERE id = ? AND state = 'queued'").run(claim.jobId);
      if (!jobUpdate.changes) return true;
      const rows = db.prepare(`
        SELECT r.id FROM requests r JOIN request_jobs x ON x.requestId = r.id
        WHERE x.jobId = ? AND r.state = 'approved'
      `).all(claim.jobId) as Array<{ id: number }>;
      const update = db.prepare("UPDATE requests SET state = 'failed' WHERE id = ?");
      for (const { id } of rows) {
        update.run(id);
        appendTransition(db, id, actor, "failed", now);
      }
    }
    return true;
  });
}


export function pendingFulfillmentOutcomes(actor: RequestActor): Array<{ id: number; result: "succeeded" | "failed" }> {
  requireImportOwner(actor);
  return withQueue((db) => db.prepare(`
    SELECT a.id, a.state AS result FROM fulfillment_attempts a JOIN jobs j ON a.jobId = j.id
    WHERE j.server = ? AND a.state IN ('succeeded', 'failed') AND a.reportedAt IS NULL ORDER BY a.id LIMIT 50
  `).all(actor.serverMachineId) as Array<{ id: number; result: "succeeded" | "failed" }>);
}

export function markFulfillmentReported(actor: RequestActor, id: number, now: number): void {
  requireImportOwner(actor);
  transaction((db) => {
    db.prepare(`
      UPDATE fulfillment_attempts SET reportedAt = ? WHERE id = ? AND reportedAt IS NULL
        AND state IN ('succeeded', 'failed') AND jobId IN (SELECT id FROM jobs WHERE server = ?)
    `).run(now, id, actor.serverMachineId);
  });
}


interface SeriesMonitoringClaim {
  requestId: number;
  tmdbId: number;
  claimedAt: number;
}

const SERIES_RECHECK_MS = 6 * 60 * 60_000;
const SERIES_LEASE_MS = 10 * 60_000;

export function claimSeriesMonitoring(actor: RequestActor, variants: boolean[], now: number): SeriesMonitoringClaim | null {
  requireImportOwner(actor);
  if (!variants.length) return null;
  return transaction((db) => {
    const row = db.prepare(`
      SELECT r.id, r.tmdbId FROM requests r LEFT JOIN series_checks c ON c.requestId = r.id
      WHERE r.server = ? AND r.type = 'tv' AND r.allSeasons = 1
        AND r.is4k IN (${variants.map(() => "?").join(",")})
        AND r.state IN ('approved', 'available') AND COALESCE(c.nextAt, 0) <= ?
      ORDER BY COALESCE(c.nextAt, 0), r.id LIMIT 1
    `).get(actor.serverMachineId, ...variants.map(Number), now) as { id: number; tmdbId: number } | undefined;
    if (!row) return null;
    db.prepare(`
      INSERT INTO series_checks (requestId, claimedAt, nextAt) VALUES (?, ?, ?)
      ON CONFLICT (requestId) DO UPDATE SET claimedAt = excluded.claimedAt, nextAt = excluded.nextAt
    `).run(row.id, now, now + SERIES_LEASE_MS);
    return { requestId: row.id, tmdbId: row.tmdbId, claimedAt: now };
  });
}

export function finishSeriesMonitoring(actor: RequestActor, claim: SeriesMonitoringClaim, releasedSeasons: number[]): boolean {
  requireImportOwner(actor);
  return transaction((db) => {
    const row = db.prepare(`
      SELECT r.*, c.seen FROM requests r JOIN series_checks c ON c.requestId = r.id
      WHERE r.id = ? AND r.server = ? AND r.type = 'tv' AND r.tmdbId = ? AND r.allSeasons = 1
        AND r.state IN ('approved', 'available') AND c.claimedAt = ?
    `).get(claim.requestId, actor.serverMachineId, claim.tmdbId, claim.claimedAt) as (RequestRow & { seen: string | null }) | undefined;
    if (!row) return false;
    const known = new Set(row.seen === null ? releasedSeasons : JSON.parse(row.seen) as number[]);
    const requested = new Set(JSON.parse(row.seasons) as number[]);
    const newSeasons = releasedSeasons.filter((season) => !known.has(season) && !requested.has(season));
    let changed = false;
    let queued = false;
    const job = db.prepare(`
      INSERT INTO jobs (server, type, tmdbId, is4k, season) VALUES (?, 'tv', ?, ?, ?)
      ON CONFLICT (server, type, tmdbId, is4k, season) DO UPDATE SET
        state = CASE WHEN jobs.state = 'cancelled' THEN 'queued' ELSE jobs.state END,
        attempt = jobs.attempt + (jobs.state = 'cancelled')
      RETURNING id, state
    `);
    const link = db.prepare("INSERT INTO request_jobs (requestId, jobId) VALUES (?, ?) ON CONFLICT DO NOTHING");
    for (const season of newSeasons) {
      const existing = job.get(actor.serverMachineId, row.tmdbId, row.is4k, season) as { id: number; state: string };
      link.run(row.id, existing.id);
      requested.add(season);
      changed = true;
      queued ||= existing.state !== "available";
    }
    if (changed) {
      const state = row.state === "available" && queued ? "approved" : row.state;
      db.prepare("UPDATE requests SET seasons = ?, state = ? WHERE id = ?")
        .run(JSON.stringify([...requested].sort((a, b) => a - b)), state, row.id);
      if (state !== row.state) appendTransition(db, row.id, actor, state, claim.claimedAt);
    }
    db.prepare("UPDATE series_checks SET seen = ?, claimedAt = NULL, nextAt = ? WHERE requestId = ?")
      .run(JSON.stringify([...new Set([...known, ...releasedSeasons])].sort((a, b) => a - b)), claim.claimedAt + SERIES_RECHECK_MS, row.id);
    return true;
  });
}


interface UpgradeRow {
  id: number;
  state: FulfillmentUpgrade["state"];
  startedAt: number;
  plan: string;
}

function upgradeRecord(row: UpgradeRow): FulfillmentUpgrade {
  return { ...JSON.parse(row.plan) as FulfillmentUpgradePlan, id: row.id, state: row.state, startedAt: row.startedAt };
}

export function fulfillmentUpgrades(actor: RequestActor, claim: FulfillmentClaim, now: number): FulfillmentUpgrade[] {
  return withQueue((db) => {
    if (!activeFulfillment(db, actor, claim, now)) throw new NativeError(409, "conflict", "This fulfillment lease is no longer active.");
    return (db.prepare("SELECT id, state, startedAt, plan FROM fulfillment_upgrades WHERE jobId = ? ORDER BY id DESC")
      .all(claim.jobId) as unknown as UpgradeRow[]).map(upgradeRecord);
  });
}

export function planFulfillmentUpgrade(actor: RequestActor, claim: FulfillmentClaim, now: number, plan: FulfillmentUpgradePlan): FulfillmentUpgrade {
  return transaction((db) => {
    if (!claim.available || !activeFulfillment(db, actor, claim, now)) throw new NativeError(409, "conflict", "This upgrade lease is no longer active.");
    const input = db.prepare(`
      SELECT f.id, f.digest FROM import_files f JOIN fulfillment_inputs b USING (jobId, episode)
      WHERE f.id = ? AND f.jobId = ? AND f.episode = ? AND f.state = 'verified' AND f.source = b.stagedSource
    `).get(plan.previous.id, claim.jobId, plan.binding.episode);
    if (!input || input.digest !== plan.previous.digest) throw new NativeError(409, "conflict", "The verified import changed before the upgrade was planned.");
    const state = plan.previous.size === plan.replacement.size ? "skipped" : "planned";
    const id = Number(db.prepare(`
      INSERT INTO fulfillment_upgrades (jobId, episode, candidate, state, startedAt, plan)
      VALUES (?, ?, ?, ?, ?, ?)
    `).run(claim.jobId, plan.binding.episode, plan.binding.candidate.id, state, now, JSON.stringify(plan)).lastInsertRowid);
    db.prepare("INSERT INTO fulfillment_upgrade_events (upgradeId, state, createdAt) VALUES (?, ?, ?)").run(id, state, now);
    return { ...plan, id, state, startedAt: now };
  });
}

export function advanceFulfillmentUpgrade(
  actor: RequestActor, claim: FulfillmentClaim, now: number, id: number,
  next: "published" | "verified" | "reverted",
): boolean {
  return transaction((db) => {
    if (!claim.available || !activeFulfillment(db, actor, claim, now)) {
      throw new NativeError(409, "conflict", "This upgrade lease is no longer active.");
    }
    const row = db.prepare("SELECT id, state, startedAt, plan FROM fulfillment_upgrades WHERE id = ? AND jobId = ?")
      .get(id, claim.jobId) as unknown as UpgradeRow | undefined;
    if (!row) throw new NativeError(404, "not_found", "The recorded upgrade is unavailable.");
    if (row.state === next) return true;
    if ((row.state !== "planned" && row.state !== "published") || (next === "verified" && row.state !== "published")) return false;
    const upgrade = upgradeRecord(row);
    if (next === "verified") {
      const file = db.prepare(`
        UPDATE import_files SET source = ?, size = ?, digest = ?
        WHERE id = ? AND jobId = ? AND digest = ? AND state = 'verified'
      `).run(upgrade.binding.stagedSource, upgrade.replacement.size, upgrade.replacement.digest,
        upgrade.previous.id, claim.jobId, upgrade.previous.digest);
      if (!file.changes) throw new NativeError(409, "conflict", "The original import record changed during the upgrade.");
      db.prepare("UPDATE fulfillment_inputs SET stagedSource = ?, binding = ? WHERE jobId = ? AND episode = ?")
        .run(upgrade.binding.stagedSource, JSON.stringify(upgrade.binding), claim.jobId, upgrade.binding.episode);
    }
    db.prepare("UPDATE fulfillment_upgrades SET state = ?, finishedAttempt = ? WHERE id = ?")
      .run(next, next === "published" ? null : claim.attemptId, id);
    db.prepare("INSERT INTO fulfillment_upgrade_events (upgradeId, state, createdAt) VALUES (?, ?, ?)").run(id, next, now);
    return true;
  });
}
