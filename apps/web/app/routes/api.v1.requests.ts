import { listParams } from "~/lib/integrations/seerr-pages.server";
import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { NativeError, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { nativePlexClient } from "~/lib/native/catalog.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";
import { createNativeRequest, nativeRequestInbox, nativeRequestsEnabled, requestOptions } from "~/lib/requests/service.server";
import { REQUEST_FILTERS, requestInbox, parseRequestTarget, requestAvailability, requireSeerrUser, seerrOperation } from "~/lib/native/requests.server";

export async function action({ request }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "POST"); const principal = await requireNativePrincipal(request); const body = await readJsonObject(request);
    const target = parseRequestTarget(body.type, body.tmdbId);
    const { is4k, seasons } = requestOptions(body);
    if (nativeRequestsEnabled()) {
      const { decisions: _decisions, ...result } = await createNativeRequest(
        principal, { ...target, is4k, seasons }, nativePlexClient(principal), () => recheckPrincipal(principal),
      );
      await recheckPrincipal(principal);
      return nativeJson(result, requestId, { status: 201 });
    }
    const seerr = await requireSeerrUser(Number(principal.userId));
    const plex = nativePlexClient(principal);
    const before = await requestAvailability(seerr.client, target, seerr.userId, plex);
    if (!is4k && !before.canRequest) {
      const reason = before.status === "available" ? "This title is already available in the library."
        : before.status === "blocklisted" ? "This title is blocked from requests."
        : before.status === "partially_available" ? "This movie is already partially available in the library."
        : "This title already has an active request.";
      throw new NativeError(409, "conflict", reason);
    }
    if (is4k && (before.status4k === "available" || before.status4k === "blocklisted")) {
      throw new NativeError(409, "conflict", before.status4k === "available" ? "This 4K title is already available." : "This 4K title is blocked from requests.");
    }
    await recheckPrincipal(principal); await seerrOperation(() => (
      is4k || seasons !== undefined
        ? seerr.client.createRequest(target.type, target.tmdbId, seerr.userId, { is4k, seasons })
        : seerr.client.createRequest(target.type, target.tmdbId, seerr.userId)
    ));
    const result = await requestAvailability(seerr.client, target, seerr.userId, plex)
      .catch(() => ({ ...before, status: is4k ? before.status : "pending" as const, status4k: is4k ? "pending" as const : before.status4k, canRequest: is4k ? before.canRequest : false }));
    await recheckPrincipal(principal);
    return nativeJson({ ...result, status: !is4k && result.status === "unknown" ? "pending" : result.status, canRequest: is4k ? result.canRequest : false }, requestId, { status: 201 });
  });
}

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    const { page, filter } = listParams(request, REQUEST_FILTERS);
    const result = nativeRequestsEnabled()
      ? nativeRequestInbox(principal, page, filter)
      : await requestInbox(Number(principal.userId), page, filter);
    await recheckPrincipal(principal);
    return nativeJson(result, requestId);
  });
}
