import { spawn } from "node:child_process";

function register(command, args, evaluate) {
  const child = spawn(command, args, { stdio: ["ignore", "pipe", "pipe"], env: { ...process.env, LC_ALL: "C" } });
  let active = false;
  let state = "unavailable";
  const close = () => { child.kill("SIGTERM"); active = false; };
  return new Promise((resolve) => {
    const finish = (outcome) => {
      clearTimeout(timeout);
      state = outcome;
      active = outcome === "registered";
      if (!active) close();
      resolve({ state, close, active: () => active });
    };
    const timeout = setTimeout(() => finish("unavailable"), 4000);
    const read = (stream) => {
      let partial = "";
      stream.setEncoding("utf8").on("data", (chunk) => {
        const lines = (partial + chunk).split(/\r?\n/);
        partial = lines.pop().slice(-2048);
        for (const line of lines) {
          const result = evaluate(line);
          if (result && (result !== "registered" || state === "unavailable")) finish(result);
        }
      });
    };
    read(child.stdout);
    read(child.stderr);
    child.on("error", () => finish("unavailable"));
    child.on("exit", () => finish(state === "conflict" ? "conflict" : "unavailable"));
  });
}

export async function publishDns({ hostname, address, origin }) {
  const url = new URL(origin);
  const port = url.port || (url.protocol === "https:" ? "443" : "80");
  const service = ["Watchtower", "_watchtower._tcp"];
  const txt = `url=${url.origin}`;
  if (process.platform === "darwin") {
    let serviceReady = false;
    let addressReady = !hostname;
    return register("dns-sd", hostname
      ? ["-P", ...service, "local", port, hostname, address, txt]
      : ["-R", ...service, "local", port, txt], (line) => {
      if (/name in use|error -65548/i.test(line)) return "conflict";
      if (/registered and active/i.test(line)) {
        if (/reply for record/i.test(line)) addressReady = true;
        if (/reply for service/i.test(line)) serviceReady = true;
      }
      return serviceReady && addressReady ? "registered" : null;
    });
  }

  if (process.platform === "linux") {
    const host = hostname ? await register("avahi-publish-address", ["-R", hostname, address], (line) => {
      if (/name collision|name conflict/i.test(line)) return "conflict";
      return line.includes(`Established under name '${hostname}'`) ? "registered" : null;
    }) : null;
    if (host && host.state !== "registered") return host;
    const published = await register("avahi-publish-service", [
      ...(hostname ? ["-H", hostname] : []), ...service, port, txt,
    ], (line) => /Established under name/.test(line) ? "registered" : null);
    if (published.state !== "registered") host?.close();
    return {
      state: published.state,
      active: () => published.active() && (!host || host.active()),
      close() { published.close(); host?.close(); },
    };
  }

  return { state: "unavailable", active: () => false, close() {} };
}
