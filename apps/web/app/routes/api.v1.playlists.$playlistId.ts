import type { ActionFunctionArgs } from "@remix-run/node";
import { nativePlexClient, plexData } from "~/lib/native/catalog.server";
import { NativeError, nativeEmpty, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";

export { nativeMethodNotAllowed as loader } from "~/lib/native/http.server";

export async function action({ request, params }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "DELETE");
    if (!params.playlistId) throw new NativeError(404, "not_found", "Playlist not found.");
    const principal = await requireNativePrincipal(request);
    const plex = nativePlexClient(principal);
    const playlists = plexData(await plex.getPlaylists());
    const target = playlists.find((playlist) => playlist.ratingKey === params.playlistId);
    if (!target) throw new NativeError(404, "not_found", "Playlist not found.");
    if (target.smart) throw new NativeError(409, "conflict", "Smart playlists cannot be deleted here.");
    await recheckPrincipal(principal);
    plexData(await plex.deletePlaylist(params.playlistId));
    return nativeEmpty(requestId);
  });
}
