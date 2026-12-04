import { mkdir, readFile, rename, writeFile, unlink } from "node:fs/promises";
import { join } from "node:path";
import { createHash, randomUUID } from "node:crypto";
import { env } from "~/lib/env.server";
import { getIntegrations } from "./storage.server";
import { seerrForUser, SeerrRequestError, type SeerrRequest } from "./seerr.server";
import { requestState } from "./request-state";
import { seerrPosterUrl } from "./artwork";
import { getServerConfig } from "~/lib/config/server-config.server";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { requestNotifications } from "~/lib/requests/store.server";

export interface RequestNotification {
  id: string;
  title: string;
  state: string;
  href: string;
  posterUrl?: string | null;
  createdAt: number;
  read: boolean;
}
interface Snapshot { states: string[]; title: string; href: string; }
interface Inbox {
  version: 1;
  initialized: boolean;
  checkedAt: number;
  error: string | null;
  limited: boolean;
  artworkCursor?: string;
  requests: Record<string, Snapshot>;
  notifications: RequestNotification[];
}
// ponytail: one app process owns DATA_PATH; use a transactional database before running multiple writers.
const locks = new Map<string, Promise<Inbox>>();
const artworkJobs = new Map<string, Promise<Inbox>>();

export async function requestInbox(
  plexId: number,
  markRead?: string,
  { backfillArtwork = false, serverMachineId }: { backfillArtwork?: boolean; serverMachineId?: string } = {},
): Promise<Pick<Inbox, "notifications" | "error" | "limited">> {
  if (!Number.isSafeInteger(plexId) || plexId < 1) throw new Error("Invalid user.");
  if (nativeRequestsEnabled()) {
    const server = serverMachineId ?? getServerConfig()?.machineIdentifier;
    if (!server) return { notifications: [], error: "The request server is unavailable.", limited: false };
    return requestNotifications({ serverMachineId: server, userId: String(plexId), isOwner: false }, markRead);
  }
  const config = await getIntegrations();
  const scope = createHash("sha256").update(config.seerr?.url ?? "unconfigured").digest("hex").slice(0, 16);
  const directory = join(env.DATA_PATH, "notifications");
  const file = join(directory, `${plexId}-${scope}.json`);
  let connection: ReturnType<typeof seerrForUser> | undefined;
  const getSeerr = () => (connection ??= seerrForUser(plexId));
  const save = (update: (inbox: Inbox) => void | Promise<void>) => updateInbox(directory, file, update);
  const inbox = await save(async (inbox) => {
    if (markRead !== undefined) {
      for (const notice of inbox.notifications) if (markRead === "all" || notice.id === markRead) notice.read = true;
    } else if (Date.now() - inbox.checkedAt >= 60000) {
      inbox.checkedAt = Date.now();
      try {
        const { client, userId } = await getSeerr();
        const first = await client.getRequests(userId, 1, "all");
        const pages = Math.min(first.pageInfo.pages, 10);
        const rest = await Promise.all(Array.from({ length: Math.max(0, pages - 1) }, (_, i) => client.getRequests(userId, i + 2, "all")));
        const items = [...first.results, ...rest.flatMap((page) => page.results)].filter((item) => item.requestedBy.id === userId);
        const observed = new Set(items.map((item) => String(item.id)));
        inbox.limited = first.pageInfo.pages > 10;
        const changes: Array<{ id: string; state: string; item?: SeerrRequest }> = items.map((item) => ({ id: String(item.id), state: `${item.is4k ? "4K " : ""}${requestState(item)}`, item }));
        // A missing page item is not proof of deletion: verify against the permission-scoped endpoint.
        if (!inbox.limited) {
          const missing = Object.keys(inbox.requests).filter((id) => !observed.has(id) && inbox.requests[id].states.at(-1) !== "Cancelled or deleted");
          const checked = await Promise.all(missing.slice(0, 20).map(async (id) => {
            try {
              const item = await client.getRequest(Number(id), userId);
              return item.requestedBy.id === userId ? { id, item, state: `${item.is4k ? "4K " : ""}${requestState(item)}` } : null;
            } catch (error) {
              if (error instanceof SeerrRequestError && error.status === 404) return { id, state: "Cancelled or deleted" };
              throw error;
            }
          }));
          changes.push(...checked.filter((item) => item !== null));
        }
        const updates = await Promise.all(changes.map(async ({ id, state, item }) => {
          const previous = inbox.requests[id];
          if (previous?.states.at(-1) === state) return null;
          const metadata = item && inbox.initialized ? await client.getTitle(item.media.mediaType, item.media.tmdbId, userId).catch(() => null) : null;
          const title = metadata?.title || metadata?.name || previous?.title || `Title #${item?.media.tmdbId}`;
          const href = item ? `/app/media/${item.media.mediaType === "tv" ? "show" : "movie"}/tmdb-${item.media.tmdbId}` : previous.href;
          return { id, state, title, href, posterUrl: metadata ? seerrPosterUrl(metadata.posterPath) : undefined };
        }));
        for (const update of updates) {
          if (!update) continue;
          const { id, state, title, href, posterUrl } = update;
          // Keep the existing storage shape, but deduplicate only unchanged observations.
          inbox.requests[id] = { states: [state], title, href };
          if (inbox.initialized) inbox.notifications.unshift({ id: randomUUID(), title, state, href, posterUrl, createdAt: Date.now(), read: false });
        }
        inbox.notifications = inbox.notifications.slice(0, 200);
        inbox.initialized = true;
        inbox.error = null;
      } catch {
        inbox.error = "Couldn't refresh requests. Check Seerr and your account access. Your saved notifications are still available.";
      }
    }
  });

  if (!backfillArtwork || inbox.error || inbox.notifications.every((notice) => notice.posterUrl)) return inbox;

  let job = artworkJobs.get(file);
  if (!job) {
    job = fillArtwork(inbox, getSeerr, save)
      .catch(() => inbox)
      .finally(() => { artworkJobs.delete(file); });
    artworkJobs.set(file, job);
  }

  // Allow quick lookups on first render and save slower results for the next visit.
  let timeout: ReturnType<typeof setTimeout> | undefined;
  try {
    return await Promise.race([job, new Promise<Inbox>((resolve) => { timeout = setTimeout(resolve, 500, inbox); })]);
  } finally {
    clearTimeout(timeout);
  }
}

