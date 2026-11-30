import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useFloatingReactions } from "./reactions";
import {
  BrowserRoomClient,
  fetchRoomChat,
  inviteRoomUsers,
  postRoomChatAction,
  type RoomChatEvent,
  type RoomClientState,
} from "~/lib/rooms/client";
import {
  formatPlaybackTimestamp,
  ROOM_POLICY,
  targetPositionMs,
  type ChatAccentColor,
  type ChatBootstrap,
  type ChatMessage,
  type ChatRosterMember,
  type PresenceError,
  type RoomControlMode,
  type RoomEnvelope,
} from "~/lib/rooms/protocol";
import {
  estimatedServerNowMs,
  INITIAL_RECONCILIATION_MEMORY,
  reconcileRoomPlayback,
  type ReconciliationMemory,
} from "~/lib/rooms/sync";

export interface UseWatchTogetherOptions {
  roomId: string | null;
  initialEnvelope?: RoomEnvelope;
  inLobby?: boolean;
  videoRef?: React.RefObject<HTMLVideoElement | null>;
  playbackSessionId?: string | null;
  isSourceReady?: () => boolean;
  autoStart?: boolean;
  chatOpen?: boolean;
  onSyncSeek?: (positionSeconds: number) => void;
  onSyncPlaybackEffect?: (effect: "play" | "pause") => void;
  onMediaChange?: (ratingKey: string, roomId: string) => void;
  onEnded?: (reason: string | null) => void;
}

