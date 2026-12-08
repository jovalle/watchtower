import { useEffect, useId, useMemo, useRef, useState } from "react";
import {
  Palette,
  QrCode,
  SmilePlus,
  Trash2,
  UserX,
  Users,
  X,
} from "lucide-react";
import {
  CHAT_ACCENT_COLORS,
  CHAT_QUICK_REACTIONS,
  ROOM_POLICY,
  formatPlaybackTimestamp,
  type ChatAccentColor,
  type ChatMessage,
  type ChatRosterMember,
  type ChatSender,
  type ReactionSender,
} from "~/lib/rooms/protocol";
import { buttonStyles } from "~/components/ui/Button";
import { ReactionAvatars, reactionSendersFor, SenderAvatar } from "./SenderAvatar";

type ChatDrawer = "participants" | "appearance" | "invite";

const headerButton = "inline-flex h-11 min-w-11 items-center justify-center gap-1.5 rounded-md px-2 text-foreground-secondary hover:bg-white/10 hover:text-foreground-primary aria-expanded:bg-accent-primary/15 aria-expanded:text-accent-primary";
const drawerCloseButton = "grid h-11 w-11 place-items-center rounded text-foreground-muted hover:text-foreground-primary";

export interface ChatPanelProps {
  messages: ChatMessage[];
  roster: ChatRosterMember[];
  self: (ChatSender & { isHost: boolean }) | null;
  connected: boolean;
  error?: string | null;
  onSendMessage: (body: string) => Promise<void> | void;
  onToggleReaction: (messageId: string, emoji: string) => Promise<void> | void;
  onFloatingReaction: (emoji: string) => Promise<void> | void;
  onUpdateProfile?: (update: {
    displayName?: string;
    accentColor?: ChatAccentColor;
  }) => Promise<void> | void;
  onDeleteMessage?: (messageId: string) => Promise<void> | void;
  onKickChatter?: (senderId: string) => Promise<void> | void;
  title?: string;
  compact?: boolean;
  className?: string;
  roomControls?: React.ReactNode;
  onClose?: () => void;
}

