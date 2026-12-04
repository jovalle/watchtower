import { redirect, type LoaderFunctionArgs } from "@remix-run/node";
import { requireServerToken } from "~/lib/auth/session.server";
import { env } from "~/lib/env.server";
import { PlexClient } from "~/lib/plex/client.server";
import { getSeriesPlayback } from "~/lib/plex/episodes";

export async function loader({ request, params }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const ratingKey = params.ratingKey ?? "";
  if (!/^\d+$/.test(ratingKey)) throw new Response("Invalid series ID.", { status: 400 });
  const client = new PlexClient({ serverUrl: env.PLEX_SERVER_URL, token, clientId: env.PLEX_CLIENT_ID });
  const metadata = await client.getMetadata(ratingKey);
  if (!metadata.success || metadata.data.type !== "show") throw new Response("Series unavailable.", { status: 404 });
  const episode = await getSeriesPlayback(client, ratingKey);
  return redirect(episode?.ratingKey ? `/app/watch/${encodeURIComponent(episode.ratingKey)}` : `/app/media/show/${ratingKey}`, {
    headers: { "Cache-Control": "private, no-store" },
  });
}
