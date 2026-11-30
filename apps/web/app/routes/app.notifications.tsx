import { json, type LoaderFunctionArgs } from "@remix-run/node";
import { Form, Link, useActionData, useLoaderData, useNavigation, useSearchParams } from "@remix-run/react";
import { Bell, Check, CheckCheck } from "lucide-react";
import { useEffect, useRef } from "react";
import { requireUser } from "~/lib/auth/user.server";
import { requireServerToken } from "~/lib/auth/session.server";
import { requestInbox } from "~/lib/integrations/notifications.server";
import { buildProxiedExternalImageUrl } from "~/lib/plex/images";
import { MediaPoster, MediaStatus, mediaLinkClass, mediaRowClass } from "~/components/seerr/media";
import { controlClass, ListFilter, SeerrError, SeerrPage } from "~/components/seerr/SeerrPage";
import { Button } from "~/components/ui/Button";

export { action } from "./api.notifications";
export const meta = () => [{ title: "Notifications | Watchtower" }];

export async function loader({ request }: LoaderFunctionArgs) {
  await requireServerToken(request);
  const user = await requireUser(request);
  const { notifications, error, limited } = await requestInbox(user.id, undefined, { backfillArtwork: true });
  return json(
    {
      notifications: notifications.map((item) => ({
        ...item,
        posterUrl: buildProxiedExternalImageUrl(item.posterUrl),
      })),
      error,
      limited,
      asOf: Date.now(),
    },
    { headers: { "Cache-Control": "private, no-store" } }
  );
}

const filters = ["all", "unread"];
const day = 24 * 60 * 60 * 1000;
const dateFormat = new Intl.DateTimeFormat("en", { dateStyle: "medium", timeZone: "UTC" });
const statusLabels: Record<string, string> = {
  Available: "Now Available",
  Approved: "Request Approved",
  Declined: "Request Declined",
  Failed: "Request Failed",
  "Partially available": "Partially Available",
  "Awaiting approval": "Awaiting Approval",
  "Cancelled or deleted": "Cancelled or Deleted",
  "Deleted from library": "Deleted from Library",
};

