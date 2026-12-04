/**
 * Video player page - plays media via HLS streaming from Plex.
 *
 * URL parameters:
 *   - t: Resume position in milliseconds (from Plex viewOffset)
 *   - quality: Quality profile ID (e.g., "original", "1080p-20")
 *   - transcode: Set to "1" to force transcoding
 */

import type { LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json } from "@remix-run/node";
import { requireServerToken } from "~/lib/auth/session.server";
import { PlexClient } from "~/lib/plex/client.server";
import { env } from "~/lib/env.server";
import { QUALITY_PROFILES } from "~/lib/plex/types";
import type {
  QualityProfile,
  PlaybackMethod,
  PlexStream,
} from "~/lib/plex/types";
import { getPlaybackPref } from "~/lib/playback-prefs";
import { parsePlaybackCaps, canDirectPlay } from "~/lib/playback-caps";
import { canSidecar, selectedTrackNeeds } from "~/lib/plex/tracks";
import {
  toPlaybackMarkers,
  findNextEpisode,
  type PlaybackMarker,
} from "~/lib/plex/markers";
import { getCurrentUser } from "~/lib/auth/user.server";
import {
  getUserSettings,
  DEFAULT_PREFERENCES,
} from "~/lib/settings/storage.server";
import { getMemberPlaybackContext } from "~/lib/rooms/coordinator.server";
import { getWebDevice, resolveRoomPrincipal } from "~/lib/rooms/principal.server";
import { isUuid } from "~/lib/rooms/protocol";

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

interface LoaderData {
  streamUrl: string;
  title: string;
  posterUrl: string;
  durationMs: number | null;
  resumePositionSeconds: number;
  type: "movie" | "show" | "episode";
  ratingKey: string;
  parentTitle?: string;
  grandparentTitle?: string;
  parentRatingKey?: string;
  parentIndex?: number;
  index?: number;
  quality: QualityProfile;
  availableQualities: QualityProfile[];
  playbackMethod: PlaybackMethod;
  mediaInfo: {
    videoCodec?: string;
    audioCodec?: string;
    resolution?: string;
    bitrate?: number;
  };
  audioTracks: AudioTrack[];
  subtitleTracks: SubtitleTrack[];
  mediaId?: string;
  partId?: number;
  roomId?: string | null;
  roomAutoplay?: boolean;
  burnedSubtitleId: number | null;
  episodes?: EpisodeInfo[];
  markers: PlaybackMarker[];
  nextEpisode: NextEpisodeInfo | null;
  autoSkipIntro: boolean;
  autoPlayNextEpisode: boolean;
  creditsCountdownSeconds?: number;
  creditsFallbackSeconds?: number;
}

interface NextEpisodeInfo {
  ratingKey: string;
  title: string;
  label: string;
  thumbUrl?: string;
}

export const meta: MetaFunction<typeof loader> = ({ data }) => {
  const title = data?.title ?? "Video Player";
  return [
    { title: `${title} | Watching` },
    { name: "description", content: `Now playing: ${title}` },
  ];
};

// Use shared image URL helper
import { buildBackdropUrl } from "~/lib/plex/images";

/**
 * Detect if the request is from a mobile device.
 * Mobile devices often can't play certain video codecs natively.
 */
function isMobileDevice(userAgent: string): boolean {
  const mobilePatterns = [
    /iPhone/i,
    /iPad/i,
    /iPod/i,
    /Android/i,
    /webOS/i,
    /BlackBerry/i,
    /Windows Phone/i,
    /Mobile/i,
  ];
  return mobilePatterns.some((pattern) => pattern.test(userAgent));
}

