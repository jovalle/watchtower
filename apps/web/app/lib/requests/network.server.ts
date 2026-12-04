import { createHash, randomUUID } from "node:crypto";
import { open, unlink } from "node:fs/promises";
import { extname, join } from "node:path";
import { directory, fingerprint, matchingFile, publishFile, sourceSegments } from "./files.server";
import type { FulfillmentBinding } from "./store.server";

export interface HttpsAcquisition {
  baseUrl: string;
  staging: string;
  bearerTokenEnv?: string;
  maximumBytes?: number;
  timeoutMinutes?: number;
}

const GIB = 1024 ** 3;

export function createHttpsAcquirer(config: HttpsAcquisition, request: typeof fetch = fetch) {
  const base = new URL(config.baseUrl);
  if (base.protocol !== "https:" || base.username || base.password || base.search || base.hash) {
    throw new Error("Acquisition requires an HTTPS base without URL credentials, query, or fragment.");
  }
  if (config.bearerTokenEnv !== undefined && !/^[A-Z][A-Z0-9_]{0,127}$/.test(config.bearerTokenEnv)) {
    throw new Error("Invalid acquisition credential variable.");
  }
  const maximum = config.maximumBytes ?? 100 * GIB;
  const timeout = config.timeoutMinutes ?? 60;
  if (!Number.isSafeInteger(maximum) || maximum < 8 || maximum > 512 * GIB
    || !Number.isSafeInteger(timeout) || timeout < 1 || timeout > 240) {
    throw new Error("Invalid acquisition size or timeout limit.");
  }
  const basePath = base.pathname.replace(/\/$/, "");

  return async (binding: FulfillmentBinding, assertLease: () => void): Promise<void> => {
    const { transfer, path } = binding.candidate;
    if (!transfer || !Number.isSafeInteger(transfer.size) || transfer.size < 8 || transfer.size > maximum
      || !/^[a-f0-9]{64}$/.test(transfer.digest)) throw new Error("The catalog needs valid release integrity metadata.");
    const relative = sourceSegments(path);
    const staging = await directory(config.staging);
    const target = join(staging, ...sourceSegments(binding.stagedSource));
    assertLease();
    if (await matchingFile(target, transfer)) return;

    const url = new URL(base);
    url.pathname = `${basePath}/${relative.map(encodeURIComponent).join("/")}`;
    const token = config.bearerTokenEnv && process.env[config.bearerTokenEnv];
    if (config.bearerTokenEnv && !token) throw new Error("The configured acquisition credential is unavailable.");
    const headers = { "Accept-Encoding": "identity", ...(token ? { Authorization: `Bearer ${token}` } : {}) };
    const response = await request(url.toString(), { headers, redirect: "error", signal: AbortSignal.timeout(timeout * 60_000) });
    const encoding = response.headers.get("content-encoding");
    const length = response.headers.get("content-length");
    if (response.status !== 200 || !response.body || (encoding && encoding !== "identity")) {
      await response.body?.cancel().catch(() => {});
      throw new Error("The authorized acquisition endpoint is unavailable.");
    }
    if (length !== null && (!/^\d+$/.test(length) || Number(length) !== transfer.size)) {
      await response.body.cancel().catch(() => {});
      throw new Error("The downloaded release failed its integrity check.");
    }

    const reader = response.body.getReader();
    const temporary = join(staging, `.watchtower-download-${randomUUID()}${extname(path).toLowerCase()}`);
    let output: Awaited<ReturnType<typeof open>> | undefined;
    try {
      output = await open(temporary, "wx", 0o600);
      const hash = createHash("sha256");
      let size = 0;
      for (let part = await reader.read(); !part.done; part = await reader.read()) {
        size += part.value.byteLength;
        if (size > transfer.size) throw new Error("The downloaded release failed its integrity check.");
        hash.update(part.value);
        await output.writeFile(part.value);
      }
      if (size !== transfer.size || hash.digest("hex") !== transfer.digest) {
        throw new Error("The downloaded release failed its integrity check.");
      }
      await output.sync();
      await output.close();
      const verified = await fingerprint(temporary);
      assertLease();
      await publishFile(temporary, target, staging, verified, assertLease);
    } finally {
      await reader.cancel().catch(() => {});
      reader.releaseLock();
      if (output) {
        await output.close();
        await unlink(temporary);
      }
    }
  };
}
