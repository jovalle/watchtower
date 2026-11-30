import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { getRoomCoordinator } from "~/lib/rooms/coordinator.server";
import { authenticateRoomRequest, requireMethod, roomJson } from "~/lib/rooms/http.server";

export async function action({ request, params }: ActionFunctionArgs) {
  const methodError = requireMethod(request, "POST");
  if (methodError) return methodError;
  const auth = await authenticateRoomRequest(request);
  if (!auth.ok) return auth.response;
  const roomId = params.roomId;
  if (!roomId) {
    return roomJson({ status: 400, body: { error: { code: "invalid_request", message: "roomId is required." } } }, auth.setCookie);
  }
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return roomJson({ status: 400, body: { error: { code: "invalid_request", message: "Invalid JSON body." } } }, auth.setCookie);
  }
  const userIds = Array.isArray((body as { userIds?: unknown })?.userIds)
    ? ((body as { userIds: unknown[] }).userIds.filter((v): v is string => typeof v === "string" && v.trim().length > 0))
    : [];
  const result = await getRoomCoordinator().inviteUsers(auth.principal, roomId, userIds);
  return roomJson(result, auth.setCookie);
}

export async function loader({ request }: LoaderFunctionArgs) {
  return requireMethod(request, "POST");
}
