import { useEffect, useState } from "react";
import type { LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json } from "@remix-run/node";
import { Link, useLoaderData, useNavigate } from "@remix-run/react";
import {
  Check,
  Clock,
  Copy,
  Loader2,
  Play,
  Shield,
  UserPlus,
  Users,
  X,
} from "lucide-react";
import { Container, PageHeader } from "~/components/layout";
import { buttonStyles } from "~/components/ui/Button";
import { RoomEndAction } from "~/components/rooms/end";
import { ChatPanel } from "~/components/rooms/ChatPanel";
import { FloatingReactions } from "~/components/rooms/FloatingReactions";
import { QrCode } from "~/components/rooms/QrCode";
import { useWatchTogether } from "~/hooks/useWatchTogether";
import { listRoomFriends, type RoomFriendClient } from "~/lib/rooms/client";
import { getRoomCoordinator } from "~/lib/rooms/coordinator.server";
import { resolveRoomPrincipal } from "~/lib/rooms/principal.server";
import type { RoomEnvelope } from "~/lib/rooms/protocol";

export const meta: MetaFunction = () => [
  { title: "Watch Together Lobby | Watchtower" },
];

export async function loader({ request, params }: LoaderFunctionArgs) {
  const roomId = params.roomId;
  if (!roomId) throw new Response("Room not found", { status: 404 });
  const auth = await resolveRoomPrincipal(request);
  if (!auth.ok) throw new Response(auth.message, { status: 401 });

  const coordinator = getRoomCoordinator();
  const roomRes = coordinator.get(auth.principal, roomId);
  if (roomRes.status !== 200 || !roomRes.body || !("snapshot" in (roomRes.body as object))) {
    throw new Response("Watch Together room not found or has ended.", { status: 404 });
  }
  const envelope = roomRes.body as RoomEnvelope;
  const chatRes = coordinator.getRoomChatBootstrap(auth.principal, roomId);
  const nowPlaying =
    chatRes.status === 200 && chatRes.body && "nowPlaying" in chatRes.body
      ? chatRes.body.nowPlaying
      : null;

  const headers = new Headers({ "Cache-Control": "private, no-store" });
  if (auth.setCookie) headers.append("Set-Cookie", auth.setCookie);
  return json(
    {
      roomId,
      origin: new URL(request.url).origin,
      initialEnvelope: envelope,
      nowPlaying,
    },
    { headers }
  );
}

