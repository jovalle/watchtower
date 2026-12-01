import type { LoaderFunctionArgs } from "@remix-run/node";
import {
  buildImageCacheKey,
  getOrFetchCachedImage,
  ImageFetchError,
  isImmutableImageTarget,
} from "~/lib/cache/image-cache.server";
import { NativeError, requireMethod, withNativeErrors, withNativeResponseHeaders } from "~/lib/native/http.server";
import { markPrincipalForVerification, requireNativePrincipal } from "~/lib/native/principal.server";
import { resolveImageTarget } from "~/lib/plex/image-proxy.server";

function dimension(value: string | null): number | null {
  if (value === null) return null;
  const parsed = Number(value);
  if (!Number.isSafeInteger(parsed) || parsed < 1 || parsed > 4000) throw new NativeError(400, "invalid_request", "Image dimensions must be integers from 1 to 4000.");
  return parsed;
}

function toImageFetchError(response: Response, hitsPlexServer: boolean): ImageFetchError {
  if (response.status === 401 && hitsPlexServer) {
    return new ImageFetchError({
      status: 401,
      kind: "unauthorized",
      message: "Plex authorization failed.",
      hitsPlexServer: true,
    });
  }
  if (response.status === 404) {
    return new ImageFetchError({
      status: 404,
      kind: "not_found",
      message: "Image unavailable.",
    });
  }
  if (response.status === 429) {
    return new ImageFetchError({
      status: 429,
      kind: "rate_limited",
      retryAfter: response.headers.get("Retry-After"),
      message: "Image upstream is rate limiting requests.",
    });
  }
  return new ImageFetchError({
    status: 502,
    kind: "upstream_error",
    message: "Image unavailable.",
  });
}

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    const url = new URL(request.url);
    const source = url.searchParams.get("src");
    if (!source) throw new NativeError(400, "invalid_request", "src is required.");
    const width = dimension(url.searchParams.get("w"));
    const height = dimension(url.searchParams.get("h"));
    const target = resolveImageTarget(source, principal.serverToken, principal.serverUrl, { width, height });
    if (!target) throw new NativeError(400, "invalid_request", "Image source is not allowed.");
    const cacheKey = buildImageCacheKey(principal.serverMachineId, target);
    const immutable = isImmutableImageTarget(target);

    let ranOwnFetch = false;
    let result: { data: Buffer; contentType: string; hit: boolean } | null;
    try {
      result = await getOrFetchCachedImage(
        cacheKey,
        async () => {
          ranOwnFetch = true;
          const primaryResponse = await fetch(target.url, { headers: { Accept: "image/*" }, signal: AbortSignal.timeout(10_000) });
          const primaryHitsPlex = !target.isExternal || target.format === "webp";
          let response = primaryResponse;
          let responseHitsPlex = primaryHitsPlex;

          if (primaryHitsPlex && primaryResponse.status === 401) {
            await primaryResponse.body?.cancel().catch(() => {});
            throw toImageFetchError(primaryResponse, true);
          }

          if (!response.ok && response.status !== 404 && target.fallbackUrl) {
            await response.body?.cancel().catch(() => {});
            response = await fetch(target.fallbackUrl, { headers: { Accept: "image/*" }, signal: AbortSignal.timeout(10_000) });
            responseHitsPlex = !target.isExternal;
          }

          if (!response.ok) {
            await response.body?.cancel().catch(() => {});
            throw toImageFetchError(response, responseHitsPlex);
          }

          const contentType = response.headers.get("Content-Type") ?? "";
          if (!contentType.startsWith("image/")) {
            await response.body?.cancel().catch(() => {});
            throw new ImageFetchError({
              status: 502,
              kind: "invalid_content",
              message: "Image upstream returned invalid content.",
            });
          }
          const data = Buffer.from(await response.arrayBuffer());
          return { data, contentType };
        },
        { immutable },
      );
    } catch (error) {
      if (error instanceof ImageFetchError) {
        if (error.kind === "not_found") {
          throw new NativeError(404, "not_found", "Image unavailable.");
        }
        if (error.kind === "unauthorized") {
          if (ranOwnFetch && error.hitsPlexServer) {
            await markPrincipalForVerification(principal);
            throw new NativeError(401, "upstream_auth_failed", "Plex authorization failed.");
          }
          throw new NativeError(502, "upstream_unavailable", "Image unavailable.", true);
        }
        if (error.kind === "rate_limited") {
          const parsedRetryAfter = error.retryAfter ? parseInt(error.retryAfter, 10) : NaN;
          const retryAfterSeconds =
            Number.isFinite(parsedRetryAfter) && parsedRetryAfter > 0
              ? parsedRetryAfter
              : undefined;
          throw new NativeError(
            429,
            "rate_limited",
            "Image upstream is rate limiting requests.",
            true,
            retryAfterSeconds,
          );
        }
        if (error.kind === "invalid_content") {
          throw new NativeError(502, "upstream_unavailable", "Image upstream returned invalid content.");
        }
        throw new NativeError(502, "upstream_unavailable", "Image unavailable.");
      }
      if (error instanceof NativeError) {
        throw error;
      }
      throw new NativeError(502, "upstream_unavailable", "Image unavailable.");
    }

    if (!result) throw new NativeError(502, "upstream_unavailable", "Image upstream returned invalid content.");
    return withNativeResponseHeaders(
      new Response(new Uint8Array(result.data), {
        headers: {
          "Content-Type": result.contentType,
          "Content-Length": String(result.data.length),
          "X-Cache": result.hit ? "HIT" : "MISS",
        },
      }),
      requestId,
      "private, max-age=86400",
    );
  });
}
