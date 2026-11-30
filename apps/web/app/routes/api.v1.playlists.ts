import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { nativePlexClient, playlistSummary, plexData } from "~/lib/native/catalog.server";
import { NativeError, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const items = plexData(await nativePlexClient(await requireNativePrincipal(request)).getPlaylists()).map(playlistSummary);
    return nativeJson({ items }, requestId);
  });
}

export async function action({ request }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "POST");
    const principal = await requireNativePrincipal(request);
    const body = await readJsonObject(request);
    if (typeof body.title !== "string" || !body.title.trim() || body.title.trim().length > 80) {
      throw new NativeError(400, "invalid_request", "title must be 1 to 80 characters.");
    }
    const ratingKey = typeof body.ratingKey === "string" && body.ratingKey.trim() ? body.ratingKey.trim() : undefined;
    const plex = nativePlexClient(principal);
    if (ratingKey) plexData(await plex.getMetadata(ratingKey), true);
    await recheckPrincipal(principal);
    const created = plexData(await plex.createPlaylist(body.title.trim(), ratingKey));
    return nativeJson(playlistSummary(created), requestId, { status: 201 });
  });
}