export default function WatchTogetherLobbyPage() {
  const { roomId, origin, initialEnvelope, nowPlaying } =
    useLoaderData<typeof loader>();
  const navigate = useNavigate();

  const wt = useWatchTogether({
    roomId,
    initialEnvelope,
    inLobby: true,
    onEnded: () => {
      navigate("/app", { replace: true });
    },
  });

  const [friends, setFriends] = useState<RoomFriendClient[]>([]);
  const [copiedLink, setCopiedLink] = useState(false);
  const [copiedChat, setCopiedChat] = useState(false);
  const [invitingUserId, setInvitingUserId] = useState<string | null>(null);
  const [localInvitedIds, setLocalInvitedIds] = useState<string[]>(
    () => initialEnvelope.snapshot.invitedUserIds ?? []
  );
  const [inviteFeedback, setInviteFeedback] = useState<{
    kind: "success" | "error";
    text: string;
  } | null>(null);
  const [busyAction, setBusyAction] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  const snapshot = wt.snapshot ?? initialEnvelope.snapshot;
  const invitation = wt.invitation;
  const shortCode = invitation?.shortCode ?? nowPlaying?.shortCode ?? null;
  const formattedCode = shortCode
    ? `${shortCode.slice(0, 3)}-${shortCode.slice(3)}`
    : null;

  const joinUrl = shortCode
    ? `${origin}/join/${shortCode}`
    : invitation?.secret
      ? `${origin}/join#i=${invitation.secret}`
      : null;
  const chatUrl = shortCode ? `${origin}/chat/${shortCode}` : null;

  useEffect(() => {
    if (!wt.isHost) return;
    void listRoomFriends()
      .then(setFriends)
      .catch(() => {
        /* non-fatal */
      });
  }, [wt.isHost]);

  const enterPlayer = () => {
    const autoplayParam = wt.isHost && snapshot.phase === "lobby" ? "&autoplay=1" : "";
    navigate(
      `/app/watch/${encodeURIComponent(snapshot.media.ratingKey)}?room=${encodeURIComponent(roomId)}${autoplayParam}`
    );
  };

  const copyText = async (value: string, target: "join" | "chat") => {
    try {
      await navigator.clipboard.writeText(value);
      if (target === "join") {
        setCopiedLink(true);
        setTimeout(() => setCopiedLink(false), 2000);
      } else {
        setCopiedChat(true);
        setTimeout(() => setCopiedChat(false), 2000);
      }
    } catch {
      /* clipboard unavailable */
    }
  };

  const runRoomAction = async (action: () => Promise<void>) => {
    if (busyAction) return;
    setBusyAction(true);
    setActionError(null);
    try {
      await action();
    } catch (error) {
      setActionError(error instanceof Error ? error.message : "Watch Together is temporarily unavailable.");
    } finally {
      setBusyAction(false);
    }
  };
  const handleLeave = () => runRoomAction(async () => {
    await wt.leaveRoom();
    navigate("/app", { replace: true });
  });
  const handleEnd = () => runRoomAction(async () => {
    if (await wt.endRoom()) navigate("/app", { replace: true });
  });
  const controlMode = snapshot.policy.controlMode ?? "host_only";

  const invitedSet = new Set([
    ...(snapshot.invitedUserIds ?? []),
    ...localInvitedIds,
  ]);

  const activeNames = new Set(
    snapshot.participants.map((p) => p.displayName.toLowerCase())
  );
  const pendingInvitedFriends = friends.filter(
    (f) => invitedSet.has(f.userId) && !activeNames.has(f.title.toLowerCase())
  );

  const handleInviteFriend = async (friend: RoomFriendClient) => {
    if (invitingUserId || invitedSet.has(friend.userId)) return;
    setInvitingUserId(friend.userId);
    setInviteFeedback(null);
    try {
      const res = await wt.inviteUsers([friend.userId]);
      setLocalInvitedIds((prev) => [
        ...new Set([...prev, friend.userId, ...(res?.invitedUserIds ?? [])]),
      ]);
      setInviteFeedback({
        kind: "success",
        text: `Invited ${friend.title} — they'll see your room on Home.`,
      });
    } catch (err) {
      setInviteFeedback({
        kind: "error",
        text:
          err instanceof Error
            ? err.message
            : `Could not invite ${friend.title}.`,
      });
    } finally {
      setInvitingUserId(null);
    }
  };

  return (
    <Container size="wide" className="pb-12 pt-6">
      <PageHeader
        title="Watch Together Lobby"
        description={
          nowPlaying?.title
            ? `${nowPlaying.title}${nowPlaying.subtitle ? ` · ${nowPlaying.subtitle}` : ""}`
            : "Invite friends and chat while everyone gets ready."
        }
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={enterPlayer}
              className={buttonStyles({ variant: "primary", size: "sm", className: "gap-2" })}
            >
              <Play className="h-4 w-4 fill-current" />
              {snapshot.phase !== "lobby" ? "Return to Player" : wt.isHost ? "Start Watching Now" : "Get Ready to Watch"}
            </button>
            <button
              type="button"
              disabled={busyAction}
              onClick={handleLeave}
              className={buttonStyles({ variant: "secondary", size: "sm", className: "gap-1.5" })}
            >
              <X className="h-4 w-4" />
              Leave Room
            </button>
            {wt.isHost && <RoomEndAction onEnd={handleEnd} disabled={busyAction} />}
          </div>
        }
      />

      {actionError && <p className="mb-3 text-red-400" role="alert">{actionError}</p>}
      <div className="grid gap-6 lg:grid-cols-[1fr,380px]">
        {/* Left Column: Media Info, Share & QR, Inline Friend Invites, Controls */}
        <div className="space-y-5">
          {/* Showing Card + QR + Share Links */}
          <section className="rounded-xl border border-border-subtle bg-background-secondary p-5">
            <div className="flex flex-col gap-5 sm:flex-row">
              {nowPlaying?.posterUrl && (
                <img
                  src={nowPlaying.posterUrl}
                  alt=""
                  className="h-44 w-28 shrink-0 rounded-lg object-cover ring-1 ring-white/10"
                />
              )}

              <div className="min-w-0 flex-1 space-y-3">
                <div>
                  <span className="inline-flex items-center rounded-full bg-accent-primary/15 px-2.5 py-0.5 text-xs font-semibold text-accent-primary">
                    {snapshot.phase === "lobby" ? "Waiting to Start" : "Watch Together Is Active"}
                  </span>
                  <h2 className="mt-1.5 truncate text-xl font-bold text-foreground-primary">
                    {nowPlaying?.title ?? "Watch Together"}
                  </h2>
                  {nowPlaying?.subtitle && (
                    <p className="text-sm text-foreground-secondary">
                      {nowPlaying.subtitle}
                    </p>
                  )}
                </div>

                {/* Quick Share Actions (Teleparty 1-Click Copy) */}
                <div className="flex flex-wrap items-center gap-2 pt-1">
                  {joinUrl && (
                    <button
                      type="button"
                      onClick={() => void copyText(joinUrl, "join")}
                      className={buttonStyles({
                        variant: "primary",
                        size: "sm",
                        className: "gap-1.5",
                      })}
                    >
                      {copiedLink ? (
                        <Check className="h-4 w-4" />
                      ) : (
                        <Copy className="h-4 w-4" />
                      )}
                      {copiedLink ? "Copied Invite Link" : "Copy Invite Link"}
                    </button>
                  )}
                  {chatUrl && (
                    <button
                      type="button"
                      onClick={() => void copyText(chatUrl, "chat")}
                      className={buttonStyles({
                        variant: "secondary",
                        size: "sm",
                        className: "gap-1.5",
                      })}
                    >
                      {copiedChat ? (
                        <Check className="h-4 w-4 text-emerald-400" />
                      ) : (
                        <Copy className="h-4 w-4" />
                      )}
                      {copiedChat ? "Copied Chat Link" : "Copy Chat Link"}
                    </button>
                  )}
                </div>

                {/* Room Controls (Host Inline Toggle) */}
                <div className="flex flex-wrap items-center gap-3 pt-1 text-xs text-foreground-secondary">
                  <button
                    type="button"
                    disabled={!wt.isHost || busyAction}
                    onClick={() => void runRoomAction(() => wt.setPolicy(
                      snapshot.policy.autoAdvance,
                      controlMode === "host_only" ? "everyone" : "host_only"
                    ))}
                    className={`inline-flex items-center gap-1.5 rounded-lg border px-3 py-2 text-xs font-medium transition-colors ${
                      snapshot.policy.controlMode === "host_only"
                        ? "border-accent-primary/50 bg-accent-primary/10 text-accent-primary"
                        : "border-border-subtle bg-background-elevated text-foreground-secondary hover:border-border-emphasis"
                    } disabled:cursor-default disabled:opacity-75`}
                  >
                    <Shield className="h-3.5 w-3.5" />
                    {snapshot.policy.controlMode === "host_only"
                      ? "Host-Only Controls"
                      : "Everyone Can Control Playback"}
                  </button>
                  {wt.isHost && (
                    <>
                      <label className="flex items-center gap-1.5">
                        <input type="checkbox" disabled={busyAction} checked={snapshot.openToServer ?? true}
                          onChange={(event) => {
                            const open = event.currentTarget.checked;
                            void runRoomAction(() => wt.setPolicy(snapshot.policy.autoAdvance, controlMode, open));
                          }}
                        />
                        Open to Server
                      </label>
                      <label className="flex items-center gap-1.5">
                        <input type="checkbox" disabled={busyAction} checked={snapshot.policy.autoAdvance}
                          onChange={(event) => {
                            const advance = event.currentTarget.checked;
                            void runRoomAction(() => wt.setPolicy(advance, controlMode));
                          }}
                        />
                        Auto-Advance Episodes
                      </label>
                    </>
                  )}
                </div>
              </div>

              {/* Companion Chat QR Code */}
              {chatUrl && (
                <div className="flex shrink-0 flex-col items-center justify-center rounded-xl border border-border-subtle bg-background-elevated/70 p-3.5 text-center">
                  <QrCode
                    value={chatUrl}
                    size={132}
                    label="Scan to Join Watch Together Chat"
                  />
                  <p className="mt-2 text-[11px] font-semibold uppercase tracking-wider text-foreground-muted">
                    Scan to Chat
                  </p>
                  {formattedCode && (
                    <p className="mt-0.5 font-mono text-base font-bold tracking-widest text-accent-primary">
                      {formattedCode}
                    </p>
                  )}
                  <Link
                    to={`/chat/${shortCode}`}
                    className="mt-1 text-[11px] text-foreground-muted underline hover:text-foreground-primary"
                  >
                    /chat/{shortCode}
                  </Link>
                </div>
              )}
            </div>
          </section>

          {/* Participants & Inline Friend Invites */}
          <div className="grid gap-5 md:grid-cols-2">
            <section className="rounded-xl border border-border-subtle bg-background-secondary p-4">
              <h3 className="flex items-center gap-2 text-sm font-semibold text-foreground-primary">
                <Users className="h-4 w-4 text-accent-primary" />
                Participants ({snapshot.participants.length})
              </h3>
              <ul className="mt-3 space-y-2">
                {snapshot.participants.map((p) => {
                  const isMemberHost = p.participantId === snapshot.hostParticipantId;
                  return (
                    <li
                      key={p.participantId}
                      className="flex items-center justify-between gap-2 rounded-lg bg-white/[0.04] px-3 py-2"
                    >
                      <span className="truncate text-sm font-medium text-foreground-primary">
                        {p.displayName}
                        {isMemberHost ? " (Host)" : ""}
                      </span>
                      <span
                        className={`text-xs font-medium ${
                          !p.connected
                            ? "text-amber-400"
                            : p.ready
                              ? "text-emerald-400"
                              : "text-foreground-muted"
                        }`}
                      >
                        {!p.connected
                          ? "Reconnecting"
                          : p.ready
                            ? "Ready"
                            : p.inLobby ? "In Lobby" : p.buffering ? "Buffering" : "Joined"}
                      </span>
                    </li>
                  );
                })}
                {pendingInvitedFriends.map((friend) => (
                  <li
                    key={`invited-${friend.userId}`}
                    className="flex items-center justify-between gap-2 rounded-lg border border-dashed border-accent-primary/35 bg-accent-primary/[0.06] px-3 py-2"
                  >
                    <span className="truncate text-sm font-medium text-foreground-secondary">
                      {friend.title}
                    </span>
                    <span className="inline-flex shrink-0 items-center gap-1 text-xs font-medium text-accent-primary">
                      <Clock className="h-3 w-3" />
                      Invited
                    </span>
                  </li>
                ))}
              </ul>
            </section>

            {wt.isHost && (
              <section className="rounded-xl border border-border-subtle bg-background-secondary p-4">
                <div className="flex items-center justify-between gap-2">
                  <h3 className="flex items-center gap-2 text-sm font-semibold text-foreground-primary">
                    <UserPlus className="h-4 w-4 text-accent-primary" />
                    Quick Invite Friends
                  </h3>
                  {invitedSet.size > 0 && (
                    <span className="rounded-full bg-emerald-500/15 px-2 py-0.5 text-xs font-medium text-emerald-300">
                      {invitedSet.size} Invited
                    </span>
                  )}
                </div>
                {inviteFeedback && (
                  <p
                    role={inviteFeedback.kind === "error" ? "alert" : "status"}
                    className={`mt-2 text-xs font-medium ${
                      inviteFeedback.kind === "error"
                        ? "text-red-400"
                        : "text-emerald-300"
                    }`}
                  >
                    {inviteFeedback.text}
                  </p>
                )}
                {friends.length === 0 ? (
                  <p className="mt-3 text-xs text-foreground-muted">
                    Share the invite link or scan the QR code above to bring friends in.
                  </p>
                ) : (
                  <div className="mt-3 flex flex-wrap gap-2">
                    {friends.map((friend) => {
                      const alreadyInvited = invitedSet.has(friend.userId);
                      const busy = invitingUserId === friend.userId;
                      return (
                        <button
                          key={friend.userId}
                          type="button"
                          disabled={alreadyInvited || busy}
                          onClick={() => void handleInviteFriend(friend)}
                          className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1.5 text-xs font-medium transition-all active:scale-95 ${
                            alreadyInvited
                              ? "border-emerald-500/50 bg-emerald-500/20 text-emerald-300"
                              : "border-border-subtle bg-background-elevated text-foreground-primary hover:border-accent-primary hover:bg-accent-primary/10"
                          } disabled:cursor-default`}
                        >
                          {busy ? (
                            <Loader2 className="h-3.5 w-3.5 animate-spin text-accent-primary" />
                          ) : alreadyInvited ? (
                            <Check className="h-3.5 w-3.5" />
                          ) : (
                            <UserPlus className="h-3.5 w-3.5" />
                          )}
                          <span>{friend.title}</span>
                          {alreadyInvited && (
                            <span className="text-[10px] uppercase tracking-wide opacity-80">
                              Invited
                            </span>
                          )}
                        </button>
                      );
                    })}
                  </div>
                )}
              </section>
            )}
          </div>
        </div>

        {/* Right Column: Live Companion Chat */}
        <div className="relative flex h-[540px] flex-col overflow-hidden rounded-xl border border-border-subtle bg-background-secondary lg:h-[620px]">
          <FloatingReactions reactions={wt.floating} />
          <ChatPanel
            className="min-h-0 flex-1"
            title="Lobby Chat"
            messages={wt.messages}
            roster={wt.roster}
            self={wt.chatSelf}
            connected={wt.connected}
            error={wt.chatError}
            onSendMessage={wt.sendMessage}
            onToggleReaction={wt.toggleReaction}
            onFloatingReaction={wt.sendFloatingReaction}
            onUpdateProfile={wt.updateProfile}
            onDeleteMessage={wt.deleteMessage}
            onKickChatter={wt.isHost ? wt.kickChatter : undefined}
          />
        </div>
      </div>
    </Container>
  );
}
