import type { LoaderFunctionArgs } from "@remix-run/node";
import { mediaDetail, nativePlexClient, plexData } from "~/lib/native/catalog.server";
import { NativeError, nativeJson, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";
import { getRegionalOffers } from "~/lib/tmdb/offers.server";

export async function loader({ request, params }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    if (!params.ratingKey || !/^\d+$/.test(params.ratingKey)) {
      throw new NativeError(400, "invalid_request", "A numeric media key is required.");
    }
    const region = new URL(request.url).searchParams.get("region") ?? "US";
    if (!/^[A-Z]{2}$/.test(region)) throw new NativeError(400, "invalid_request", "A two-letter region is required.");

    const principal = await requireNativePrincipal(request);
    const metadata = plexData(await nativePlexClient(principal).getMetadata(params.ratingKey), true);
    const tmdbId = Number(mediaDetail(metadata).guids.tmdb);
    const type = metadata.type;
    if ((type !== "movie" && type !== "show") || !Number.isSafeInteger(tmdbId) || tmdbId < 1) {
      return nativeJson({ trailerId: null, providers: [], providersUnavailable: false, region }, requestId);
    }
    const tmdb = createTMDBClient();
    if (!tmdb) throw new NativeError(503, "upstream_unavailable", "Trailer and streaming data are unavailable.", true);

    const [candidate, availability] = await Promise.all([
      tmdb.getTrailerKey(type, tmdbId, true),
      getRegionalOffers(tmdb, type, tmdbId, region),
    ]);
    await recheckPrincipal(principal);
    const providers = availability?.providers.map(({ id, name, offer }) => ({ id, name, offer })) ?? [];
    const trailerId = candidate && /^[\w-]{11}$/.test(candidate) ? candidate : null;
    return nativeJson({ trailerId, providers, providersUnavailable: !availability, region }, requestId);
  });
}
