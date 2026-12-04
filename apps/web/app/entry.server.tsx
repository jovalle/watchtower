import { PassThrough, Transform } from "node:stream";
import type { EntryContext } from "@remix-run/node";
import { createReadableStreamFromReadable } from "@remix-run/node";
import { RemixServer } from "@remix-run/react";
import { isbot } from "isbot";
import { renderToPipeableStream } from "react-dom/server";
import { scheduleArtworkWarm } from "~/lib/cache/warmer.server";

export { startFulfillment } from "~/lib/requests/fulfillment.server";
export { startBoxOfficeRules } from "~/lib/boxoffice/rules.server";
export { startOperations, recordOperationsHttp, recordOperationsStartup } from "~/lib/operations/runtime.server";

if (process.env.NODE_ENV === "production") {
  scheduleArtworkWarm();
}

const ABORT_DELAY = 5_000;
const CLOSING_TAGS = "</body></html>";

/**
 * Remix's `v3_singleFetch` renders `<StreamTransfer>` as a sibling of `<html>`,
 * which causes React 18 to emit `<!--$?--><template id="B:0"></template>` *after*
 * `</body></html>`. Under HTML5 parsing (notably iOS Safari and proxies like Cloudflare),
 * the comment stays on `Document` while `<template>` is reparented into `<body>`, causing
 * React's `$RC()` hydration helper (`a.data = "$"`) to overwrite a body text node with a
 * visible `$`.
 *
 * Moving `</body></html>` to stream flush keeps all streaming markers valid children of
 * `<body>` so `<!--$?-->` and `<template>` remain adjacent siblings without breaking streaming.
 */
export function createBodyClosingTransform(): Transform {
  let pending = "";
  let strippedClosing = false;

  return new Transform({
    transform(chunk, _encoding, callback) {
      const text = pending + chunk.toString("utf8");
      if (strippedClosing) {
        pending = "";
        callback(null, text);
        return;
      }

      const idx = text.indexOf(CLOSING_TAGS);
      if (idx !== -1) {
        strippedClosing = true;
        pending = "";
        callback(null, text.slice(0, idx) + text.slice(idx + CLOSING_TAGS.length));
        return;
      }

      // Hold back just enough trailing bytes to match `</body></html>` across chunk boundaries.
      const keep = Math.min(text.length, CLOSING_TAGS.length - 1);
      const emit = text.slice(0, text.length - keep);
      pending = text.slice(text.length - keep);
      callback(null, emit);
    },
    flush(callback) {
      let tail = pending;
      pending = "";
      if (!strippedClosing) {
        const idx = tail.indexOf(CLOSING_TAGS);
        if (idx !== -1) {
          strippedClosing = true;
          tail = tail.slice(0, idx) + tail.slice(idx + CLOSING_TAGS.length);
        }
      }
      callback(null, strippedClosing ? tail + CLOSING_TAGS : tail);
    },
  });
}

export default function handleRequest(
  request: Request,
  responseStatusCode: number,
  responseHeaders: Headers,
  remixContext: EntryContext,
) {
  const callbackName = isbot(request.headers.get("user-agent") || "")
    ? "onAllReady"
    : "onShellReady";

  return new Promise<Response>((resolve, reject) => {
    let shellRendered = false;
    const { pipe, abort } = renderToPipeableStream(
      <RemixServer context={remixContext} url={request.url} abortDelay={ABORT_DELAY} />,
      {
        [callbackName]() {
          shellRendered = true;
          const body = new PassThrough();
          const normalized = body.pipe(createBodyClosingTransform());
          const stream = createReadableStreamFromReadable(normalized);

          responseHeaders.set("Content-Type", "text/html");

          resolve(
            new Response(stream, {
              headers: responseHeaders,
              status: responseStatusCode,
            }),
          );

          pipe(body);
        },
        onShellError(error: unknown) {
          reject(error);
        },
        onError(error: unknown) {
          responseStatusCode = 500;
          if (shellRendered) {
            console.error(error);
          }
        },
      },
    );

    setTimeout(abort, ABORT_DELAY);
  });
}
