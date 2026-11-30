import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { positiveId } from "~/lib/integrations/seerr-pages.server";
import { NativeError, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";
import { readIssue, requireSeerrUser, seerrOperation } from "~/lib/native/requests.server";

export async function loader({ request, params }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    let id: number;
    try {
      id = positiveId(params.id);
    } catch {
      throw new NativeError(400, "invalid_request", "A positive integer issue ID is required.");
    }
    const result = await readIssue(Number(principal.userId), id);
    await recheckPrincipal(principal);
    return nativeJson(result, requestId);
  });
}

export async function action({ request, params }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "POST");
    const principal = await requireNativePrincipal(request);
    let id: number;
    try {
      id = positiveId(params.id);
    } catch {
      throw new NativeError(400, "invalid_request", "A positive integer issue ID is required.");
    }
    const body = await readJsonObject(request);
    const issueAction = body.action;
    if (issueAction !== "comment" && issueAction !== "open" && issueAction !== "resolved") {
      throw new NativeError(400, "invalid_request", "action must be comment, open, or resolved.");
    }
    const message = typeof body.message === "string" ? body.message.trim() : "";
    if (issueAction === "comment" && (!message || message.length > 2000)) {
      throw new NativeError(400, "invalid_request", "message must be 1 to 2000 characters.");
    }
    const { client, userId } = await requireSeerrUser(Number(principal.userId));
    await recheckPrincipal(principal);
    await seerrOperation(async () => {
      try {
        await client.updateIssue(id, userId, issueAction, issueAction === "comment" ? message : undefined);
      } catch (error) {
        if (error instanceof Error && error.message === "This issue belongs to another user.") {
          throw new NativeError(403, "forbidden", error.message);
        }
        throw error;
      }
    });
    const updated = await readIssue(Number(principal.userId), id);
    await recheckPrincipal(principal);
    return nativeJson(updated, requestId);
  });
}