export function useWatchTogether({
  roomId,
  initialEnvelope,
  inLobby = false,
  videoRef,
  playbackSessionId = null,
  isSourceReady,
  autoStart = false,
  chatOpen = true,
  onSyncSeek,
  onSyncPlaybackEffect,
  onMediaChange,
  onEnded,
}: UseWatchTogetherOptions) {
  const clientRef = useRef<BrowserRoomClient | null>(null);
  const [roomState, setRoomState] = useState<RoomClientState>({
    status: "idle",
    snapshot: initialEnvelope?.snapshot ?? null,
    membership: initialEnvelope?.membership ?? null,
    invitation: initialEnvelope?.invitation ?? null,
    clock: null,
    endedReason: null,
    lastErrorCode: null,
    reconnects: 0,
  });
  const [chatSelf, setChatSelf] = useState<ChatBootstrap["self"] | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [roster, setRoster] = useState<ChatRosterMember[]>([]);
  const { floating, receiveReaction, sendReaction } = useFloatingReactions(roomId, chatSelf);
  const [unreadCount, setUnreadCount] = useState(0);
  const [autoplayBlockedKey, setAutoplayBlockedKey] = useState<string | null>(null);
  const [actionToast, setActionToast] = useState<string | null>(null);
  const [chatError, setChatError] = useState<string | null>(null);

  const chatOpenRef = useRef(chatOpen);
  chatOpenRef.current = chatOpen;
  const playbackSessionRef = useRef(playbackSessionId);
  playbackSessionRef.current = playbackSessionId;
  const isSourceReadyRef = useRef(isSourceReady);
  isSourceReadyRef.current = isSourceReady;
  const syncMemoryRef = useRef<ReconciliationMemory>(INITIAL_RECONCILIATION_MEMORY);
  const lastMediaGenRef = useRef<number | null>(null);
  const lastActionKeyRef = useRef<string | null>(null);
  const lastPresenceKeyRef = useRef<string>("");
  const captureKeyRef = useRef<string>("");
  const sourceReplacementRef = useRef<{ sessionId: string | null; reload: boolean; error?: PresenceError } | null>(null);
  const sourceRevisionRef = useRef(0);
  const playAttemptRef = useRef<string | null>(null);
  const playbackScopeRef = useRef<{
    sessionId: string | null;
    mediaGeneration: number;
    reconnects: number;
    catchingUp: boolean;
    releaseBlocking: boolean;
    captureEligible: boolean;
    lastPlayingSample?: { positionMs: number; observedAtMs: number; preparationGeneration: number };
  } | null>(null);
  const scheduledPlayTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const autoStartedRef = useRef(false);
  const onSyncSeekRef = useRef(onSyncSeek);
  onSyncSeekRef.current = onSyncSeek;
  const onSyncPlaybackEffectRef = useRef(onSyncPlaybackEffect);
  onSyncPlaybackEffectRef.current = onSyncPlaybackEffect;
  const onMediaChangeRef = useRef(onMediaChange);
  onMediaChangeRef.current = onMediaChange;
  const onEndedRef = useRef(onEnded);
  onEndedRef.current = onEnded;

  const playingKey = useCallback((state: RoomClientState) => {
    const snapshot = state.snapshot;
    if (state.status !== "connected" || snapshot?.phase !== "playing" || sourceReplacementRef.current) return null;
    return `${snapshot.roomId}:${snapshot.epoch}:${snapshot.mediaGeneration}:${snapshot.preparationGeneration}:${snapshot.anchor.effectiveAtMs}:${snapshot.anchor.positionMs}:${playbackSessionRef.current}:${sourceRevisionRef.current}`;
  }, []);

  const playRoomVideo = useCallback(async () => {
    const client = clientRef.current;
    const video = videoRef?.current;
    if (!client || !video || isSourceReadyRef.current?.() === false) return;
    const key = playingKey(client.getState());
    if (!key || playAttemptRef.current === key) return;
    const src = video.currentSrc;
    const stillCurrent = () => client === clientRef.current && video === videoRef?.current &&
      src === video.currentSrc && playingKey(client.getState()) === key && isSourceReadyRef.current?.() !== false;
    playAttemptRef.current = key;
    if (video.paused) onSyncPlaybackEffectRef.current?.("play");
    try {
      await video.play();
      if (stillCurrent()) setAutoplayBlockedKey(null);
    } catch (error) {
      if (stillCurrent() && error instanceof DOMException && error.name === "NotAllowedError") setAutoplayBlockedKey(key);
    } finally {
      if (playAttemptRef.current === key) playAttemptRef.current = null;
    }
  }, [playingKey, videoRef]);

  const showToast = useCallback((label: string) => {
    setActionToast(label);
    setTimeout(() => {
      setActionToast((cur) => (cur === label ? null : cur));
    }, 3000);
  }, []);

  useEffect(() => {
    if (chatOpen) setUnreadCount(0);
  }, [chatOpen]);

  // Connect room client + chat bootstrap
  useEffect(() => {
    if (!roomId) {
      clientRef.current?.stop();
      clientRef.current = null;
      if (scheduledPlayTimerRef.current) {
        clearTimeout(scheduledPlayTimerRef.current);
        scheduledPlayTimerRef.current = null;
      }
      lastPresenceKeyRef.current = "";
      autoStartedRef.current = false;
      setMessages([]);
      setRoster([]);
      setChatSelf(null);
      setUnreadCount(0);
      setAutoplayBlockedKey(null);
      return;
    }

    syncMemoryRef.current = INITIAL_RECONCILIATION_MEMORY;
    lastPresenceKeyRef.current = "";
    captureKeyRef.current = "";
    playbackScopeRef.current = null;
    sourceReplacementRef.current = null;
    sourceRevisionRef.current++;
    lastMediaGenRef.current = null;
    const client = new BrowserRoomClient(roomId, initialEnvelope, { inLobby });
    clientRef.current = client;
    let disposed = false;

    const unsubState = client.subscribe((next) => {
      if (disposed) return;
      setRoomState(next);

      const snap = next.snapshot;
      if (snap) {
        if (lastMediaGenRef.current === null) {
          lastMediaGenRef.current = snap.mediaGeneration;
        } else if (snap.mediaGeneration > lastMediaGenRef.current) {
          lastMediaGenRef.current = snap.mediaGeneration;
          onMediaChangeRef.current?.(snap.media.ratingKey, snap.roomId);
        }

        const act = snap.lastAction;
        if (act && act.actorName) {
          const key = `${act.atMs}:${act.type}:${act.actorName}`;
          if (key !== lastActionKeyRef.current) {
            lastActionKeyRef.current = key;
            const ts = formatPlaybackTimestamp(act.positionMs);
            const label =
              act.type === "play"
                ? `${act.actorName} resumed playback`
                : act.type === "pause"
                  ? `${act.actorName} paused`
                  : ts
                    ? `${act.actorName} jumped to ${ts}`
                    : `${act.actorName} seeked`;
            showToast(label);
          }
        }
      }

      if (next.status === "ended") {
        onEndedRef.current?.(next.endedReason);
      }
    });

    const unsubChat = client.subscribeChat((event: RoomChatEvent) => {
      if (disposed) return;
      switch (event.type) {
        case "chat_message":
          setMessages((prev) =>
            prev.some((m) => m.id === event.message.id) ? prev : [...prev, event.message]
          );
          if (!chatOpenRef.current && event.message.kind === "text") {
            setUnreadCount((count) => count + 1);
          }
          break;
        case "chat_reaction":
          setMessages((prev) =>
            prev.map((m) =>
              m.id === event.update.messageId
                ? { ...m, reactions: event.update.reactions, reactionSenders: event.update.reactionSenders }
                : m
            )
          );
          break;
        case "chat_deleted":
          setMessages((prev) =>
            prev.filter((m) => m.id !== event.deleted.messageId)
          );
          break;
        case "floating_reaction":
          receiveReaction(event.reaction);
          break;
        case "chat_roster":
          setRoster(event.roster);
          break;
      }
    });

    void client.start().catch(() => {
      /* errors surfaced in roomState */
    });

    void fetchRoomChat(roomId)
      .then((boot) => {
        if (disposed) return;
        setChatSelf(boot.self);
        setMessages((prev) => {
          const merged = new Map<string, ChatMessage>();
          for (const m of boot.messages) merged.set(m.id, m);
          for (const m of prev) merged.set(m.id, m);
          return [...merged.values()].sort((a, b) => a.seq - b.seq);
        });
        setRoster(boot.roster);
      })
      .catch(() => {
        /* non-fatal if room already ended */
      });

    return () => {
      disposed = true;
      unsubState();
      unsubChat();
      if (scheduledPlayTimerRef.current) {
        clearTimeout(scheduledPlayTimerRef.current);
        scheduledPlayTimerRef.current = null;
      }
      client.stop();
      if (clientRef.current === client) clientRef.current = null;
    };
  }, [roomId, initialEnvelope, inLobby, receiveReaction, showToast]);

  // Sync HTML5 video element to authoritative room anchor & report presence immediately on transitions.
  useEffect(() => {
    const video = videoRef?.current;
    const client = clientRef.current;
    if (!roomId || !video || !client) return;
    let bufferingSinceMs: number | null = null;
    const clearScheduledPlay = () => {
      if (scheduledPlayTimerRef.current) clearTimeout(scheduledPlayTimerRef.current);
      scheduledPlayTimerRef.current = null;
    };

    const tick = () => {
      const state = client.getState();
      const snapshot = state.snapshot;
      if (!snapshot || state.status !== "connected") {
        clearScheduledPlay();
        return;
      }

      const localNow = performance.now();
      const clock = state.clock ?? {
        offsetMs: snapshot.serverNowMs - localNow,
      };
      const playing = snapshot.phase === "playing";
      const stage = snapshot.sync?.stage;
      const participantId = state.membership?.participantId;
      const blocking = snapshot.participants.some((p) => p.participantId === participantId && p.blocking);
      let scope = playbackScopeRef.current;
      if (!scope || scope.sessionId !== playbackSessionId || scope.reconnects !== state.reconnects) {
        scope = {
          sessionId: playbackSessionId,
          mediaGeneration: scope?.sessionId === playbackSessionId ? scope.mediaGeneration : snapshot.mediaGeneration,
          reconnects: state.reconnects,
          catchingUp: true,
          releaseBlocking: playing && blocking,
          captureEligible: scope?.sessionId === playbackSessionId ? scope.captureEligible : false,
        };
        playbackScopeRef.current = scope;
        syncMemoryRef.current = INITIAL_RECONCILIATION_MEMORY;
        lastPresenceKeyRef.current = "";
      }

      if (sourceReplacementRef.current && sourceReplacementRef.current.sessionId !== playbackSessionId) {
        sourceReplacementRef.current = null;
      }
      const replacingSource = sourceReplacementRef.current !== null;
      const currentMedia = scope.mediaGeneration === snapshot.mediaGeneration;
      const sourceReady = currentMedia && isSourceReadyRef.current?.() !== false;
      if (scope.releaseBlocking && !replacingSource && currentMedia) {
        scope.releaseBlocking = false;
        if (playing) {
          void client.prepareSourceReplacement({ playbackSessionId, positionMs: null }).catch(() => {});
          return;
        }
      }

      const buffering = video.readyState < HTMLMediaElement.HAVE_FUTURE_DATA && !video.paused;
      const hasMediaData = video.readyState >= HTMLMediaElement.HAVE_CURRENT_DATA;
      const actualMs = Math.round(video.currentTime * 1000);
      const mediaError = Boolean(video.error);
      const established = blocking && !scope.catchingUp;

      const decision = reconcileRoomPlayback(
        snapshot,
        {
          positionMs: Number.isFinite(actualMs) ? actualMs : 0,
          paused: video.paused,
          buffering,
          seeking: video.seeking,
          playbackRate: video.playbackRate || 1,
          established,
          replacingSource: replacingSource || !sourceReady,
          error: mediaError,
        },
        clock,
        localNow,
        syncMemoryRef.current
      );
      // Holding must take effect even if a stalled element has run out of decoded frames.
      const action = decision.action;
      const canAct = hasMediaData && sourceReady && !replacingSource && !mediaError && !video.seeking;
      const mediaEnded = video.ended && decision.desiredPositionMs >= snapshot.durationMs - ROOM_POLICY.alignmentToleranceMs;
      const canStart = canAct && !mediaEnded && video.readyState >= HTMLMediaElement.HAVE_FUTURE_DATA;
      const blockedForAnchor = autoplayBlockedKey !== null && autoplayBlockedKey === playingKey(state);
      const autoplayBlocked = blockedForAnchor && video.paused;
      if (blockedForAnchor && !autoplayBlocked) setAutoplayBlockedKey(null);
      const playLocal = () => {
        if (!autoplayBlocked) void playRoomVideo();
      };
      if (action.kind !== "schedule-play" || !canStart) clearScheduledPlay();
      if (action.kind === "hold-paused") {
        syncMemoryRef.current = decision.memory;
        onSyncPlaybackEffectRef.current?.("pause");
        video.pause();
        if (video.playbackRate !== 1) video.playbackRate = 1;
      } else if (canAct) {
        syncMemoryRef.current = decision.memory;
        switch (action.kind) {
          case "schedule-play": {
            if (scheduledPlayTimerRef.current || !canStart) break;
            const delayMs = Math.max(0, Math.ceil(action.localTimeMs - localNow));
            scheduledPlayTimerRef.current = setTimeout(() => {
              scheduledPlayTimerRef.current = null;
              const latest = client.getState();
              if (latest.status === "connected" && latest.snapshot?.phase === "playing" &&
                  latest.snapshot.anchor.effectiveAtMs === snapshot.anchor.effectiveAtMs &&
                  !sourceReplacementRef.current && isSourceReadyRef.current?.() !== false && !video.seeking && !video.ended &&
                  video.readyState >= HTMLMediaElement.HAVE_FUTURE_DATA) {
                playLocal();
              }
            }, delayMs);
            break;
          }
          case "play":
            if (video.playbackRate !== 1) video.playbackRate = 1;
            if (canStart) playLocal();
            break;
          case "seek":
            if (video.playbackRate !== 1) video.playbackRate = 1;
            if (onSyncSeekRef.current) onSyncSeekRef.current(action.positionMs / 1000);
            else video.currentTime = action.positionMs / 1000;
            break;
          case "rate":
            video.playbackRate = action.rate;
            break;
        }
      }

      // Report sustained stalls so this viewer can catch up when playback recovers.
      if (playing && !video.paused && !scope.catchingUp && sourceReady && !sourceReplacementRef.current &&
          video.readyState < HTMLMediaElement.HAVE_FUTURE_DATA) {
        bufferingSinceMs ??= localNow;
      } else {
        bufferingSinceMs = null;
      }
      const sustainedBuffering = bufferingSinceMs !== null &&
        localNow - bufferingSinceMs >= ROOM_POLICY.bufferingReportDelayMs;

      const positionMs = Math.round(video.currentTime * 1000);
      const sampledAtMs = performance.now();
      const trustedPosition = sourceReady && !sourceReplacementRef.current && !mediaError && !video.seeking &&
        video.readyState >= HTMLMediaElement.HAVE_CURRENT_DATA && Number.isSafeInteger(positionMs) &&
        positionMs >= 0 && positionMs <= snapshot.durationMs && action.kind !== "seek";
      const positionObservedAtMs = trustedPosition && state.clock
        ? Math.max(0, Math.floor(estimatedServerNowMs(state.clock, sampledAtMs))) : undefined;
      if (playing && !video.paused && positionObservedAtMs !== undefined) {
        scope.lastPlayingSample = { positionMs, observedAtMs: positionObservedAtMs, preparationGeneration: snapshot.preparationGeneration };
      }
      const stalledSample = sustainedBuffering && scope.lastPlayingSample?.preparationGeneration === snapshot.preparationGeneration
        ? scope.lastPlayingSample : undefined;
      const sampledTargetMs = targetPositionMs(snapshot, positionObservedAtMs ?? estimatedServerNowMs(clock, sampledAtMs));
      const inPosition = Math.abs(positionMs - sampledTargetMs) <= ROOM_POLICY.alignmentToleranceMs;
      const atMediaEnd = positionMs >= snapshot.durationMs - ROOM_POLICY.alignmentToleranceMs &&
        (stage === "decision" || decision.desiredPositionMs >= snapshot.durationMs - ROOM_POLICY.alignmentToleranceMs);
      const playable = trustedPosition && (video.readyState >= HTMLMediaElement.HAVE_FUTURE_DATA || atMediaEnd);
      const ready = playable && (playing
        ? !video.paused && (established || inPosition)
        : video.paused && (stage === "decision" || (stage !== "capturing" && inPosition)));
      if (ready && (playing || (blocking && stage !== "decision"))) scope.catchingUp = false;
      if (ready && stage !== "decision") scope.captureEligible = true;

      const captureKey = `${snapshot.mediaGeneration}:${snapshot.preparationGeneration}`;
      const captureGeneration = stage === "capturing" && playbackSessionId && video.paused &&
        positionObservedAtMs !== undefined && scope.captureEligible && captureKeyRef.current !== captureKey
        ? snapshot.preparationGeneration : undefined;
      if (captureGeneration !== undefined) captureKeyRef.current = captureKey;

      const presenceInput = {
        inLobby: false,
        playbackSessionId: currentMedia ? playbackSessionId : null,
        positionMs: trustedPosition ? positionMs : stalledSample?.positionMs ?? null,
        positionObservedAtMs: positionObservedAtMs ?? stalledSample?.observedAtMs,
        captureGeneration,
        ready,
        buffering: sustainedBuffering,
        replacingSource: sourceReplacementRef.current !== null,
        error: sourceReplacementRef.current?.error ??
          (mediaError ? ("media_error" as const) : playing && autoplayBlocked ? ("autoplay_blocked" as const) : null),
      };

      // Immediately push presence whenever ready/buffering/session/generation changes so the barrier releases instantly.
      const presenceKey = `${playbackSessionId}:${snapshot.mediaGeneration}:${snapshot.preparationGeneration}:${ready}:${sustainedBuffering}:${presenceInput.replacingSource}:${presenceInput.error}`;
      if (presenceKey !== lastPresenceKeyRef.current || captureGeneration !== undefined) {
        lastPresenceKeyRef.current = presenceKey;
        void client.reportPresence(presenceInput).catch(() => {});
      } else {
        client.observePresence(presenceInput);
      }
    };

    let previous = client.getState();
    let active = true;
    const tickAfterMediaEvents = () => queueMicrotask(() => { if (active) tick(); });
    tickAfterMediaEvents();
    const unsubscribe = client.subscribe((next) => {
      const changed = next.status !== previous.status || next.clock !== previous.clock ||
        next.snapshot?.revision !== previous.snapshot?.revision;
      previous = next;
      if (changed) tick();
    });
    video.addEventListener("canplay", tickAfterMediaEvents);
    video.addEventListener("playing", tickAfterMediaEvents);
    video.addEventListener("seeked", tick);
    const interval = setInterval(tick, 350);
    return () => {
      active = false;
      unsubscribe();
      clearInterval(interval);
      clearScheduledPlay();
      video.removeEventListener("canplay", tickAfterMediaEvents);
      video.removeEventListener("playing", tickAfterMediaEvents);
      video.removeEventListener("seeked", tick);
    };
  }, [roomId, videoRef, playbackSessionId, autoplayBlockedKey, playingKey, playRoomVideo]);

  const isHost = Boolean(
    roomState.snapshot &&
      roomState.membership &&
      roomState.snapshot.hostParticipantId === roomState.membership.participantId
  );

  const canControlPlayback = Boolean(
    roomState.snapshot &&
      (isHost || roomState.snapshot.policy.controlMode === "everyone")
  );

  const barrierReady = useMemo(() => {
    const snap = roomState.snapshot;
    if (!snap) return false;
    const host = snap.participants.find((p) => p.participantId === snap.hostParticipantId);
    if (!host || !host.connected || !host.ready) return false;
    return snap.participants.every((p) => !p.blocking || (p.connected && p.ready));
  }, [roomState.snapshot]);

  const unreadyNames = useMemo(() => {
    const snap = roomState.snapshot;
    if (!snap) return [];
    return snap.participants
      .filter((p) => (p.blocking || p.participantId === snap.hostParticipantId) && (!p.connected || !p.ready))
      .map((p) => p.displayName);
  }, [roomState.snapshot]);

  const play = useCallback(async () => {
    const accepted = await clientRef.current?.sendCommand({ type: "play", payload: {} });
    if (accepted === false) {
      const code = clientRef.current?.getState().lastErrorCode;
      if (code === "participants_not_ready") {
        showToast("Waiting for everyone to finish loading…");
      }
    }
    return Boolean(accepted);
  }, [showToast]);

  // If the host clicked "Start Watching Now" from the Lobby, start synced playback as soon as everyone is ready.
  useEffect(() => {
    if (!autoStart || autoStartedRef.current) return;
    if (!isHost || roomState.status !== "connected") return;
    if (roomState.snapshot?.phase !== "lobby") return;
    if (!barrierReady) return;
    autoStartedRef.current = true;
    void play();
  }, [autoStart, isHost, roomState.status, roomState.snapshot?.phase, barrierReady, play]);

  const pause = useCallback(async () => {
    await clientRef.current?.sendCommand({ type: "pause", payload: {} });
  }, []);

  const seek = useCallback(async (positionMs: number) => {
    await clientRef.current?.sendCommand({
      type: "seek",
      payload: { positionMs: Math.max(0, Math.round(positionMs)) },
    });
  }, []);

  const prepareSourceReplacement = useCallback(async (positionMs: number | null, reload = true, error?: PresenceError) => {
    if (!clientRef.current) return;
    sourceReplacementRef.current = { sessionId: playbackSessionRef.current, reload, error };
    sourceRevisionRef.current++;
    syncMemoryRef.current = INITIAL_RECONCILIATION_MEMORY;
    if (playbackScopeRef.current) {
      playbackScopeRef.current.catchingUp = true;
      playbackScopeRef.current.releaseBlocking = false;
      playbackScopeRef.current.captureEligible = false;
      playbackScopeRef.current.lastPlayingSample = undefined;
    }
    await clientRef.current?.prepareSourceReplacement({
      playbackSessionId: playbackSessionRef.current,
      positionMs,
      error,
    });
  }, []);

  const finishSourceRecovery = useCallback(() => {
    if (sourceReplacementRef.current?.reload === false) sourceReplacementRef.current = null;
  }, []);

  const resync = useCallback(async () => {
    await clientRef.current?.sendCommand({ type: "resync", payload: {} });
  }, []);

  const continueWithout = useCallback(async () => {
    await clientRef.current?.sendCommand({ type: "continue-without", payload: {} });
  }, []);

  const transferHost = useCallback(async (participantId: string) => {
    await clientRef.current?.sendCommand({ type: "transfer-host", payload: { participantId } });
  }, []);

  const setPolicy = useCallback(
    async (autoAdvance: boolean, controlMode: RoomControlMode, openToServer?: boolean) => {
      await clientRef.current?.sendCommand({
        type: "set-policy",
        payload: { autoAdvance, controlMode, openToServer },
      });
    },
    []
  );

  const inviteUsers = useCallback(
    async (userIds: string[]) => {
      if (!roomId) return null;
      const res = await inviteRoomUsers(roomId, userIds);
      if (res.snapshot) {
        clientRef.current?.applySnapshot(res.snapshot);
      }
      return res;
    },
    [roomId]
  );

  const endRoom = useCallback(async () => {
    return clientRef.current?.sendCommand({ type: "end", payload: {} });
  }, []);

  const leaveRoom = useCallback(async () => {
    await clientRef.current?.leave();
  }, []);

  const sendMessage = useCallback(
    async (body: string) => {
      if (!roomId) return;
      setChatError(null);
      await postRoomChatAction(roomId, { action: "send", body });
    },
    [roomId]
  );

  const toggleReaction = useCallback(
    async (messageId: string, emoji: string) => {
      if (!roomId) return;
      await postRoomChatAction(roomId, { action: "react", messageId, emoji });
    },
    [roomId]
  );

  const sendFloatingReaction = useCallback(
    async (emoji: string) => {
      if (!roomId) return;
      await sendReaction(emoji, (payload) => postRoomChatAction(roomId, payload));
    },
    [roomId, sendReaction]
  );

  const updateProfile = useCallback(
    async (update: { displayName?: string; accentColor?: ChatAccentColor }) => {
      if (!roomId) return;
      const res = await postRoomChatAction<{ self?: ChatBootstrap["self"] }>(
        roomId,
        { action: "profile", ...update }
      );
      if (res?.self) setChatSelf(res.self);
    },
    [roomId]
  );

  const deleteMessage = useCallback(
    async (messageId: string) => {
      if (!roomId) return;
      await postRoomChatAction(roomId, { action: "delete", messageId });
    },
    [roomId]
  );

  const kickChatter = useCallback(
    async (senderId: string) => {
      if (!roomId) return;
      await postRoomChatAction(roomId, { action: "kick", senderId });
    },
    [roomId]
  );

  const resumeAfterAutoplayBlock = useCallback(async () => {
    const video = videoRef?.current;
    const state = clientRef.current?.getState();
    if (!video || state?.status !== "connected" || state.snapshot?.phase !== "playing" ||
        !state.clock || estimatedServerNowMs(state.clock, performance.now()) < state.snapshot.anchor.effectiveAtMs ||
        sourceReplacementRef.current || video.seeking || video.readyState < HTMLMediaElement.HAVE_FUTURE_DATA) return;
    await playRoomVideo();
  }, [playRoomVideo, videoRef]);

  return {
    roomState,
    snapshot: roomState.snapshot,
    invitation: roomState.invitation,
    isHost,
    canControlPlayback,
    barrierReady,
    unreadyNames,
    connected: roomState.status === "connected",
    chatSelf,
    messages,
    roster,
    floating,
    unreadCount,
    autoplayBlocked: autoplayBlockedKey !== null && autoplayBlockedKey === playingKey(roomState),
    actionToast,
    chatError,
    showToast,
    play,
    pause,
    seek,
    prepareSourceReplacement,
    isReplacingSource: () => sourceReplacementRef.current !== null,
    finishSourceRecovery,
    resync,
    continueWithout,
    transferHost,
    setPolicy,
    inviteUsers,
    endRoom,
    leaveRoom,
    sendMessage,
    toggleReaction,
    sendFloatingReaction,
    updateProfile,
    deleteMessage,
    kickChatter,
    resumeAfterAutoplayBlock,
  };
}
