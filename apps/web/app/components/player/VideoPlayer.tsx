/**
 * Netflix-style VideoPlayer component for HLS streaming.
 * Features: custom controls, quality selection, Plex progress sync, resume playback.
 */

import { useEffect, useRef, useState, useCallback, type PointerEvent as ReactPointerEvent } from "react";
import { useNavigate } from "@remix-run/react";
import type HlsType from "hls.js";
import {
  Play,
  Pause,
  Volume2,
  VolumeX,
  Maximize,
  Minimize,
  RotateCcw,
  RotateCw,
  ArrowLeft,
  Settings,
  Check,
  Zap,
  Loader2,
  ListVideo,
  X,
  ChevronRight,
  SkipForward,
  PictureInPicture2,
  Cast,
  MessageSquare,
  Users,
  Subtitles as SubtitlesIcon,
} from "lucide-react";
import type { QualityProfile, PlaybackMethod } from "~/lib/plex/types";
import { setClientPlaybackPref } from "~/lib/playback-prefs";
import { findActiveMarker, type PlaybackMarker } from "~/lib/plex/markers";
import { NextEpisodeCard, type NextEpisode } from "./NextEpisodeCard";
import { TrackPicker } from "./tracks";
import { PreviewFrame } from "./preview";
import { documentPictureInPicture, openFloatingPlayer } from "./pip";
import { FloatingReactions } from "~/components/rooms/FloatingReactions";
import { PlayerWatchTogetherSidebar, WatchTogetherPlaybackStatus } from "~/components/rooms/PlayerWatchTogether";
import { useWatchTogether } from "~/hooks/useWatchTogether";
import { createRoomForRatingKey } from "~/lib/rooms/client";
import { ROOM_POLICY } from "~/lib/rooms/protocol";

interface AudioTrack {
  id: number;
  displayTitle: string;
  language?: string;
  languageCode?: string;
  codec?: string;
  channels?: number;
  selected?: boolean;
}

interface SubtitleTrack {
  id: number;
  displayTitle: string;
  language?: string;
  languageCode?: string;
  codec?: string;
  selected?: boolean;
  sidecarUrl?: string;
}

interface EpisodeInfo {
  ratingKey: string;
  title: string;
  index: number;
  thumb?: string;
  summary?: string;
  duration?: number;
  viewOffset?: number;
  viewCount?: number;
}

// Constants
const PROGRESS_REPORT_INTERVAL = 10000; // 10 seconds
const SCROBBLE_THRESHOLD = 0.9; // Mark as watched at 90%
const CONTROLS_HIDE_DELAY = 3000;
const SKIP_DURATION = 10;
const DOUBLE_TAP_WINDOW = 280;
const PLAYBACK_SPEEDS = [0.5, 0.75, 1, 1.25, 1.5, 2] as const;

// Webkit fullscreen types for iOS
interface WebkitDocument extends Document {
  webkitFullscreenElement?: Element;
  webkitExitFullscreen?: () => Promise<void>;
}

interface WebkitHTMLVideoElement extends HTMLVideoElement {
  webkitDisplayingFullscreen?: boolean;
  webkitEnterFullscreen?: () => void;
  webkitExitFullscreen?: () => void;
  webkitSupportsFullscreen?: boolean;
  webkitShowPlaybackTargetPicker?: () => void;
  webkitCurrentPlaybackTargetIsWireless?: boolean;
}

type MediaEffect = "play" | "pause" | "seek";

export interface VideoPlayerProps {
  backTo?: string;
  src: string;
  title: string;
  subtitle?: string;
  posterUrl?: string;
  durationMs?: number | null;
  resumePositionSeconds?: number;
  ratingKey: string;
  quality?: QualityProfile;
  availableQualities?: QualityProfile[];
  playbackMethod?: PlaybackMethod;
  mediaInfo?: {
    videoCodec?: string;
    audioCodec?: string;
    resolution?: string;
    bitrate?: number;
  };
  audioTracks?: AudioTrack[];
  subtitleTracks?: SubtitleTrack[];
  mediaId?: string;
  partId?: number;
  roomId?: string | null;
  roomAutoplay?: boolean;
  /** Subtitle stream Plex is burning into the current stream, if any. */
  burnedSubtitleId?: number | null;
  episodes?: EpisodeInfo[];
  seasonTitle?: string;
  seasonNumber?: number;
  episodeNumber?: number;
  markers?: PlaybackMarker[];
  nextEpisode?: NextEpisode | null;
  autoSkipIntro?: boolean;
  autoPlayNextEpisode?: boolean;
  creditsCountdownSeconds?: number;
  creditsFallbackSeconds?: number;
  background?: boolean;
  autoFullscreen?: boolean;
  trackReloadState?: TrackReloadState;
  onBeforeTrackReload?: (ratingKey: string, source: string, state: TrackReloadState) => void;
  onPictureInPictureChange?: (active: boolean, returnToPlayer?: boolean) => void;
  onBack?: () => void;
}

export interface TrackReloadState {
  paused: boolean;
  volume: number;
  muted: boolean;
}

function formatTime(seconds: number): string {
  if (!seconds || isNaN(seconds)) return "0:00";
  const hrs = Math.floor(seconds / 3600);
  const mins = Math.floor((seconds % 3600) / 60);
  const secs = Math.floor(seconds % 60);
  if (hrs > 0) {
    return `${hrs}:${mins.toString().padStart(2, "0")}:${secs
      .toString()
      .padStart(2, "0")}`;
  }
  return `${mins}:${secs.toString().padStart(2, "0")}`;
}

