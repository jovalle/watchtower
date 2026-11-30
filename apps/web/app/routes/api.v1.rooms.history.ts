import type { LoaderFunctionArgs } from "@remix-run/node";
import { getSession } from "~/lib/auth/session.server";
import { listArchivedRooms } from "~/lib/rooms/history.server";
import { authenticateRoomRequest, requireMethod, roomJson } from "~/lib/rooms/http.server";

export async function loader({ request }: LoaderFunctionArgs) {
  const methodError = requireMethod(request, "GET");
  if (methodError) return methodError;
  const auth = await authenticateRoomRequest(request);
  if (!auth.ok) return auth.response;
  const session = await getSession(request);
  const isOwner = auth.principal.kind === "web" && session.get("isOwner") === true;
  const items = await listArchivedRooms(auth.principal.userId, isOwner);
  return roomJson({ status: 200, body: { items } }, auth.setCookie);
}
