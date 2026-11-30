import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Link, useOutletContext, useParams } from "@remix-run/react";
import { ArrowLeft, MonitorPlay, Radio, Users } from "lucide-react";
import { ChatPanel } from "~/components/rooms/ChatPanel";
import { FloatingReactions } from "~/components/rooms/FloatingReactions";
import { ChatSignIn } from "~/components/rooms/login";
import { Button, buttonStyles } from "~/components/ui/Button";
import { useFloatingReactions } from "~/hooks/reactions";
import { usePageScrollLock } from "~/hooks/usePageScrollLock";
import {
  CHAT_ACCENT_COLORS,
  ROOM_POLICY,
  formatPlaybackTimestamp,
  isRoomCode,
  normalizeRoomCode,
  targetPositionMs,
  type ChatActionRequest,
  type ChatAccentColor,
  type ChatBootstrap,
  type ChatDeletedEvent,
  type ChatMessage,
  type ChatNowPlaying,
  type ChatReactionUpdate,
  type ChatRosterMember,
  type FloatingReactionEvent,
} from "~/lib/rooms/protocol";
import type { ChatOutletContext } from "./chat";

const GUEST_NAME_KEY = "watchtower-chat-guest-name";
const GUEST_COLOR_KEY = "watchtower-chat-guest-color";

function phaseBadge(phase: ChatNowPlaying["phase"]): string {
  switch (phase) {
    case "lobby":
      return "In Lobby";
    case "preparing":
      return "Syncing";
    case "playing":
      return "Playing";
    case "paused":
      return "Paused";
    case "ended":
      return "Ended";
  }
}

