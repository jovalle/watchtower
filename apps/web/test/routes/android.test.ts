import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const apk = { name: "watchtower-tv.apk", state: "uploaded", size: 5_936_601 };
const checksum = { name: "watchtower-tv.apk.sha256", state: "uploaded", size: 108 };
const previousDownload = "https://github.com/jovalle/watchtower/releases/download/v1.9.0/watchtower-tv.apk";
const nextDownload = "https://github.com/jovalle/watchtower/releases/download/v2.0.0/watchtower-tv.apk";
const startTime = Date.parse("2026-11-30T03:00:00Z");

function release(tag: string, assets = [apk, checksum]) {
  return {
    tag_name: tag,
    draft: false,
    prerelease: false,
    published_at: "2026-11-30T02:00:00Z",
    assets,
  };
}

const previous = release("v1.9.0");
const next = release("v2.0.0");

describe("Android release download", () => {
  let loader: typeof import("~/routes/android[.]apk").loader;
  const github = vi.fn<typeof fetch>();

  beforeEach(async () => {
    vi.resetModules();
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(startTime);
    github.mockReset();
    vi.stubGlobal("fetch", github);
    ({ loader } = await import("~/routes/android[.]apk"));
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  it.each([
    { stage: "no APK yet", assets: [checksum] },
    { stage: "APK still uploading", assets: [{ ...apk, state: "new" }, checksum] },
    { stage: "empty APK", assets: [{ ...apk, size: 0 }, checksum] },
    { stage: "no checksum yet", assets: [apk] },
    { stage: "checksum still uploading", assets: [apk, { ...checksum, state: "new" }] },
    { stage: "empty checksum", assets: [apk, { ...checksum, size: 0 }] },
  ])("serves the previous complete release with $stage, then advances", async ({ assets }) => {
    github.mockResolvedValueOnce(Response.json([release("v2.0.0", assets), previous]));
    const first = await loader();
    expect(first.status).toBe(302);
    expect(first.headers.get("Cache-Control")).toBe("no-store");
    expect(first.headers.get("Location")).toBe(previousDownload);

    github.mockResolvedValueOnce(Response.json([next, previous]));
    vi.setSystemTime(startTime + 299_999);
    expect((await loader()).headers.get("Location")).toBe(previousDownload);
    vi.setSystemTime(startTime + 300_000);
    expect((await loader()).headers.get("Location")).toBe(nextDownload);
    expect(github).toHaveBeenCalledTimes(2);
  });

  it("selects stable releases by numeric version and builds a fixed GitHub asset URL", async () => {
    const apkWithAlternateUrl = { ...apk, browser_download_url: "https://example.com/watchtower-tv.apk" };
    github.mockResolvedValueOnce(Response.json([
      release("v2.9.0"),
      { ...release("v9.0.0"), draft: true },
      { ...release("v8.0.0"), prerelease: true },
      { ...release("v7.0.0"), published_at: null },
      { ...release("v7.1.0"), published_at: true },
      { ...release("v7.2.0"), published_at: "invalid" },
      release("v6.0.0-beta.1"),
      release("v5.00.0"),
      release("v2.10.0", [apkWithAlternateUrl, checksum]),
    ]));

    const response = await loader();
    expect(response.headers.get("Location")).toBe(
      "https://github.com/jovalle/watchtower/releases/download/v2.10.0/watchtower-tv.apk",
    );
  });

  it("shares one GitHub lookup among concurrent requests", async () => {
    github.mockResolvedValueOnce(Response.json([previous]));

    const requests = [loader(), loader(), loader()];
    for (const result of await Promise.all(requests)) {
      expect(result.headers.get("Location")).toBe(previousDownload);
    }
    expect(github).toHaveBeenCalledExactlyOnceWith(
      "https://api.github.com/repos/jovalle/watchtower/releases?per_page=100",
      expect.objectContaining({ signal: expect.any(AbortSignal) }),
    );
  });

  it("backs off after an upstream timeout and serves the previous result for up to an hour", async () => {
    github.mockResolvedValueOnce(Response.json([previous]));
    expect((await loader()).headers.get("Location")).toBe(previousDownload);

    github.mockRejectedValue(new DOMException("Timed out", "TimeoutError"));
    vi.setSystemTime(startTime + 300_000);
    expect((await loader()).headers.get("Location")).toBe(previousDownload);
    vi.setSystemTime(startTime + 359_999);
    expect((await loader()).headers.get("Location")).toBe(previousDownload);
    expect(github).toHaveBeenCalledTimes(2);
    vi.setSystemTime(startTime + 360_000);
    expect((await loader()).headers.get("Location")).toBe(previousDownload);
    expect(github).toHaveBeenCalledTimes(3);

    vi.setSystemTime(startTime + 3_599_999);
    expect((await loader()).headers.get("Location")).toBe(previousDownload);
    vi.setSystemTime(startTime + 3_600_000);
    const expired = await loader();
    expect(expired.status).toBe(503);
    expect(expired.headers.get("Retry-After")).toBe("60");
    expect(expired.headers.get("Cache-Control")).toBe("no-store");
    expect(expired.headers.has("Location")).toBe(false);
  });

  it("retries a cold upstream error after a minute", async () => {
    github.mockResolvedValueOnce(new Response(null, { status: 429 }));
    expect((await loader()).status).toBe(503);

    github.mockResolvedValueOnce(Response.json([previous]));
    vi.setSystemTime(startTime + 59_999);
    expect((await loader()).status).toBe(503);
    expect(github).toHaveBeenCalledTimes(1);
    vi.setSystemTime(startTime + 60_000);
    expect((await loader()).headers.get("Location")).toBe(previousDownload);
  });

  it("clears the previous result when GitHub confirms there are no complete releases", async () => {
    github.mockResolvedValueOnce(Response.json([previous]));
    expect((await loader()).headers.get("Location")).toBe(previousDownload);

    github.mockResolvedValueOnce(Response.json([]));
    vi.setSystemTime(startTime + 300_000);
    expect((await loader()).status).toBe(503);

    github.mockResolvedValueOnce(new Response(null, { status: 500 }));
    vi.setSystemTime(startTime + 599_999);
    expect((await loader()).status).toBe(503);
    expect(github).toHaveBeenCalledTimes(2);
    vi.setSystemTime(startTime + 600_000);
    const response = await loader();
    expect(response.status).toBe(503);
    expect(response.headers.has("Location")).toBe(false);
    expect(github).toHaveBeenCalledTimes(3);
  });
});
