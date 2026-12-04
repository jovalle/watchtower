import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import packageJson from "../../../package.json";
import type { MeResponse, ServerInfoSummary } from "./contract";
import type { NativePrincipal } from "./principal.server";
import type { DeviceSessionRecord } from "./device-store.server";
import { plexAvatarUrl } from "./catalog.server";
import { getPlexUser } from "~/lib/auth/plex.server";
import { getServerConfig } from "~/lib/config/server-config.server";
import { getIntegrations } from "~/lib/integrations/storage.server";
import { getAvatarSrc } from "~/lib/profile";
import { isWatchTogetherEnabled } from "~/lib/rooms/coordinator.server";
import {
  DEFAULT_PREFERENCES,
  getUserSettings,
} from "~/lib/settings/storage.server";

const avatarCache = new Map<string, { thumbUrl: string | null; expiresAt: number }>();
const AVATAR_TTL_MS = 60 * 60 * 1000;

interface PlexTelemetry {
  version: string | null;
  platform: string | null;
  url: string | null;
  connectionType: string | null;
  latencyMs: number | null;
}
let telemetryCache: { value: PlexTelemetry; expiresAt: number } | null = null;
const TELEMETRY_TTL_MS = 15_000;

function classifyConnection(rawUrl: string): string {
  try {
    const parsed = new URL(rawUrl);
    const host = parsed.hostname.toLowerCase();
    if (host.includes(".plex.direct") && host.includes("relay")) return "Relay";
    const isPrivate =
      host === "localhost" ||
      host === "127.0.0.1" ||
      host.startsWith("10.") ||
      host.startsWith("192.168.") ||
      /^172\.(1[6-9]|2\d|3[01])\./.test(host) ||
      host.endsWith(".local") ||
      host.endsWith(".lan") ||
      !host.includes(".");
    if (isPrivate) return parsed.protocol === "https:" ? "Direct (LAN HTTPS)" : "Direct (LAN)";
    return parsed.protocol === "https:" ? "Direct (HTTPS)" : "Direct (HTTP)";
  } catch {
    return "Direct";
  }
}

async function resolvePlexTelemetry(): Promise<PlexTelemetry | null> {
  const config = getServerConfig();
  if (!config?.serverUrl || !config.token) return null;
  if (telemetryCache && telemetryCache.expiresAt > Date.now()) {
    return telemetryCache.value;
  }
  const baseUrl = config.serverUrl.replace(/\/$/, "");
  const connectionType = classifyConnection(baseUrl);
  const start = Date.now();
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 1200);
  try {
    const res = await fetch(`${baseUrl}/`, {
      headers: { Accept: "application/json", "X-Plex-Token": config.token },
      signal: controller.signal,
    });
    const latencyMs = Math.max(1, Date.now() - start);
    if (res.ok) {
      const data = (await res.json()) as {
        MediaContainer?: { version?: string; platform?: string };
      };
      const value: PlexTelemetry = {
        version: data?.MediaContainer?.version ?? null,
        platform: data?.MediaContainer?.platform ?? null,
        url: baseUrl,
        connectionType,
        latencyMs,
      };
      telemetryCache = { value, expiresAt: Date.now() + TELEMETRY_TTL_MS };
      return value;
    }
  } catch {
    // Non-fatal: still report configured URL & connection type
  } finally {
    clearTimeout(timer);
  }
  return { version: null, platform: null, url: baseUrl, connectionType, latencyMs: null };
}

export async function resolveProfileThumbUrl(
  profile: NativePrincipal["profile"],
  plexToken?: string,
): Promise<string | null | undefined> {
  if (profile.thumbUrl) return profile.thumbUrl;
  if (!plexToken) return profile.thumbUrl;
  const cached = avatarCache.get(profile.userId);
  if (cached && cached.expiresAt > Date.now()) return cached.thumbUrl;
  try {
    const user = await getPlexUser(plexToken);
    const thumbUrl = plexAvatarUrl(user?.thumb);
    avatarCache.set(profile.userId, { thumbUrl, expiresAt: Date.now() + AVATAR_TTL_MS });
    return thumbUrl;
  } catch {
    return profile.thumbUrl;
  }
}

export async function meResponse(
  principal: Pick<
    NativePrincipal,
    | "deviceSessionId"
    | "identityVersion"
    | "serverMachineId"
    | "userId"
    | "profile"
  > & { plexToken?: string },
  record: DeviceSessionRecord,
): Promise<MeResponse> {
  const [settings, integrations, thumbUrl, telemetry] = await Promise.all([
    getUserSettings(Number(principal.userId)),
    getIntegrations(),
    resolveProfileThumbUrl(principal.profile, principal.plexToken),
    resolvePlexTelemetry(),
  ]);
  const preferences = {
    ...DEFAULT_PREFERENCES,
    ...settings?.preferences,
  };
  const customAvatarUrl = getAvatarSrc(settings?.profile?.avatarId);
  const effectiveThumbUrl = customAvatarUrl ?? thumbUrl;
  const effectiveTitle = settings?.profile?.nickname || principal.profile.title;
  const profile =
    effectiveThumbUrl !== undefined
      ? { ...principal.profile, title: effectiveTitle, thumbUrl: effectiveThumbUrl }
      : { ...principal.profile, title: effectiveTitle };
  const server: ServerInfoSummary = telemetry
    ? {
        machineId: principal.serverMachineId,
        name: record.serverName,
        version: telemetry.version,
        platform: telemetry.platform,
        url: telemetry.url,
        connectionType: telemetry.connectionType,
        latencyMs: telemetry.latencyMs,
        watchtowerVersion: packageJson.version,
      }
    : {
        machineId: principal.serverMachineId,
        name: record.serverName,
      };
  return {
    deviceSessionId: principal.deviceSessionId,
    identityVersion: principal.identityVersion,
    expiresAtMs: record.expiresAtMs,
    server,
    account: record.account,
    profile,
    features: {
      profiles: process.env.WATCHTOWER_PLEX_HOME_PROFILES === "1",
      requests: nativeRequestsEnabled() || Boolean(integrations.seerr),
      discovery: !preferences.discoveryDisabled,
      rooms: isWatchTogetherEnabled(),
    },
  };
}
