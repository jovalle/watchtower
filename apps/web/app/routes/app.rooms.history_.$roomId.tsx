import { useMemo, useState } from "react";
import type { ActionFunctionArgs, LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json, redirect } from "@remix-run/node";
import { Form, Link, useLoaderData, useNavigation } from "@remix-run/react";
import { ArrowLeft, Check, Copy, Film, Trash2, Users } from "lucide-react";
import { Container, PageHeader } from "~/components/layout";
import { ReactionAvatars, reactionSendersFor } from "~/components/rooms/SenderAvatar";
import { buttonStyles } from "~/components/ui/Button";
import { requireUser } from "~/lib/auth/user.server";
import { isServerOwner } from "~/lib/auth/session.server";
import {
  canDeleteArchivedRoom,
  deleteArchivedRoom,
  getArchivedRoom,
} from "~/lib/rooms/history.server";
import { CHAT_ACCENT_COLORS, formatPlaybackTimestamp, type ReactionSender } from "~/lib/rooms/protocol";

export const meta: MetaFunction<typeof loader> = ({ data }) => {
  const title = data?.room.titles[0]?.title;
  return [
    {
      title: title
        ? `${title} — Watch Together History | Watchtower`
        : "Watch Together History | Watchtower",
    },
  ];
};

export async function loader({ request, params }: LoaderFunctionArgs) {
  const user = await requireUser(request);
  const owner = await isServerOwner(request);
  const roomId = params.roomId ?? "";
  const result = await getArchivedRoom(roomId, String(user.id), owner);
  if (!result.ok) {
    throw new Response(
      result.status === 403
        ? "You do not have access to this archived showing."
        : "Archived showing not found.",
      { status: result.status }
    );
  }
  return json({
    room: result.room,
    canDelete: canDeleteArchivedRoom(result.room, String(user.id), owner),
  });
}

export async function action({ request, params }: ActionFunctionArgs) {
  const user = await requireUser(request);
  const owner = await isServerOwner(request);
  const roomId = params.roomId ?? "";
  const result = await deleteArchivedRoom(roomId, String(user.id), owner);
  if (!result.ok) {
    throw new Response("Unable to delete archive.", { status: result.status });
  }
  return redirect("/app/rooms/history");
}

