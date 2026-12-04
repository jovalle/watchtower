import type { ActionFunctionArgs } from "@remix-run/node";
import { positiveId } from "~/lib/integrations/seerr-pages.server";
import { NativeError, nativeEmpty, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { reviewRequest } from "~/lib/requests/store.server";
import { requireSeerrUser, seerrOperation } from "~/lib/native/requests.server";

export { nativeMethodNotAllowed as loader } from "~/lib/native/http.server";

export async function action({ request, params }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "DELETE");
    const principal = await requireNativePrincipal(request);
    let id: number;
    try {
      id = positiveId(params.id);
    } catch {
      throw new NativeError(400, "invalid_request", "A positive integer request ID is required.");
    }
    if (nativeRequestsEnabled()) {
      await recheckPrincipal(principal);
      reviewRequest(principal, id, "cancel");
      return nativeEmpty(requestId);
    }
    const { client, userId } = await requireSeerrUser(Number(principal.userId));
    await recheckPrincipal(principal);
    await seerrOperation(async () => {
      try {
        await client.cancelRequest(id, userId);
      } catch (error) {
        if (error instanceof Error && error.message === "Only your pending requests can be cancelled.") {
          throw new NativeError(409, "conflict", error.message);
        }
        throw error;
      }
    });
    return nativeEmpty(requestId);
  });
}
