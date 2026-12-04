import { mkdirSync, renameSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath } from "node:url";
import { advertisePlan, checkWatchtower, selectLanLink, startLanProxy } from "./host.mjs";
import { publishDns } from "./dns.mjs";

const appPort = Number(process.env.WATCHTOWER_PORT ?? process.env.PORT ?? 9001);
if (!Number.isInteger(appPort) || appPort < 1 || appPort > 65535) {
  throw new Error("WATCHTOWER_PORT must be a valid published port");
}
let httpsOrigin = null;
if (process.env.WATCHTOWER_LAN_HTTPS_URL) {
  const url = new URL(process.env.WATCHTOWER_LAN_HTTPS_URL);
  if (url.protocol !== "https:" || url.username || url.password || url.pathname !== "/" || url.search || url.hash) {
    throw new Error("WATCHTOWER_LAN_HTTPS_URL must be an HTTPS origin");
  }
  httpsOrigin = url.origin;
}

const dataDirectory = process.env.DATA_PATH ?? fileURLToPath(new URL("../../data/", import.meta.url));
const directory = join(dataDirectory, "lan");
mkdirSync(directory, { recursive: true });
function publishStatus(status) {
  const temporary = join(directory, `status-${process.pid}.tmp`);
  writeFileSync(temporary, JSON.stringify({ ...status, atMs: Date.now() }), { mode: 0o644 });
  renameSync(temporary, join(directory, "status.json"));
}

const controller = new AbortController();
for (const signal of ["SIGTERM", "SIGINT"]) process.once(signal, () => controller.abort());

let registration;
let currentKey;
try {
  while (!controller.signal.aborted) {
    const link = selectLanLink(undefined, process.env.WATCHTOWER_LAN_INTERFACE);
    const upstream = link ? await checkWatchtower(`http://127.0.0.1:${appPort}`) : null;
    const https = httpsOrigin && upstream ? await checkWatchtower(httpsOrigin) : null;
    const key = JSON.stringify({ link, secure: upstream?.requiresHttps, https: Boolean(https) });
    if (key !== currentKey || !registration?.active()) {
      registration?.close();
      currentKey = key;
      registration = link ? await advertisePlan({
        link, appPort, httpsOrigin,
        check: (origin) => {
          if (origin === `http://127.0.0.1:${appPort}`) return Promise.resolve(upstream);
          if (origin === httpsOrigin) return Promise.resolve(https);
          return checkWatchtower(origin);
        },
        listen: async (selected, publishedPort) => (await startLanProxy(selected, publishedPort)).close,
        advertise: publishDns,
      }) : null;
      console.log("Watchtower LAN", registration?.status ?? { code: "interface_unavailable" });
    }
    publishStatus(registration?.status ?? { code: "interface_unavailable", origin: null, fallback: null });
    await delay(10_000, undefined, { signal: controller.signal }).catch(() => {});
  }
} finally {
  registration?.close();
  publishStatus({ code: "disabled", origin: null, fallback: null });
}
