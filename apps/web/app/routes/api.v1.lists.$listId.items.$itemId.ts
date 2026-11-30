import type { ActionFunctionArgs } from "@remix-run/node";
import { removeWatchtowerListItem } from "~/lib/lists/store.server";
import { NativeError, nativeJson, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";

export { nativeMethodNotAllowed as loader } from "~/lib/native/http.server";

export async function action({ request, params }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "DELETE");
    if (!params.listId || !params.itemId) throw new NativeError(404, "not_found", "List item not found.");
    const principal = await requireNativePrincipal(request);
    await recheckPrincipal(principal);
    const updated = await removeWatchtowerListItem(
      principal.serverMachineId,
      params.listId,
      params.itemId,
      principal.userId,
    );
    return nativeJson(updated, requestId);
  });
}
