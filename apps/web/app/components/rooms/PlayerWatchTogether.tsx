import { useState } from "react";
import {
  Check,
  Copy,
  Eye,
  EyeOff,
  Loader2,
  LogOut,
  Shield,
} from "lucide-react";
import { ChatPanel } from "./ChatPanel";
import { QrCode } from "./QrCode";
import { RoomEndAction } from "./end";
import { buttonStyles } from "~/components/ui/Button";
import type { useWatchTogether } from "~/hooks/useWatchTogether";
import { formatPlaybackTimestamp } from "~/lib/rooms/protocol";
import type {
  ChatAccentColor,
  ChatMessage,
  ChatRosterMember,
  ChatSender,
  RoomInvitation,
  RoomSnapshot,
} from "~/lib/rooms/protocol";

export interface PlayerWatchTogetherSidebarProps {
  snapshot: RoomSnapshot | null;
  invitation: RoomInvitation | null;
  isHost: boolean;
  connected: boolean;
  chatSelf: (ChatSender & { isHost: boolean }) | null;
  messages: ChatMessage[];
  roster: ChatRosterMember[];
  chatError?: string | null;
  hideReactions: boolean;
  onToggleHideReactions: () => void;
  onSendMessage: (body: string) => Promise<void> | void;
  onToggleReaction: (messageId: string, emoji: string) => Promise<void> | void;
  onFloatingReaction: (emoji: string) => Promise<void> | void;
  onUpdateProfile: (update: {
    displayName?: string;
    accentColor?: ChatAccentColor;
  }) => Promise<void> | void;
  onDeleteMessage: (messageId: string) => Promise<void> | void;
  onKickChatter?: (senderId: string) => Promise<void> | void;
  onToggleControlMode?: () => Promise<void> | void;
  onResync?: () => Promise<void> | void;
  onLeave: () => Promise<void> | void;
  onEnd?: () => Promise<void> | void;
  onClose: () => void;
}

export function PlayerWatchTogetherSidebar({
  snapshot,
  invitation,
  isHost,
  connected,
  chatSelf,
  messages,
  roster,
  chatError,
  hideReactions,
  onToggleHideReactions,
  onSendMessage,
  onToggleReaction,
  onFloatingReaction,
  onUpdateProfile,
  onDeleteMessage,
  onKickChatter,
  onToggleControlMode,
  onResync,
  onLeave,
  onEnd,
  onClose,
}: PlayerWatchTogetherSidebarProps) {
  const [copiedLink, setCopiedLink] = useState(false);

  const origin = typeof window !== "undefined" ? window.location.origin : "";
  const shortCode = invitation?.shortCode ?? null;
  const formattedCode = shortCode
    ? `${shortCode.slice(0, 3)}-${shortCode.slice(3)}`
    : null;
  const joinUrl = shortCode
    ? `${origin}/join/${shortCode}`
    : invitation?.secret
      ? `${origin}/join#i=${invitation.secret}`
      : null;
  const chatUrl = shortCode ? `${origin}/chat/${shortCode}` : null;

  const copyInvite = async () => {
    if (!joinUrl) return;
    try {
      await navigator.clipboard.writeText(joinUrl);
      setCopiedLink(true);
      setTimeout(() => setCopiedLink(false), 2000);
    } catch {
      /* clipboard unavailable */
    }
  };

  return (
    <aside
      aria-label="Watch Together Chat"
      className="z-40 flex h-full w-full shrink-0 flex-col border-l border-border-subtle bg-background-secondary sm:w-80 lg:w-96"
    >
      <ChatPanel
        className="min-h-0 flex-1"
        title="Watch Together"
        compact
        messages={messages}
        roster={roster}
        self={chatSelf}
        connected={connected}
        error={chatError}
        onSendMessage={onSendMessage}
        onToggleReaction={onToggleReaction}
        onFloatingReaction={onFloatingReaction}
        onUpdateProfile={onUpdateProfile}
        onDeleteMessage={onDeleteMessage}
        onKickChatter={isHost ? onKickChatter : undefined}
        onClose={onClose}
        roomControls={<>
          {chatUrl && (
            <div className="flex items-center gap-3 rounded-lg bg-black/30 p-2.5">
              <QrCode
                value={chatUrl}
                size={84}
                label="Scan to join Watch Together chat"
              />
              <div className="min-w-0 flex-1 space-y-1">
                <p className="text-[11px] font-medium text-foreground-muted">
                  Scan to chat on phone
                </p>
                {formattedCode && (
                  <p className="font-mono text-base font-bold tracking-widest text-accent-primary">
                    {formattedCode}
                  </p>
                )}
                <p className="truncate text-[11px] text-foreground-muted">
                  /chat/{shortCode}
                </p>
              </div>
            </div>
          )}

          <div className="flex flex-wrap gap-2">
            {joinUrl && (
              <button
                type="button"
                onClick={copyInvite}
                className={buttonStyles({
                  variant: "primary",
                  size: "sm",
                  className: "!h-9 !min-h-0 flex-1 gap-1.5 text-xs",
                })}
              >
                {copiedLink ? (
                  <Check className="h-3.5 w-3.5" />
                ) : (
                  <Copy className="h-3.5 w-3.5" />
                )}
                {copiedLink ? "Copied link" : "Copy Invite Link"}
              </button>
            )}

            <button
              type="button"
              onClick={onToggleHideReactions}
              className={buttonStyles({
                variant: "secondary",
                size: "sm",
                className: "!h-9 !min-h-0 gap-1.5 text-xs",
              })}
            >
              {hideReactions ? (
                <EyeOff className="h-3.5 w-3.5" />
              ) : (
                <Eye className="h-3.5 w-3.5" />
              )}
              {hideReactions ? "Show Reactions" : "Hide Reactions"}
            </button>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
            {isHost && connected && onResync && snapshot && !snapshot.largeDrift &&
              (snapshot.phase === "playing" || snapshot.phase === "paused") && snapshot.sync?.stage !== "decision" && (
                <button
                  type="button"
                  onClick={() => void onResync()}
                  className={buttonStyles({ variant: "secondary", size: "sm" })}
                >
                  Resync Playback
                </button>
              )}
            {isHost && onToggleControlMode && snapshot && (
              <button
                type="button"
                onClick={() => void onToggleControlMode()}
                className="inline-flex items-center gap-1.5 rounded-md border border-border-subtle bg-background-primary px-2.5 py-1.5 text-[11px] font-medium text-foreground-secondary hover:border-accent-primary"
              >
                <Shield className="h-3.5 w-3.5 text-accent-primary" />
                {snapshot.policy.controlMode === "host_only"
                  ? "Host-only controls"
                  : "Everyone can control"}
              </button>
            )}

            <button
              type="button"
              onClick={() => void onLeave()}
              className="inline-flex items-center gap-1 rounded-md px-2.5 py-1.5 text-[11px] font-medium text-red-400 hover:bg-red-500/15"
            >
              <LogOut className="h-3.5 w-3.5" />
              Leave Room
            </button>
            {onEnd && <RoomEndAction onEnd={onEnd} />}
          </div>
        </>}
      />
    </aside>
  );
}