export default function Notifications() {
  const { notifications, error, limited, asOf } = useLoaderData<typeof loader>();
  const result = useActionData<{ error?: string }>();
  const navigation = useNavigation();
  const [params] = useSearchParams();
  const filter = params.get("filter") === "unread" ? "unread" : "all";
  const unread = notifications.filter((item) => !item.read);
  const visible = filter === "unread" ? unread : notifications;
  const groups = new Map<string, typeof notifications>();
  for (const item of [...visible].sort((left, right) => right.createdAt - left.createdAt)) {
    const age = asOf - item.createdAt;
    const label = age < day ? "Last 24 Hours" : age < 7 * day ? "Last 7 Days" : "Earlier";
    const group = groups.get(label);
    if (group) group.push(item);
    else groups.set(label, [item]);
  }

  const busy = navigation.state !== "idle";
  const markingRead = navigation.formData?.get("id");
  const focusAfterRead = useRef<HTMLElement[] | null>(null);
  const filterControls = useRef<HTMLDivElement>(null);
  const feed = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (markingRead && !focusAfterRead.current) {
      const links = Array.from(feed.current?.querySelectorAll<HTMLAnchorElement>("[data-notification-id]") ?? []);
      const index = links.findIndex((link) => link.dataset.notificationId === markingRead);
      focusAfterRead.current = index < 0 ? [] : [links[index], links[index + 1], links[index - 1]].filter(Boolean);
    }
    if (busy || !focusAfterRead.current) return;
    const target = focusAfterRead.current.find((link) => link.isConnected)
      ?? filterControls.current?.querySelector<HTMLElement>('[aria-current="page"]');
    focusAfterRead.current = null;
    const active = document.activeElement;
    if (active === document.body || (active instanceof HTMLButtonElement && active.disabled)) {
      target?.focus();
    }
  }, [busy, markingRead]);

  return (
    <SeerrPage title="Notifications" actions={
      <Form method="post" preventScrollReset>
        <Button variant="ghost" size="sm" name="id" value="all" disabled={busy || !unread.length} title="Mark All Read" aria-label="Mark All Read" className="gap-2 ring-1 ring-inset ring-border-emphasis">
          <CheckCheck aria-hidden="true" className="size-5" />
          <span className="hidden sm:inline">Mark All Read</span>
        </Button>
      </Form>
    }>
      <div ref={filterControls}>
        <ListFilter label="Notification Filters" value={filter} options={filters} counts={{ unread: unread.length }} />
      </div>
      <p role="status" className="sr-only">{markingRead ? "Marking as read…" : `${unread.length} unread`}</p>
      {error && <SeerrError error={error} />}
      {result?.error && <p role="alert" className="mb-6 break-words text-red-300">{result.error}</p>}
      {limited && <p className="mb-6 text-sm text-foreground-secondary">Showing updates from your 200 most recent requests. Older requests are available on the Requests page.</p>}

      {!error && !visible.length && (
        <div className="rounded-xl border border-border-subtle bg-background-secondary px-5 py-12 text-center">
          {notifications.length ? <CheckCheck aria-hidden="true" className="mx-auto mb-4 size-7 text-accent-primary" /> : <Bell aria-hidden="true" className="mx-auto mb-4 size-7 text-foreground-muted" />}
          <h2 className="text-lg font-semibold">{notifications.length ? "You’re All Caught Up" : "No Updates Yet"}</h2>
          <p className="mt-1 text-sm text-foreground-secondary">{notifications.length ? "You’ve read every notification." : "Updates on your movie and series requests will appear here."}</p>
          {!notifications.length && <Link to="/app/requests" className={`${controlClass} mt-5`}>View Requests</Link>}
        </div>
      )}

      <div ref={feed} className="space-y-7">
        {[...groups].map(([label, items]) => (
          <section key={label}>
            <h2 className="mb-2 text-sm font-semibold text-foreground-secondary">{label}</h2>
            <ul className="space-y-2">
              {items.map((item) => {
                const is4k = /^4K(?:\s*·\s*|\s+)/.test(item.state);
                const state = is4k ? item.state.replace(/^4K(?:\s*·\s*|\s+)/, "") : item.state;
                return (
                  <li key={item.id} className={`${mediaRowClass} flex items-center pr-2 sm:pr-3 ${item.read ? "bg-background-secondary" : "bg-background-elevated"}`}>
                    <Link to={item.href} data-notification-id={item.id} className={`${mediaLinkClass} flex-1`}>
                      <MediaPoster src={item.posterUrl} />
                      <div className="min-w-0">
                        <div className="flex items-start gap-2">
                          {!item.read && <><span aria-hidden="true" className="mt-[0.6rem] size-1.5 shrink-0 rounded-full bg-accent-primary" /><span className="sr-only">Unread</span></>}
                          <h3 id={`notice-${item.id}`} title={item.title} className="line-clamp-2 font-semibold [overflow-wrap:anywhere] group-hover:underline">{item.title}</h3>
                        </div>
                        <div className="mt-1.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-foreground-muted">
                          <MediaStatus state={state} label={statusLabels[state]} />
                          {is4k && <span className="font-medium">4K</span>}
                          <time dateTime={new Date(item.createdAt).toISOString()}>{dateFormat.format(item.createdAt)}</time>
                        </div>
                      </div>
                    </Link>
                    {!item.read && (
                      <Form method="post" preventScrollReset className="shrink-0">
                        <Button variant="ghost" size="sm" name="id" value={item.id} disabled={busy} title="Mark as Read" aria-label="Mark as Read" aria-describedby={`notice-${item.id}`}>
                          <Check aria-hidden="true" className="size-5" />
                        </Button>
                      </Form>
                    )}
                  </li>
                );
              })}
            </ul>
          </section>
        ))}
      </div>
    </SeerrPage>
  );
}
