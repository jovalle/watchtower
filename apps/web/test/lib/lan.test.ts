// @vitest-environment node
import { createServer, request } from "node:http";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { afterEach, describe, expect, it, vi } from "vitest";
import { readLanStatus } from "~/lib/lan/status.server";
import { advertisePlan, selectLanLink, startLanProxy } from "../../scripts/lan/host.mjs";

const link = { name: "en0", address: "192.168.1.44", cidr: "192.168.1.44/24" };
const testLink = { name: "lo", address: "127.0.0.1", cidr: "127.0.0.1/8" };

describe("Watchtower LAN host", () => {
  const cleanup: Array<() => void | Promise<void>> = [];
  afterEach(async () => {
    for (const close of cleanup.splice(0).reverse()) await close();
    vi.unstubAllEnvs();
  });

  it("chooses the physical private address instead of the Docker bridge", () => {
    const info = (address: string) => ({
      family: "IPv4" as const, internal: false, address, cidr: `${address}/24`, netmask: "255.255.255.0", mac: "00:00:00:00:00:00",
    });
    expect(selectLanLink({ docker0: [info("172.17.0.1")], en0: [info(link.address)] })).toEqual(link);
    expect(selectLanLink({ en0: [info(link.address)], en1: [info("10.0.0.2")] })).toBeNull();
    expect(selectLanLink({ en0: [info(link.address)], en1: [info("10.0.0.2")] }, "en1")?.address).toBe("10.0.0.2");
  });

  it("uses the actual published port after a port-80 conflict", async () => {
    const advertise = vi.fn(async () => ({ close: vi.fn(), active: () => true, state: "registered" }));
    const plan = await advertisePlan({
      link, appPort: 9132, httpsOrigin: null, check: async () => ({ ready: true, requiresHttps: false }),
      listen: async () => { throw Object.assign(new Error("taken"), { code: "EADDRINUSE" }); },
      advertise,
    });
    cleanup.push(plan.close);
    expect(plan.status).toMatchObject({ code: "port_unavailable", origin: "http://192.168.1.44:9132", fallback: "http://192.168.1.44:9132" });
    expect(advertise).toHaveBeenCalledWith({ hostname: null, address: link.address, origin: "http://192.168.1.44:9132" });
  });

  it("falls back to the working LAN IP when the mDNS alias collides", async () => {
    const advertise = vi.fn()
      .mockResolvedValueOnce({ close: vi.fn(), active: () => false, state: "conflict" })
      .mockResolvedValueOnce({ close: vi.fn(), active: () => true, state: "registered" });
    const plan = await advertisePlan({
      link, appPort: 9001, httpsOrigin: null, check: async () => ({ ready: true, requiresHttps: false }),
      listen: async () => () => {}, advertise,
    });
    cleanup.push(plan.close);
    expect(plan.status).toMatchObject({ code: "name_conflict", origin: "http://192.168.1.44", fallback: "http://192.168.1.44" });
    expect(advertise).toHaveBeenNthCalledWith(1, { hostname: "watchtower.local", address: link.address, origin: "http://watchtower.local" });
    expect(advertise).toHaveBeenNthCalledWith(2, { hostname: null, address: link.address, origin: "http://192.168.1.44" });
  });

  it("only advertises the verified HTTPS origin when secure cookies are enabled", async () => {
    const listen = vi.fn();
    const advertise = vi.fn(async () => ({ close: vi.fn(), active: () => true, state: "registered" }));
    const check = vi.fn(async () => ({ ready: true, requiresHttps: true }));
    const missing = await advertisePlan({ link, appPort: 9001, httpsOrigin: null, check, listen, advertise });
    expect(missing.status).toMatchObject({ code: "https_required", origin: null, fallback: null });
    const ready = await advertisePlan({ link, appPort: 9001, httpsOrigin: "https://watchtower.example.test:8443", check, listen, advertise });
    cleanup.push(ready.close);
    expect(listen).not.toHaveBeenCalled();
    expect(check).toHaveBeenCalledWith("https://watchtower.example.test:8443");
    expect(advertise).toHaveBeenCalledWith({
      hostname: null, address: link.address, origin: "https://watchtower.example.test:8443",
    });
  });

  it("streams traffic to the fixed upstream using the real LAN origin and discards forged forwarding headers", async () => {
    const upstream = createServer((req, res) => {
      res.setHeader("content-type", "application/json");
      res.setHeader("set-cookie", ["one=1; Path=/", "two=2; Path=/"]);
      res.end(JSON.stringify({ headers: req.headers, path: req.url }));
    });
    await new Promise<void>((resolve) => upstream.listen(0, "127.0.0.1", resolve));
    cleanup.push(() => new Promise<void>((resolve) => { upstream.close(() => resolve()); }));
    const address = upstream.address();
    if (!address || typeof address === "string") throw new Error("Unexpected listener");
    const proxy = await startLanProxy(testLink, address.port, 0);
    cleanup.push(proxy.close);
    const result = await fetch(`http://127.0.0.1:${proxy.port}/link?test=1`, {
      headers: { Host: `127.0.0.1:${proxy.port}`, "X-Forwarded-For": "1.2.3.4", "X-Forwarded-Host": "bad.test", "X-Forwarded-Proto": "https" },
    });
    expect(result.headers.getSetCookie()).toHaveLength(2);
    const body = await result.json();
    expect(body.path).toBe("/link?test=1");
    expect(body.headers).toMatchObject({ host: `127.0.0.1:${proxy.port}`, "x-forwarded-for": "127.0.0.1", "x-forwarded-proto": "http" });
    expect(body.headers).not.toHaveProperty("x-forwarded-host");
    const denied = await new Promise<number | undefined>((resolve, reject) => {
      request({ host: "127.0.0.1", port: proxy.port, headers: { Host: "untrusted.test" } }, (response) => {
        response.resume();
        resolve(response.statusCode);
      }).on("error", reject).end();
    });
    expect(denied).toBe(421);
  });

  it("does not display unsafe, stale, or insecure publisher status", async () => {
    const data = mkdtempSync(join(tmpdir(), "watchtower-lan-test-"));
    cleanup.push(() => rmSync(data, { recursive: true, force: true }));
    vi.stubEnv("DATA_PATH", data);
    mkdirSync(join(data, "lan"));
    const save = (origin: string, atMs = Date.now()) =>
      writeFileSync(join(data, "lan", "status.json"), JSON.stringify({ code: "active", origin, fallback: null, atMs }));
    save("http://watchtower.local");
    expect(await readLanStatus(false)).toMatchObject({ code: "active", origin: "http://watchtower.local" });
    expect(await readLanStatus(true)).toMatchObject({ code: "https_required", origin: null });
    save("javascript:alert(1)");
    expect(await readLanStatus(false)).toMatchObject({ origin: null });
    save("https://watchtower.example", Date.now() - 36_000);
    expect(await readLanStatus(true)).toMatchObject({ code: "disabled", origin: null });
  });

});
