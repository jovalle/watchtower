/**
 * Plex Discover image proxy - keeps the user's plex.tv token server-side
 * and persists fetched artwork in the server-side image cache.
 * GET /api/plex/discover-image?path=<relative discover path>&width=&height=
 */

import type { LoaderFunctionArgs } from "@remix-run/node";
import { requirePlexToken } from "~/lib/auth/session.server";
import {
  getOrFetchCachedImage,
  ImageFetchError,
} from "~/lib/cache/image-cache.server";
import { resolveDiscoverImageUrl } from "~/lib/plex/image-proxy.server";

export async function loader({ request }: LoaderFunctionArgs) {
  const plexToken = await requirePlexToken(request);
  const params = new URL(request.url).searchParams;
  const imageUrl = resolveDiscoverImageUrl(
    params.get("path") ?? "",
    params.get("width"),
    params.get("height")
  );
  if (!imageUrl) {
    return new Response("Image path not allowed", { status: 400 });
  }

  // Never include X-Plex-Token in the cache key; imageUrl is tokenless.
  const cacheKey = `discover:${imageUrl}`;

  try {
    const result = await getOrFetchCachedImage(
      cacheKey,
      async () => {
        const upstreamUrl = new URL(imageUrl);
        // Discover only accepts the token as a query parameter.
        upstreamUrl.searchParams.set("X-Plex-Token", plexToken);

        const upstream = await fetch(upstreamUrl, {
          headers: { Accept: "image/*" },
          signal: AbortSignal.timeout(10000),
        });

        if (!upstream.ok) {
          await upstream.body?.cancel().catch(() => {});
          if (upstream.status === 404) {
            throw new ImageFetchError({
              status: 404,
              kind: "not_found",
              statusText: upstream.statusText,
              message: "Image not found",
            });
          }
          throw new ImageFetchError({
            status: 502,
            kind: "upstream_error",
            statusText: upstream.statusText,
            message: `Discover returned ${upstream.status}`,
          });
        }

        const contentType = upstream.headers.get("Content-Type") || "";
        if (!contentType.startsWith("image/")) {
          await upstream.body?.cancel().catch(() => {});
          throw new ImageFetchError({
            status: 502,
            kind: "invalid_content",
            message: "Upstream response is not an image",
          });
        }

        const data = Buffer.from(await upstream.arrayBuffer());
        if (data.length === 0) {
          throw new ImageFetchError({
            status: 502,
            kind: "invalid_content",
            message: "Upstream response is empty",
          });
        }

        return { data, contentType };
      },
      { immutable: true }
    );

    if (!result) {
      return new Response("Image unavailable", { status: 502 });
    }

    return new Response(new Uint8Array(result.data), {
      status: 200,
      headers: {
        "Content-Type": result.contentType,
        "Content-Length": result.data.length.toString(),
        "Cache-Control": "private, max-age=86400",
        "X-Cache": result.hit ? "HIT" : "MISS",
      },
    });
  } catch (error) {
    if (error instanceof ImageFetchError && error.kind === "not_found") {
      return new Response("Image unavailable", { status: 404 });
    }
    return new Response("Image unavailable", { status: 502 });
  }
}
