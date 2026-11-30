/**
 * Image proxy - proxies image requests to Plex server with caching.
 * GET /api/plex/image?path=<encoded_path>
 *
 * This proxy solves:
 * 1. CORS: Browser can't directly access Plex server (e.g., http://plex:32400)
 * 2. Mixed content: HTTPS page can't load HTTP resources
 * 3. Token security: Keeps Plex token server-side
 * 4. Performance: Server-side caching (memory + disk) with in-flight deduplication
 */

import type { LoaderFunctionArgs } from "@remix-run/node";
import { getServerToken } from "~/lib/auth/session.server";
import { getServerConfig } from "~/lib/config/server-config.server";
import { env } from "~/lib/env.server";
import {
  buildImageCacheKey,
  getOrFetchCachedImage,
  isImmutableImageTarget,
} from "~/lib/cache/image-cache.server";
import { resolveImageTarget } from "~/lib/plex/image-proxy.server";

class UpstreamImageResponseError extends Error {
  constructor(
    public readonly status: number,
    public readonly body: string,
    public readonly headers?: Record<string, string>
  ) {
    super(`Upstream image failed with status ${status}`);
  }
}

export async function loader({ request }: LoaderFunctionArgs) {
  const url = new URL(request.url);
  const path = url.searchParams.get("path");

  // Use the user's server token if available, otherwise fall back to the
  // admin PLEX_TOKEN for unauthenticated image requests (e.g. guest users
  // viewing movie posters on the vote page). resolveImageTarget limits this to image paths.
  let token = await getServerToken(request);
  if (!token) {
    token = env.PLEX_TOKEN;
  }

  if (!path) {
    console.error("[Image Proxy] Missing path parameter");
    return new Response("Missing path parameter", { status: 400 });
  }

  const target = resolveImageTarget(path, token, env.PLEX_SERVER_URL);
  if (!target) {
    return new Response("Image path not allowed", { status: 400 });
  }

  const serverMachineId = getServerConfig()?.machineIdentifier ?? null;
  const cacheKey = buildImageCacheKey(serverMachineId, target);
  const immutable = isImmutableImageTarget(target);

  try {
    const result = await getOrFetchCachedImage(
      cacheKey,
      async () => {
        let plexResponse = await fetch(target.url, {
          headers: {
            Accept: "image/*",
          },
        });

        if (!plexResponse.ok && plexResponse.status !== 404 && target.fallbackUrl) {
          await plexResponse.body?.cancel().catch(() => {});
          plexResponse = await fetch(target.fallbackUrl, {
            headers: {
              Accept: "image/*",
            },
          });
        }

        if (!plexResponse.ok) {
          await plexResponse.body?.cancel().catch(() => {});
          const status = plexResponse.status;
          const statusText = plexResponse.statusText;

          // Log detailed error
          console.error(`[Image Proxy] FAILED ${status} ${statusText}`);
          console.error(`[Image Proxy]   Path: ${path}`);
          console.error(
            `[Image Proxy]   URL: ${
              target.isExternal
                ? target.normalizedSource
                : `${env.PLEX_SERVER_URL}${target.normalizedSource}`
            }`
          );

          // Check for rate limiting
          if (status === 429) {
            const retryAfter = plexResponse.headers.get("Retry-After");
            console.error(
              `[Image Proxy]   Rate limited${
                retryAfter ? ` (retry after ${retryAfter}s)` : ""
              }`
            );
            throw new UpstreamImageResponseError(
              429,
              JSON.stringify({
                error: "rate_limited",
                message: "Plex is rate limiting requests",
                retryAfter: retryAfter ? parseInt(retryAfter, 10) : 60,
                path,
              }),
              {
                "Content-Type": "application/json",
                ...(retryAfter && { "Retry-After": retryAfter }),
              }
            );
          }

          // For 404s, the image doesn't exist
          if (status === 404) {
            console.error(`[Image Proxy]   Image not found in Plex`);
            throw new UpstreamImageResponseError(
              404,
              JSON.stringify({
                error: "not_found",
                message: "Image not found",
                path,
              }),
              { "Content-Type": "application/json" }
            );
          }

          // Generic error
          throw new UpstreamImageResponseError(
            status,
            JSON.stringify({
              error: "plex_error",
              message: `Plex returned ${status}: ${statusText}`,
              status,
              path,
            }),
            { "Content-Type": "application/json" }
          );
        }

        const contentType = plexResponse.headers.get("Content-Type") || "";
        if (!contentType.startsWith("image/")) {
          await plexResponse.body?.cancel().catch(() => {});
          console.error(
            `[Image Proxy] Rejected non-image response (${
              contentType || "none"
            }) for ${path}`
          );
          throw new UpstreamImageResponseError(
            502,
            "Upstream response is not an image"
          );
        }

        const data = Buffer.from(await plexResponse.arrayBuffer());
        return { data, contentType };
      },
      { immutable }
    );

    if (!result) {
      return new Response("Upstream response is not an image", { status: 502 });
    }

    return new Response(new Uint8Array(result.data), {
      status: 200,
      headers: {
        "Content-Type": result.contentType,
        "Content-Length": result.data.length.toString(),
        // Cache aggressively - Plex image paths include a timestamp that changes
        // when the image is updated (e.g., /library/metadata/12345/thumb/1767302900)
        "Cache-Control": "public, max-age=2592000, immutable",
        "X-Cache": result.hit ? "HIT" : "MISS",
      },
    });
  } catch (error) {
    if (error instanceof UpstreamImageResponseError) {
      return new Response(error.body, {
        status: error.status,
        headers: error.headers,
      });
    }

    const message = error instanceof Error ? error.message : "Unknown error";
    console.error(`[Image Proxy] NETWORK ERROR: ${message}`);
    console.error(`[Image Proxy]   Path: ${path}`);

    return new Response(
      JSON.stringify({
        error: "network_error",
        message: `Failed to fetch image: ${message}`,
        path,
      }),
      {
        status: 502,
        headers: { "Content-Type": "application/json" },
      }
    );
  }
}
