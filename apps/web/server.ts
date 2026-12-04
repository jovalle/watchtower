/**
 * Custom Express server with structured logging.
 * Replaces remix-serve for better log control.
 */

import { randomUUID } from "node:crypto";
import express from "express";
import type { Request, Response, NextFunction } from "express";
import { createRequestHandler } from "@remix-run/node";
import { createRemixRequest } from "@remix-run/express/dist/server.js";
import { sendResponse } from "./app/lib/response-stream.server";
import { createPairingClientIpResolver } from "./app/lib/native/client-ip.server";

const app = express();
const PORT = process.env.PORT || 9001;
const pairingClientIp = createPairingClientIpResolver();

async function start() {
  // The generated build may be absent or older than the sources during typecheck.
  const build = await import(new URL("./build/server/index.js", import.meta.url).href);

  const { startOperations, recordOperationsHttp, recordOperationsStartup, startFulfillment, startBoxOfficeRules } = build.entry.module as Pick<
    typeof import("./app/lib/operations/runtime.server"),
    "startOperations" | "recordOperationsHttp" | "recordOperationsStartup"
  > & Pick<typeof import("./app/lib/requests/fulfillment.server"), "startFulfillment">
    & Pick<typeof import("./app/lib/boxoffice/rules.server"), "startBoxOfficeRules">;

  // Trust proxy for correct IP detection behind reverse proxy
  app.set("trust proxy", true);

  // Request logging
  app.use((req: Request, res: Response, next: NextFunction) => {
    const start = performance.now();
    const correlationId = randomUUID();
    res.locals.operationsCorrelationId = correlationId;
    res.on("finish", () => {
      const contentLength = res.get("Content-Length");
      recordOperationsHttp({
        method: req.method,
        path: req.path,
        status: res.statusCode,
        durationMs: Math.round(performance.now() - start),
        bytes: contentLength === undefined ? undefined : Number(contentLength),
        correlationId,
      });
    });
    next();
  });

  app.get("/.well-known/assetlinks.json", (_req, res) => {
    res.sendFile("assetlinks.json", { root: "public/.well-known", maxAge: "1h" });
  });
  // Silently reject unhandled well-known probes, including Chrome DevTools.
  app.use("/.well-known", (_req, res) => res.status(404).end());

  // Serve static files from public directory
  app.use(express.static("public", { maxAge: "1h" }));

  // Serve built client assets (includes /assets directory)
  app.use(
    express.static("build/client", {
      maxAge: "1y",
      immutable: true,
    }),
  );

  // Reuse Remix's request/proxy/cancellation adapter with a backpressure-aware response writer.
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const handleRequest = createRequestHandler(build as any, process.env.NODE_ENV);
  app.all("{*splat}", async (req, res, next) => {
    try {
      const response = await handleRequest(createRemixRequest(req, res), {
        clientIp: req.ip,
        operationsCorrelationId: res.locals.operationsCorrelationId,
        pairingClientIp: pairingClientIp(req.socket.remoteAddress, req.get("X-Forwarded-For")),
      });
      await sendResponse(res, response);
    } catch (error) {
      if (!res.destroyed) next(error);
    }
  });

  const server = app.listen(PORT, () => {
    server.once("close", startOperations());
    server.once("close", startFulfillment());
    server.once("close", startBoxOfficeRules());
    recordOperationsStartup();
  });
  server.on("error", reportStartupFailure);
}

function reportStartupFailure(): void {
  console.error(JSON.stringify({
    timestampMs: Date.now(), level: "error", subsystem: "server",
    event: "server.failed", correlationId: randomUUID(),
  }));
  process.exit(1);
}

start().catch(reportStartupFailure);
