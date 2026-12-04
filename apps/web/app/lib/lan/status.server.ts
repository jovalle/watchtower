import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { getDataPath } from "../config/server-config.server";

const stateCodes = [
  "active", "disabled", "port_unavailable", "name_conflict", "discovery_unavailable",
  "https_required", "https_active", "https_unavailable", "upstream_unavailable",
  "listener_unavailable", "interface_unavailable",
] as const;

type LanCode = typeof stateCodes[number];

export interface LanStatus {
  code: LanCode;
  origin: string | null;
  fallback: string | null;
}

function safeOrigin(value: unknown): string | null {
  if (typeof value !== "string") return null;
  try {
    const url = new URL(value);
    return (url.protocol === "http:" || url.protocol === "https:") &&
      !url.username && !url.password && !url.search && !url.hash && url.pathname === "/"
      ? url.origin : null;
  } catch {
    return null;
  }
}

export async function readLanStatus(requiresHttps: boolean): Promise<LanStatus> {
  const disabled = { code: "disabled", origin: null, fallback: null } as const;
  try {
    const data = JSON.parse(await readFile(join(getDataPath(), "lan", "status.json"), "utf8"));
    if (!stateCodes.includes(data.code) || !Number.isFinite(data.atMs) ||
        Date.now() - data.atMs > 35_000 || data.atMs - Date.now() > 5_000) return disabled;
    const origin = safeOrigin(data.origin);
    const fallback = safeOrigin(data.fallback);
    if (requiresHttps && (origin?.startsWith("http:") || fallback?.startsWith("http:"))) {
      return { code: "https_required", origin: null, fallback: null };
    }
    return { code: data.code, origin, fallback };
  } catch {
    return disabled;
  }
}
