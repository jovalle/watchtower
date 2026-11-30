import type { ActionFunctionArgs } from "@remix-run/node";
import { addWatchtowerListItem } from "~/lib/lists/store.server";
import { imageUrl, nativePlexClient, plexData } from "~/lib/native/catalog.server";
import type { ExternalId } from "~/lib/native/contract";
import { NativeError, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";

export { nativeMethodNotAllowed as loader } from "~/lib/native/http.server";

export async function action({ request, params }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "POST");
    if (!params.listId) throw new NativeError(404, "not_found", "List not found.");
    const principal = await requireNativePrincipal(request);
    const body = await readJsonObject(request);
    const ratingKey = typeof body.ratingKey === "string" && body.ratingKey.trim() ? body.ratingKey.trim() : null;

    let itemInput: {
      ratingKey: string | null;
      external: ExternalId | null;
      type: "movie" | "show" | "episode";
      title: string;
      year: number | null;
      posterUrl: string | null;
    };

    if (ratingKey) {
      const metadata = plexData(await nativePlexClient(principal).getMetadata(ratingKey), true);
      const type = metadata.type === "show" || metadata.type === "episode" ? metadata.type : "movie";
      itemInput = {
        ratingKey: metadata.ratingKey,
        external: null,
        type,
        title: metadata.title,
        year: metadata.year ?? null,
        posterUrl: imageUrl(metadata.type === "episode" ? metadata.grandparentThumb ?? metadata.thumb : metadata.thumb, 400, 600),
      };
    } else {
      const ext = body.external as Record<string, unknown> | undefined;
      if (!ext || ext.provider !== "tmdb" || (ext.type !== "movie" && ext.type !== "show") || typeof ext.id !== "string" || !/^\d+$/.test(ext.id)) {
        throw new NativeError(400, "invalid_request", "A ratingKey or valid external TMDB ID is required.");
      }
      if (typeof body.title !== "string" || !body.title.trim()) {
        throw new NativeError(400, "invalid_request", "title is required for external items.");
      }
      const year = typeof body.year === "number" && Number.isSafeInteger(body.year) ? body.year : null;
      const posterUrl = typeof body.posterUrl === "string" && body.posterUrl.startsWith("/api/v1/images?") ? body.posterUrl : null;
      itemInput = {
        ratingKey: null,
        external: { provider: "tmdb", id: ext.id, type: ext.type },
        type: ext.type,
        title: body.title.trim(),
        year,
        posterUrl,
      };
    }

    await recheckPrincipal(principal);
    const updated = await addWatchtowerListItem(
      principal.serverMachineId,
      params.listId,
      { userId: principal.userId, title: principal.profile.title },
      itemInput,
    );
    return nativeJson(updated, requestId, { status: 201 });
  });
}
