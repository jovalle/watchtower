import { createHmac } from "node:crypto";
import { createCookie } from "@remix-run/node";
import { env } from "~/lib/env.server";
import { normalizeLinkCode } from "./code";
import type { DevicePlatform } from "./contract";
import { constantTimeEqual, sha256 } from "./crypto.server";
import { NativeError } from "./http.server";

export function sanitizeUserCode(value: string | null): string {
  const code = normalizeLinkCode(value ?? "");
  return /^[BCDFGHJKLMNPQRSTVWXZ23456789]{8}$/.test(code) ? code : "";
}

type LinkedDevice = { deviceName: string; platform: DevicePlatform; model: string | null };

const linkReceipt = createCookie("__watchtower_link_receipt", {
  httpOnly: true,
  maxAge: 600,
  path: "/app/link/success",
  sameSite: "lax",
  secrets: [env.SESSION_SECRET],
  secure: env.SECURE_COOKIES,
});

export function setLinkReceipt(plexToken: string, { deviceName, platform, model }: LinkedDevice): Promise<string> {
  return linkReceipt.serialize({ owner: sha256(plexToken), device: { deviceName, platform, model } });
}

export async function getLinkReceipt(request: Request, plexToken: string): Promise<LinkedDevice | null> {
  const receipt = await linkReceipt.parse(request.headers.get("Cookie"));
  return receipt?.owner === sha256(plexToken) ? receipt.device : null;
}

export function linkCsrfToken(plexToken: string): string {
  return createHmac("sha256", env.SESSION_SECRET)
    .update(`link-csrf:${sha256(plexToken)}`)
    .digest("base64url");
}

export function requireLinkCsrf(request: Request, supplied: FormDataEntryValue | null, expected: string): void {
  const origin = request.headers.get("Origin");
  if (origin) {
    if (origin !== new URL(request.url).origin) {
      throw new NativeError(403, "forbidden", "This request did not originate from Watchtower.");
    }
  } else if (request.headers.get("Sec-Fetch-Site") !== "same-origin") {
    throw new NativeError(403, "forbidden", "This request did not originate from Watchtower.");
  }
  if (typeof supplied !== "string" || !constantTimeEqual(supplied, expected)) {
    throw new NativeError(403, "forbidden", "The form expired. Refresh and try again.");
  }
}