export function WatchTogetherPlaybackStatus({ room }: { room: ReturnType<typeof useWatchTogether> }) {
  const { snapshot, isHost, connected, canControlPlayback, unreadyNames } = room;
  if (!snapshot || snapshot.phase === "ended") return null;
  const { sync, phase } = snapshot;
  if (phase === "playing" && (!isHost || !snapshot.largeDrift)) return null;

  const decision = sync?.stage === "decision";
  const preparing = phase === "preparing";
  const missingNames = snapshot.participants
    .filter((p) => sync?.missingParticipantIds.includes(p.participantId))
    .map((p) => p.displayName);
  const savedPosition = sync?.lastConfirmedPositionMs;
  const readyHost = snapshot.participants.some((p) => p.participantId === snapshot.hostParticipantId && p.connected && p.ready);
  const canStart = connected && !sync?.needsPosition && (decision ? isHost : canControlPlayback);
  const actionClass = "min-h-11 rounded-full bg-mango px-3 font-semibold text-black hover:bg-mango-hover";
  let status: string;
  if (phase === "playing") status = "Playback has drifted.";
  else if (sync?.stage === "capturing") status = "Confirming where everyone paused…";
  else if (sync?.needsPosition) status = "No playback position could be confirmed. The host can choose where to resume.";
  else if (decision) status = "Playback is paused after a failed restart.";
  else if (unreadyNames.length) status = `Waiting for ${unreadyNames.join(", ")} to sync…`;
  else if (preparing) status = "Syncing playback…";
  else if (canControlPlayback) status = "Everyone is ready";
  else status = "Waiting for host to start…";

  return (
    <div className="absolute left-1/2 top-16 z-[51] flex w-max max-w-[calc(100%_-_2rem)] -translate-x-1/2 flex-wrap items-center justify-center gap-x-3 gap-y-1 rounded-xl bg-black/90 px-4 py-2 text-center text-xs font-medium text-white shadow-xl ring-1 ring-white/15 backdrop-blur-md">
      <div role="status" className="flex flex-col gap-1">
        <span className="flex items-center justify-center gap-2">
          {(preparing || (!decision && unreadyNames.length > 0 && phase !== "playing")) && (
            <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-mango" />
          )}
          {status}
        </span>
        {missingNames.length > 0 && <span>Couldn’t verify playback for {missingNames.join(", ")}.</span>}
        {decision && !sync.needsPosition && unreadyNames.length > 0 && <span>Waiting for {unreadyNames.join(", ")} to recover.</span>}
      </div>
      {phase === "playing" && connected && (
        <button type="button" onClick={() => void room.resync()} className={actionClass}>Resync Playback</button>
      )}
      {phase !== "playing" && canStart && (
        <button type="button" onClick={() => void (snapshot.resumeAfterPrepare ? room.pause() : room.play())} className={actionClass}>
          {snapshot.resumeAfterPrepare ? "Cancel Queued Start" : preparing ? "Queue Playback" : decision ? "Resume Playback" : "Start Playing"}
        </button>
      )}
      {isHost && connected && sync?.needsPosition && savedPosition !== undefined && (
        <button type="button" onClick={() => void room.seek(savedPosition)} className={actionClass}>
          Use Last Confirmed Position ({formatPlaybackTimestamp(savedPosition)})
        </button>
      )}
      {isHost && connected && sync?.canContinue && readyHost && (
        <button type="button" onClick={() => void room.continueWithout()} className={actionClass}>Continue Without Them</button>
      )}
      {isHost && connected && decision && !readyHost && !sync.needsPosition && snapshot.participants
        .filter((p) => p.participantId !== snapshot.hostParticipantId && p.connected && p.ready)
        .map((p) => (
          <button key={p.participantId} type="button" onClick={() => void room.transferHost(p.participantId)} className={actionClass}>
            Transfer Host to {p.displayName}
          </button>
        ))}
    </div>
  );
}
