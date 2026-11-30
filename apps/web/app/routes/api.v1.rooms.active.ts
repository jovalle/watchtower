import type { LoaderFunctionArgs } from "@remix-run/node";
import { getRoomCoordinator } from "~/lib/rooms/coordinator.server";
import { authenticateRoomRequest, requireMethod, roomJson } from "~/lib/rooms/http.server";

export async function loader({ request }: LoaderFunctionArgs) {
  const methodError = requireMethod(request, "GET");
  if (methodError) return methodError;
  const auth = await authenticateRoomRequest(request);
  if (!auth.ok) return auth.response;
  return roomJson(await getRoomCoordinator().listActive(auth.principal), auth.setCookie);
}