export function VideoPlayer({
  backTo = "/app",
  src,
  title,
  subtitle,
  posterUrl,
  durationMs,
  resumePositionSeconds = 0,
  ratingKey,
  quality,
  availableQualities = [],
  playbackMethod = "direct_play",
  mediaInfo,
  audioTracks = [],
  subtitleTracks = [],
  mediaId,
  partId,
  roomId = null,
  roomAutoplay = false,
  burnedSubtitleId = null,
  episodes = [],
  seasonTitle,
  seasonNumber,
  markers = [],
  nextEpisode = null,
  autoSkipIntro = false,
  autoPlayNextEpisode = true,
  creditsCountdownSeconds = 10,
  creditsFallbackSeconds = 0,
  background = false,
  autoFullscreen = false,
  trackReloadState,
  onBeforeTrackReload,
  onPictureInPictureChange,
  onBack,
}: VideoPlayerProps) {
  const navigate = useNavigate();
  const streamParams = new URL(src, "http://localhost").searchParams;
  const playbackSession = streamParams.get("session");
  const hasServerOffset = streamParams.has("offset");
  const containerRef = useRef<HTMLDivElement>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const progressBarRef = useRef<HTMLDivElement>(null);
  const hideControlsTimeoutRef = useRef<NodeJS.Timeout | null>(null);
  const hlsRef = useRef<HlsType | null>(null);
  const episodeTrigger = useRef<HTMLButtonElement>(null);
  const episodeClose = useRef<HTMLButtonElement>(null);
  const settingsTrigger = useRef<HTMLButtonElement>(null);
  const settingsPanelRef = useRef<HTMLDivElement>(null);
  const lastPointerTypeRef = useRef<string>("mouse");
  const touchStart = useRef<{ id: number; x: number; y: number } | null>(null);
  const lastTap = useRef<{ side: number; time: number } | null>(null);
  const [skipFeedback, setSkipFeedback] = useState(0);
  const orientationLocked = useRef(false);
  const settingsClosedOnPointerDownRef = useRef(false);

  // Playback state
  const [isPlaying, setIsPlaying] = useState(false);
  const [wantsToPlay, setWantsToPlay] = useState(!trackReloadState?.paused);
  const [playbackRate, setPlaybackRate] = useState(1);
  const [isMuted, setIsMuted] = useState(trackReloadState?.muted ?? false);
  const [fullscreenSurface, setFullscreenSurface] = useState<"page" | "player" | "video">("page");
  const [showControls, setShowControls] = useState(true);
  const [currentTime, setCurrentTime] = useState(0);
  const [duration, setDuration] = useState(durationMs ? durationMs / 1000 : 0);
  const [buffered, setBuffered] = useState(0);
  const [volume, setVolume] = useState(trackReloadState?.volume ?? 1);
  useEffect(() => {
    if (!trackReloadState || !videoRef.current) return;
    videoRef.current.volume = trackReloadState.volume;
    videoRef.current.muted = trackReloadState.muted;
  }, [trackReloadState]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [progressError, setProgressError] = useState(false);
  const [watchedError, setWatchedError] = useState(false);
  useEffect(() => {
    if (!skipFeedback) return;
    const timer = setTimeout(() => setSkipFeedback(0), 650);
    return () => clearTimeout(timer);
  }, [skipFeedback]);

  // UI state
  const [isSeeking, setIsSeeking] = useState(false);
  const [hoverTime, setHoverTime] = useState<number | null>(null);
  const [hoverPosition, setHoverPosition] = useState<number>(0);
  const [showQualityMenu, setShowQualityMenu] = useState(false);
  const [showTooltip, setShowTooltip] = useState(false);
  const [hasTriedTranscode, setHasTriedTranscode] = useState(
    playbackMethod === "transcode"
  );
  // Scrubber lock for transcoded streams - prevents seeking until stream is ready
  const [scrubberReady, setScrubberReady] = useState(
    playbackMethod === "direct_play"
  );

  // Track/Episode panel state
  const [showSettingsPanel, setShowSettingsPanel] = useState(false);
  const [settingsTab, setSettingsTab] = useState<"quality" | "speed">(availableQualities.length ? "quality" : "speed");
  const [tracksOpen, setTracksOpen] = useState(false);
  const trackChangeInFlight = useRef(false);
  const [trackPending, setTrackPending] = useState(false);
  const [showEpisodePanel, setShowEpisodePanel] = useState(false);
  useEffect(() => {
    if (!showEpisodePanel) return;
    const trigger = episodeTrigger.current;
    episodeClose.current?.focus();
    return () => trigger?.focus();
  }, [showEpisodePanel]);
  const [selectedAudioTrack, setSelectedAudioTrack] = useState<number | null>(
    audioTracks.find((t) => t.selected)?.id || null
  );
  const [selectedSubtitleTrack, setSelectedSubtitleTrack] = useState<
    number | null
  >(subtitleTracks.find((t) => t.selected)?.id || null);
  const lastSubtitleTrackRef = useRef<number | null>(
    subtitleTracks.find((t) => t.selected)?.id ?? subtitleTracks[0]?.id ?? null
  );
  useEffect(() => {
    if (selectedSubtitleTrack !== null) {
      lastSubtitleTrackRef.current = selectedSubtitleTrack;
    }
  }, [selectedSubtitleTrack]);
  const [trackError, setTrackError] = useState<string | null>(null);
  const sidecarId =
    burnedSubtitleId === null
      ? subtitleTracks.find(
          (t) => t.id === selectedSubtitleTrack && t.sidecarUrl
        )?.id
      : undefined;
  const sidecarTrack = subtitleTracks.find((t) => t.id === sidecarId);

  // Markers / next episode / PiP state
  const [hasEnded, setHasEnded] = useState(false);
  const [nextUpDismissed, setNextUpDismissed] = useState(false);
  const [pipSupported, setPipSupported] = useState(false);
  const [isPip, setIsPip] = useState(false);
  const changingPictureInPicture = useRef(false);
  const closeFloatingPlayer = useRef<Awaited<ReturnType<typeof openFloatingPlayer>>>(undefined);
  const pictureInPictureChange = useRef(onPictureInPictureChange);
  pictureInPictureChange.current = onPictureInPictureChange;
  const [deliveredSize, setDeliveredSize] = useState<string | null>(null);
  const [castAvailable, setCastAvailable] = useState(false);
  const [isCasting, setIsCasting] = useState(false);
  const [castError, setCastError] = useState<string | null>(null);
  const autoSkippedRef = useRef(new Set<number>());

  // Watch Together (room mode + mid-playback Teleparty conversion)
  const [activeRoomId, setActiveRoomId] = useState<string | null>(roomId ?? null);
  const goBack = () => {
    if (activeRoomId) {
      navigate(`/app/rooms/${encodeURIComponent(activeRoomId)}`, { replace: true });
    } else if (onBack) {
      onBack();
    } else {
      navigate(backTo, { replace: true });
    }
  };
  const backLabel = activeRoomId ? "Return to Lobby" : "Back";
  const [showChatSidebar, setShowChatSidebar] = useState<boolean>(Boolean(roomId));
  const [hideReactions, setHideReactions] = useState(false);
  const [startingRoom, setStartingRoom] = useState(false);
  const [roomBannerError, setRoomBannerError] = useState<string | null>(null);
  const syncSeekHandlerRef = useRef<((targetSeconds: number) => void) | null>(null);
  const localMediaEffectsRef = useRef<Partial<Record<MediaEffect, { expiresAt: number; position?: number }>>>({});
  const expectMediaEffect = useCallback((effect: MediaEffect, position?: number) => {
    localMediaEffectsRef.current[effect] = { expiresAt: performance.now() + 1000, position };
  }, []);
  const consumeMediaEffect = useCallback((effect: MediaEffect, position?: number) => {
    const expected = localMediaEffectsRef.current[effect];
    delete localMediaEffectsRef.current[effect];
    return !!expected && performance.now() <= expected.expiresAt &&
      (effect !== "seek" || (expected.position !== undefined && position !== undefined &&
        Math.abs(expected.position - position) * 1000 <= ROOM_POLICY.alignmentToleranceMs));
  }, []);

  useEffect(() => {
    setActiveRoomId(roomId ?? null);
    if (roomId) setShowChatSidebar(true);
  }, [roomId]);

  const wt = useWatchTogether({
    roomId: activeRoomId,
    videoRef,
    playbackSessionId: playbackSession,
    isSourceReady: () => hasInitializedRef.current && !isNavigatingRef.current,
    autoStart: roomAutoplay,
    chatOpen: showChatSidebar,
    onSyncSeek: (targetSeconds) => {
      syncSeekHandlerRef.current?.(targetSeconds);
    },
    onSyncPlaybackEffect: expectMediaEffect,
    onMediaChange: (nextKey, nextRoomId) => {
      navigate(`/app/watch/${encodeURIComponent(nextKey)}?room=${encodeURIComponent(nextRoomId)}`, {
        replace: true,
      });
    },
    onEnded: () => {
      setActiveRoomId(null);
      setShowChatSidebar(false);
      navigate("/app", { replace: true });
    },
  });

  const wtRef = useRef(wt);
  wtRef.current = wt;

  const sendRoomPlaybackIntent = useCallback((action: "play" | "pause") => {
    const room = wtRef.current;
    const snapshot = room.snapshot;
    if (!snapshot) return;
    if (action === "play" && room.autoplayBlocked && snapshot.phase === "playing") {
      void room.resumeAfterAutoplayBlock();
      return;
    }
    if (!room.canControlPlayback) return;
    const playRequested = snapshot.phase === "playing" || snapshot.resumeAfterPrepare;
    if (action === "pause" && playRequested) void room.pause().catch(() => {});
    if (action === "play" && !playRequested && !snapshot.sync?.needsPosition &&
        (snapshot.sync?.stage !== "decision" || room.isHost)) void room.play().catch(() => {});
  }, []);

  // Keep local play-intent UI state aligned with authoritative room phase.
  useEffect(() => {
    if (!activeRoomId || !wt.snapshot) return;
    setWantsToPlay(wt.snapshot.phase === "playing" || wt.snapshot.resumeAfterPrepare);
  }, [activeRoomId, wt.snapshot]);

  const handleStartWatchTogetherMidPlayback = async () => {
    if (startingRoom || activeRoomId) return;
    setStartingRoom(true);
    setRoomBannerError(null);
    try {
      const currentPosMs = Math.max(0, Math.round((videoRef.current?.currentTime ?? 0) * 1000));
      const envelope = await createRoomForRatingKey(ratingKey, {
        mediaId,
        partId: partId !== undefined ? String(partId) : undefined,
        startPositionMs: currentPosMs,
      });
      navigate(`/app/rooms/${encodeURIComponent(envelope.snapshot.roomId)}`);
    } catch (err) {
      setRoomBannerError(
        err instanceof Error ? err.message : "Could not start Watch Together."
      );
    } finally {
      setStartingRoom(false);
    }
  };

  useEffect(() => {
    setHasEnded(false);
    setNextUpDismissed(false);
    autoSkippedRef.current.clear();
  }, [ratingKey]);

  useEffect(() => {
    const video = videoRef.current;
    setPipSupported(Boolean(documentPictureInPicture()) || document.pictureInPictureEnabled === true);
    return () => {
      closeFloatingPlayer.current?.(false);
      if (video && document.pictureInPictureElement === video) {
        void document.exitPictureInPicture().catch(() => {});
      }
    };
  }, []);

  useEffect(() => {
    const video = videoRef.current as WebkitHTMLVideoElement | null;
    if (!video || (src.includes(".m3u8") && !video.canPlayType("application/vnd.apple.mpegurl"))) return;
    let cancelled = false;
    let availabilityId: number | undefined;
    const remote = video.remote;
    const changed = () => setIsCasting(video.webkitCurrentPlaybackTargetIsWireless === true || remote?.state === "connected");
    const availability = (event: Event) => setCastAvailable((event as Event & { availability: string }).availability === "available");
    if (video.webkitShowPlaybackTargetPicker) {
      video.addEventListener("webkitplaybacktargetavailabilitychanged", availability);
      video.addEventListener("webkitcurrentplaybacktargetiswirelesschanged", changed);
    } else if (remote?.watchAvailability) {
      void remote.watchAvailability((available) => { if (!cancelled) setCastAvailable(available); }).then((id) => {
        if (cancelled) void remote.cancelWatchAvailability(id).catch(() => {});
        else availabilityId = id;
      }).catch(() => {});
      remote.addEventListener("connect", changed);
      remote.addEventListener("disconnect", changed);
    }
    return () => {
      cancelled = true;
      video.removeEventListener("webkitplaybacktargetavailabilitychanged", availability);
      video.removeEventListener("webkitcurrentplaybacktargetiswirelesschanged", changed);
      remote?.removeEventListener("connect", changed);
      remote?.removeEventListener("disconnect", changed);
      if (availabilityId !== undefined) void remote.cancelWatchAvailability(availabilityId).catch(() => {});
    };
  }, [src]);

  const chooseCastTarget = async () => {
    const video = videoRef.current as WebkitHTMLVideoElement | null;
    setCastError(null);
    try {
      if (video?.webkitShowPlaybackTargetPicker) video.webkitShowPlaybackTargetPicker();
      else await video?.remote?.prompt();
    } catch (error) {
      if (!(error instanceof Error && error.name === "NotAllowedError")) setCastError("Couldn't connect to the receiver. You can continue watching here.");
    }
  };

  // Refs for values that shouldn't trigger re-renders
  const hasScrobbledRef = useRef(false);
  const scrobbleRetryAfterRef = useRef(0);
  const hasInitializedRef = useRef(false);
  const currentMethodRef = useRef(playbackMethod);
  const loadingTimeoutRef = useRef<NodeJS.Timeout | null>(null);
  const isNavigatingRef = useRef(false); // Prevents duplicate stream reloads
  const seekDebounceRef = useRef<NodeJS.Timeout | null>(null);
  const pendingSeekRef = useRef<number | null>(null); // Track pending seek position
  const timelineSequenceRef = useRef(0);
  const lastPositionRef = useRef(resumePositionSeconds);
  const lastDurationRef = useRef(durationMs ? durationMs / 1000 : 0);

  // Update method ref when prop changes
  useEffect(() => {
    currentMethodRef.current = playbackMethod;
  }, [playbackMethod]);

  // Reset state when new stream loads
  useEffect(() => {
    console.log("[VideoPlayer] New stream loaded, resetting state");
    isNavigatingRef.current = false;
    pendingSeekRef.current = null;
    hasInitializedRef.current = false;
    // Clear error from previous stream
    setError(null);
    setIsLoading(true);
    setIsPlaying(false);
    setDuration(durationMs ? durationMs / 1000 : 0);
    setCurrentTime(resumePositionSeconds);
    setBuffered(0);
    // Lock scrubber for transcoded streams until ready
    setScrubberReady(playbackMethod === "direct_play");
    // Clear any pending debounce from previous stream
    if (seekDebounceRef.current) {
      clearTimeout(seekDebounceRef.current);
      seekDebounceRef.current = null;
    }
  }, [src, playbackMethod, durationMs, resumePositionSeconds]);

  // Cleanup debounce timer on unmount
  useEffect(() => {
    return () => {
      if (seekDebounceRef.current) {
        clearTimeout(seekDebounceRef.current);
      }
    };
  }, []);

  // Loading timeout - longer for transcode (30s) vs direct play (15s)
  useEffect(() => {
    if (isLoading && !error) {
      const timeout = playbackMethod === "transcode" ? 30000 : 15000;
      loadingTimeoutRef.current = setTimeout(() => {
        console.log(
          "[VideoPlayer] Loading timeout - resetting navigation state"
        );
        // CRITICAL: Reset navigation ref so user can try again
        isNavigatingRef.current = false;
        pendingSeekRef.current = null;
        hlsRef.current?.destroy();
        hlsRef.current = null;
        const video = videoRef.current;
        if (video && !video.paused) {
          if (activeRoomId) expectMediaEffect("pause");
          video.pause();
        }
        setError("Loading is taking too long. The stream may be unavailable.");
        setIsLoading(false);
      }, timeout);
    } else {
      if (loadingTimeoutRef.current) {
        clearTimeout(loadingTimeoutRef.current);
        loadingTimeoutRef.current = null;
      }
    }

    return () => {
      if (loadingTimeoutRef.current) {
        clearTimeout(loadingTimeoutRef.current);
      }
    };
  }, [isLoading, error, playbackMethod, activeRoomId, expectMediaEffect]);

  /**
   * Report progress to Plex
   */
  const reportProgress = useCallback(
    async (state: "playing" | "paused" | "stopped") => {
      const video = videoRef.current;
      if (!video || !ratingKey || isNavigatingRef.current || (activeRoomId && video.seeking)) return;
      lastPositionRef.current = video.currentTime;

      const time = Math.round(video.currentTime * 1000);
      const dur = durationMs || Math.round(video.duration * 1000);
      if (!Number.isFinite(dur) || dur <= 0) return;

      try {
        const response = await fetch("/api/plex/timeline", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            ratingKey,
            state,
            time,
            duration: dur,
            session: playbackSession,
            sequence: ++timelineSequenceRef.current,
          }),
          keepalive: true,
        });
        if (!response.ok) throw new Error(`Progress report failed (${response.status})`);
        setProgressError(false);
      } catch (e) {
        setProgressError(true);
        console.error("Failed to report progress:", e);
      }
    },
    [activeRoomId, ratingKey, playbackSession, durationMs]
  );

  /**
   * Mark as watched
   */
  const markWatched = useCallback(async (force = false) => {
    if (!ratingKey || hasScrobbledRef.current) return;
    if (!force && Date.now() < scrobbleRetryAfterRef.current) return;
    hasScrobbledRef.current = true;
    try {
      const response = await fetch("/api/plex/scrobble", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ ratingKey }),
      });
      if (!response.ok) throw new Error(`Watched report failed (${response.status})`);
      setWatchedError(false);
    } catch (e) {
      console.error("Failed to mark as watched:", e);
      hasScrobbledRef.current = false;
      scrobbleRetryAfterRef.current = Date.now() + 10000;
      setWatchedError(true);
    }
  }, [ratingKey]);

  /**
   * Check if should scrobble
   */
  const checkScrobble = useCallback(() => {
    const video = videoRef.current;
    if (!video || hasScrobbledRef.current || !duration) return;
    if (video.currentTime / duration >= SCROBBLE_THRESHOLD) {
      markWatched();
    }
  }, [markWatched, duration]);

  /**
   * Handle quality change
   */
  const handleQualityChange = useCallback(
    (newQuality: QualityProfile) => {
      setShowQualityMenu(false);
      const video = videoRef.current;
      const currentPos =
        video && hasInitializedRef.current && Number.isFinite(video.currentTime) && video.currentTime >= 0
          ? Math.floor(video.currentTime * 1000)
          : Math.floor(resumePositionSeconds * 1000);
      if (activeRoomId) void wtRef.current.prepareSourceReplacement(currentPos).catch(() => {});

      // Stop all media loading before navigation
      lastPositionRef.current = currentPos / 1000;
      isNavigatingRef.current = true;
      if (video) {
        video.pause();
        video.removeAttribute("src");
        video.load();
      }
      if (hlsRef.current) {
        hlsRef.current.destroy();
        hlsRef.current = null;
      }

      const params = new URLSearchParams();
      params.set("t", currentPos.toString());
      params.set("quality", newQuality.id);
      if (!newQuality.isOriginal) params.set("transcode", "1");
      if (activeRoomId) params.set("room", activeRoomId);

      navigate(`/app/watch/${ratingKey}?${params.toString()}`, {
        replace: true,
      });
    },
    [activeRoomId, navigate, ratingKey, resumePositionSeconds]
  );

  /**
   * Retry with transcoding
   */
  const retryWithTranscode = useCallback((failure?: "media_error") => {
    if (hasTriedTranscode) return;
    setHasTriedTranscode(true);
    setError(null);
    setIsLoading(true);

    const video = videoRef.current;
    const currentPos =
      video && hasInitializedRef.current && Number.isFinite(video.currentTime) && video.currentTime >= 0
        ? Math.floor(video.currentTime * 1000)
        : Math.floor(resumePositionSeconds * 1000);
    if (activeRoomId) void wtRef.current.prepareSourceReplacement(currentPos, true, failure).catch(() => {});

    // Stop all media loading before navigation
    lastPositionRef.current = currentPos / 1000;
    isNavigatingRef.current = true;
    if (video) {
      video.pause();
      video.removeAttribute("src");
      video.load();
    }
    if (hlsRef.current) {
      hlsRef.current.destroy();
      hlsRef.current = null;
    }

    const params = new URLSearchParams();
    params.set("t", currentPos.toString());
    params.set("quality", "1080p-20");
    params.set("transcode", "1");
    if (activeRoomId) {
      params.set("room", activeRoomId);
    }

    console.log(`[VideoPlayer] Switching to transcode at ${currentPos}ms`);
    navigate(`/app/watch/${ratingKey}?${params.toString()}`, { replace: true });
  }, [activeRoomId, hasTriedTranscode, navigate, ratingKey, resumePositionSeconds]);

  const transcodeRecoveryRef = useRef({ hasTriedTranscode, retryWithTranscode });
  transcodeRecoveryRef.current = { hasTriedTranscode, retryWithTranscode };

  /**
   * Reload stream at a specific position (in seconds).
   * This is the centralized function for handling out-of-buffer seeks.
   * It includes guards against duplicate calls and debouncing for rapid scrubs.
   */
  const reloadStreamAtPosition = useCallback(
    (targetSeconds: number, immediate = false) => {
      // Guard against duplicate navigations - just update the pending target
      if (isNavigatingRef.current) {
        pendingSeekRef.current = targetSeconds;
        return;
      }

      const video = videoRef.current;

      const executeReload = (finalTargetSeconds: number) => {
        // Double-check we're not already navigating
        if (isNavigatingRef.current) return;
        isNavigatingRef.current = true;
        lastPositionRef.current = finalTargetSeconds;
        if (activeRoomId) {
          void wtRef.current.prepareSourceReplacement(Math.floor(finalTargetSeconds * 1000)).catch(() => {});
        }

        // Lock scrubber until new stream is ready
        setScrubberReady(false);

        console.log(`[VideoPlayer] Reloading stream at ${finalTargetSeconds}s`);

        // The src cleanup stops this exact session. An asynchronous stopped
        // timeline here can arrive after the replacement stream starts and stop it.
        // Stop all media loading before navigation
        if (video && video.src) {
          video.pause();
          video.removeAttribute("src");
          video.load();
        }
        if (hlsRef.current) {
          hlsRef.current.destroy();
          hlsRef.current = null;
        }

        setIsLoading(true);

        const params = new URLSearchParams();
        params.set("t", Math.floor(finalTargetSeconds * 1000).toString());
        if (quality) {
          params.set("quality", quality.id);
          if (!quality.isOriginal) {
            params.set("transcode", "1");
          }
        }
        if (activeRoomId) {
          params.set("room", activeRoomId);
        }

        navigate(`/app/watch/${ratingKey}?${params.toString()}`, {
          replace: true,
        });
      };

      // Clear any pending debounce
      if (seekDebounceRef.current) {
        clearTimeout(seekDebounceRef.current);
        seekDebounceRef.current = null;
      }

      if (immediate) {
        // For immediate mode, use the target directly
        pendingSeekRef.current = null;
        executeReload(targetSeconds);
      } else {
        // Debounce: wait 500ms before reloading to allow for iOS native scrubbing
        // Each call resets the timer and updates the pending target
        pendingSeekRef.current = targetSeconds;
        seekDebounceRef.current = setTimeout(() => {
          // Use the most recent pending target (may have been updated by subsequent calls)
          const finalTarget = pendingSeekRef.current ?? targetSeconds;
          pendingSeekRef.current = null;
          seekDebounceRef.current = null;
          executeReload(finalTarget);
        }, 500);
      }
    },
    [activeRoomId, navigate, quality, ratingKey]
  );

  /** Saves the pick on Plex, then restarts the stream unless a sidecar subtitle can switch in place. */
  const handleTrackSelect = useCallback(
    async (kind: "audio" | "subtitle", id: number) => {
      const previous =
        kind === "audio" ? selectedAudioTrack : selectedSubtitleTrack;
      if (!partId || id === (previous ?? 0) || trackChangeInFlight.current) return;
      const setSelected =
        kind === "audio" ? setSelectedAudioTrack : setSelectedSubtitleTrack;
      setTrackError(null);
      trackChangeInFlight.current = true;
      setTrackPending(true);

      const response = await fetch("/api/plex/streams", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          partId,
          [kind === "audio" ? "audioStreamID" : "subtitleStreamID"]: id,
        }),
      }).catch(() => null);
      trackChangeInFlight.current = false;
      setTrackPending(false);
      if (!response?.ok) {
        setTrackError("Couldn't change the track. Try again.");
        return;
      }
      setSelected(id || null);

      const next = subtitleTracks.find((t) => t.id === id);
      if (
        kind === "audio" ||
        burnedSubtitleId !== null ||
        (id !== 0 && !next?.sidecarUrl)
      ) {
        const video = videoRef.current;
        if (video) onBeforeTrackReload?.(ratingKey, src, { paused: video.paused, volume: video.volume, muted: video.muted });
        reloadStreamAtPosition(video?.currentTime ?? resumePositionSeconds, true);
      }
    },
    [
      partId,
      selectedAudioTrack,
      selectedSubtitleTrack,
      subtitleTracks,
      burnedSubtitleId,
      reloadStreamAtPosition,
      resumePositionSeconds,
      onBeforeTrackReload,
      ratingKey,
      src,
    ]
  );

  // Show only the chosen sidecar; hls.js can add text tracks of its own.
  useEffect(() => {
    const tracks = videoRef.current?.textTracks;
    // jsdom's TextTrackList is not an EventTarget.
    if (typeof tracks?.addEventListener !== "function") return;
    const apply = () => {
      for (const track of Array.from(tracks)) {
        track.mode =
          track.id === `sidecar-${sidecarId}` ? "showing" : "disabled";
      }
    };
    apply();
    tracks.addEventListener("addtrack", apply);
    return () => tracks.removeEventListener("addtrack", apply);
  }, [sidecarId]);

  /**
   * Check if a time position is within the buffered range.
   */
  const isTimeBuffered = useCallback((time: number): boolean => {
    const video = videoRef.current;
    if (!video) return false;

    for (let i = 0; i < video.buffered.length; i++) {
      const start = video.buffered.start(i);
      const end = video.buffered.end(i);
      // Allow 5 second tolerance for ongoing buffer
      if (time >= start - 1 && time <= end + 5) {
        return true;
      }
    }
    return false;
  }, []);

  /**
   * Apply a local media seek (buffered native seek or out-of-buffer stream reload).
   */
  const applyLocalSeek = useCallback(
    (targetTime: number, immediate = false) => {
      const video = videoRef.current;
      if (!video) return;

      const clampedTime = Math.max(
        0,
        Math.min(targetTime, duration || video.duration || targetTime)
      );

      const isTranscoding =
        playbackMethod === "transcode" || playbackMethod === "direct_stream";

      if (!isTranscoding || isTimeBuffered(clampedTime)) {
        if (activeRoomId) expectMediaEffect("seek", clampedTime);
        video.currentTime = clampedTime;
        setCurrentTime(clampedTime);
      } else {
        reloadStreamAtPosition(clampedTime, immediate);
      }
    },
    [activeRoomId, duration, expectMediaEffect, playbackMethod, isTimeBuffered, reloadStreamAtPosition]
  );

  syncSeekHandlerRef.current = (targetSeconds: number) => {
    applyLocalSeek(targetSeconds, true);
  };

  /**
   * Seek to position - handles both buffered and unbuffered seeks.
   * In Watch Together mode, routes user seeks through the room coordinator so all participants stay in sync.
   */
  const seekToPosition = useCallback(
    (targetTime: number, immediate = false) => {
      const video = videoRef.current;
      if (!video) return false;

      // Clamp to valid range
      const clampedTime = Math.max(
        0,
        Math.min(targetTime, duration || video.duration)
      );
      if (!Number.isFinite(clampedTime)) return false;

      if (activeRoomId) {
        const room = wtRef.current;
        if (!room.snapshot) return false;
        if (!room.canControlPlayback || (room.snapshot.sync?.stage === "decision" && !room.isHost)) {
          wtRef.current.showToast("Only the host can control playback.");
          return false;
        }
        void room.seek(Math.round(clampedTime * 1000)).catch(() => {});
        return true;
      }

      // For transcoded streams, check if we need to reload
      const isTranscoding =
        playbackMethod === "transcode" || playbackMethod === "direct_stream";

      // Block out-of-buffer seeks when scrubber is locked (transcoding not ready)
      if (isTranscoding && !scrubberReady && !isTimeBuffered(clampedTime)) {
        console.log(
          "[VideoPlayer] Scrubber locked - ignoring out-of-buffer seek"
        );
        return false;
      }

      applyLocalSeek(clampedTime, immediate);
      return true;
    },
    [
      activeRoomId,
      applyLocalSeek,
      duration,
      playbackMethod,
      isTimeBuffered,
      scrubberReady,
    ]
  );

  useEffect(() => {
    const video = videoRef.current;
    const session = navigator.mediaSession;
    if ((!activeRoomId && !isPip) || !video || !session) return;

    const handlers: Array<[MediaSessionAction, MediaSessionActionHandler]> = [
      ["play", () => {
        if (activeRoomId) return sendRoomPlaybackIntent("play");
        setWantsToPlay(true);
        void video.play().catch(() => {});
      }],
      ["pause", () => {
        if (activeRoomId) return sendRoomPlaybackIntent("pause");
        setWantsToPlay(false);
        video.pause();
      }],
    ];
    if (activeRoomId) handlers.push(
      ["seekto", ({ seekTime }) => { if (seekTime !== undefined) seekToPosition(seekTime); }],
      ["seekbackward", ({ seekOffset }) => seekToPosition(video.currentTime - (seekOffset ?? SKIP_DURATION))],
      ["seekforward", ({ seekOffset }) => seekToPosition(video.currentTime + (seekOffset ?? SKIP_DURATION))],
    );
    const registered = handlers.flatMap(([action, handler]) => {
      try {
        session.setActionHandler(action, handler);
        return [action];
      } catch {
        return [];
      }
    });
    return () => {
      for (const action of registered) session.setActionHandler(action, null);
    };
  }, [activeRoomId, isPip, seekToPosition, sendRoomPlaybackIntent]);

  /**
   * Initialize HLS.js or native playback
   * HLS.js is dynamically imported to enable code-splitting (ISS-003)
   */
  useEffect(() => {
    const video = videoRef.current;
    if (!video) return;

    const isHls = src.includes(".m3u8");

    // Clean up previous HLS instance
    if (hlsRef.current) {
      hlsRef.current.destroy();
      hlsRef.current = null;
    }

    if (!isHls) {
      video.src = src;
      return;
    }

    const nativeHls = video.canPlayType("application/vnd.apple.mpegurl");
    const startPosition = hasServerOffset ? resumePositionSeconds : -1;
    // Chromium's native demuxer probes blank Plex segments before seeking to the offset.
    const useHlsForOffset = startPosition > 0 && /\b(?:Chrome|Chromium)\//.test(navigator.userAgent);
    const loadNativeHls = () => {
      console.log("[VideoPlayer] Using native HLS");
      video.src = src;
      if (startPosition > 0) video.currentTime = startPosition;
    };
    if (nativeHls && !useHlsForOffset) {
      loadNativeHls();
      return;
    }

    let cancelled = false;

    import("hls.js")
      .then(({ default: HlsClass, Events, ErrorTypes }) => {
        if (cancelled) return;

        if (!HlsClass.isSupported()) {
          if (nativeHls) loadNativeHls();
          else setError("HLS streaming not supported in this browser");
          return;
        }

        console.log("[VideoPlayer] Using HLS.js (dynamically loaded)");
        const hls = new HlsClass({
          enableWorker: true,
          lowLatencyMode: false,
          // Leave room for new segments by trimming watched media and limiting read-ahead.
          backBufferLength: 12,
          maxBufferLength: 10,
          maxBufferSize: 32_000_000,
          maxMaxBufferLength: 24,
          startPosition,
        });

        hlsRef.current = hls;
        let mediaRecoveryAttempted = false;
        hls.attachMedia(video);

        hls.on(Events.MEDIA_ATTACHED, () => {
          hls.loadSource(src);
        });

        hls.on(Events.ERROR, (_, data) => {
          console.error("[VideoPlayer] HLS error:", data.type, data.details);
          if (data.fatal) {
            if (
              data.type === ErrorTypes.MEDIA_ERROR &&
              !mediaRecoveryAttempted
            ) {
              mediaRecoveryAttempted = true;
              void wtRef.current.prepareSourceReplacement(Math.round(video.currentTime * 1000), false, "media_error").catch(() => {});
              hls.recoverMediaError();
            } else {
              hls.destroy();
              hlsRef.current = null;
              if (
                data.type === ErrorTypes.MEDIA_ERROR &&
                playbackMethod !== "transcode" &&
                !transcodeRecoveryRef.current.hasTriedTranscode
              ) {
                console.log(
                  "[VideoPlayer] Direct play failed, trying transcode"
                );
                transcodeRecoveryRef.current.retryWithTranscode("media_error");
              } else {
                const failure = data.type === ErrorTypes.NETWORK_ERROR ? "network_error" : "media_error";
                void wtRef.current.prepareSourceReplacement(null, false, failure).catch(() => {});
                setError("Failed to load video. Try a different quality.");
                setIsLoading(false);
              }
            }
          }
        });
      })
      .catch((err) => {
        console.error("[VideoPlayer] Failed to load HLS.js:", err);
        if (!cancelled) {
          setError("Failed to load video player. Please refresh the page.");
        }
      });

    return () => {
      cancelled = true;
      if (hlsRef.current) {
        hlsRef.current.destroy();
        hlsRef.current = null;
      }
    };
  }, [src, playbackMethod, hasServerOffset, resumePositionSeconds]);

  // A stopped timeline only reports progress; explicitly release the Plex transcoder.
  useEffect(() => {
    if (error) return;
    const stream = new URL(src, window.location.origin);
    const session = stream.searchParams.get("session");
    if (!session || !stream.pathname.startsWith("/api/plex/hls/")) return;
    const stopUrl = `${stream.pathname.replace(
      /start\.m3u8$/,
      "stop"
    )}?${new URLSearchParams({ session })}`;
    const pingUrl = `${stream.pathname.replace(
      /start\.m3u8$/,
      "ping"
    )}?${new URLSearchParams({ session })}`;
    const keepalive = setInterval(() => {
      void fetch(pingUrl).catch(() => {});
    }, 30000);
    let stopped = false;
    const stop = () => {
      if (stopped) return;
      stopped = true;
      clearInterval(keepalive);
      void fetch(stopUrl, { keepalive: true }).catch(() => {});
    };
    window.addEventListener("pagehide", stop);
    return () => {
      window.removeEventListener("pagehide", stop);
      stop();
    };
  }, [src, error]);

  /**
   * Video event handlers
   */
  useEffect(() => {
    const video = videoRef.current;
    if (!video) return;
    const hasNativeControls = () => video.controls || isPip || document.fullscreenElement === video ||
      document.pictureInPictureElement === video || Boolean((video as WebkitHTMLVideoElement).webkitDisplayingFullscreen);
    const acceptsNativeIntent = () => activeRoomId && hasInitializedRef.current && !isNavigatingRef.current &&
      !wtRef.current.isReplacingSource() && hasNativeControls();

    const updateDeliveredSize = () => setDeliveredSize(video.videoWidth > 0 && video.videoHeight > 0 ? `${video.videoWidth}×${video.videoHeight}` : null);
    const onLoadedMetadata = () => {
      updateDeliveredSize();
      console.log("[VideoPlayer] Metadata loaded, duration:", video.duration);
      // iOS can defer buffering until the viewer presses Play.
      if (!activeRoomId && !hasInitializedRef.current && video.readyState === HTMLMediaElement.HAVE_METADATA &&
          typeof (video as WebkitHTMLVideoElement).webkitEnterFullscreen === "function") {
        setIsLoading(false);
        setShowControls(true);
      }
      if (
        !durationMs &&
        Number.isFinite(video.duration) &&
        video.duration > 0
      ) {
        setDuration(video.duration);
      }
    };

    const onCanPlay = () => {
      console.log("[VideoPlayer] Can play");
      if (activeRoomId) wtRef.current.finishSourceRecovery();
      // Don't clear loading here - let onPlaying handle it
      // This ensures loading spinner shows until video actually starts playing

      // Auto-play and initial seek (only once)
      if (!hasInitializedRef.current) {
        hasInitializedRef.current = true;

        // HLS already has a start position. Seeking again can restart the stream.
        if (
          !hasServerOffset &&
          (activeRoomId
            ? Math.abs(video.currentTime - resumePositionSeconds) * 1000 > ROOM_POLICY.alignmentToleranceMs
            : resumePositionSeconds > 0 && video.currentTime < resumePositionSeconds - 5)
        ) {
          console.log(
            `[VideoPlayer] Seeking to resume position: ${resumePositionSeconds}s`
          );
          if (activeRoomId) expectMediaEffect("seek", resumePositionSeconds);
          video.currentTime = resumePositionSeconds;
        }

        if (activeRoomId) {
          // In Watch Together mode, let the room coordinator drive play/pause
          // so we don't fight the room's lobby/paused/preparing barrier.
          setIsLoading(false);
          setScrubberReady(true);
          setShowControls(true);
        } else if (!wantsToPlay) {
          setIsLoading(false);
          setScrubberReady(true);
          setShowControls(true);
        } else {
          video.play().catch((e) => {
            console.log("[VideoPlayer] Autoplay blocked:", e.message);
            video.muted = true;
            setIsMuted(true);
            video.play().catch(() => {
              // Autoplay completely blocked - clear loading and show controls
              setIsLoading(false);
              setWantsToPlay(false);
              setShowControls(true);
            });
          });
        }
      } else if (!activeRoomId && wantsToPlay && video.paused) {
        // Resume playback after buffering if user intended to play
        video.play().catch(() => {});
      }
    };

    /**
     * Handle native seeking events (e.g., from iOS native fullscreen controls).
     * For transcoded streams seeking outside buffer, we use a longer debounce
     * to capture the final position when user stops dragging.
     *
     * NOTE: We can't rely on `seeked` event because it only fires when seek
     * completes - seeking to an unbuffered position never completes (stalls).
     */
    const onSeeking = () => {
      // Don't handle seeking during initial load or if navigation is already in progress
      if (!hasInitializedRef.current || isNavigatingRef.current) return;
      if (activeRoomId) {
        const target = video.currentTime;
        if (consumeMediaEffect("seek", target) || !acceptsNativeIntent() || !Number.isFinite(target)) return;
        const previous = lastPositionRef.current;
        if (target === previous) return;
        // Native controls update currentTime before firing seeking. Restore the local frame until the room accepts the seek.
        expectMediaEffect("seek", previous);
        video.currentTime = previous;
        seekToPosition(target);
        return;
      }

      const isTranscoding =
        playbackMethod === "transcode" || playbackMethod === "direct_stream";
      if (!isTranscoding) return;

      const seekTarget = video.currentTime;

      // Check if seek target is within buffered range
      if (!isTimeBuffered(seekTarget)) {
        // Track the pending seek target
        pendingSeekRef.current = seekTarget;

        // Show loading UI
        setIsLoading(true);
        setScrubberReady(false);

        // Use debounced reload with longer timeout (500ms) to allow iOS scrubbing
        // The debounce will reset with each seeking event, capturing the final position
        reloadStreamAtPosition(seekTarget, false);
      }
    };

    /**
     * Handle seek completion - used for within-buffer seeks to clear loading state.
     * For out-of-buffer seeks, the video stalls and seeked may not fire,
     * so we rely on the debounced reload from onSeeking.
     */
    const onSeeked = () => {
      // If we completed a seek within buffer, clear loading state
      if (!isNavigatingRef.current && isTimeBuffered(video.currentTime)) {
        setIsLoading(false);
        setScrubberReady(true);
        pendingSeekRef.current = null;
      }
    };

    const onTimeUpdate = () => {
      if (activeRoomId && video.seeking) return;
      if (!isNavigatingRef.current) lastPositionRef.current = video.currentTime;
      if (Number.isFinite(video.duration) && video.duration > 0) lastDurationRef.current = durationMs ? durationMs / 1000 : video.duration;
      if (!isSeeking) {
        setCurrentTime(video.currentTime);
      }
      checkScrobble();
      if (video.buffered.length > 0) {
        setBuffered(video.buffered.end(video.buffered.length - 1));
      }
    };

    const onPlay = () => {
      if (activeRoomId && !consumeMediaEffect("play") && acceptsNativeIntent()) {
        const { snapshot, clock, status } = wtRef.current.roomState;
        if (status !== "connected" || snapshot?.phase !== "playing" ||
            !clock || performance.now() + clock.offsetMs < snapshot.anchor.effectiveAtMs) {
          if (!video.paused) {
            expectMediaEffect("pause");
            video.pause();
          }
          sendRoomPlaybackIntent("play");
          return;
        }
      }
      setIsPlaying(true);
      reportProgress("playing");
      // Save successful method preference
      setClientPlaybackPref(ratingKey, currentMethodRef.current);
    };

    const onPause = () => {
      if (activeRoomId && !consumeMediaEffect("pause") && acceptsNativeIntent() && !video.seeking && !video.ended && !video.error) {
        sendRoomPlaybackIntent("pause");
      }
      setIsPlaying(false);
      if (video.controls && !activeRoomId) setWantsToPlay(false);
      reportProgress("paused");
      setShowControls(true);
    };

    const onEnded = () => {
      setIsPlaying(false);
      setWantsToPlay(false);
      setHasEnded(true);
      reportProgress("stopped");
      markWatched(true);
      setShowControls(true);
    };

    const onWaiting = () => setIsLoading(true);
    const onPlaying = () => {
      setIsLoading(false);
      setScrubberReady(true);
      setHasEnded(false);
      // Sync intent with actual state when video starts playing
      setWantsToPlay(true);
    };

    const onEnterPip = () => {
      setIsPip(true);
      onPictureInPictureChange?.(true);
    };
    const onLeavePip = () => {
      setIsPip(false);
      onPictureInPictureChange?.(false);
    };

    const onError = () => {
      const err = video.error;
      console.error("[VideoPlayer] Video error:", err?.code, err?.message);

      if (playbackMethod !== "transcode" && !hasTriedTranscode) {
        console.log("[VideoPlayer] Direct play failed, trying transcode");
        retryWithTranscode("media_error");
        return;
      }

      let msg = "Failed to load video";
      if (err) {
        switch (err.code) {
          case MediaError.MEDIA_ERR_NETWORK:
            msg = "Network error while loading video";
            break;
          case MediaError.MEDIA_ERR_DECODE:
            msg = "Video format not supported";
            break;
          case MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED:
            msg = "Video source not supported";
            break;
        }
      }
      setError(msg);
      setIsLoading(false);
    };

    video.addEventListener("resize", updateDeliveredSize);
    video.addEventListener("loadedmetadata", onLoadedMetadata);
    video.addEventListener("canplay", onCanPlay);
    video.addEventListener("timeupdate", onTimeUpdate);
    video.addEventListener("play", onPlay);
    video.addEventListener("pause", onPause);
    video.addEventListener("ended", onEnded);
    video.addEventListener("waiting", onWaiting);
    video.addEventListener("playing", onPlaying);
    video.addEventListener("error", onError);
    video.addEventListener("seeking", onSeeking);
    video.addEventListener("seeked", onSeeked);
    video.addEventListener("enterpictureinpicture", onEnterPip);
    video.addEventListener("leavepictureinpicture", onLeavePip);

    return () => {
      video.removeEventListener("resize", updateDeliveredSize);
      video.removeEventListener("loadedmetadata", onLoadedMetadata);
      video.removeEventListener("canplay", onCanPlay);
      video.removeEventListener("timeupdate", onTimeUpdate);
      video.removeEventListener("play", onPlay);
      video.removeEventListener("pause", onPause);
      video.removeEventListener("ended", onEnded);
      video.removeEventListener("waiting", onWaiting);
      video.removeEventListener("playing", onPlaying);
      video.removeEventListener("error", onError);
      video.removeEventListener("seeking", onSeeking);
      video.removeEventListener("seeked", onSeeked);
      video.removeEventListener("enterpictureinpicture", onEnterPip);
      video.removeEventListener("leavepictureinpicture", onLeavePip);
    };
  }, [
    isSeeking,
    checkScrobble,
    reportProgress,
    markWatched,
    ratingKey,
    hasServerOffset,
    resumePositionSeconds,
    durationMs,
    playbackMethod,
    hasTriedTranscode,
    retryWithTranscode,
    wantsToPlay,
    activeRoomId,
    isPip,
    consumeMediaEffect,
    expectMediaEffect,
    seekToPosition,
    sendRoomPlaybackIntent,
    isTimeBuffered,
    reloadStreamAtPosition,
    onPictureInPictureChange,
  ]);

  // Progress reporting interval
  useEffect(() => {
    if (!isPlaying) return;
    const interval = setInterval(
      () => reportProgress("playing"),
      PROGRESS_REPORT_INTERVAL
    );
    return () => clearInterval(interval);
  }, [isPlaying, reportProgress]);

  // Keep the last observed position: destroying a media source can reset currentTime to zero.
  useEffect(() => {
    let reported = false;
    const reportExit = () => {
      if (!reported && ratingKey) {
        const time = Math.round(lastPositionRef.current * 1000);
        const dur = durationMs || Math.round(lastDurationRef.current * 1000);
        if (Number.isFinite(dur) && dur > 0) {
          reported = true;
          navigator.sendBeacon(
            "/api/plex/timeline",
            JSON.stringify({
              ratingKey,
              state: "stopped",
              time,
              duration: dur,
              session: playbackSession,
              sequence: ++timelineSequenceRef.current,
            })
          );
        }
      }
    };
    window.addEventListener("pagehide", reportExit);
    return () => { window.removeEventListener("pagehide", reportExit); reportExit(); };
  }, [ratingKey, playbackSession, durationMs]);

  // Fullscreen listener - handle both standard and webkit (iOS) events
  useEffect(() => {
    const video = videoRef.current;
    const unlock = () => {
      if (orientationLocked.current) {
        orientationLocked.current = false;
        screen.orientation?.unlock?.();
      }
    };

    const onFullscreenChange = () => {
      const fullscreen = document.fullscreenElement || (document as WebkitDocument).webkitFullscreenElement;
      setFullscreenSurface(fullscreen ? fullscreen === video ? "video" : "player" : "page");
      if (!fullscreen) unlock();
    };

    // iOS video fullscreen events
    const onWebkitBeginFullscreen = () => setFullscreenSurface("video");
    const onWebkitEndFullscreen = () => setFullscreenSurface("page");

    document.addEventListener("fullscreenchange", onFullscreenChange);
    document.addEventListener("webkitfullscreenchange", onFullscreenChange);
    video?.addEventListener("webkitbeginfullscreen", onWebkitBeginFullscreen);
    video?.addEventListener("webkitendfullscreen", onWebkitEndFullscreen);

    return () => {
      unlock();
      document.removeEventListener("fullscreenchange", onFullscreenChange);
      document.removeEventListener(
        "webkitfullscreenchange",
        onFullscreenChange
      );
      video?.removeEventListener(
        "webkitbeginfullscreen",
        onWebkitBeginFullscreen
      );
      video?.removeEventListener("webkitendfullscreen", onWebkitEndFullscreen);
    };
  }, []);

  // Controls auto-hide
  const resetHideControlsTimer = useCallback(() => {
    if (hideControlsTimeoutRef.current) {
      clearTimeout(hideControlsTimeoutRef.current);
    }
    setShowControls(true);
    if (
      wantsToPlay &&
      !isSeeking &&
      !showTooltip &&
      !showSettingsPanel &&
      !tracksOpen &&
      !showEpisodePanel
    ) {
      hideControlsTimeoutRef.current = setTimeout(
        () => { if (!containerRef.current?.contains(document.activeElement)) setShowControls(false); },
        CONTROLS_HIDE_DELAY
      );
    }
  }, [
    wantsToPlay,
    isSeeking,
    showTooltip,
    showSettingsPanel,
    tracksOpen,
    showEpisodePanel,
  ]);

  // Toggle fullscreen - handles both standard and iOS webkit APIs
  const toggleFullscreen = useCallback(async () => {
    const video = videoRef.current as WebkitHTMLVideoElement | null;
    const container = containerRef.current;
    const doc = document as WebkitDocument;

    try {
      if (document.fullscreenElement || doc.webkitFullscreenElement) {
        if (document.exitFullscreen) {
          await document.exitFullscreen();
        } else if (doc.webkitExitFullscreen) {
          await doc.webkitExitFullscreen();
        }
        return;
      }
      if (video?.webkitDisplayingFullscreen) {
        video.webkitExitFullscreen?.();
        return;
      }
      // Container fullscreen keeps the custom controls; iPhone Safari only
      // supports native video fullscreen.
      if (document.fullscreenEnabled && container?.requestFullscreen) {
        await container.requestFullscreen();
        const orientation = screen.orientation as ScreenOrientation & { lock?: (mode: "landscape") => Promise<void> } | undefined;
        if (window.matchMedia?.("(pointer: coarse)")?.matches && orientation?.lock) {
          try {
            await orientation.lock("landscape");
            if (document.fullscreenElement === container) orientationLocked.current = true;
            else orientation.unlock?.();
          } catch { /* Keep the browser's current orientation. */ }
        }
      } else if (
        video?.webkitSupportsFullscreen &&
        video.webkitEnterFullscreen
      ) {
        video.webkitEnterFullscreen();
      }
    } catch (e) {
      console.warn("[VideoPlayer] Fullscreen request failed:", e);
    }
  }, []);

  useEffect(() => {
    if (!autoFullscreen || background || !navigator.userActivation?.isActive ||
        !window.matchMedia?.("(pointer: coarse)")?.matches || document.fullscreenElement) return;
    const video = videoRef.current as WebkitHTMLVideoElement | null;
    if (!document.fullscreenEnabled && video?.webkitEnterFullscreen && !video.webkitSupportsFullscreen) {
      const enter = () => { if (navigator.userActivation?.isActive) void toggleFullscreen(); };
      video.addEventListener("loadedmetadata", enter, { once: true });
      return () => video.removeEventListener("loadedmetadata", enter);
    }
    void toggleFullscreen();
  }, [autoFullscreen, background, toggleFullscreen]);

  const togglePlay = useCallback(() => {
    if (activeRoomId) {
      const room = wtRef.current;
      const snapshot = room.snapshot;
      if (snapshot) sendRoomPlaybackIntent(snapshot.phase === "playing" || snapshot.resumeAfterPrepare ? "pause" : "play");
      return;
    }
    const video = videoRef.current;
    if (!video) return;
    if (video.paused || !wantsToPlay) {
      setWantsToPlay(true);
      video.play().catch(() => {});
    } else {
      setWantsToPlay(false);
      video.pause();
    }
  }, [activeRoomId, sendRoomPlaybackIntent, wantsToPlay]);

  // Apply playback speed to the video element (locked to 1x in Watch Together rooms)
  useEffect(() => {
    const video = videoRef.current;
    if (!video) return;
    const effectiveRate = activeRoomId ? 1 : playbackRate;
    if (video.playbackRate !== effectiveRate) {
      video.playbackRate = effectiveRate;
    }
  }, [playbackRate, activeRoomId, src]);

  // Dismiss Settings popover when clicking outside
  useEffect(() => {
    if (!showSettingsPanel) return;
    const handlePointerDown = (event: PointerEvent) => {
      const target = event.target as Node;
      if (
        settingsPanelRef.current?.contains(target) ||
        settingsTrigger.current?.contains(target)
      ) {
        return;
      }
      settingsClosedOnPointerDownRef.current = true;
      setShowSettingsPanel(false);
    };
    document.addEventListener("pointerdown", handlePointerDown);
    return () => document.removeEventListener("pointerdown", handlePointerDown);
  }, [showSettingsPanel]);

  const toggleSubtitles = useCallback(() => {
    if (subtitleTracks.length === 0) return;
    if (selectedSubtitleTrack !== null) {
      void handleTrackSelect("subtitle", 0);
    } else {
      const targetId = lastSubtitleTrackRef.current ?? subtitleTracks[0].id;
      void handleTrackSelect("subtitle", targetId);
    }
  }, [subtitleTracks, selectedSubtitleTrack, handleTrackSelect]);

  // Touch-first tap-to-reveal-controls & click-outside settings dismissal
  const handleSurfaceClick = useCallback(() => {
    if (settingsClosedOnPointerDownRef.current) {
      settingsClosedOnPointerDownRef.current = false;
      return;
    }
    if (showSettingsPanel) {
      setShowSettingsPanel(false);
      return;
    }
    const isTouchPointer =
      lastPointerTypeRef.current === "touch" ||
      (typeof window.matchMedia === "function" &&
        window.matchMedia("(pointer: coarse)").matches);
    if (isTouchPointer) {
      resetHideControlsTimer();
      return;
    }
    togglePlay();
  }, [showSettingsPanel, resetHideControlsTimer, togglePlay]);

  const cancelSurfaceTap = () => {
    touchStart.current = null;
    lastTap.current = null;
  };
  const surfacePointerDown = (event: ReactPointerEvent) => {
    lastPointerTypeRef.current = event.pointerType;
    if (event.pointerType !== "touch" || !event.isPrimary || showSettingsPanel || tracksOpen || showEpisodePanel) {
      cancelSurfaceTap();
      return;
    }
    touchStart.current = { id: event.pointerId, x: event.clientX, y: event.clientY };
  };
  const surfacePointerUp = (event: ReactPointerEvent) => {
    const contact = touchStart.current;
    touchStart.current = null;
    const video = videoRef.current;
    if (!contact || contact.id !== event.pointerId || !video ||
        Math.hypot(event.clientX - contact.x, event.clientY - contact.y) > 12) {
      cancelSurfaceTap();
      return;
    }
    const bounds = video.getBoundingClientRect();
    const fraction = (event.clientX - bounds.left) / bounds.width;
    const side = fraction >= 0 && fraction < 0.25 ? -1 : fraction > 0.75 && fraction <= 1 ? 1 : 0;
    if (!side) {
      lastTap.current = null;
      return;
    }
    const previous = lastTap.current;
    lastTap.current = { side, time: event.timeStamp };
    if (previous?.side !== side || event.timeStamp - previous.time > DOUBLE_TAP_WINDOW) return;
    if (seekToPosition(video.currentTime + side * SKIP_DURATION)) {
      setSkipFeedback((seconds) => (Math.sign(seconds) === side ? seconds : 0) + side * SKIP_DURATION);
    }
  };

  // Keyboard shortcuts
  useEffect(() => {
    if (background || tracksOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.defaultPrevented || (e.key !== "Escape" && e.target instanceof HTMLElement && e.target.closest("button, a, input, select, textarea, [contenteditable=true]"))) return;
      const video = videoRef.current;
      if (!video) return;

      switch (e.key) {
        case "Escape":
          if (!showEpisodePanel && !showSettingsPanel && !showQualityMenu) return;
          e.preventDefault();
          if (showEpisodePanel) {
            setShowEpisodePanel(false);
          } else if (showSettingsPanel) {
            setShowSettingsPanel(false);
            settingsTrigger.current?.focus();
          } else if (showQualityMenu) {
            setShowQualityMenu(false);
          }
          break;
        case " ":
        case "k":
          e.preventDefault();
          togglePlay();
          break;
        case "c":
        case "C":
          if (subtitleTracks.length > 0) {
            e.preventDefault();
            toggleSubtitles();
          }
          break;
        case "m":
          e.preventDefault();
          video.muted = !video.muted;
          setIsMuted(video.muted);
          break;
        case "f":
          e.preventDefault();
          toggleFullscreen();
          break;
        case "e":
          // Toggle episode panel for TV shows
          if (episodes.length > 0) {
            e.preventDefault();
            setShowEpisodePanel((prev) => !prev);
          }
          break;
        case "ArrowLeft":
          e.preventDefault();
          seekToPosition(video.currentTime - SKIP_DURATION);
          break;
        case "ArrowRight":
          e.preventDefault();
          seekToPosition(video.currentTime + SKIP_DURATION);
          break;
        case "ArrowUp":
          e.preventDefault();
          video.volume = Math.min(1, video.volume + 0.1);
          setVolume(video.volume);
          break;
        case "ArrowDown":
          e.preventDefault();
          video.volume = Math.max(0, video.volume - 0.1);
          setVolume(video.volume);
          break;
      }
      resetHideControlsTimer();
    };

    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [
    background,
    tracksOpen,
    resetHideControlsTimer,
    toggleFullscreen,
    seekToPosition,
    showEpisodePanel,
    showSettingsPanel,
    showQualityMenu,
    episodes.length,
    subtitleTracks.length,
    toggleSubtitles,
    togglePlay,
  ]);

  // Control handlers
  const toggleMute = () => {
    const video = videoRef.current;
    if (video) {
      video.muted = !video.muted;
      setIsMuted(video.muted);
    }
  };

  const handleVolumeChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const video = videoRef.current;
    if (video) {
      const vol = parseFloat(e.target.value);
      video.volume = vol;
      setVolume(vol);
      setIsMuted(vol === 0);
    }
  };

  const skipForward = () => {
    const video = videoRef.current;
    if (video) seekToPosition(video.currentTime + SKIP_DURATION);
  };

  const skipBack = () => {
    const video = videoRef.current;
    if (video) seekToPosition(video.currentTime - SKIP_DURATION);
  };

  /**
   * Navigate to a different episode
   */
  const handleEpisodeSelect = useCallback(
    (episodeRatingKey: string) => {
      setShowEpisodePanel(false);
      navigate(`/app/watch/${episodeRatingKey}`, { replace: true });
    },
    [navigate]
  );

  const activeMarker = findActiveMarker(markers, currentTime);
  const fallbackCredits = creditsFallbackSeconds > 0 && duration > 0 &&
    !markers.some(({ type }) => type === "credits") &&
    currentTime >= Math.max(duration * 0.85, duration - creditsFallbackSeconds);
  const showNextUp =
    !background &&
    !activeRoomId &&
    !!nextEpisode &&
    !nextUpDismissed &&
    (activeMarker?.type === "credits" || fallbackCredits || hasEnded);

  useEffect(() => {
    if (
      !autoSkipIntro ||
      activeRoomId ||
      isLoading ||
      isSeeking ||
      activeMarker?.type !== "intro"
    )
      return;
    // Skip each intro once so seeking back into it is respected.
    if (autoSkippedRef.current.has(activeMarker.start)) return;
    autoSkippedRef.current.add(activeMarker.start);
    seekToPosition(activeMarker.end, true);
  }, [autoSkipIntro, activeRoomId, isLoading, isSeeking, activeMarker, seekToPosition]);

  const playNextEpisode = useCallback(() => {
    if (nextEpisode) handleEpisodeSelect(nextEpisode.ratingKey);
  }, [nextEpisode, handleEpisodeSelect]);

  const cancelNextEpisode = useCallback(() => setNextUpDismissed(true), []);

  const togglePip = useCallback(async () => {
    const video = videoRef.current;
    if (!video || changingPictureInPicture.current) return;
    changingPictureInPicture.current = true;
    try {
      if (closeFloatingPlayer.current) {
        closeFloatingPlayer.current(true);
      } else if (document.pictureInPictureElement) {
        await document.exitPictureInPicture();
      } else {
        if (document.fullscreenElement) await document.exitFullscreen();
        const api = documentPictureInPicture();
        if (api) {
          const close = await openFloatingPlayer(api, video, (returnToPlayer) => {
            closeFloatingPlayer.current = undefined;
            setIsPip(false);
            pictureInPictureChange.current?.(false, returnToPlayer);
          });
          if (!close) return;
          closeFloatingPlayer.current = close;
          setIsPip(true);
          pictureInPictureChange.current?.(true);
        } else {
          await video.requestPictureInPicture();
        }
      }
    } catch (e) {
      console.error("[VideoPlayer] Picture-in-Picture failed:", e);
    } finally {
      changingPictureInPicture.current = false;
    }
  }, []);

  /**
   * Build thumbnail URL for episodes
   */
  const buildThumbUrl = useCallback((thumbPath?: string) => {
    if (!thumbPath) return undefined;
    return `/api/plex/image?path=${encodeURIComponent(
      thumbPath
    )}&width=240&height=135`;
  }, []);

  // Progress bar handlers
  const handleProgressBarMouseMove = (e: React.MouseEvent<HTMLDivElement>) => {
    const bar = progressBarRef.current;
    if (!bar || !duration) return;
    const rect = bar.getBoundingClientRect();
    const x = Math.max(0, Math.min(e.clientX - rect.left, rect.width));
    setHoverTime((x / rect.width) * duration);
    setHoverPosition(x);
  };

  const handleProgressBarMouseLeave = () => {
    if (!isSeeking) setHoverTime(null);
  };

  const handleProgressBarMouseDown = (e: React.MouseEvent<HTMLDivElement>) => {
    e.preventDefault();
    setIsSeeking(true);

    const bar = progressBarRef.current;
    if (!bar || !duration) return;

    // Calculate initial position
    const rect = bar.getBoundingClientRect();
    const x = Math.max(0, Math.min(e.clientX - rect.left, rect.width));
    let targetTime = (x / rect.width) * duration;
    setCurrentTime(targetTime);
    setHoverTime(targetTime);
    setHoverPosition(x);

    const onMouseMove = (me: MouseEvent) => {
      const rect = bar.getBoundingClientRect();
      const x = Math.max(0, Math.min(me.clientX - rect.left, rect.width));
      targetTime = (x / rect.width) * duration;
      // Only update visual state during drag
      setCurrentTime(targetTime);
      setHoverTime(targetTime);
      setHoverPosition(x);
    };

    const onMouseUp = () => {
      setIsSeeking(false);
      setHoverTime(null);
      document.removeEventListener("mousemove", onMouseMove);
      document.removeEventListener("mouseup", onMouseUp);
      // Perform actual seek on release - use immediate mode to skip debounce
      seekToPosition(targetTime, true);
    };

    document.addEventListener("mousemove", onMouseMove);
    document.addEventListener("mouseup", onMouseUp);
  };

  // Touch event handlers for mobile scrubbing
  const handleProgressBarTouchStart = (e: React.TouchEvent<HTMLDivElement>) => {
    e.preventDefault();
    e.stopPropagation();
    setIsSeeking(true);

    const bar = progressBarRef.current;
    if (!bar || !duration) return;

    const touch = e.touches[0];
    const rect = bar.getBoundingClientRect();
    const x = Math.max(0, Math.min(touch.clientX - rect.left, rect.width));
    let targetTime = (x / rect.width) * duration;
    setCurrentTime(targetTime);
    setHoverTime(targetTime);
    setHoverPosition(x);

    const onTouchMove = (te: TouchEvent) => {
      te.preventDefault();
      const touch = te.touches[0];
      const rect = bar.getBoundingClientRect();
      const x = Math.max(0, Math.min(touch.clientX - rect.left, rect.width));
      targetTime = (x / rect.width) * duration;
      setCurrentTime(targetTime);
      setHoverTime(targetTime);
      setHoverPosition(x);
    };

    const onTouchEnd = () => {
      setIsSeeking(false);
      setHoverTime(null);
      document.removeEventListener("touchmove", onTouchMove);
      document.removeEventListener("touchend", onTouchEnd);
      document.removeEventListener("touchcancel", onTouchEnd);
      // Perform actual seek on release - use immediate mode to skip debounce
      seekToPosition(targetTime, true);
    };

    document.addEventListener("touchmove", onTouchMove, { passive: false });
    document.addEventListener("touchend", onTouchEnd);
    document.addEventListener("touchcancel", onTouchEnd);
  };

  const progressPercent = duration > 0 ? (currentTime / duration) * 100 : 0;
  const previewUrl = partId && hoverTime !== null
    ? `/api/plex/preview/${encodeURIComponent(ratingKey)}?part=${partId}&time=${Math.floor(hoverTime / 5) * 5000}`
    : null;
  const bufferedPercent = duration > 0 ? (buffered / duration) * 100 : 0;
  const inPageControls = !background && fullscreenSurface !== "video";
  const transportPlaying = activeRoomId ? wantsToPlay : isPlaying;
  const seekControlStyle = "grid h-11 w-11 place-items-center rounded-full bg-black/70 text-white ring-1 ring-white/25 hover:bg-white hover:text-black";

  const getMethodLabel = () => {
    switch (playbackMethod) {
      case "direct_play":
        return "Direct Play";
      case "direct_stream":
        return "HLS";
      case "transcode":
        return "Transcoding";
      default:
        return "";
    }
  };

  return (
    <div
      ref={containerRef}
      className="flex h-full w-full bg-black"
    >
    <div
      className="group relative flex min-w-0 flex-1 items-center justify-center bg-black [&_button]:min-h-11 [&_button]:min-w-11"
      onPointerDownCapture={(event) => {
        if (event.pointerType === "touch" && (!event.isPrimary ||
            (event.target instanceof Element && event.target.closest("button, a, input, [role=slider], dialog")))) cancelSurfaceTap();
      }}
      onFocusCapture={() => setShowControls(true)}
      onMouseMove={resetHideControlsTimer}
      onMouseLeave={() => wantsToPlay && !isSeeking && !containerRef.current?.contains(document.activeElement) && setShowControls(false)}
    >
      {/* Floating Watch Together Reactions */}
      {activeRoomId && !hideReactions && (
        <FloatingReactions reactions={wt.floating} />
      )}

      {/* Watch Together Sync Action Toast */}
      {activeRoomId && wt.actionToast && (
        <div
          role="status"
          className="pointer-events-none absolute left-1/2 top-6 z-40 -translate-x-1/2 rounded-full bg-black/80 px-4 py-1.5 text-xs font-semibold text-white shadow-lg ring-1 ring-white/15 backdrop-blur-sm"
        >
          {wt.actionToast}
        </div>
      )}

      {activeRoomId && <WatchTogetherPlaybackStatus room={wt} />}

      {/* Autoplay-Blocked Sync Recovery */}
      {activeRoomId && wt.autoplayBlocked && wt.snapshot?.phase === "playing" && (
        <div className="absolute inset-0 z-40 flex items-center justify-center bg-black/60">
          <button
            type="button"
            onClick={() => void wt.resumeAfterAutoplayBlock()}
            className="rounded-lg bg-mango px-6 py-3 text-base font-semibold text-black shadow-xl hover:bg-mango-hover"
          >
            Click to Join Sync
          </button>
        </div>
      )}

      {roomBannerError && (
        <div
          role="alert"
          className="absolute inset-x-4 top-20 z-40 flex items-center justify-between gap-3 rounded-md bg-black/90 px-4 py-2.5 text-sm text-red-300 ring-1 ring-red-500/40"
        >
          <span>{roomBannerError}</span>
          <button
            type="button"
            onClick={() => setRoomBannerError(null)}
            aria-label="Dismiss Error"
            className="rounded p-1 text-white/70 hover:text-white"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      )}
      {/* eslint-disable-next-line jsx-a11y/media-has-caption */}
      <video
        ref={videoRef}
        className="h-full w-full cursor-pointer touch-manipulation"
        playsInline
        preload="auto"
        poster={posterUrl}
        onPointerDown={surfacePointerDown}
        onPointerUp={surfacePointerUp}
        onPointerCancel={cancelSurfaceTap}
        onClick={handleSurfaceClick}
        aria-label={`Video player: ${title}`}
      >
        {sidecarTrack && (
          <track
            key={sidecarTrack.id}
            id={`sidecar-${sidecarTrack.id}`}
            kind="subtitles"
            src={sidecarTrack.sidecarUrl}
            srcLang={sidecarTrack.languageCode}
            label={sidecarTrack.displayTitle}
          />
        )}
      </video>
      {skipFeedback !== 0 && <span role="status"
        aria-label={`${Math.abs(skipFeedback)} Seconds ${skipFeedback < 0 ? "Back" : "Forward"}`}
        className={`pointer-events-none absolute top-1/2 z-40 -translate-y-1/2 rounded-full bg-black/75 px-4 py-3 font-semibold text-white ${skipFeedback < 0 ? "left-[4%]" : "right-[4%]"}`}>
        {skipFeedback > 0 ? "+" : "−"}{Math.abs(skipFeedback)}s
      </span>}

      {/* Loading spinner with back button */}
      {isLoading && !error && (
        <div
          className="absolute inset-0 z-40 bg-black"
          role="status"
          aria-label="Loading Video"
        >
          {/* Back button always accessible during loading */}
          <div className="absolute left-0 top-0 p-4 pt-safe pl-safe">
            <button
              type="button"
              onClick={goBack}
              aria-label={backLabel}
              className="flex items-center gap-2 rounded-full bg-black/50 p-2 text-white transition-colors hover:bg-black/70"
            >
              <ArrowLeft className="h-6 w-6" />
              <span className="hidden sm:inline">{backLabel}</span>
            </button>
          </div>
          {/* Centered spinner - absolutely positioned for true center */}
          <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
            <div
              className={`h-16 w-16 animate-spin rounded-full border-4 ${
                playbackMethod === "transcode"
                  ? "border-mango/20 border-t-mango"
                  : "border-white/20 border-t-white"
              }`}
            />
          </div>
        </div>
      )}

      {/* Error overlay */}
      {(progressError || watchedError) && !error && <div role="alert" className="absolute inset-x-4 top-20 z-40 flex flex-wrap items-center gap-3 rounded-md bg-black/90 p-3 text-sm text-white">
        <span>{watchedError ? "Couldn't save watched status." : "Couldn't save playback progress."}</span>
        <button onClick={() => { if (watchedError) void markWatched(true); if (progressError) void reportProgress(isPlaying ? "playing" : "paused"); }} className="min-h-11 rounded border border-white/40 px-3">Retry Saving</button>
      </div>}
      {error && (
        <div className="pointer-events-auto absolute inset-0 z-50 flex flex-col items-center justify-center gap-4 bg-black/80">
          <p role="alert" className="max-w-full break-words px-4 text-center text-lg text-white">{error}</p>
          <div className="flex flex-wrap items-center justify-center gap-3 px-3">
            <button
              onClick={() => activeRoomId ? reloadStreamAtPosition(lastPositionRef.current, true) : window.location.reload()}
              className="rounded bg-mango px-6 py-2 font-medium text-black transition-colors hover:bg-mango-hover"
            >
              Retry
            </button>
            {!hasTriedTranscode && playbackMethod !== "transcode" && (
              <button
                onClick={() => retryWithTranscode()}
                className="rounded bg-white/20 px-6 py-2 font-medium text-white transition-colors hover:bg-white/30"
              >
                Try Transcoding
              </button>
            )}
            <button
              onClick={goBack}
              className="rounded bg-white px-6 py-2 font-medium text-black transition-colors hover:bg-white/90"
            >
              Go Back
            </button>
          </div>
        </div>
      )}

      {/* Controls overlay */}
      <div
        hidden={!inPageControls}
        ref={(controls) => { controls?.toggleAttribute("inert", Boolean(isLoading || error || showEpisodePanel)); }}
        className={`absolute inset-0 z-30 flex flex-col justify-between overflow-y-auto transition-opacity duration-300 motion-reduce:transition-none [&[hidden]]:hidden ${
          (showControls || isSeeking) && !isLoading && !error
            ? "opacity-100"
            : "pointer-events-none opacity-0"
        }`}
      >
        {/* Top bar */}
        <div className="shrink-0 bg-gradient-to-b from-black/70 via-black/30 to-transparent p-4 pb-12 pt-safe pl-safe pr-safe [@media(max-height:480px)]:p-2 [@media(max-height:480px)]:pb-4">
          <button
            type="button"
            onClick={goBack}
            aria-label={backLabel}
            className="flex items-center gap-2 rounded-full p-2 text-white transition-colors hover:bg-white/10"
          >
            <ArrowLeft className="h-6 w-6" />
            <span className="hidden sm:inline">{backLabel}</span>
          </button>
        </div>

        {/* Click area to toggle play/pause (or close settings / reveal controls on touch) */}
        <div className="min-h-20 flex-1 [@media(max-height:480px)]:relative">
          <div
            className="h-full cursor-pointer touch-manipulation"
            role="presentation"
            onPointerDown={surfacePointerDown}
            onPointerUp={surfacePointerUp}
            onPointerCancel={cancelSurfaceTap}
            onClick={handleSurfaceClick}
          />
          {inPageControls && !isPip && (
            <div role="group" aria-label="Playback Transport"
              className="absolute left-1/2 top-1/2 flex -translate-x-1/2 -translate-y-1/2 items-center gap-3 sm:gap-5">
              <button type="button" onClick={skipBack} className={`relative ${seekControlStyle}`}
                aria-label={`Rewind ${SKIP_DURATION} Seconds`}>
                <RotateCcw aria-hidden="true" className="h-6 w-6" />
                <span aria-hidden="true" className="absolute text-[8px] font-bold leading-none">{SKIP_DURATION}</span>
              </button>
              <button type="button" onClick={togglePlay} aria-label={transportPlaying ? "Pause" : "Play"}
                className="grid h-16 w-16 place-items-center rounded-full bg-white text-black shadow-lg hover:bg-mango [@media(max-height:480px)]:h-14 [@media(max-height:480px)]:w-14">
                {transportPlaying ? <Pause aria-hidden="true" className="h-7 w-7 fill-current" /> : <Play aria-hidden="true" className="h-7 w-7 fill-current" />}
              </button>
              <button type="button" onClick={skipForward} className={`relative ${seekControlStyle}`}
                aria-label={`Forward ${SKIP_DURATION} Seconds`}>
                <RotateCw aria-hidden="true" className="h-6 w-6" />
                <span aria-hidden="true" className="absolute text-[8px] font-bold leading-none">{SKIP_DURATION}</span>
              </button>
              {nextEpisode && !activeRoomId && !showNextUp && (
                <button type="button" onClick={playNextEpisode} aria-label="Next Episode" title="Next Episode"
                  className={`absolute left-full ml-2 sm:ml-4 ${seekControlStyle}`}>
                  <SkipForward aria-hidden="true" className="h-5 w-5 fill-current" />
                </button>
              )}
            </div>
          )}
        </div>

        {/* Bottom controls */}
        <div className="shrink-0 bg-gradient-to-t from-black/70 via-black/30 to-transparent p-4 pt-12 pb-safe pl-safe pr-safe [@media(max-height:480px)]:p-2 [@media(max-height:480px)]:pt-4">
          {/* Title */}
          <div className="mb-4 [@media(max-height:480px)]:mb-2">
            <h1 className="truncate text-lg font-bold text-white sm:text-xl">{title}</h1>
            {subtitle && <p className="truncate text-sm text-white/75">{subtitle}</p>}
          </div>

          {/* Progress bar */}
          <div className="group/progress relative mb-3">
            {hoverTime !== null && (
              <div
                className="pointer-events-none absolute bottom-full z-10 mb-3 flex w-[min(8.5rem,100%)] -translate-x-1/2 flex-col items-center gap-1"
                style={{ left: `clamp(min(4.25rem, 50%), calc(3.75rem + ${hoverPosition}px), max(50%, calc(100% - 4.25rem)))` }}
              >
                {previewUrl && <PreviewFrame key={previewUrl} source={previewUrl} />}
                <div className="rounded bg-black/90 px-2 py-1 text-sm font-medium text-white">
                  {formatTime(hoverTime)}
                </div>
              </div>
            )}

            <div className="flex items-center gap-3">
              <span className="min-w-[3rem] text-xs text-white/80 sm:text-sm">
                {formatTime(currentTime)}
              </span>

              {/* Progress bar - taller touch target on mobile via padding */}
              <div
                ref={progressBarRef}
                className={`relative h-1 flex-1 rounded-full bg-white/30 transition-all hover:h-2 ${
                  scrubberReady ? "cursor-pointer" : "cursor-not-allowed"
                } before:absolute before:-top-4 before:-bottom-4 before:left-0 before:right-0 before:content-[''] sm:before:-top-2 sm:before:-bottom-2`}
                onMouseMove={handleProgressBarMouseMove}
                onMouseLeave={handleProgressBarMouseLeave}
                onMouseDown={
                  scrubberReady ? handleProgressBarMouseDown : undefined
                }
                onTouchStart={
                  scrubberReady ? handleProgressBarTouchStart : undefined
                }
                role="slider"
                tabIndex={0}
                aria-label="Video Progress"
                aria-valuemin={0}
                aria-valuemax={duration || 0}
                aria-valuenow={currentTime}
                aria-valuetext={formatTime(currentTime)}
                aria-disabled={!scrubberReady}
                onKeyDown={(e) => {
                  if (!scrubberReady) return;
                  const video = videoRef.current;
                  if (!video) return;
                  if (e.key === "ArrowLeft") {
                    e.preventDefault();
                    seekToPosition(video.currentTime - SKIP_DURATION);
                  } else if (e.key === "ArrowRight") {
                    e.preventDefault();
                    seekToPosition(video.currentTime + SKIP_DURATION);
                  }
                }}
              >
                <div
                  className="pointer-events-none absolute h-full rounded-full bg-white/40"
                  style={{ width: `${bufferedPercent}%` }}
                />
                <div
                  className="pointer-events-none absolute h-full rounded-full bg-mango"
                  style={{ width: `${progressPercent}%` }}
                />
                {/* Purely visual scrubbing dot with expanded pointer hit area */}
                <div
                  aria-hidden="true"
                  className="absolute top-1/2 -translate-y-1/2"
                  style={{ left: `${progressPercent}%`, marginLeft: "-22px" }}
                >
                  <div
                    className={`relative flex h-11 w-11 items-center justify-center ${
                      scrubberReady
                        ? "cursor-grab active:cursor-grabbing"
                        : "cursor-not-allowed"
                    }`}
                  >
                    {/* Visual dot */}
                    <div
                      className={`h-5 w-5 rounded-full shadow-md transition-all sm:h-4 sm:w-4 ${
                        scrubberReady
                          ? "bg-mango active:scale-125"
                          : "bg-white/70"
                      } ${
                        hoverTime !== null || isSeeking
                          ? "opacity-100 scale-125"
                          : "opacity-100 sm:opacity-0 sm:group-hover/progress:opacity-100"
                      }`}
                    >
                      {/* Loading ring when scrubber is locked */}
                      {!scrubberReady && playbackMethod !== "direct_play" && (
                        <div className="absolute inset-0 animate-spin rounded-full border-2 border-transparent border-t-mango" />
                      )}
                    </div>
                  </div>
                </div>
              </div>

              <span className="min-w-[3rem] text-right text-xs text-white/80 sm:text-sm">
                {formatTime(duration)}
              </span>
            </div>
          </div>

          {/* Control buttons */}
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              {(castAvailable || isCasting) && <button onClick={chooseCastTarget} aria-label={isCasting ? "Manage Casting" : "Cast"} className={`flex h-11 w-11 items-center justify-center rounded ${isCasting ? "text-accent-primary" : "text-white"}`}><Cast className="h-5 w-5" /></button>}
              {castError && <span role="alert" className="max-w-60 text-sm text-white">{castError}</span>}
              <div className="flex items-center gap-1">
                <button
                  onClick={toggleMute}
                  className="rounded p-2 text-white transition-colors hover:bg-white/10"
                  aria-label={isMuted ? "Unmute" : "Mute"}
                >
                  {isMuted || volume === 0 ? (
                    <VolumeX className="h-5 w-5" />
                  ) : (
                    <Volume2 className="h-5 w-5" />
                  )}
                </button>
                <input
                  type="range"
                  min={0}
                  max={1}
                  step={0.1}
                  value={isMuted ? 0 : volume}
                  onChange={handleVolumeChange}
                  className="hidden h-1 w-16 cursor-pointer accent-white sm:block [@media(max-height:480px)]:!hidden"
                  aria-label="Volume"
                />
              </div>
            </div>

            <div className="flex items-center gap-2">
              {/* Playback status */}
              <div
                className="relative hidden min-h-11 min-w-11 items-center justify-center gap-1.5 rounded bg-black/60 px-2 py-1 text-xs text-white/80 sm:flex cursor-help"
                tabIndex={0}
                role="button"
                aria-label="Stream Information"
                aria-expanded={showTooltip}
                onClick={() => setShowTooltip((value) => !value)}
                onKeyDown={(event) => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); setShowTooltip((value) => !value); } }}
                onFocus={() => setShowTooltip(true)}
                onBlur={() => setShowTooltip(false)}
                onMouseEnter={() => setShowTooltip(true)}
                onMouseLeave={() => setShowTooltip(false)}
              >
                {playbackMethod === "transcode" ? (
                  <Loader2 className="h-3 w-3 animate-spin text-mango" />
                ) : (
                  <Zap className="h-3 w-3 text-green-400" />
                )}
                <span className="[@media(max-height:480px)]:hidden">{getMethodLabel()}</span>
                {quality && (
                  <span className="ml-2 hidden text-white/70 lg:inline [@media(max-height:480px)]:!hidden">Requested: {quality.label}</span>
                )}

                {deliveredSize && <span className="ml-2 hidden text-white/80 lg:inline [@media(max-height:480px)]:!hidden">Delivered: {deliveredSize}</span>}

                {showTooltip && mediaInfo && (
                  <div className="absolute bottom-full right-0 mb-2 w-56 rounded-lg bg-black/95 p-3 shadow-2xl ring-1 ring-white/20 text-left">
                    <div className="mb-2 text-xs font-semibold text-white/90 tracking-wide">
                      Stream Info
                    </div>
                    <div className="space-y-1 text-xs">
                      <div className="flex justify-between">
                        <span className="text-white/70">Method:</span>
                        <span className="text-white">{getMethodLabel()}</span>
                      </div>
                      {quality && (
                        <div className="flex justify-between">
                          <span className="text-white/70">Requested:</span>
                          <span className="text-white">{quality.label}</span>
                        </div>
                      )}
                      {deliveredSize && (
                        <div className="flex justify-between">
                          <span className="text-white/70">Delivered:</span>
                          <span className="text-white">{deliveredSize}</span>
                        </div>
                      )}
                      {mediaInfo.resolution && (
                        <div className="flex justify-between">
                          <span className="text-white/70">Source resolution:</span>
                          <span className="text-white">
                            {mediaInfo.resolution}
                          </span>
                        </div>
                      )}
                      {mediaInfo.videoCodec && (
                        <div className="flex justify-between">
                          <span className="text-white/70">Source video:</span>
                          <span className="text-white">
                            {mediaInfo.videoCodec.toUpperCase()}
                          </span>
                        </div>
                      )}
                      {mediaInfo.audioCodec && (
                        <div className="flex justify-between">
                          <span className="text-white/70">Source audio:</span>
                          <span className="text-white">
                            {mediaInfo.audioCodec.toUpperCase()}
                          </span>
                        </div>
                      )}
                    </div>
                  </div>
                )}
              </div>

              {/* Quick playback speed indicator pill when != 1x */}
              {!activeRoomId && playbackRate !== 1 && (
                <button
                  type="button"
                  onClick={() => {
                    setSettingsTab("speed");
                    setShowSettingsPanel(true);
                  }}
                  aria-label={`Playback Speed ${playbackRate}×`}
                  title="Playback Speed"
                  className="rounded-full bg-mango/20 px-2.5 py-1 text-xs font-semibold text-mango ring-1 ring-mango/40 transition-colors hover:bg-mango/30"
                >
                  {playbackRate}×
                </button>
              )}

              {/* Watch Together / Chat Button */}
              {activeRoomId ? (
                <button
                  type="button"
                  onClick={() => setShowChatSidebar((v) => !v)}
                  className={`relative rounded p-2 transition-colors hover:bg-white/10 ${
                    showChatSidebar ? "text-mango" : "text-white"
                  }`}
                  aria-expanded={showChatSidebar}
                  aria-label={showChatSidebar ? "Hide Chat" : "Show Chat"}
                  title={showChatSidebar ? "Hide Chat" : "Show Chat"}
                >
                  <MessageSquare className="h-5 w-5" />
                  {!showChatSidebar && wt.unreadCount > 0 && (
                    <span className="absolute right-0.5 top-0.5 flex h-4 min-w-[1rem] items-center justify-center rounded-full bg-mango px-1 text-[10px] font-bold text-black">
                      {wt.unreadCount > 9 ? "9+" : wt.unreadCount}
                    </span>
                  )}
                </button>
              ) : (
                <button
                  type="button"
                  disabled={startingRoom}
                  onClick={() => void handleStartWatchTogetherMidPlayback()}
                  className="rounded p-2 text-white transition-colors hover:bg-white/10 disabled:opacity-50"
                  aria-label="Watch Together"
                  title="Watch Together"
                >
                  <Users className="h-5 w-5" />
                </button>
              )}

              {partId && (audioTracks.length > 0 || subtitleTracks.length > 0) && (
                <button
                  type="button"
                  onClick={() => { setShowSettingsPanel(false); setTracksOpen(true); }}
                  className="rounded p-2 text-white transition-colors hover:bg-white/10"
                  aria-haspopup="dialog"
                  aria-label="Audio & Subtitles"
                  title="Audio & Subtitles"
                >
                  <SubtitlesIcon className="h-5 w-5" />
                </button>
              )}

              {/* Episode list button - only for TV shows */}
              {episodes.length > 0 && (
                <button
                  type="button"
                  onClick={() => setShowEpisodePanel(true)}
                  className="rounded p-2 text-white transition-colors hover:bg-white/10"
                  ref={episodeTrigger}
                  aria-expanded={showEpisodePanel}
                  aria-label="Episode List"
                >
                  <ListVideo className="h-5 w-5" />
                </button>
              )}

              {/* Settings button - Quality and Speed */}
              {(!activeRoomId || availableQualities.length > 0) && (
                <button
                  type="button"
                  onClick={() => setShowSettingsPanel(!showSettingsPanel)}
                  className={`rounded p-2 transition-colors hover:bg-white/10 ${
                    showSettingsPanel ? "text-mango" : "text-white"
                  }`}
                  ref={settingsTrigger}
                  aria-expanded={showSettingsPanel}
                  aria-label="Settings"
                >
                  <Settings className="h-5 w-5" />
                </button>
              )}

              {/* Picture-in-Picture */}
              {pipSupported && (
                <button
                  type="button"
                  onClick={togglePip}
                  className={`rounded p-2 transition-colors hover:bg-white/10 ${
                    isPip ? "text-mango" : "text-white"
                  }`}
                  aria-label={
                    isPip ? "Exit Picture-in-Picture" : "Picture-in-Picture"
                  }
                >
                  <PictureInPicture2 className="h-5 w-5" />
                </button>
              )}

              <button
                type="button"
                onClick={toggleFullscreen}
                className="rounded p-2 text-white transition-colors hover:bg-white/10"
                aria-label={fullscreenSurface !== "page" ? "Exit Fullscreen" : "Fullscreen"}
              >
                {fullscreenSurface !== "page" ? (
                  <Minimize className="h-5 w-5" />
                ) : (
                  <Maximize className="h-5 w-5" />
                )}
              </button>
            </div>
          </div>
        </div>
      </div>

      {/* Skip intro */}
      {activeMarker?.type === "intro" &&
        !isLoading &&
        !error &&
        !showSettingsPanel && !showEpisodePanel && !tracksOpen && (
          <button
            type="button"
            onClick={() => seekToPosition(activeMarker.end, true)}
            className="absolute bottom-28 right-4 z-40 rounded border border-white/40 bg-black/75 px-5 py-2.5 text-sm font-semibold text-white shadow-lg transition-colors hover:bg-white hover:text-black [@media(max-height:480px)]:bottom-24"
          >
            Skip Intro
          </button>
        )}

      {/* Next episode countdown during credits or after the episode ends */}
      {showNextUp && nextEpisode && !error && !showSettingsPanel && !showEpisodePanel && !tracksOpen && (
        <NextEpisodeCard
          key={nextEpisode.ratingKey}
          episode={nextEpisode}
          showTitle={title}
          seconds={creditsCountdownSeconds}
          autoPlay={autoPlayNextEpisode}
          paused={!hasEnded && (!isPlaying || isLoading || isSeeking)}
          onPlay={playNextEpisode}
          onCancel={cancelNextEpisode}
        />
      )}

      {tracksOpen && <TrackPicker
        audio={audioTracks} subtitles={subtitleTracks} selectedAudio={selectedAudioTrack}
        selectedSubtitle={selectedSubtitleTrack} pending={trackPending}
        error={trackError} onSelect={handleTrackSelect} onClose={() => setTracksOpen(false)}
      />}
      {!tracksOpen && trackError && !error && (
        <p role="alert" className="absolute inset-x-4 top-20 z-40 mx-auto max-w-fit rounded-md bg-black/90 px-3 py-2 text-sm text-red-300">{trackError}</p>
      )}

      {/* Settings Panel - Quality and Speed */}
      {showSettingsPanel && (
        <div
          ref={settingsPanelRef}
          className="absolute bottom-24 right-4 z-40 max-h-[calc(100dvh-7rem)] w-80 max-w-[calc(100%-2rem)] overflow-y-auto rounded-lg bg-black/95 shadow-xl ring-1 ring-white/20"
        >
          {/* Tabs */}
          <div className="flex border-b border-white/10">
            {availableQualities.length > 0 && (
              <button
                type="button"
                aria-pressed={settingsTab === "quality"}
                onClick={() => setSettingsTab("quality")}
                className={`flex-1 px-2.5 py-2 text-xs font-semibold tracking-wide transition-colors ${
                  settingsTab === "quality"
                    ? "bg-white/10 text-white"
                    : "text-white/70 hover:text-white"
                }`}
              >
                Quality
              </button>
            )}
            {!activeRoomId && (
              <button
                type="button"
                aria-pressed={settingsTab === "speed"}
                onClick={() => setSettingsTab("speed")}
                className={`flex-1 px-2.5 py-2 text-xs font-semibold tracking-wide transition-colors ${
                  settingsTab === "speed"
                    ? "bg-white/10 text-white"
                    : "text-white/70 hover:text-white"
                }`}
              >
                Speed
              </button>
            )}
          </div>

          {/* Content */}
          <div className="max-h-64 overflow-y-auto">
            {/* Quality tab */}
            {settingsTab === "quality" && (
              <div>
                {availableQualities.map((q) => (
                  <button
                    type="button"
                    key={q.id}
                    aria-pressed={quality?.id === q.id}
                    onClick={() => {
                      handleQualityChange(q);
                      setShowSettingsPanel(false);
                    }}
                    className={`flex w-full items-center justify-between px-3 py-2.5 text-sm transition-colors hover:bg-white/10 ${
                      quality?.id === q.id ? "text-white" : "text-white/75"
                    }`}
                  >
                    <span>{q.label}</span>
                    {quality?.id === q.id && (
                      <Check className="h-4 w-4 text-mango" />
                    )}
                  </button>
                ))}
              </div>
            )}

            {/* Speed tab */}
            {settingsTab === "speed" && !activeRoomId && (
              <div>
                {PLAYBACK_SPEEDS.map((speed) => (
                  <button
                    type="button"
                    key={speed}
                    aria-pressed={playbackRate === speed}
                    onClick={() => {
                      setPlaybackRate(speed);
                      setShowSettingsPanel(false);
                    }}
                    className={`flex w-full items-center justify-between px-3 py-2.5 text-sm transition-colors hover:bg-white/10 ${
                      playbackRate === speed ? "text-white" : "text-white/75"
                    }`}
                  >
                    <span>{speed === 1 ? "Normal (1×)" : `${speed}×`}</span>
                    {playbackRate === speed && (
                      <Check className="h-4 w-4 text-mango" />
                    )}
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>
      )}

      {/* Episode Panel - Slide out from right */}
      {showEpisodePanel && <div
        role="region" aria-label="Episode List"
        className="absolute right-0 top-0 z-50 flex h-full w-full max-w-md flex-col bg-black/95 shadow-2xl"
      >
        {/* Panel header */}
        <div className="flex items-center justify-between border-b border-white/10 p-4">
          <h2 className="min-w-0 break-words text-lg font-semibold text-white">
            {seasonTitle || `Season ${seasonNumber}`}
          </h2>
          <button
            ref={episodeClose}
            aria-label="Close Episode List"
            onClick={() => setShowEpisodePanel(false)}
            className="rounded p-1 text-white/70 transition-colors hover:bg-white/10 hover:text-white"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {/* Episode list */}
        <div className="min-h-0 flex-1 overflow-y-auto">
          {episodes.map((episode) => {
            const isCurrentEpisode = episode.ratingKey === ratingKey;
            const isWatched = (episode.viewCount || 0) > 0;
            const progress =
              episode.viewOffset && episode.duration
                ? (episode.viewOffset / episode.duration) * 100
                : 0;

            return (
              <button
                key={episode.ratingKey}
                onClick={() =>
                  !isCurrentEpisode && handleEpisodeSelect(episode.ratingKey)
                }
                className={`flex w-full gap-3 p-3 text-left transition-colors ${
                  isCurrentEpisode ? "bg-mango/20" : "hover:bg-white/5"
                }`}
              >
                {/* Thumbnail */}
                <div className="relative h-20 w-36 flex-shrink-0 overflow-hidden rounded bg-white/5">
                  {episode.thumb ? (
                    <img
                      src={buildThumbUrl(episode.thumb)}
                      alt=""
                      className="h-full w-full object-cover"
                    />
                  ) : (
                    <div className="flex h-full w-full items-center justify-center text-white/20">
                      <ListVideo className="h-8 w-8" />
                    </div>
                  )}
                  {/* Progress bar */}
                  {progress > 0 && progress < 90 && (
                    <div className="absolute bottom-0 left-0 right-0 h-1 bg-white/20">
                      <div
                        className="h-full bg-mango"
                        style={{ width: `${progress}%` }}
                      />
                    </div>
                  )}
                  {/* Watched indicator */}
                  {isWatched && (progress === 0 || progress >= 90) && (
                    <div className="absolute right-1 top-1 rounded bg-black/75 p-0.5">
                      <Check className="h-3 w-3 text-green-400" />
                    </div>
                  )}
                  {/* Playing indicator */}
                  {isCurrentEpisode && (
                    <div className="absolute inset-0 flex items-center justify-center bg-black/50">
                      <Play
                        className="h-8 w-8 text-mango"
                        fill="currentColor"
                      />
                    </div>
                  )}
                </div>

                {/* Info */}
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span
                      className={`text-sm font-medium ${
                        isCurrentEpisode ? "text-mango" : "text-white"
                      }`}
                    >
                      {episode.index}
                    </span>
                    <span
                      className={`truncate text-sm font-medium ${
                        isCurrentEpisode ? "text-mango" : "text-white"
                      }`}
                    >
                      {episode.title}
                    </span>
                  </div>
                  {episode.summary && (
                    <p className="mt-1 line-clamp-2 text-xs text-white/70">
                      {episode.summary}
                    </p>
                  )}
                  {episode.duration && (
                    <p className="mt-1 text-xs text-white/70">
                      {formatTime(episode.duration / 1000)}
                    </p>
                  )}
                </div>

                {/* Arrow */}
                {!isCurrentEpisode && (
                  <ChevronRight className="h-5 w-5 flex-shrink-0 self-center text-white/70" />
                )}
              </button>
            );
          })}
        </div>
      </div>}

      {/* Backdrop for episode panel */}
      {showEpisodePanel && (
        <div
          className="absolute inset-0 z-40 bg-black/50"
          onClick={() => setShowEpisodePanel(false)}
          onKeyDown={(e) => {
            if (e.key === "Escape" || e.key === "Enter") {
              setShowEpisodePanel(false);
            }
          }}
          role="button"
          tabIndex={0}
          aria-label="Close Episode Panel"
        />
      )}
    </div>

    {/* Side-by-side Teleparty-style Chat Sidebar */}
    {activeRoomId && showChatSidebar && (
      <PlayerWatchTogetherSidebar
        snapshot={wt.snapshot}
        invitation={wt.invitation}
        isHost={wt.isHost}
        connected={wt.connected}
        chatSelf={wt.chatSelf}
        messages={wt.messages}
        roster={wt.roster}
        chatError={wt.chatError}
        hideReactions={hideReactions}
        onToggleHideReactions={() => setHideReactions((v) => !v)}
        onSendMessage={wt.sendMessage}
        onToggleReaction={wt.toggleReaction}
        onFloatingReaction={wt.sendFloatingReaction}
        onUpdateProfile={wt.updateProfile}
        onDeleteMessage={wt.deleteMessage}
        onKickChatter={wt.isHost ? wt.kickChatter : undefined}
        onResync={wt.resync}
        onToggleControlMode={
          wt.isHost && wt.snapshot
            ? () =>
                wt.setPolicy(
                  wt.snapshot!.policy.autoAdvance,
                  wt.snapshot!.policy.controlMode === "host_only"
                    ? "everyone"
                    : "host_only"
                )
            : undefined
        }
        onLeave={async () => {
          try {
            await wt.leaveRoom();
            navigate("/app", { replace: true });
          } catch (error) {
            wt.showToast(error instanceof Error ? error.message : "Unable to leave the room.");
          }
        }}
        onEnd={wt.isHost ? async () => {
          try {
            if (await wt.endRoom()) navigate("/app", { replace: true });
          } catch (error) {
            wt.showToast(error instanceof Error ? error.message : "Unable to end the room.");
          }
        } : undefined}
        onClose={() => setShowChatSidebar(false)}
      />
    )}
    </div>
  );
}