export function ChatPanel({
  messages,
  roster,
  self,
  connected,
  error,
  onSendMessage,
  onToggleReaction,
  onFloatingReaction,
  onUpdateProfile,
  onDeleteMessage,
  onKickChatter,
  title = "Live Chat",
  compact = false,
  className = "",
  roomControls,
  onClose,
}: ChatPanelProps) {
  const [draft, setDraft] = useState("");
  const [sending, setSending] = useState(false);
  const [sendError, setSendError] = useState<string | null>(null);
  const [openDrawer, setOpenDrawer] = useState<ChatDrawer | null>(null);
  const [reactingMessageId, setReactingMessageId] = useState<string | null>(null);
  const [profileName, setProfileName] = useState("");
  const [profileColor, setProfileColor] = useState<ChatAccentColor>(CHAT_ACCENT_COLORS[0]);
  const [savingProfile, setSavingProfile] = useState(false);

  const drawerId = useId();
  const drawerTrigger = useRef<HTMLButtonElement>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const pinnedToBottomRef = useRef(true);

  const closeDrawer = (restoreFocus = true) => {
    if (restoreFocus) drawerTrigger.current?.focus();
    setOpenDrawer(null);
  };

  const toggleDrawer = (drawer: ChatDrawer, trigger: HTMLButtonElement) => {
    if (openDrawer === drawer) {
      closeDrawer();
      return;
    }
    if (drawer === "appearance" && self) {
      setProfileName(self.displayName);
      setProfileColor(CHAT_ACCENT_COLORS.find((color) => color === self.accentColor) ?? CHAT_ACCENT_COLORS[0]);
    }
    if (document.getElementById(drawerId)?.contains(document.activeElement)) trigger.focus();
    drawerTrigger.current = trigger;
    setOpenDrawer(drawer);
  };

  useEffect(() => {
    const el = listRef.current;
    if (!el || !pinnedToBottomRef.current) return;
    el.scrollTop = el.scrollHeight;
  }, [messages.length]);

  useEffect(() => {
    const el = listRef.current;
    if (!el || typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver(() => {
      if (pinnedToBottomRef.current) el.scrollTop = el.scrollHeight;
    });
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  const handleScroll = () => {
    const el = listRef.current;
    if (!el) return;
    const distanceFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight;
    pinnedToBottomRef.current = distanceFromBottom < 80;
  };

  const visibleMessages = useMemo(
    () => messages.filter((item) => !item.deleted),
    [messages]
  );
  const participants = useMemo(() => {
    const byId = new Map<string, ReactionSender>();
    for (const { sender } of visibleMessages) byId.set(sender.senderId, sender);
    for (const member of roster) byId.set(member.senderId, member);
    if (self) byId.set(self.senderId, self);
    return byId;
  }, [visibleMessages, roster, self]);

  const submitMessage = async (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = draft.trim();
    if (!trimmed || sending) return;
    setSending(true);
    setSendError(null);
    try {
      await onSendMessage(trimmed);
      setDraft((current) => current === draft ? "" : current);
      pinnedToBottomRef.current = true;
      const list = listRef.current;
      if (list) list.scrollTop = list.scrollHeight;
    } catch (err) {
      setSendError(err instanceof Error ? err.message : "Could not send message.");
    } finally {
      setSending(false);
    }
  };

  const submitProfile = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!onUpdateProfile || savingProfile) return;
    const trimmed = profileName.trim();
    if (!trimmed) return;
    const form = event.currentTarget;
    setSavingProfile(true);
    setSendError(null);
    try {
      await onUpdateProfile({ displayName: trimmed, accentColor: profileColor });
      if (form.isConnected) closeDrawer(form.contains(document.activeElement));
    } catch (err) {
      setSendError(err instanceof Error ? err.message : "Could not update profile.");
    } finally {
      setSavingProfile(false);
    }
  };

  const sendQuickReaction = async (emoji: string) => {
    setSendError(null);
    try {
      await onFloatingReaction(emoji);
    } catch (error) {
      setSendError(error instanceof Error ? error.message : "Could not send reaction.");
    }
  };

  return (
    // eslint-disable-next-line jsx-a11y/no-noninteractive-element-interactions -- Delegate Escape from the chat controls.
    <section
      aria-label={title}
      className={`flex min-h-0 min-w-0 flex-col bg-background-secondary/95 text-foreground-primary ${className}`}
      onKeyDown={(event) => {
        if (event.key === "Escape" && !event.defaultPrevented && openDrawer) {
          event.preventDefault();
          closeDrawer();
        }
      }}
    >
      {/* Header */}
      <div className="chat-panel-heading flex shrink-0 items-center justify-between gap-2 border-b border-border-subtle px-3">
        <div className="flex min-w-0 items-center gap-2">
          <span
            className={`h-2 w-2 shrink-0 rounded-full ${
              connected ? "bg-emerald-400" : "bg-amber-400 animate-pulse"
            }`}
            aria-hidden="true"
          />
          <h2 className="truncate text-sm font-semibold tracking-tight text-foreground-primary">
            {title}
          </h2>
          <span className="sr-only" role="status">{connected ? "Connected" : "Connecting to chat"}</span>
        </div>

        <div className="flex shrink-0 items-center gap-1">
          <button
            type="button"
            onClick={(event) => toggleDrawer("participants", event.currentTarget)}
            aria-label={`Participants (${roster.length})`}
            title={`Participants (${roster.length})`}
            aria-expanded={openDrawer === "participants"}
            aria-controls={openDrawer === "participants" ? drawerId : undefined}
            className={headerButton}
          >
            <Users aria-hidden="true" className="h-4 w-4" />
            <span className="text-xs tabular-nums">{roster.length}</span>
          </button>
          {onUpdateProfile && self && (
            <button
              type="button"
              onClick={(event) => toggleDrawer("appearance", event.currentTarget)}
              aria-label="Customize Profile"
              title="Customize Profile"
              aria-expanded={openDrawer === "appearance"}
              aria-controls={openDrawer === "appearance" ? drawerId : undefined}
              className={headerButton}
            >
              <Palette className="h-4 w-4" />
            </button>
          )}
          {roomControls && (
            <button
              type="button"
              onClick={(event) => toggleDrawer("invite", event.currentTarget)}
              aria-label="Share & Room Controls"
              title="Share & Room Controls"
              aria-expanded={openDrawer === "invite"}
              aria-controls={openDrawer === "invite" ? drawerId : undefined}
              className={headerButton}
            >
              <QrCode className="h-4 w-4" />
            </button>
          )}
          {onClose && (
            <button
              type="button"
              onClick={onClose}
              aria-label="Hide Chat"
              title="Hide Chat"
              className={headerButton}
            >
              <X className="h-4 w-4" />
            </button>
          )}
        </div>
      </div>

      {/* Collapsible Roster Drawer */}
      {openDrawer === "participants" && (
        <div id={drawerId} className="max-h-[min(12rem,50%)] overflow-y-auto overscroll-contain border-b border-border-subtle bg-background-elevated px-3.5 py-2">
          <div className="mb-2 flex items-center justify-between">
            <span className="text-xs font-semibold uppercase tracking-wider text-foreground-muted">
              Participants ({roster.length})
            </span>
            <button
              type="button"
              onClick={() => closeDrawer()}
              aria-label="Close Participants"
              className={drawerCloseButton}
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
          <ul className="space-y-1.5">
            {roster.map((member) => (
              <li
                key={member.senderId}
                className="flex items-center justify-between gap-2 rounded-md bg-white/[0.04] px-2.5 py-1.5"
              >
                <div className="flex min-w-0 items-center gap-2">
                  <SenderAvatar
                    displayName={member.displayName}
                    avatarUrl={member.avatarUrl}
                    accentColor={member.accentColor}
                  />
                  <div className="min-w-0">
                    <p className="truncate text-xs font-medium text-foreground-primary">
                      {member.displayName}
                      {member.isHost ? " (Host)" : ""}
                    </p>
                    <p className="text-[11px] text-foreground-muted">
                      {member.watching
                        ? "Watching"
                        : member.kind === "guest"
                          ? "Guest Chat"
                          : "In Chat"}
                    </p>
                  </div>
                </div>
                {self?.isHost &&
                  !member.isHost &&
                  member.senderId !== self.senderId &&
                  onKickChatter && (
                    <button
                      type="button"
                      onClick={() => void onKickChatter(member.senderId)}
                      aria-label={`Remove ${member.displayName}`}
                      title={`Remove ${member.displayName}`}
                      className="rounded p-1.5 text-foreground-muted transition-colors hover:bg-red-500/20 hover:text-red-300"
                    >
                      <UserX className="h-3.5 w-3.5" />
                    </button>
                  )}
              </li>
            ))}
          </ul>
        </div>
      )}

      {/* Collapsible Profile Customizer */}
      {openDrawer === "appearance" && onUpdateProfile && self && (
        <form
          id={drawerId}
          onSubmit={submitProfile}
          className="max-h-[60%] space-y-2 overflow-y-auto overscroll-contain border-b border-border-subtle bg-background-elevated px-3.5 py-2"
        >
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold uppercase tracking-wider text-foreground-muted">
              Chat Appearance
            </span>
            <button
              type="button"
              onClick={() => closeDrawer()}
              aria-label="Close Appearance"
              className={drawerCloseButton}
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
          <input
            type="text"
            value={profileName}
            maxLength={ROOM_POLICY.maxChatNicknameLength}
            onChange={(e) => setProfileName(e.target.value)}
            placeholder="Display name"
            aria-label="Display Name"
            autoComplete="nickname"
            enterKeyHint="done"
            className="min-h-11 w-full rounded-md border border-border-subtle bg-background-primary px-3 py-1.5 text-base text-foreground-primary placeholder:text-foreground-muted focus:border-accent-primary focus:outline-none"
          />
          <div className="flex flex-wrap items-center gap-2">
            {CHAT_ACCENT_COLORS.map((color) => (
              <button
                key={color}
                type="button"
                aria-label={`Select Color ${color}`}
                aria-pressed={profileColor === color}
                onClick={() => setProfileColor(color)}
                className="grid h-11 w-11 place-items-center rounded-full"
              >
                <span
                  className={`h-6 w-6 rounded-full ${profileColor === color ? "ring-2 ring-white ring-offset-2 ring-offset-background-elevated" : ""}`}
                  style={{ backgroundColor: color }}
                />
              </button>
            ))}
          </div>
          <div className="flex justify-end">
            <button
              type="submit"
              disabled={savingProfile || !profileName.trim()}
              className={buttonStyles({
                variant: "primary",
                size: "sm",
              })}
            >
              {savingProfile ? "Saving…" : "Save Profile"}
            </button>
          </div>
        </form>
      )}

      {openDrawer === "invite" && roomControls && (
        <div id={drawerId} className="max-h-[60%] space-y-3 overflow-y-auto overscroll-contain border-b border-border-subtle bg-background-elevated px-3.5 py-2 text-xs">
          <div className="flex items-center justify-between">
            <span className="font-semibold uppercase tracking-wider text-foreground-muted">Invite & Room Controls</span>
            <button
              type="button"
              onClick={() => closeDrawer()}
              aria-label="Close Invite Panel"
              className={drawerCloseButton}
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
          {roomControls}
        </div>
      )}

      {/* Messages Feed */}
      <div
        ref={listRef}
        onScroll={handleScroll}
        className={`min-h-0 flex-1 space-y-2.5 overflow-y-auto overscroll-contain px-3.5 ${
          compact ? "py-2.5" : "py-3.5"
        }`}
      >
        {visibleMessages.length === 0 ? (
          <div className="flex min-h-full flex-col items-center justify-center text-center">
            <p className="text-sm font-medium text-foreground-secondary">
              No messages yet
            </p>
            <p className="mt-1 max-w-xs text-xs text-foreground-muted">
              Say hello or send a quick reaction to the room.
            </p>
          </div>
        ) : (
          visibleMessages.map((message) => {
            if (message.kind === "system") {
              const ts = formatPlaybackTimestamp(message.mediaPositionMs);
              return (
                <div
                  key={message.id}
                  className="flex items-center gap-2 py-1 text-center"
                >
                  <div className="h-px flex-1 bg-border-subtle/70" />
                  <span className="max-w-[85%] truncate text-[11px] font-medium text-foreground-muted">
                    {message.body}
                    {ts ? ` · ${ts}` : ""}
                  </span>
                  <div className="h-px flex-1 bg-border-subtle/70" />
                </div>
              );
            }

            const ts = formatPlaybackTimestamp(message.mediaPositionMs);
            const reactionEntries = Object.entries(message.reactions).filter(
              ([, users]) => users.length > 0
            );
            const canDelete =
              Boolean(onDeleteMessage) &&
              Boolean(
                self?.isHost ||
                  (self && self.senderId === message.sender.senderId)
              );

            return (
              <div
                key={message.id}
                className="group relative flex items-start gap-2.5 rounded-lg px-1.5 py-1 transition-colors hover:bg-white/[0.03]"
              >
                <SenderAvatar
                  displayName={message.sender.displayName}
                  avatarUrl={message.sender.avatarUrl}
                  accentColor={message.sender.accentColor}
                />
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-baseline gap-x-2 gap-y-0.5">
                    <span
                      className="truncate text-xs font-semibold"
                      style={{ color: message.sender.accentColor }}
                    >
                      {message.sender.displayName}
                    </span>
                    {ts && (
                      <span className="rounded bg-white/10 px-1.5 py-0.5 font-mono text-[10px] text-foreground-muted">
                        {ts}
                      </span>
                    )}
                  </div>
                  <p className="mt-0.5 whitespace-pre-wrap break-words text-sm leading-snug text-foreground-primary">
                    {message.body}
                  </p>

                  {reactionEntries.length > 0 && (
                    <div className="mt-1.5 flex flex-wrap gap-1">
                      {reactionEntries.map(([emoji, senderIds]) => {
                        const senders = reactionSendersFor(senderIds, message.reactionSenders, participants);
                        const names = senders.map((sender) => sender.displayName).join(", ");
                        const mine = self
                          ? senderIds.includes(self.senderId)
                          : false;
                        return (
                          <button
                            key={emoji}
                            type="button"
                            onClick={() => void onToggleReaction(message.id, emoji)}
                            aria-label={`Toggle ${emoji} Reaction (${names})`}
                            aria-pressed={mine}
                            title={`Toggle ${emoji} Reaction (${names})`}
                            className={`inline-flex max-w-full touch-manipulation items-center gap-1 rounded-full px-2 py-0.5 text-xs transition-colors ${
                              mine
                                ? "bg-accent-primary/20 text-accent-primary ring-1 ring-accent-primary/50"
                                : "bg-white/10 text-foreground-secondary hover:bg-white/15"
                            }`}
                          >
                            <span>{emoji}</span>
                            <ReactionAvatars senders={senders} />
                            <span className="font-medium">{senderIds.length}</span>
                          </button>
                        );
                      })}
                    </div>
                  )}

                  {reactingMessageId === message.id && (
                    <div className="mt-1.5 flex flex-wrap items-center gap-1 rounded-lg bg-background-elevated p-1 ring-1 ring-border-subtle">
                      {CHAT_QUICK_REACTIONS.map((emoji) => (
                        <button
                          key={emoji}
                          type="button"
                          onClick={() => {
                            void onToggleReaction(message.id, emoji);
                            setReactingMessageId(null);
                          }}
                          className="grid h-11 w-11 touch-manipulation place-items-center rounded text-base hover:bg-white/10"
                          aria-label={`React with ${emoji}`}
                        >
                          {emoji}
                        </button>
                      ))}
                    </div>
                  )}
                </div>

                {/* Hover / Focus Message Actions */}
                <div className="flex shrink-0 items-center opacity-100 transition-opacity [@media(hover:hover)_and_(pointer:fine)]:opacity-0 group-hover:opacity-100 group-focus-within:opacity-100">
                  <button
                    type="button"
                    onClick={() =>
                      setReactingMessageId((cur) =>
                        cur === message.id ? null : message.id
                      )
                    }
                    aria-label="Add Reaction"
                    title="Add Reaction"
                    aria-expanded={reactingMessageId === message.id}
                    className="grid h-11 w-11 touch-manipulation place-items-center rounded text-foreground-muted hover:bg-white/10 hover:text-foreground-primary"
                  >
                    <SmilePlus className="h-3.5 w-3.5" />
                  </button>
                  {canDelete && (
                    <button
                      type="button"
                      onClick={() => void onDeleteMessage?.(message.id)}
                      aria-label="Delete Message"
                      title="Delete Message"
                      className="grid h-11 w-11 place-items-center rounded text-foreground-muted hover:bg-red-500/20 hover:text-red-300"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  )}
                </div>
              </div>
            );
          })
        )}
      </div>

      {/* Quick Reactions + Composer */}
      <div className="shrink-0 border-t border-border-subtle bg-background-elevated px-3 py-2">
        {(error || sendError) && (
          <p role="alert" className="mb-2 text-xs text-red-400">
            {sendError || error}
          </p>
        )}

        <div role="group" aria-label="Quick Reactions" className="mb-1.5 grid grid-cols-6 gap-1">
          {CHAT_QUICK_REACTIONS.map((emoji) => (
            <button
              key={emoji}
              type="button"
              onClick={() => void sendQuickReaction(emoji)}
              aria-label={`Send ${emoji} Reaction`}
              title={`Send ${emoji} Reaction`}
              className="grid h-11 min-w-0 touch-manipulation select-none place-items-center rounded-md bg-white/[0.05] text-lg hover:bg-white/10 active:bg-white/15"
            >
              {emoji}
            </button>
          ))}
        </div>

        <form onSubmit={submitMessage} className="flex items-center gap-2">
          <input
            ref={inputRef}
            type="text"
            value={draft}
            maxLength={ROOM_POLICY.maxChatBodyLength}
            onChange={(e) => setDraft(e.target.value)}
            placeholder="Message the room…"
            aria-label="Chat Message"
            enterKeyHint="send"
            autoComplete="off"
            className="min-h-11 min-w-0 flex-1 rounded-md border border-border-emphasis bg-background-primary px-3 py-2 text-base text-foreground-primary placeholder:text-foreground-muted focus:border-accent-primary focus:outline-none focus:ring-1 focus:ring-accent-primary"
          />
          <button
            type="submit"
            disabled={sending || !draft.trim()}
            aria-busy={sending}
            onMouseDown={(event) => {
              if (event.button === 0 && document.activeElement === inputRef.current) {
                event.preventDefault();
              }
            }}
            className={buttonStyles({
              variant: "primary",
              size: "sm",
              className: "shrink-0",
            })}
          >
            Send
          </button>
        </form>
      </div>
    </section>
  );
}
