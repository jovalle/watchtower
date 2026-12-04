import { json, type LoaderFunctionArgs } from "@remix-run/node";
import { activityRangeStart, filterPlayback, loadActivity, readActivityQuery } from "~/lib/operations/dashboard.server";
import { activityCsv } from "~/lib/operations/export.server";
import { evidenceWindow, readRehearsalEvidence } from "~/lib/operations/evidence.server";
import { operationsPrivateHeaders, requireOperationsOwner } from "~/lib/operations/owner.server";

export async function loader({ request }: LoaderFunctionArgs) {
  const config = await requireOperationsOwner(request);
  const url = new URL(request.url);
  const query = readActivityQuery(url);
  const { range } = query;
  const throughMs = Date.now();
  try {
    if (url.searchParams.get("format") === "evidence") {
      const window = evidenceWindow(url, throughMs, activityRangeStart(range, throughMs));
      if (!window) return new Response("Use a UTC window of seven days or less.", { status: 400, headers: operationsPrivateHeaders });
      return json(readRehearsalEvidence(config.machineIdentifier, window.fromMs, window.throughMs), {
        headers: {
          ...operationsPrivateHeaders,
          "Content-Disposition": 'attachment; filename="watchtower-rehearsal.json"',
          "X-Content-Type-Options": "nosniff",
        },
      });
    }
    const { history, fromMs } = loadActivity(config.machineIdentifier, range, throughMs);
    const sessions = filterPlayback(history.sessions, query);
    return new Response(activityCsv({ ...history, sessions }, fromMs, throughMs), {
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
