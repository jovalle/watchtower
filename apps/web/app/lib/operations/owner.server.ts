import { getSession, isServerOwner, requirePlexToken, requireServerToken } from "../auth/session.server";
import { getPlexUserForToken } from "../auth/user.server";
import { getServerConfig } from "../config/server-config.server";

export const operationsPrivateHeaders = { "Cache-Control": "private, no-store" };

export async function requireOperationsOwner(request: Request) {
  const plexToken = await requirePlexToken(request);
  await requireServerToken(request);
  const config = getServerConfig();
  const session = await getSession(request);
  if (!config || session.get("serverMachineId") !== config.machineIdentifier ||
      !(await isServerOwner(request)) || (await getPlexUserForToken(plexToken))?.id !== config.adminUserId) {
    throw new Response("Only the server owner can view or manage server activity.", {
      status: 403, headers: operationsPrivateHeaders,
    });
  }
  return config;
}
