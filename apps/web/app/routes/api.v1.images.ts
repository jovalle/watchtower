import type { LoaderFunctionArgs } from "@remix-run/node";
import {
  buildImageCacheKey,
  getOrFetchCachedImage,
  isImmutableImageTarget,
} from "~/lib/cache/image-cache.server";
import { NativeError, requireMethod, withNativeErrors, withNativeResponseHeaders } from "~/lib/native/http.server";
import { requireNativePrincipal } from "~/lib/native/principal.server";
import { resolveImageTarget } from "~/lib/plex/image-proxy.server";
import { requireNativePlexResponse } from "~/lib/native/catalog.server";

function dimension(value: string | null): number | null {
  if (value === null) return null;
  const parsed = Number(value);
  if (!Number.isSafeInteger(parsed) || parsed < 1 || parsed > 4000) throw new NativeError(400, "invalid_request", "Image dimensions must be integers from 1 to 4000.");
  return parsed;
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
    const result = await getOrFetchCachedImage(
      cacheKey,
      async () => {
        const primaryResponse = await fetch(target.url, { headers: { Accept: "image/*" }, signal: AbortSignal.timeout(10_000) });
        const hitsPlexServer = !target.isExternal || target.format === "webp";
        let response = hitsPlexServer
          ? await requireNativePlexResponse(primaryResponse, principal)
          : primaryResponse;
        if (!response.ok && response.status !== 404 && target.fallbackUrl) {
          await response.body?.cancel().catch(() => {});
          const fallbackResponse = await fetch(target.fallbackUrl, { headers: { Accept: "image/*" }, signal: AbortSignal.timeout(10_000) });
          response = target.isExternal
            ? fallbackResponse
            : await requireNativePlexResponse(fallbackResponse, principal);
        }
        if (!response.ok) {
          await response.body?.cancel().catch(() => {});
          throw new NativeError(response.status === 404 ? 404 : 502, response.status === 404 ? "not_found" : "upstream_unavailable", "Image unavailable.");
        }
        const contentType = response.headers.get("Content-Type") ?? "";
        if (!contentType.startsWith("image/")) {
          await response.body?.cancel().catch(() => {});
          throw new NativeError(502, "upstream_unavailable", "Image upstream returned invalid content.");
        }
        const data = Buffer.from(await response.arrayBuffer());
        return { data, contentType };
      },
      { immutable },
    );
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
