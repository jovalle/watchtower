import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { requestInbox } from "~/lib/integrations/notifications.server";
import { imageUrl, nativePlexClient } from "~/lib/native/catalog.server";
import type { NotificationItem, NotificationsResponse } from "~/lib/native/contract";
import { NativeError, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";

function parseHref(href: string): { type: "movie" | "show" | null; tmdbId: number | null } {
  const match = /^\/app\/media\/(movie|show)\/tmdb-(\d+)$/.exec(href);
  if (!match) return { type: null, tmdbId: null };
  const tmdbId = Number(match[2]);
  return Number.isSafeInteger(tmdbId) && tmdbId > 0 ? { type: match[1] as "movie" | "show", tmdbId } : { type: null, tmdbId: null };
}

async function formatNotifications(
  plexUserId: number,
  principal: Awaited<ReturnType<typeof requireNativePrincipal>>,
  markRead?: string,
): Promise<NotificationsResponse> {
  const inbox = await requestInbox(plexUserId, markRead, { backfillArtwork: markRead === undefined, serverMachineId: principal.serverMachineId });
  const plex = nativePlexClient(principal);
  const parsed = inbox.notifications.map((notice) => ({ notice, target: parseHref(notice.href) }));
  const availableTargets = new Map<string, { type: "movie" | "show"; tmdbId: number }>();
  for (const { notice, target } of parsed) {
    if (target.type && target.tmdbId && /available/i.test(notice.state)) {
      availableTargets.set(`${target.type}:${target.tmdbId}`, { type: target.type, tmdbId: target.tmdbId });
    }
  }
  const ratingKeys = new Map<string, string>();
  await Promise.all(
    [...availableTargets.values()].slice(0, 20).map(async ({ type, tmdbId }) => {
      const result = await plex.findByTmdbId(type, tmdbId).catch(() => null);
      const key = result && result.success ? result.data[0]?.ratingKey : undefined;
      if (key) ratingKeys.set(`${type}:${tmdbId}`, key);
    }),
  );
  const rawItems: NotificationItem[] = parsed.map(({ notice, target }) => ({
    id: notice.id,
    title: notice.title,
    state: notice.state.replace(/^4K\s*·\s*/, "4K "),
    type: target.type,
    tmdbId: target.tmdbId,
    ratingKey: target.type && target.tmdbId ? ratingKeys.get(`${target.type}:${target.tmdbId}`) ?? null : null,
    posterUrl: imageUrl(notice.posterUrl ?? undefined, 200, 300),
    createdAtMs: notice.createdAt,
    read: notice.read,
  }));
  // Deduplicate by media identity, keeping only the latest notification state per title.
  const sorted = [...rawItems].sort((a, b) => b.createdAtMs - a.createdAtMs);
  const seen = new Set<string>();
  const items: NotificationItem[] = [];
  for (const item of sorted) {
    if (nativeRequestsEnabled()) { items.push(item); continue; }
    const dedupKey = item.ratingKey
      ? `rk:${item.ratingKey}`
      : item.type && item.tmdbId
        ? `tmdb:${item.type}:${item.tmdbId}`
        : `title:${item.title.trim().toLowerCase()}`;
    if (seen.has(dedupKey)) continue;
    seen.add(dedupKey);
    items.push(item);
  }
  return {
    items,
    unreadCount: items.filter((item) => !item.read).length,
    error: inbox.error,
  };
}

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    const result = await formatNotifications(Number(principal.userId), principal);
    await recheckPrincipal(principal);
    return nativeJson(result, requestId);
  });
}

export async function action({ request }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "POST");
    const principal = await requireNativePrincipal(request);
    const body = await readJsonObject(request);
    const markRead = body.markRead;
    if (typeof markRead !== "string" || !markRead.trim()) {
      throw new NativeError(400, "invalid_request", "markRead must be a notification ID or 'all'.");
    }
    await recheckPrincipal(principal);
    const result = await formatNotifications(Number(principal.userId), principal, markRead.trim());
    return nativeJson(result, requestId);
  });
}
