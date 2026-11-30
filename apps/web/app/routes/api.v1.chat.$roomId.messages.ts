import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { getRoomCoordinator } from "~/lib/rooms/coordinator.server";
import { resolveChatIdentity } from "~/lib/rooms/chat.server";
import { readRoomJson, requireMethod, requireSameOrigin, roomError, roomJson } from "~/lib/rooms/http.server";
import { parseChatAction } from "~/lib/rooms/protocol";

export function loader({ request }: LoaderFunctionArgs) {
  return requireMethod(request, "POST");
}

export async function action({ request, params }: ActionFunctionArgs) {
  const methodError = requireMethod(request, "POST");
  if (methodError) return methodError;
  const csrfError = request.headers.has("Authorization") ? null : requireSameOrigin(request);
  if (csrfError) return csrfError;

  const { identity, setCookie } = await resolveChatIdentity(request);
  if (!params.roomId) return roomError("not_found", "Room not found.", setCookie);

  const parsed = await readRoomJson(request, parseChatAction);
  if (!parsed.ok) {
    const headers = new Headers(parsed.response.headers);
    if (setCookie) headers.append("Set-Cookie", setCookie);
    return new Response(parsed.response.body, { status: parsed.response.status, headers });
  }

  const result = await getRoomCoordinator().chatAction(identity, params.roomId, parsed.value);
  return roomJson(result, setCookie);
}
