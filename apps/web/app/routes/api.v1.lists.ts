import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { createWatchtowerList, listVisibleLists, validateVisibility } from "~/lib/lists/store.server";
import { NativeError, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    const items = await listVisibleLists(principal.serverMachineId, principal.userId);
    return nativeJson({ items }, requestId);
  });
}

export async function action({ request }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "POST");
    const principal = await requireNativePrincipal(request);
    const body = await readJsonObject(request);
    if (typeof body.title !== "string" || !body.title.trim()) {
      throw new NativeError(400, "invalid_request", "title is required.");
    }
    const visibility = body.visibility !== undefined ? validateVisibility(body.visibility) : "private";
    const description = typeof body.description === "string" ? body.description : null;
    await recheckPrincipal(principal);
    const created = await createWatchtowerList(
      principal.serverMachineId,
      { userId: principal.userId, title: principal.profile.title },
      { title: body.title, description, visibility },
    );
    return nativeJson(created, requestId, { status: 201 });
  });
}