export default function ChatRoomPage() {
  const { code = "" } = useParams();
  const { signedIn, authError } = useOutletContext<ChatOutletContext>();
  const normalizedCode = useMemo(() => normalizeRoomCode(code), [code]);
  const validCode = isRoomCode(normalizedCode);

  const [bootstrap, setBootstrap] = useState<ChatBootstrap | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [roster, setRoster] = useState<ChatRosterMember[]>([]);
  const [nowPlaying, setNowPlaying] = useState<ChatNowPlaying | null>(null);
  const { floating, receiveReaction, sendReaction } = useFloatingReactions(bootstrap?.roomId ?? null, bootstrap?.self ?? null);
  const [connected, setConnected] = useState(false);
  const [loading, setLoading] = useState(false);
  const [endedMessage, setEndedMessage] = useState<string | null>(null);
  const [joinError, setJoinError] = useState<string | null>(null);

  const [guestName, setGuestName] = useState("");
  const [guestColor, setGuestColor] = useState<ChatAccentColor>(CHAT_ACCENT_COLORS[0]);
  const [needsGuestPrompt, setNeedsGuestPrompt] = useState(!signedIn);

  const [tickNowMs, setTickNowMs] = useState(() => Date.now());
  const clockOffsetRef = useRef(0);
  const autoJoinAttemptedRef = useRef(false);
  const viewportRef = useRef<HTMLDivElement>(null);
  const roomOpen = Boolean(bootstrap && nowPlaying);
  usePageScrollLock(roomOpen);

  useEffect(() => {
    const room = viewportRef.current;
    const viewport = window.visualViewport;
    if (!room || !viewport) return;

    const fitViewport = () => {
      // Preserve pinch zoom while following the keyboard's resize and pan at normal scale.
      if (viewport.scale !== 1 || viewport.height <= 0) return;
      room.style.setProperty("--chat-height", `${viewport.height}px`);
      room.style.setProperty("--chat-top", `${viewport.offsetTop}px`);
    };

    fitViewport();
    viewport.addEventListener("resize", fitViewport);
    viewport.addEventListener("scroll", fitViewport);
    return () => {
      viewport.removeEventListener("resize", fitViewport);
      viewport.removeEventListener("scroll", fitViewport);
    };
  }, [roomOpen]);

  useEffect(() => {
    if (signedIn) return;
    const savedName = localStorage.getItem(GUEST_NAME_KEY) ?? "";
    const savedColor = localStorage.getItem(GUEST_COLOR_KEY);
    if (savedName) setGuestName(savedName);
    if (savedColor && CHAT_ACCENT_COLORS.includes(savedColor as ChatAccentColor)) {
      setGuestColor(savedColor as ChatAccentColor);
    }
  }, [signedIn]);

  const joinChat = useCallback(
    async (opts?: { displayName?: string; accentColor?: ChatAccentColor }) => {
      if (!validCode) {
        setEndedMessage("This Watch Together session is unavailable or has ended.");
        return;
      }
      setLoading(true);
      try {
        const res = await fetch("/api/v1/chat/join", {
          method: "POST",
          credentials: "same-origin",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            code: normalizedCode,
            ...(opts?.displayName ? { displayName: opts.displayName } : {}),
            ...(opts?.accentColor ? { accentColor: opts.accentColor } : {}),
          }),
        });
        const data = (await res.json().catch(() => null)) as
          | ChatBootstrap
          | { error?: { code?: string; message?: string } }
          | null;

        if (!res.ok) {
          const errCode = data && "error" in data ? data.error?.code : undefined;
          const errMsg =
            (data && "error" in data && data.error?.message) ||
            "Could not join this Watch Together chat.";
          if (
            res.status === 404 ||
            res.status === 410 ||
            errCode === "not_found" ||
            errCode === "room_ended" ||
            errCode === "removed"
          ) {
            setEndedMessage(errMsg);
            setBootstrap(null);
            setMessages([]);
            return;
          }
          if (errCode === "invalid_request" && !signedIn) {
            setNeedsGuestPrompt(true);
          }
          setJoinError(errMsg);
          return;
        }

        const joined = data as ChatBootstrap;
        if (!signedIn && opts?.displayName) {
          localStorage.setItem(GUEST_NAME_KEY, opts.displayName);
          if (opts.accentColor) localStorage.setItem(GUEST_COLOR_KEY, opts.accentColor);
        }
        clockOffsetRef.current = joined.nowPlaying.serverNowMs - Date.now();
        setBootstrap(joined);
        setMessages(joined.messages);
        setRoster(joined.roster);
        setNowPlaying(joined.nowPlaying);
        setNeedsGuestPrompt(false);
        setEndedMessage(null);
        setJoinError(null);
      } catch {
        setJoinError("Unable to reach Watchtower. Check your connection and try again.");
      } finally {
        setLoading(false);
      }
    },
    [normalizedCode, signedIn, validCode]
  );

  // Auto-join for signed-in Plex users or returning guests with a saved display name.
  useEffect(() => {
    if (autoJoinAttemptedRef.current) return;
    autoJoinAttemptedRef.current = true;
    if (!validCode) {
      setEndedMessage("This Watch Together session is unavailable or has ended.");
      return;
    }
    if (signedIn) {
      void joinChat();
      return;
    }
    const savedName = localStorage.getItem(GUEST_NAME_KEY)?.trim() ?? "";
    const savedColor = localStorage.getItem(GUEST_COLOR_KEY);
    if (savedName) {
      const color = CHAT_ACCENT_COLORS.includes(savedColor as ChatAccentColor)
        ? (savedColor as ChatAccentColor)
        : CHAT_ACCENT_COLORS[0];
      void joinChat({ displayName: savedName, accentColor: color });
    } else {
      setNeedsGuestPrompt(true);
    }
  }, [joinChat, signedIn, validCode]);

  // Live SSE event stream for chat messages, reactions, roster, and Now Playing updates.
  useEffect(() => {
    const roomId = bootstrap?.roomId;
    if (!roomId) return;
    const source = new EventSource(`/api/v1/chat/${encodeURIComponent(roomId)}/events`, {
      withCredentials: true,
    });

    source.onopen = () => setConnected(true);
    source.onerror = () => setConnected(false);

    source.addEventListener("now_playing", (ev) => {
      try {
        const next = JSON.parse((ev as MessageEvent).data) as ChatNowPlaying;
        clockOffsetRef.current = next.serverNowMs - Date.now();
        setNowPlaying(next);
      } catch {
        /* ignore malformed frame */
      }
    });

    source.addEventListener("chat_roster", (ev) => {
      try {
        const payload = JSON.parse((ev as MessageEvent).data) as { roster: ChatRosterMember[] };
        setRoster(payload.roster);
      } catch {
        /* ignore */
      }
    });

    source.addEventListener("chat_message", (ev) => {
      try {
        const msg = JSON.parse((ev as MessageEvent).data) as ChatMessage;
        setMessages((prev) =>
          prev.some((item) => item.id === msg.id) ? prev : [...prev, msg]
        );
      } catch {
        /* ignore */
      }
    });

    source.addEventListener("chat_reaction", (ev) => {
      try {
        const update = JSON.parse((ev as MessageEvent).data) as ChatReactionUpdate;
        setMessages((prev) =>
          prev.map((item) =>
            item.id === update.messageId
              ? { ...item, reactions: update.reactions, reactionSenders: update.reactionSenders }
              : item
          )
        );
      } catch {
        /* ignore */
      }
    });

    source.addEventListener("chat_deleted", (ev) => {
      try {
        const deleted = JSON.parse((ev as MessageEvent).data) as ChatDeletedEvent;
        setMessages((prev) => prev.filter((item) => item.id !== deleted.messageId));
      } catch {
        /* ignore */
      }
    });

    source.addEventListener("floating_reaction", (ev) => {
      try {
        const burst = JSON.parse((ev as MessageEvent).data) as FloatingReactionEvent;
        receiveReaction(burst);
      } catch {
        /* ignore */
      }
    });

    source.addEventListener("ended", () => {
      source.close();
      setConnected(false);
      setBootstrap(null);
      setMessages([]);
      setNowPlaying(null);
      setEndedMessage("This Watch Together session has ended.");
    });

    return () => {
      source.close();
      setConnected(false);
    };
  }, [bootstrap?.roomId, receiveReaction]);

  // Smoothly tick the read-only Now Playing clock while playback is active.
  useEffect(() => {
    if (!nowPlaying || nowPlaying.phase !== "playing") return;
    const timer = setInterval(() => setTickNowMs(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [nowPlaying]);

  const sendChatAction = useCallback(
    async (payload: ChatActionRequest) => {
      if (!bootstrap?.roomId) return;
      const res = await fetch(
        `/api/v1/chat/${encodeURIComponent(bootstrap.roomId)}/messages`,
        {
          method: "POST",
          credentials: "same-origin",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        }
      );
      if (!res.ok) {
        const body = (await res.json().catch(() => null)) as {
          error?: { code?: string; message?: string };
        } | null;
        if (res.status === 410 || body?.error?.code === "room_ended") {
          setBootstrap(null);
          setMessages([]);
          setEndedMessage("This Watch Together session has ended.");
          return;
        }
        throw new Error(body?.error?.message ?? "Action failed.");
      }
      return res.json();
    },
    [bootstrap?.roomId]
  );

  // Ended / unavailable session state — never exposes chat history.
  if (endedMessage) {
    return (
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col items-center justify-center px-4 py-12 text-center">
        <div className="w-full rounded-xl border border-border-subtle bg-background-secondary p-6 shadow-xl">
          <h1 className="text-xl font-semibold text-foreground-primary">
            Session Ended
          </h1>
          <p className="mt-2 text-sm text-foreground-secondary">{endedMessage}</p>
          <p className="mt-2 text-xs text-foreground-muted">
            Chat rooms close automatically when a showing ends.
          </p>
          <div className="mt-6 flex flex-wrap justify-center gap-2.5">
            <Link
              to="/chat"
              className={buttonStyles({ variant: "secondary", size: "sm", className: "gap-1.5" })}
            >
              <ArrowLeft className="h-4 w-4" />
              Enter Another Code
            </Link>
            {signedIn && (
              <Link
                to="/app"
                className={buttonStyles({ variant: "primary", size: "sm" })}
              >
                Return Home
              </Link>
            )}
          </div>
        </div>
      </div>
    );
  }

  // Guest nickname & color onboarding screen
  if (!bootstrap && needsGuestPrompt) {
    return (
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col justify-center px-4 py-10">
        <div className="rounded-xl border border-border-subtle bg-background-secondary p-4 shadow-xl sm:p-6">
          <p className="font-mono text-xs font-semibold uppercase tracking-widest text-accent-primary">
            Room {normalizedCode.slice(0, 3)}-{normalizedCode.slice(3)}
          </p>
          <h1 className="mt-1 text-xl font-semibold text-foreground-primary">
            Pick Your Chat Name
          </h1>
          <p className="mt-1 text-sm text-foreground-muted">
            Choose a name and color to chat with everyone watching this showing.
          </p>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (!guestName.trim()) return;
              void joinChat({ displayName: guestName.trim(), accentColor: guestColor });
            }}
            className="mt-5 space-y-4"
          >
            <div>
              <label
                htmlFor="guest-display-name"
                className="mb-1.5 block text-xs font-semibold uppercase tracking-wider text-foreground-muted"
              >
                Display Name
              </label>
              <input
                id="guest-display-name"
                type="text"
                maxLength={ROOM_POLICY.maxChatNicknameLength}
                value={guestName}
                onChange={(e) => setGuestName(e.target.value)}
                placeholder="Alex"
                autoComplete="nickname"
                enterKeyHint="go"
                className="w-full rounded-lg border border-border-emphasis bg-background-primary px-3.5 py-2.5 text-base text-foreground-primary placeholder:text-foreground-muted focus:border-accent-primary focus:outline-none"
              />
            </div>

            <div>
              <span className="mb-2 block text-xs font-semibold uppercase tracking-wider text-foreground-muted">
                Avatar Color
              </span>
              <div className="flex flex-wrap gap-1">
                {CHAT_ACCENT_COLORS.map((color) => (
                  <button
                    key={color}
                    type="button"
                    aria-label={`Select Color ${color}`}
                    aria-pressed={guestColor === color}
                    onClick={() => setGuestColor(color)}
                    className="grid h-11 w-11 place-items-center rounded-full"
                  >
                    <span
                      className={`h-7 w-7 rounded-full ${guestColor === color ? "ring-2 ring-white ring-offset-2 ring-offset-background-secondary" : ""}`}
                      style={{ backgroundColor: color }}
                    />
                  </button>
                ))}
              </div>
            </div>

            {joinError && (
              <p role="alert" className="text-sm text-red-400">
                {joinError}
              </p>
            )}

            <button
              type="submit"
              disabled={loading || !guestName.trim()}
              className={buttonStyles({ variant: "primary", size: "lg", className: "w-full" })}
            >
              {loading ? "Joining Chat…" : "Join Chat"}
            </button>
          </form>
        </div>
      </div>
    );
  }

  if (!bootstrap || !nowPlaying) {
    return (
      <div className="mx-auto flex w-full max-w-md flex-1 flex-col items-center justify-center p-6 text-center">
        <h1 className="text-xl font-semibold text-foreground-primary">Watch Together Chat</h1>
        {joinError ? (
          <>
            <p className="mt-2 text-sm text-foreground-secondary" role="alert">{joinError}</p>
            <div className="mt-5 flex flex-wrap justify-center gap-2">
              <Button size="sm" disabled={loading} onClick={() => void joinChat()}>
                {loading ? "Joining Chat…" : "Try Again"}
              </Button>
              <Link to="/chat" className={buttonStyles({ variant: "secondary", size: "sm" })}>
                Enter Another Code
              </Link>
            </div>
          </>
        ) : (
          <p className="mt-2 text-sm text-foreground-secondary" role="status">Connecting to Watch Together Chat…</p>
        )}
      </div>
    );
  }

  const currentPosMs = targetPositionMs(
    {
      phase: nowPlaying.phase,
      anchor: nowPlaying.anchor,
      durationMs: nowPlaying.durationMs,
    },
    tickNowMs + clockOffsetRef.current
  );
  const progressPct =
    nowPlaying.durationMs > 0
      ? Math.min(100, Math.max(0, (currentPosMs / nowPlaying.durationMs) * 100))
      : 0;

  return (
    <div
      ref={viewportRef}
      data-live-chat
      className="chat-viewport fixed inset-x-0 z-30 flex bg-background-primary pl-safe pr-safe pt-safe [color-scheme:dark]"
    >
      <div className="mx-auto flex w-full min-w-0 max-w-2xl flex-col bg-background-secondary sm:border-x sm:border-border-subtle">
        <header className="chat-room-heading shrink-0 border-b border-border-subtle bg-background-elevated px-3 py-2">
          <div className="flex min-w-0 items-center gap-2 sm:gap-3">
            <Link
              to="/chat"
              aria-label="Back to Watch Together Chat"
              title="Back to Watch Together Chat"
              className={buttonStyles({ variant: "ghost", size: "sm", className: "shrink-0" })}
            >
              <ArrowLeft aria-hidden="true" className="h-5 w-5" />
            </Link>
            {nowPlaying.posterUrl ? (
              <img
                src={nowPlaying.posterUrl}
                alt=""
                className="hidden h-12 w-8 shrink-0 rounded object-cover ring-1 ring-white/10 sm:block"
              />
            ) : null}

            <div className="min-w-0 flex-1">
              <h1 className="line-clamp-2 break-words text-base font-semibold leading-tight text-foreground-primary">
                {nowPlaying.title}
              </h1>
              <div className="chat-room-playback flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs">
                <span className="inline-flex items-center gap-1 whitespace-nowrap font-medium text-accent-primary">
                  <Radio aria-hidden="true" className="h-3 w-3" />
                  {phaseBadge(nowPlaying.phase)}
                </span>
                <span className="inline-flex items-center gap-1 whitespace-nowrap text-foreground-muted">
                  <Users aria-hidden="true" className="h-3 w-3" />
                  {nowPlaying.watchingCount} watching
                </span>
              </div>
            </div>

            {!signedIn && <ChatSignIn />}
            {bootstrap.canWatchOnDevice && bootstrap.joinPath && (
              <Link
                to={bootstrap.joinPath}
                className={buttonStyles({
                  variant: "secondary",
                  size: "sm",
                  className: "shrink-0 gap-1.5",
                })}
              >
                <MonitorPlay aria-hidden="true" className="h-4 w-4" />
                <span className="hidden sm:inline">Watch on This Device</span>
                <span className="sm:hidden">Watch</span>
              </Link>
            )}
          </div>
          <div className="chat-room-playback mt-1 flex items-center gap-2 px-1">
            <div className="h-1 min-w-0 flex-1 overflow-hidden rounded-full bg-white/15">
              <div
                className="h-full rounded-full bg-accent-primary transition-[width] duration-700"
                style={{ width: `${progressPct}%` }}
              />
            </div>
            <span className="shrink-0 text-xs tabular-nums text-foreground-muted">
              {formatPlaybackTimestamp(currentPosMs) ?? "0:00"} /{" "}
              {formatPlaybackTimestamp(nowPlaying.durationMs) ?? "0:00"}
            </span>
          </div>
        </header>

        {/* Live Chat Stream + Floating Reactions */}
        <div className="relative flex min-h-0 flex-1 flex-col">
          <FloatingReactions reactions={floating} />
          <ChatPanel
            className="min-h-0 flex-1"
            messages={messages}
            roster={roster}
            self={bootstrap.self}
            connected={connected}
            error={joinError ?? authError}
            onSendMessage={async (body) => {
              await sendChatAction({ action: "send", body });
            }}
            onToggleReaction={async (messageId, emoji) => {
              await sendChatAction({ action: "react", messageId, emoji });
            }}
            onFloatingReaction={(emoji) => sendReaction(emoji, sendChatAction)}
            onUpdateProfile={async (update) => {
              const res = (await sendChatAction({ action: "profile", ...update })) as
                | { self?: ChatBootstrap["self"] }
                | undefined;
              if (res?.self) {
                setBootstrap((prev) => (prev ? { ...prev, self: res.self! } : prev));
                if (!signedIn && update.displayName) {
                  localStorage.setItem(GUEST_NAME_KEY, update.displayName);
                }
                if (!signedIn && update.accentColor) {
                  localStorage.setItem(GUEST_COLOR_KEY, update.accentColor);
                }
              }
            }}
            onDeleteMessage={async (messageId) => {
              await sendChatAction({ action: "delete", messageId });
            }}
            onKickChatter={
              bootstrap.self.isHost
                ? async (senderId) => {
                    await sendChatAction({ action: "kick", senderId });
                  }
                : undefined
            }
          />
        </div>
      </div>
    </div>
  );
}
