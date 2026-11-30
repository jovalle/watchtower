import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import {
  deleteWatchtowerList,
  getVisibleList,
  updateWatchtowerList,
  validateVisibility,
} from "~/lib/lists/store.server";
import { NativeError, nativeEmpty, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";

export async function loader({ request, params }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    if (!params.listId) throw new NativeError(404, "not_found", "List not found.");
    const principal = await requireNativePrincipal(request);
    const detail = await getVisibleList(principal.serverMachineId, params.listId, principal.userId);
    return nativeJson(detail, requestId);
  });
}

export async function action({ request, params }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    if (!params.listId) throw new NativeError(404, "not_found", "List not found.");
    const principal = await requireNativePrincipal(request);
    if (request.method === "DELETE") {
      await recheckPrincipal(principal);
      await deleteWatchtowerList(principal.serverMachineId, params.listId, principal.userId);
      return nativeEmpty(requestId);
    }
    requireMethod(request, "PATCH");
    const body = await readJsonObject(request);
    const patch: Parameters<typeof updateWatchtowerList>[3] = {};
    if (body.title !== undefined) {
      if (typeof body.title !== "string") throw new NativeError(400, "invalid_request", "title must be a string.");
      patch.title = body.title;
    }
    if (body.description !== undefined) {
      if (body.description !== null && typeof body.description !== "string") {
        throw new NativeError(400, "invalid_request", "description must be a string or null.");
      }
      patch.description = body.description;
    }
    if (body.visibility !== undefined) {
      patch.visibility = validateVisibility(body.visibility);
    }
    if (body.orderedItemIds !== undefined) {
      if (!Array.isArray(body.orderedItemIds) || !body.orderedItemIds.every((id) => typeof id === "string")) {
        throw new NativeError(400, "invalid_request", "orderedItemIds must be an array of item IDs.");
      }
      patch.orderedItemIds = body.orderedItemIds;
    }
    await recheckPrincipal(principal);
    const updated = await updateWatchtowerList(principal.serverMachineId, params.listId, principal.userId, patch);
    return nativeJson(updated, requestId);
  });
}
