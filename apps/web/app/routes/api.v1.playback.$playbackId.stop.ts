import type { ActionFunctionArgs } from "@remix-run/node";
import { nativePlexClient, plexData } from "~/lib/native/catalog.server";
import { NativeError, nativeEmpty, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal } from "~/lib/native/principal.server";
import { requireOwnedPlayback, serializedTimeline, transcodeCommand } from "~/lib/native/playback-resources.server";

import { recordOperationsTimeline } from "~/lib/operations/runtime.server";

export { nativeMethodNotAllowed as loader } from "~/lib/native/http.server";

export async function action({ request, params, context }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    const observedAtMs = Date.now();
    requireMethod(request, "POST");
    const principal = await requireNativePrincipal(request);
    const session = requireOwnedPlayback(params.playbackId, principal);
    const body = await readJsonObject(request);
    const hasFinal = body.positionMs !== null || body.durationMs !== null || body.sequence !== null;
    if (hasFinal && (!Number.isSafeInteger(body.positionMs) || Number(body.positionMs) < 0 || !Number.isSafeInteger(body.durationMs) || Number(body.durationMs) < 0 || !Number.isSafeInteger(body.sequence) || Number(body.sequence) < 0)) {
      throw new NativeError(400, "invalid_request", "Invalid stop request.");
    }
    try {
      if (hasFinal) {
        const client = nativePlexClient(principal, session.clientId);
        await serializedTimeline(session, Number(body.sequence), async () => {
          await recheckPrincipal(principal);
          plexData(await client.reportTimeline({ ratingKey: session.ratingKey, state: "stopped", time: Number(body.positionMs), duration: Number(body.durationMs) }));
          recordOperationsTimeline(context, {
            playerId: session.clientId, ratingKey: session.ratingKey, source: "watchtower_native",
            state: "stopped", positionMs: Number(body.positionMs), durationMs: Number(body.durationMs), sequence: Number(body.sequence),
          }, {
            profile: { serverMachineId: principal.serverMachineId, accountUserId: principal.accountUserId, profileUserId: principal.userId },
            observedAtMs,
          });
        });
      }
    } finally {
      await transcodeCommand(principal, session, "stop");
    }
    return nativeEmpty(requestId);
  });
}
