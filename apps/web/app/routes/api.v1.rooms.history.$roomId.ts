import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { getSession } from "~/lib/auth/session.server";
import { deleteArchivedRoom, getArchivedRoom } from "~/lib/rooms/history.server";
import { authenticateRoomRequest, requireMethod, requireSameOrigin, roomError, roomJson } from "~/lib/rooms/http.server";

export async function loader({ request, params }: LoaderFunctionArgs) {
  const methodError = requireMethod(request, "GET");
  if (methodError) return methodError;
  const auth = await authenticateRoomRequest(request);
  if (!auth.ok) return auth.response;
  if (!params.roomId) return roomError("not_found", "Archived session not found.", auth.setCookie);
  const session = await getSession(request);
  const isOwner = auth.principal.kind === "web" && session.get("isOwner") === true;
  const result = await getArchivedRoom(params.roomId, auth.principal.userId, isOwner);
  if (!result.ok) {
    return roomError(
      result.status === 403 ? "forbidden" : "not_found",
      result.status === 403 ? "You do not have access to this archived session." : "Archived session not found.",
      auth.setCookie
    );
  }
  return roomJson({ status: 200, body: { room: result.room } }, auth.setCookie);
}

export async function action({ request, params }: ActionFunctionArgs) {
  if (request.method !== "DELETE" && request.method !== "POST") {
    return roomError("method_not_allowed", "Use DELETE for this endpoint.");
  }
  const csrfError = request.headers.has("Authorization") ? null : requireSameOrigin(request);
  if (csrfError) return csrfError;
  const auth = await authenticateRoomRequest(request);
  if (!auth.ok) return auth.response;
  if (!params.roomId) return roomError("not_found", "Archived session not found.", auth.setCookie);
  const session = await getSession(request);
  const isOwner = auth.principal.kind === "web" && session.get("isOwner") === true;
  const result = await deleteArchivedRoom(params.roomId, auth.principal.userId, isOwner);
  if (!result.ok) {
    return roomError(
      result.status === 403 ? "forbidden" : "not_found",
      result.status === 403 ? "Only the host or server owner can delete this archive." : "Archived session not found.",
      auth.setCookie
    );
  }
  return roomJson({ status: 200, body: { deleted: true } }, auth.setCookie);
}
