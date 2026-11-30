import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { getRoomCoordinator } from "~/lib/rooms/coordinator.server";
import { resolveChatIdentity } from "~/lib/rooms/chat.server";
import { readRoomJson, requireMethod, requireSameOrigin, roomJson } from "~/lib/rooms/http.server";
import { parseChatJoin } from "~/lib/rooms/protocol";

export function loader({ request }: LoaderFunctionArgs) {
  return requireMethod(request, "POST");
}

export async function action({ request }: ActionFunctionArgs) {
  const methodError = requireMethod(request, "POST");
  if (methodError) return methodError;
  const csrfError = request.headers.has("Authorization") ? null : requireSameOrigin(request);
  if (csrfError) return csrfError;

  const { identity, setCookie } = await resolveChatIdentity(request);
  const parsed = await readRoomJson(request, parseChatJoin);
  if (!parsed.ok) {
    const headers = new Headers(parsed.response.headers);
    if (setCookie) headers.append("Set-Cookie", setCookie);
    return new Response(parsed.response.body, { status: parsed.response.status, headers });
  }

  const result = await getRoomCoordinator().joinChat(identity, parsed.value, identity.senderId);
  return roomJson(result, setCookie);
}