export async function loader({ request, params }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const url = new URL(request.url);
  if (url.searchParams.has("together")) {
    throw new Response("Watch Together is unavailable on this link.", { status: 404 });
  }
  const requestedRoomId = url.searchParams.get("room");
  const roomAutoplay = url.searchParams.get("autoplay") === "1";
  let activeRoomId: string | null = null;
  let roomStartMs: number | null = null;
  let roomHoldingPosition = false;
  let roomDeviceScope = "";
  let roomSetCookie: string | null = null;
  if (requestedRoomId !== null) {
    if (!isUuid(requestedRoomId)) {
      throw new Response("This Watch Together room is unavailable or has ended.", { status: 404 });
    }
    const auth = await resolveRoomPrincipal(request);
    if (!auth.ok) {
      throw new Response("This Watch Together room is unavailable or has ended.", { status: 404 });
    }
    const ctx = getMemberPlaybackContext(requestedRoomId, auth.principal);
    if (!ctx) {
      throw new Response("This Watch Together room is unavailable or has ended.", { status: 404 });
    }
    activeRoomId = ctx.roomId;
    roomStartMs = ctx.targetPositionMs;
    roomHoldingPosition = ctx.holdingPosition === true;
    roomDeviceScope = auth.principal.deviceSessionId;
    roomSetCookie = auth.setCookie;
  } else {
    // Always scope web playback sessions to this browser's device cookie so
    // mid-playback Watch Together conversion is recognized immediately without reloading.
    const webDevice = await getWebDevice(request);
    roomDeviceScope = webDevice.deviceSessionId;
    roomSetCookie = webDevice.setCookie;
  }

  const { ratingKey } = params;

  if (!ratingKey) {
    throw new Response("Missing rating key", { status: 400 });
  }

  const client = new PlexClient({
    serverUrl: env.PLEX_SERVER_URL,
    token,
    clientId: env.PLEX_CLIENT_ID,
  });

  // Fetch metadata
  const [metadataResult, user] = await Promise.all([
    client.getMetadata(ratingKey, { includeMarkers: true }),
    getCurrentUser(request),
  ]);
  if (!metadataResult.success) {
    throw new Response("Media not found", { status: 404 });
  }
  const metadata = metadataResult.data;
  const preferences = user
    ? (await getUserSettings(user.id))?.preferences ?? DEFAULT_PREFERENCES
    : DEFAULT_PREFERENCES;

  // Detect mobile device for automatic transcoding
  const userAgent = request.headers.get("User-Agent") || "";
  const isMobile = isMobileDevice(userAgent);

  // Parse URL parameters
  const queryTime = url.searchParams.get("t");
  const queryTimeMs = queryTime !== null && /^\d+$/.test(queryTime)
    ? Number(queryTime)
    : NaN;
  const qualityId = url.searchParams.get("quality") || "original";
  const forceTranscodeParam = url.searchParams.get("transcode") === "1";

  // Determine resume position (milliseconds -> seconds)
  // Shared alignment fixes the stream target. A replacement during a hold keeps its local position.
  let resumeMs = 0;
  let resumeSource = "none";

  const hasQueryTime = Number.isSafeInteger(queryTimeMs) && queryTimeMs >= 0;
  if (roomStartMs !== null && Number.isSafeInteger(roomStartMs) && roomStartMs >= 0 &&
      (!roomHoldingPosition || !hasQueryTime)) {
    resumeMs = roomStartMs;
    resumeSource = "room";
  } else if (hasQueryTime) {
    resumeMs = queryTimeMs;
    resumeSource = "query";
  } else if (metadata.viewOffset && metadata.viewOffset > 0) {
    resumeMs = metadata.viewOffset;
    resumeSource = "metadata";
  }

  // Convert to seconds for Plex offset parameter
  const resumeSeconds = Math.floor(resumeMs / 1000);

  // Check stored playback preference
  const cookieHeader = request.headers.get("Cookie");
  const storedPref = getPlaybackPref(cookieHeader, ratingKey);
  const useStoredTranscode =
    storedPref === "transcode" &&
    !forceTranscodeParam &&
    qualityId === "original";

  // Play the file as-is when the browser reported it can decode the container and codecs
  const media = metadata.Media?.[0];
  const caps = parsePlaybackCaps(cookieHeader);
  const videoStream = media?.Part?.[0]?.Stream?.find((s) => s.streamType === 1);
  // Browsers can't burn in subtitles or pick a non-default audio track from a file, so those need HLS.
  const trackNeeds = selectedTrackNeeds(media?.Part?.[0]?.Stream ?? []);
  const directFile =
    !!caps &&
    !!media &&
    qualityId === "original" &&
    !forceTranscodeParam &&
    !useStoredTranscode &&
    trackNeeds.burnSubtitleId === null &&
    !trackNeeds.nonDefaultAudio &&
    canDirectPlay(media, caps, videoStream?.DOVIProfile);

  // Force transcoding for mobile devices to ensure compatible H.264/AAC format
  // Mobile browsers (especially iOS Safari) have limited codec support
  const forceTranscode =
    forceTranscodeParam || useStoredTranscode || (isMobile && !directFile);

  // Select quality profile - use 1080p transcoding for mobile or stored preference
  const effectiveQualityId =
    useStoredTranscode || (isMobile && !directFile && qualityId === "original")
      ? "1080p-20"
      : qualityId;
  const selectedQuality =
    QUALITY_PROFILES.find((q) => q.id === effectiveQualityId) ||
    QUALITY_PROFILES[0];

  // Get stream URL - offset is in SECONDS
  const playbackInfo = client.getPlaybackInfo(ratingKey, {
    offsetSeconds: resumeSeconds,
    quality: selectedQuality,
    forceTranscode,
    subtitles: trackNeeds.burnSubtitleId !== null ? "burn" : "none",
    ...(roomDeviceScope ? { deviceScope: roomDeviceScope } : {}),
  });

  // Logging
  console.log(
    `[Watch] Media: ${ratingKey}, Resume: ${resumeSeconds}s (from ${resumeSource})`
  );
  console.log(
    `[Watch] Quality: ${selectedQuality.id}, Method: ${
      directFile ? "direct_file" : playbackInfo.method
    }, Mobile: ${isMobile}`
  );

  // Build display title
  let displayTitle = metadata.title;
  if (metadata.type === "episode" && metadata.grandparentTitle) {
    if (metadata.parentIndex !== undefined && metadata.index !== undefined) {
      displayTitle = `${metadata.grandparentTitle} - S${metadata.parentIndex}:E${metadata.index} - ${metadata.title}`;
    } else {
      displayTitle = `${metadata.grandparentTitle} - ${metadata.title}`;
    }
  }

  // Extract media info
  const part = media?.Part?.[0];
  const streams = part?.Stream || [];

  // Extract audio tracks (streamType 2)
  const audioTracks: AudioTrack[] = streams
    .filter((s: PlexStream) => s.streamType === 2)
    .map((s: PlexStream) => ({
      id: s.id,
      displayTitle: s.displayTitle || s.language || "Unknown",
      language: s.language,
      languageCode: s.languageCode,
      codec: s.codec,
      channels: s.channels,
      selected: s.selected,
    }));

  // Extract subtitle tracks (streamType 3)
  const subtitleTracks: SubtitleTrack[] = streams
    .filter((s: PlexStream) => s.streamType === 3)
    .map((s: PlexStream) => ({
      id: s.id,
      displayTitle: s.displayTitle || s.language || "Unknown",
      language: s.language,
      languageCode: s.languageCode,
      codec: s.codec,
      selected: s.selected,
      sidecarUrl: canSidecar(s) ? `/api/plex/subtitles/${s.id}` : undefined,
    }));

  // Fetch episodes if this is a TV episode
  let episodes: EpisodeInfo[] | undefined;
  if (metadata.type === "episode" && metadata.parentRatingKey) {
    const episodesResult = await client.getChildren(metadata.parentRatingKey);
    if (episodesResult.success) {
      episodes = episodesResult.data.map((ep) => ({
        ratingKey: ep.ratingKey,
        title: ep.title,
        index: ep.index || 0,
        thumb: ep.thumb,
        summary: ep.summary,
        duration: ep.duration,
        viewOffset: ep.viewOffset,
        viewCount: ep.viewCount,
      }));
    }
  }

  let nextEpisode: NextEpisodeInfo | null = null;
  if (metadata.type === "episode") {
    let next = episodes ? findNextEpisode(episodes, ratingKey) : null;
    let nextSeason = metadata.parentIndex;
    if (!next && metadata.grandparentRatingKey) {
      const leaves = await client.getAllLeaves(metadata.grandparentRatingKey);
      const leaf = leaves.success
        ? findNextEpisode(leaves.data, ratingKey)
        : null;
      if (leaf) {
        next = {
          ratingKey: leaf.ratingKey,
          title: leaf.title,
          index: leaf.index || 0,
          thumb: leaf.thumb,
        };
        nextSeason = leaf.parentIndex;
      }
    }
    if (next) {
      nextEpisode = {
        ratingKey: next.ratingKey,
        title: next.title,
        label:
          nextSeason !== undefined
            ? `S${nextSeason}:E${next.index}`
            : `Episode ${next.index}`,
        thumbUrl: next.thumb ? buildBackdropUrl(next.thumb) : undefined,
      };
    }
  }

  // Direct files go through the range-request proxy; everything else through the HLS proxy
  const plexUrl = new URL(playbackInfo.streamUrl);
  plexUrl.searchParams.delete("X-Plex-Token");
  const proxyStreamUrl = directFile
    ? `/api/plex/stream/${ratingKey}?session=${plexUrl.searchParams.get("session")}`
    : `/api/plex/hls/${ratingKey}/start.m3u8${plexUrl.search}`;

  const responseHeaders = roomSetCookie
    ? { "Set-Cookie": roomSetCookie }
    : undefined;

  return json<LoaderData>(
    {
      streamUrl: proxyStreamUrl,
      title: displayTitle,
      posterUrl: buildBackdropUrl(metadata.art || metadata.thumb),
      durationMs: metadata.duration || null,
      resumePositionSeconds: roomHoldingPosition ? resumeMs / 1000 : resumeSeconds,
      type: metadata.type as "movie" | "show" | "episode",
      ratingKey,
      parentTitle: metadata.parentTitle,
      grandparentTitle: metadata.grandparentTitle,
      parentRatingKey: metadata.parentRatingKey,
      parentIndex: metadata.parentIndex,
      index: metadata.index,
      quality: playbackInfo.quality,
      availableQualities: playbackInfo.availableQualities,
      playbackMethod: directFile ? "direct_play" : playbackInfo.method,
      mediaInfo: {
        videoCodec: media?.videoCodec,
        audioCodec: media?.audioCodec,
        resolution: media?.videoResolution,
        bitrate: media?.bitrate,
      },
      audioTracks,
      subtitleTracks,
      mediaId: media?.id !== undefined ? String(media.id) : undefined,
      partId: part?.id,
      roomId: activeRoomId,
      roomAutoplay: activeRoomId ? roomAutoplay : false,
      burnedSubtitleId: trackNeeds.burnSubtitleId,
      episodes,
      markers: toPlaybackMarkers(metadata.Marker),
      nextEpisode,
      autoSkipIntro: preferences.autoSkipIntro,
      autoPlayNextEpisode: preferences.autoPlayNextEpisode,
      creditsCountdownSeconds: preferences.creditsCountdownSeconds,
      creditsFallbackSeconds: preferences.creditsFallbackSeconds,
    },
    responseHeaders ? { headers: responseHeaders } : undefined
  );
}

export default function WatchPage() {
  // AppLayout keeps the same player mounted when Picture-in-Picture outlives this route.
  return null;
}
