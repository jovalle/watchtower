import type { LoaderFunctionArgs } from "@remix-run/node";
import { getServerConfig } from "~/lib/config/server-config.server";
import { env } from "~/lib/env.server";
import { NativeError, nativeJson, nativeMethodNotAllowed, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";
import { PlexClient } from "~/lib/plex/client.server";
import type { PlexActiveSession } from "~/lib/plex/types";

function diagnostics(session: PlexActiveSession, showViewer: boolean) {
  const { Session, Player, TranscodeSession: transcode } = session;
  const media = session.Media?.find((item) => item.selected) ?? session.Media?.[0];
  const part = media?.Part?.[0];
  const stream = (type: number) => part?.Stream?.find((item) => item.streamType === type && item.selected);
  return {
    id: String(Session?.id ?? session.sessionKey ?? session.ratingKey ?? session.title),
    title: session.grandparentTitle ? `${session.grandparentTitle} · ${session.title}` : session.title,
    viewer: showViewer ? session.User?.title : undefined,
    player: Player?.title || Player?.product,
    product: Player?.product,
    state: Player?.state,
    positionMs: session.viewOffset,
    durationMs: session.duration,
    bandwidthKbps: Session?.bandwidth,
    location: Session?.location ?? (Player?.local === undefined ? undefined : Player.local ? "lan" : "wan"),
    relayed: Player?.relayed,
    secure: Player?.secure,
    decision: part?.decision,
    videoDecision: transcode?.videoDecision ?? stream(1)?.decision,
    audioDecision: transcode?.audioDecision ?? stream(2)?.decision,
    subtitleDecision: transcode?.subtitleDecision ?? stream(3)?.decision,
    sourceVideoCodec: media?.videoCodec,
    sourceAudioCodec: stream(2)?.codec ?? media?.audioCodec,
    sourceHeight: media?.height,
    videoCodec: transcode?.videoCodec ?? media?.videoCodec,
    audioCodec: transcode?.audioCodec ?? stream(2)?.codec ?? media?.audioCodec,
    audioChannels: transcode?.audioChannels ?? stream(2)?.channels ?? media?.audioChannels,
    height: transcode?.height ?? media?.height,
    container: transcode?.container ?? media?.container,
    protocol: transcode?.protocol,
    hardwareTranscode: transcode?.transcodeHwFullPipeline,
    transcodeSpeed: transcode?.speed,
    transcodeThrottled: transcode?.throttled,
  };
}

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    const config = getServerConfig();
    if (!config || config.machineIdentifier !== principal.serverMachineId) {
      throw new NativeError(503, "upstream_unavailable", "Plex stream diagnostics are unavailable.", true, 10);
    }
    const scope = new URL(request.url).searchParams.get("scope") ?? "mine";
    if (scope !== "mine" && scope !== "all") {
      throw new NativeError(400, "invalid_request", "Stream scope must be 'mine' or 'all'.");
    }
    const isConfiguredOwner = principal.profile.owner && principal.userId === String(config.adminUserId);
    if (scope === "all" && !isConfiguredOwner) {
      throw new NativeError(403, "forbidden", "Only the active server owner can view all streams.");
    }
    // Plex reserves its server-wide playback telemetry for the owner. Filter and project it here.
    const plex = new PlexClient({ serverUrl: config.serverUrl, token: config.token, clientId: env.PLEX_CLIENT_ID });
    const result = await plex.getSessions();
    if (!result.success) {
      throw new NativeError(503, "upstream_unavailable", "Plex stream diagnostics are unavailable.", true, 10);
    }
    const sessions = scope === "all" ? result.data : result.data.filter((session) => {
      const id = session.User?.id;
      if (id == null || !/^[1-9]\d*$/.test(String(id))) return false;
      // PMS can report the server owner's local account ID instead of their Plex account ID.
      return String(id) === "1" ? isConfiguredOwner : String(id) === principal.userId;
    });
    const items = sessions.map((session) => diagnostics(session, scope === "all"));
    await recheckPrincipal(principal);
    return nativeJson({ items, canViewAll: isConfiguredOwner }, requestId);
  });
}

export const action = nativeMethodNotAllowed;
