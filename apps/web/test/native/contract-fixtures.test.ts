import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it, vi } from "vitest";
vi.mock("~/lib/config/server-config.server", () => ({ getServerConfig: () => null, getSessionSecret: () => "synthetic-contract-test-secret" }));
import { DEVICE_PLATFORMS, NATIVE_API_VERSION } from "~/lib/native/contract";
import { parsePlaybackRequest } from "~/lib/native/playback.server";
import { loader } from "~/routes/api.v1.instance";

// The same fixtures back the Android DTO tests, so drift on either side fails a suite.
const fixture = (name: string) => JSON.parse(readFileSync(resolve(__dirname, "../../../../contracts/native/v1", name), "utf8"));

function paths(value: unknown, prefix = ""): string[] {
  if (Array.isArray(value)) return value.flatMap((item) => paths(item, `${prefix}[]`));
  if (value && typeof value === "object") {
    return Object.entries(value).flatMap(([key, child]) => [`${prefix}.${key}`, ...paths(child, `${prefix}.${key}`)]);
  }
  return [];
}

describe("native contract fixtures", () => {
  it("match the fields the instance route returns", async () => {
    const response = await loader({ request: new Request("http://watchtower.test/api/v1/instance"), params: {}, context: {} });
    const instance = await response.json();
    const expected = fixture("instance.json");
    expect(new Set(paths(instance))).toEqual(new Set(paths(expected)));
    expect(instance.apiVersion).toBe(NATIVE_API_VERSION);
    expect(expected.apiVersion).toBe(NATIVE_API_VERSION);
  });

  it("include a playback request the server accepts unchanged", () => {
    const request = fixture("playback-request.json");
    expect(parsePlaybackRequest(request)).toEqual(request);
  });

  it("only use device platforms the server accepts", () => {
    const platforms = [
      ...fixture("instance.json").pairing.platforms,
      ...fixture("devices.json").items.map((device: { platform: string }) => device.platform),
    ];
    expect(platforms.length).toBeGreaterThan(0);
    for (const platform of platforms) expect(DEVICE_PLATFORMS).toContain(platform);
  });
});