export default function WatchTogetherHistoryDetailPage() {
  const { room, canDelete } = useLoaderData<typeof loader>();
  const navigation = useNavigation();
  const [copied, setCopied] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const participants = useMemo(() => {
    const byId = new Map<string, ReactionSender>();
    for (const { senderId, displayName, avatarUrl } of room.participants) {
      byId.set(senderId, { displayName, avatarUrl, accentColor: CHAT_ACCENT_COLORS[0] });
    }
    for (const { sender } of room.messages) byId.set(sender.senderId, sender);
    return byId;
  }, [room]);

  const leadTitle = room.titles[0]?.title ?? "Watch Together Session";

  const copyTranscript = async () => {
    const lines = room.messages
      .filter((m) => !m.deleted)
      .map((m) => {
        const ts = formatPlaybackTimestamp(m.mediaPositionMs);
        const prefix = ts ? `[${ts}] ` : "";
        return m.kind === "system"
          ? `${prefix}— ${m.body}`
          : `${prefix}${m.sender.displayName}: ${m.body}`;
      });
    try {
      await navigator.clipboard.writeText(lines.join("\n"));
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      /* clipboard unavailable */
    }
  };

  return (
    <Container size="wide" className="pb-16 pt-8">
      <div className="mb-4">
        <Link
          to="/app/rooms/history"
          className={buttonStyles({ variant: "ghost", size: "sm", className: "gap-1.5 !px-2" })}
        >
          <ArrowLeft className="h-4 w-4" />
          Back to History
        </Link>
      </div>

      <PageHeader
        title={leadTitle}
        description={`Hosted by ${room.hostName} · ${new Date(room.startedAtMs).toLocaleString()}`}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            {room.privateShowingId && (
              <Link
                to={`/private/${encodeURIComponent(room.privateShowingId)}`}
                className={buttonStyles({ variant: "secondary", size: "sm" })}
              >
                Open Private Cinema Showing
              </Link>
            )}
            <button
              type="button"
              onClick={copyTranscript}
              className={buttonStyles({ variant: "secondary", size: "sm", className: "gap-1.5" })}
            >
              {copied ? <Check className="h-4 w-4 text-emerald-400" /> : <Copy className="h-4 w-4" />}
              {copied ? "Copied transcript" : "Copy Transcript"}
            </button>
            {canDelete &&
              (confirmDelete ? (
                <Form method="post" className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setConfirmDelete(false)}
                    className={buttonStyles({ variant: "secondary", size: "sm" })}
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    disabled={navigation.state !== "idle"}
                    className={buttonStyles({
                      variant: "ghost",
                      size: "sm",
                      className: "!bg-red-600 text-white hover:!bg-red-700",
                    })}
                  >
                    Confirm Delete
                  </button>
                </Form>
              ) : (
                <button
                  type="button"
                  onClick={() => setConfirmDelete(true)}
                  className={buttonStyles({ variant: "secondary", size: "sm", className: "gap-1.5" })}
                >
                  <Trash2 className="h-4 w-4" />
                  Delete Archive
                </button>
              ))}
          </div>
        }
      />

      <div className="grid gap-6 lg:grid-cols-[280px,1fr]">
        {/* Showing Metadata */}
        <aside className="space-y-4">
          <div className="rounded-xl border border-border-subtle bg-background-secondary p-4">
            <h2 className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-foreground-muted">
              <Film className="h-3.5 w-3.5" />
              Titles Watched ({room.titles.length})
            </h2>
            <ul className="mt-3 space-y-2.5">
              {room.titles.map((title, idx) => (
                <li key={`${title.ratingKey}-${idx}`} className="flex items-center gap-3">
                  {title.posterUrl ? (
                    <img
                      src={title.posterUrl}
                      alt=""
                      className="h-12 w-8 shrink-0 rounded object-cover"
                    />
                  ) : (
                    <div className="h-12 w-8 shrink-0 rounded bg-background-elevated" />
                  )}
                  <div className="min-w-0">
                    <p className="truncate text-sm font-medium text-foreground-primary">
                      {title.title}
                    </p>
                    {title.subtitle && (
                      <p className="truncate text-xs text-foreground-muted">
                        {title.subtitle}
                      </p>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          </div>

          <div className="rounded-xl border border-border-subtle bg-background-secondary p-4">
            <h2 className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-foreground-muted">
              <Users className="h-3.5 w-3.5" />
              Participants ({room.participants.length})
            </h2>
            <ul className="mt-3 space-y-1.5 text-sm text-foreground-secondary">
              {room.participants.map((p) => (
                <li key={p.senderId} className="flex items-center justify-between gap-2">
                  <span className="truncate">{p.displayName}</span>
                  <span className="text-xs text-foreground-muted">
                    {p.kind === "guest" ? "Guest" : "Plex"}
                  </span>
                </li>
              ))}
            </ul>
          </div>
        </aside>

        {/* Archived Transcript */}
        <section
          aria-label="Archived Chat Transcript"
          className="rounded-xl border border-border-subtle bg-background-secondary p-4 sm:p-5"
        >
          <h2 className="mb-4 text-sm font-semibold text-foreground-primary">
            Chat Transcript ({room.messageCount}{" "}
            {room.messageCount === 1 ? "Message" : "Messages"})
          </h2>
          {room.messages.filter((m) => !m.deleted).length === 0 ? (
            <p className="py-8 text-center text-sm text-foreground-muted">
              No chat messages were sent during this showing.
            </p>
          ) : (
            <div className="space-y-3">
              {room.messages
                .filter((m) => !m.deleted)
                .map((message) => {
                  const ts = formatPlaybackTimestamp(message.mediaPositionMs);
                  if (message.kind === "system") {
                    return (
                      <div key={message.id} className="flex items-center gap-2 py-1">
                        <div className="h-px flex-1 bg-border-subtle" />
                        <span className="text-xs text-foreground-muted">
                          {message.body}
                          {ts ? ` · ${ts}` : ""}
                        </span>
                        <div className="h-px flex-1 bg-border-subtle" />
                      </div>
                    );
                  }
                  const reactions = Object.entries(message.reactions).filter(
                    ([, list]) => list.length > 0
                  );
                  return (
                    <div key={message.id} className="space-y-0.5 rounded-lg bg-white/[0.03] px-3 py-2">
                      <div className="flex flex-wrap items-baseline gap-2">
                        <span
                          className="text-xs font-semibold"
                          style={{ color: message.sender.accentColor }}
                        >
                          {message.sender.displayName}
                        </span>
                        {ts && (
                          <span className="rounded bg-white/10 px-1.5 py-0.5 font-mono text-[10px] text-foreground-muted">
                            {ts}
                          </span>
                        )}
                        <span className="text-[11px] text-foreground-muted">
                          {new Date(message.createdAtMs).toLocaleTimeString([], {
                            hour: "numeric",
                            minute: "2-digit",
                          })}
                        </span>
                      </div>
                      <p className="whitespace-pre-wrap break-words text-sm text-foreground-primary">
                        {message.body}
                      </p>
                      {reactions.length > 0 && (
                        <div className="flex flex-wrap gap-1 pt-1">
                          {reactions.map(([emoji, senderIds]) => {
                            const senders = reactionSendersFor(senderIds, message.reactionSenders, participants);
                            return (
                              <span
                                key={emoji}
                                className="inline-flex max-w-full items-center gap-1 rounded-full bg-white/10 px-2 py-0.5 text-xs text-foreground-secondary"
                              >
                                <span>{emoji}</span>
                                <ReactionAvatars senders={senders} />
                                <span>{senderIds.length}</span>
                                <span className="sr-only">Reacted by {senders.map((sender) => sender.displayName).join(", ")}</span>
                              </span>
                            );
                          })}
                        </div>
                      )}
                    </div>
                  );
                })}
            </div>
          )}
        </section>
      </div>
    </Container>
  );
}
