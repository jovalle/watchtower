import { devicePlatformLabel } from "./contract";
import { activatePlaybackSession, ownedNativePlaybackSession, playbackSessionExists, type PlaybackSession } from "~/lib/plex/playback-session.server";
import { NativeError } from "./http.server";
import { recheckPrincipal, type NativePrincipal } from "./principal.server";
import { nativePlexClient, plexData, requireNativePlexResponse } from "./catalog.server";
import { buildPlexTranscodeUrl } from "~/lib/plex/client.server";
import { QUALITY_PROFILES } from "~/lib/plex/types";

export function requireOwnedPlayback(
  playbackId: string | undefined,
  principal: NativePrincipal,
): PlaybackSession {
  if (!playbackId) throw new NativeError(409, "playback_session_expired", "Playback session expired.");
  const session = ownedNativePlaybackSession(playbackId, principal);
  if (session) return session;
  if (playbackSessionExists(playbackId)) throw new NativeError(404, "not_found", "Playback session not found.");
  throw new NativeError(409, "playback_session_expired", "Playback session expired.");
}

export async function serializedTimeline(
  session: PlaybackSession,
  sequence: number,
  operation: () => Promise<void>,
): Promise<boolean> {
  const previous = session.queue.pending;
  let release!: () => void;
  session.queue.pending = new Promise<void>((resolve) => { release = resolve; });
  await previous;
  try {
    if (session.native?.replaced || sequence <= session.sequence || !activatePlaybackSession(session)) return false;
    await operation();
    session.sequence = sequence;
    return true;
  } finally {
    release();
  }
}

export async function proxyNativeFile(
  request: Request,
  principal: NativePrincipal,
  session: PlaybackSession,
  partId: string,
): Promise<Response> {
  const key = session.native?.partKeys[partId];
  if (!key || !session.native?.partIds.includes(partId)) throw new NativeError(404, "not_found", "Media part not found.");
  const url = new URL(key, principal.serverUrl);
  if (url.origin !== new URL(principal.serverUrl).origin) throw new NativeError(404, "not_found", "Media part not found.");
  url.searchParams.set("X-Plex-Token", principal.serverToken);
  const sessionId = session.clientId.split("-").slice(-5).join("-");
  const decisionUrl = new URL(buildPlexTranscodeUrl({
    serverUrl: principal.serverUrl, token: principal.serverToken,
    ratingKey: session.ratingKey, session: sessionId, clientIdentifier: session.clientId,
    mediaIndex: session.native.mediaIndex, partIndex: session.native.partIds.indexOf(partId),
    offsetSeconds: 0, quality: QUALITY_PROFILES[0], forceTranscode: false,
    subtitles: "none", platform: "Android", device: devicePlatformLabel(session.native.devicePlatform), deviceName: session.native.deviceName,
  }));
  decisionUrl.searchParams.set("directPlay", "1");
  decisionUrl.searchParams.set("X-Plex-Session-Identifier", sessionId);
  // Plex reserves direct-play access per client/part; an ad-hoc file request can return 503.
  const decision = plexData(await nativePlexClient(principal, session.clientId).getTranscodeDecision(decisionUrl.toString()));
  if (decision.generalDecisionCode >= 2000 || (decision.generalDecisionCode !== 1000 && !decision.directPlayApproved)) {
    throw new NativeError(422, "unsupported_media", "Plex could not authorize direct playback. Try a converted quality.");
  }
  url.searchParams.set("X-Plex-Client-Identifier", session.clientId);
  url.searchParams.set("X-Plex-Session-Identifier", sessionId);
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 30_000);
  try {
    const upstream = await requireNativePlexResponse(await fetch(url, {
      headers: { Accept: "*/*", "X-Plex-Client-Identifier": session.clientId, "X-Plex-Session-Identifier": sessionId,
        ...(request.headers.has("Range") ? { Range: request.headers.get("Range")! } : {}) },
      signal: AbortSignal.any([request.signal, controller.signal]),
    }), principal);
    const headers = new Headers();
    for (const name of ["Content-Type", "Content-Length", "Content-Range", "Accept-Ranges"]) {
      const value = upstream.headers.get(name);
      if (value) headers.set(name, value);
    }
    return new Response(upstream.body, { status: upstream.status, headers });
  } catch {
    throw new NativeError(502, "upstream_unavailable", "Plex media is unavailable.", true);
  } finally {
    clearTimeout(timeout);
  }
}

export async function transcodeCommand(
  principal: NativePrincipal,
  session: PlaybackSession,
  command: "ping" | "stop",
): Promise<void> {
  if (session.native?.delivery !== "hls" || session.native.replaced) return;
  await recheckPrincipal(principal);
  const url = new URL(`/video/:/transcode/universal/${command}`, principal.serverUrl);
  url.searchParams.set("session", session.native ? session.clientId.split("-").slice(-5).join("-") : "");
  url.searchParams.set("X-Plex-Token", principal.serverToken);
  url.searchParams.set("X-Plex-Client-Identifier", session.clientId);
  try {
    await fetch(url, { signal: AbortSignal.timeout(10_000) });
  } catch {
    // Heartbeat/stop cleanup is best effort; ownership has already been enforced.
  }
}