async function fillArtwork(
  inbox: Inbox,
  getSeerr: () => ReturnType<typeof seerrForUser>,
  save: (update: (inbox: Inbox) => void) => Promise<Inbox>,
) {
  const artwork = new Map<string, string | null>();
  for (const { href, posterUrl } of inbox.notifications) {
    if (posterUrl || (posterUrl === null && !artwork.has(href))) artwork.set(href, posterUrl);
  }

  const missing = [...new Set(inbox.notifications.map(({ href }) => href).filter((href) => !artwork.has(href)))];
  const start = missing.indexOf(inbox.artworkCursor ?? "") + 1;
  // shortcut: up to 12 unique titles per visit, move to a background queue if the inbox grows.
  const batch = [...missing.slice(start), ...missing.slice(0, start)].slice(0, 12);
  if (!batch.length && !inbox.notifications.some(({ href, posterUrl }) => !posterUrl && posterUrl !== artwork.get(href))) return inbox;

  await Promise.all(batch.map(async (href) => {
    const match = /^\/app\/media\/(movie|show)\/tmdb-(\d+)$/.exec(href);
    const id = Number(match?.[2]);
    if (!match || !Number.isSafeInteger(id) || id < 1) {
      artwork.set(href, null);
      return;
    }
    try {
      const { client, userId } = await getSeerr();
      const title = await client.getTitle(match[1] === "show" ? "tv" : "movie", id, userId);
      artwork.set(href, seerrPosterUrl(title.posterPath));
    } catch (error) {
      if (error instanceof SeerrRequestError && error.status === 404) artwork.set(href, null);
    }
  }));

  return save((current) => {
    current.artworkCursor = batch.at(-1);
    for (const notice of current.notifications) {
      const posterUrl = artwork.get(notice.href);
      if (!notice.posterUrl && posterUrl !== undefined) notice.posterUrl = posterUrl;
    }
  });
}

async function updateInbox(directory: string, file: string, update: (inbox: Inbox) => void | Promise<void>) {
  const previous = locks.get(file) ?? Promise.resolve();
  const operation = previous.catch(() => {}).then(async () => {
    let inbox: Inbox;
    try {
      inbox = JSON.parse(await readFile(file, "utf8"));
      if (inbox.version !== 1 || !Array.isArray(inbox.notifications) || !inbox.requests) throw new Error("Invalid notification storage.");
    } catch (error) {
      if ((error as NodeJS.ErrnoException).code !== "ENOENT") throw error;
      inbox = { version: 1, initialized: false, checkedAt: 0, error: null, limited: false, requests: {}, notifications: [] };
    }
    await update(inbox);
    await mkdir(directory, { recursive: true });
    const temporary = `${file}.${randomUUID()}.tmp`;
    try {
      await writeFile(temporary, JSON.stringify(inbox), { mode: 0o600 });
      await rename(temporary, file);
    } finally {
      await unlink(temporary).catch((error: NodeJS.ErrnoException) => { if (error.code !== "ENOENT") throw error; });
    }
    return inbox;
  });
  locks.set(file, operation);
  try { return await operation; }
  finally { if (locks.get(file) === operation) locks.delete(file); }
}
