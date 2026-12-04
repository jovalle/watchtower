import { createHash } from "node:crypto";
import { mkdtempSync, readFileSync, readdirSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { createHttpsAcquirer } from "~/lib/requests/network.server";
import type { FulfillmentBinding } from "~/lib/requests/store.server";

const bytes = Buffer.concat([Buffer.from([0x1a, 0x45, 0xdf, 0xa3]), Buffer.from("fixture network movie")]);
const candidate = {
  id: "fixture", quality: "web-1080p", path: "films/title #1.mkv",
  transfer: { size: bytes.length, digest: createHash("sha256").update(bytes).digest("hex") },
};
const binding: FulfillmentBinding = {
  episode: -1, rootId: "movies", candidate, stagedSource: "fulfillment/fixture.mkv",
  profile: { id: "profile", revision: 1, localRevision: null }, decision: null,
};

let staging: string;
beforeEach(() => { staging = mkdtempSync(join(tmpdir(), "watchtower-https-")); });
afterEach(() => { vi.unstubAllEnvs(); rmSync(staging, { recursive: true, force: true }); });

it("streams an authorized HTTPS attachment once and resumes by verifying its staged fingerprint", async () => {
  const request = vi.fn(async () => new Response(bytes, { status: 200 }));
  vi.stubEnv("WATCHTOWER_TEST_MEDIA_BEARER", "fixture-token");
  const acquire = createHttpsAcquirer({
    baseUrl: "https://media.example/approved/", staging, bearerTokenEnv: "WATCHTOWER_TEST_MEDIA_BEARER",
  }, request);
  await acquire(binding, () => {});
  await acquire(binding, () => {});
  expect(request).toHaveBeenCalledExactlyOnceWith("https://media.example/approved/films/title%20%231.mkv", expect.objectContaining({
    redirect: "error", headers: { Authorization: "Bearer fixture-token", "Accept-Encoding": "identity" },
  }));
  expect(readFileSync(join(staging, binding.stagedSource))).toEqual(bytes);
  expect(readdirSync(staging)).toEqual(["fulfillment"]);
});

it("rejects unsafe bases, redirects, incomplete bytes and missing integrity metadata", async () => {
  const request = vi.fn<typeof fetch>().mockResolvedValueOnce(new Response(null, {
    status: 302, headers: { Location: "https://elsewhere.test/unsafe.mkv" },
  })).mockResolvedValueOnce(new Response(bytes.subarray(0, -1)));
  expect(() => createHttpsAcquirer({ baseUrl: "http://media.example/", staging }, request)).toThrow(/HTTPS/);
  const acquire = createHttpsAcquirer({ baseUrl: "https://media.example/approved/", staging }, request);
  await expect(acquire(binding, () => {})).rejects.toThrow(/unavailable/i);
  await expect(acquire(binding, () => {})).rejects.toThrow(/integrity/i);
  await expect(acquire({ ...binding, candidate: { ...candidate, transfer: undefined } }, () => {})).rejects.toThrow(/integrity/i);
  expect(request).toHaveBeenCalledTimes(2);
  expect(readdirSync(staging)).toEqual([]);
});
