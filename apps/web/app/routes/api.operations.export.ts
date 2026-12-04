import type { LoaderFunctionArgs } from "@remix-run/node";
import { loadActivity, readActivityQuery } from "~/lib/operations/dashboard.server";
import { activityCsv } from "~/lib/operations/export.server";
import { operationsPrivateHeaders, requireOperationsOwner } from "~/lib/operations/owner.server";

export async function loader({ request }: LoaderFunctionArgs) {
  const config = await requireOperationsOwner(request);
  const { range } = readActivityQuery(new URL(request.url));
  const throughMs = Date.now();
  try {
    const { history, fromMs } = loadActivity(config.machineIdentifier, range, throughMs);
    return new Response(activityCsv(history, fromMs, throughMs), {
      headers: {
        ...operationsPrivateHeaders,
        "Content-Type": "text/csv; charset=utf-8",
        "Content-Disposition": `attachment; filename="watchtower-activity-${range}.csv"`,
        "X-Content-Type-Options": "nosniff",
      },
    });
  } catch {
    return new Response("Server activity export is temporarily unavailable.", { status: 503, headers: operationsPrivateHeaders });
  }
}
