import { createServer, request } from "node:http";
import { BlockList, isIPv4 } from "node:net";
import { networkInterfaces } from "node:os";

const alias = "watchtower.local";
const privateAddresses = new BlockList();
for (const [network, bits] of [["10.0.0.0", 8], ["172.16.0.0", 12], ["192.168.0.0", 16], ["169.254.0.0", 16]]) {
  privateAddresses.addSubnet(String(network), Number(bits));
}

export function selectLanLink(interfaces = networkInterfaces(), requested = "") {
  const links = Object.entries(interfaces).flatMap(([name, addresses]) => {
    if (requested ? name !== requested : /^(docker\d|br-|veth)/.test(name)) return [];
    return (addresses ?? []).filter((entry) =>
      entry.family === "IPv4" && !entry.internal && entry.cidr && isIPv4(entry.address) &&
      privateAddresses.check(entry.address),
    ).map(({ address, cidr }) => ({ name, address, cidr }));
  });
  return links.length === 1 ? links[0] : null;
}

const hopHeaders = [
  "connection", "keep-alive", "proxy-authenticate", "proxy-authorization", "proxy-connection",
  "te", "trailer", "transfer-encoding", "upgrade", "expect",
];

function endToEndHeaders(headers, requests = false) {
  const omitted = new Set([...hopHeaders, ...String(headers.connection ?? "").toLowerCase().split(",").map((name) => name.trim())]);
  return Object.fromEntries(Object.entries(headers).filter(([name]) =>
    !omitted.has(name) && (!requests || name !== "forwarded" && !name.startsWith("x-forwarded-")),
  ));
}

export async function startLanProxy(link, upstreamPort, port = 80) {
  const [network, prefix] = link.cidr.split("/");
  const lan = new BlockList();
  lan.addSubnet(network, Number(prefix));
  let allowedHosts = new Set();
  const server = createServer((incoming, outgoing) => {
    const client = incoming.socket.remoteAddress;
    if (!client || !isIPv4(client) || !lan.check(client)) {
      outgoing.writeHead(403).end();
      return;
    }
    if (!allowedHosts.has(incoming.headers.host?.toLowerCase()) || !incoming.url?.startsWith("/") || incoming.url.startsWith("//")) {
      outgoing.writeHead(421).end();
      return;
    }
    const upstream = request({
      hostname: "127.0.0.1", port: upstreamPort, method: incoming.method, path: incoming.url,
      headers: {
        ...endToEndHeaders(incoming.headers, true),
        host: incoming.headers.host,
        "x-forwarded-for": client,
        "x-forwarded-proto": "http",
      },
    }, (response) => {
      outgoing.writeHead(response.statusCode ?? 502, endToEndHeaders(response.headers));
      response.pipe(outgoing);
      response.on("error", () => outgoing.destroy());
    });
    upstream.on("error", () => {
      if (outgoing.headersSent) outgoing.destroy();
      else outgoing.writeHead(502).end();
    });
    incoming.on("error", () => upstream.destroy());
    outgoing.on("close", () => upstream.destroy());
    incoming.pipe(upstream);
  });
  await new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(port, link.address, () => {
      server.off("error", reject);
      resolve(undefined);
    });
  });
  const address = server.address();
  if (!address || typeof address === "string") throw new Error("Invalid LAN listener address");
  const suffix = address.port === 80 ? "" : `:${address.port}`;
  allowedHosts = new Set([`${alias}${suffix}`, `${link.address}${suffix}`]);
  return {
    port: address.port,
    close() { server.close(); server.closeAllConnections(); },
  };
}

export async function checkWatchtower(origin) {
  try {
    const response = await fetch(`${origin}/api/lan/readiness`, { redirect: "error", signal: AbortSignal.timeout(2500) });
    if (!response.ok) return null;
    const result = await response.json();
    return result.product === "Watchtower" && typeof result.requiresHttps === "boolean"
      ? { ready: true, requiresHttps: result.requiresHttps }
      : null;
  } catch {
    return null;
  }
}

/** Activates a tested origin and returns its complete cleanup. No network operation is needed to exercise this with fixtures. */
export async function advertisePlan({ link, appPort, httpsOrigin, check, listen, advertise }) {
  const empty = (code) => ({ status: { code, origin: null, fallback: null }, close() {}, active() { return false; } });
  const upstream = await check(`http://127.0.0.1:${appPort}`);
  if (!upstream?.ready) return empty("upstream_unavailable");
  if (upstream.requiresHttps || httpsOrigin) {
    if (!httpsOrigin) return empty("https_required");
    if (!(await check(httpsOrigin))?.ready) return empty("https_unavailable");
    const service = await advertise({ hostname: null, address: link.address, origin: httpsOrigin });
    return {
      status: { code: service.state === "registered" ? "https_active" : "discovery_unavailable", origin: httpsOrigin, fallback: httpsOrigin },
      close: service.close, active: service.active,
    };
  }

  let closeListener;
  if (appPort === 80) {
    closeListener = (await check(`http://${link.address}`))?.requiresHttps === false ? () => {} : undefined;
  } else {
    try { closeListener = await listen(link, appPort); } catch { /* Keep the direct published listener available. */ }
  }
  const direct = `http://${link.address}${appPort === 80 ? "" : `:${appPort}`}`;
  const fallback = closeListener ? `http://${link.address}` : (await check(direct))?.requiresHttps === false ? direct : null;
  if (!fallback) return empty("listener_unavailable");
  const successful = (service, code, origin) => ({
    status: { code, origin, fallback },
    close() { service.close(); closeListener?.(); },
    active: service.active,
  });

  if (closeListener) {
    const registration = await advertise({ hostname: alias, address: link.address, origin: `http://${alias}` });
    if (registration.state === "registered") return successful(registration, "active", `http://${alias}`);
    registration.close();
    const service = await advertise({ hostname: null, address: link.address, origin: fallback });
    return successful(service, registration.state === "conflict" ? "name_conflict" : "discovery_unavailable", fallback);
  }

  const service = await advertise({ hostname: null, address: link.address, origin: fallback });
  return successful(service, "port_unavailable", fallback);
}
