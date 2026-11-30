import type { LoaderFunctionArgs } from "@remix-run/node";
import { getRoomCoordinator } from "~/lib/rooms/coordinator.server";
import { resolveChatIdentity } from "~/lib/rooms/chat.server";
import { requireMethod, roomError, roomJson } from "~/lib/rooms/http.server";

export async function loader({ request, params }: LoaderFunctionArgs) {
  const methodError = requireMethod(request, "GET");
  if (methodError) return methodError;
  const { identity, setCookie } = await resolveChatIdentity(request);
  if (!params.roomId) return roomError("not_found", "Room not found.", setCookie);

  const result = getRoomCoordinator().subscribeChat(identity, params.roomId, request);
  if (result.status !== 200 || !(result.body instanceof ReadableStream)) {
    return roomJson(result, setCookie);
  }
  const headers = new Headers({
    "Content-Type": "text/event-stream; charset=utf-8",
    "Cache-Control": "private, no-cache, no-store, no-transform",
    "Referrer-Policy": "no-referrer",
    "X-Accel-Buffering": "no",
  });
  if (setCookie) headers.append("Set-Cookie", setCookie);
  return new Response(result.body, { status: 200, headers });
}
