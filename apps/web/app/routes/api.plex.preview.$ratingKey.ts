import type { LoaderFunctionArgs } from "@remix-run/node";
import { requireServerToken } from "~/lib/auth/session.server";
import { env } from "~/lib/env.server";
import { PlexClient } from "~/lib/plex/client.server";

const imageTypes = new Set(["image/jpeg", "image/png", "image/webp"]);
const missingFrame = () => new Response(null, { status: 404, headers: { "Cache-Control": "private, max-age=15", Vary: "Cookie" } });

function integer(raw: string | null | undefined): number | null {
  if (!raw || !/^\d+$/.test(raw)) return null;
  const value = Number(raw);
  return Number.isSafeInteger(value) ? value : null;
}

export async function loader({ request, params }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const query = new URL(request.url).searchParams;
  const partId = integer(query.get("part"));
  const time = integer(query.get("time"));
  if (!integer(params.ratingKey) || !partId || time === null) return new Response(null, { status: 400 });

  const plex = new PlexClient({ serverUrl: env.PLEX_SERVER_URL, clientId: env.PLEX_CLIENT_ID, token });
  const metadata = await plex.getMetadata(params.ratingKey!);
  if (!metadata.success) return missingFrame();
  const part = metadata.data.Media?.flatMap(({ Part }) => Part ?? []).find(({ id }) => id === partId);
  if (!part || (part.duration && time > part.duration)) return missingFrame();
  const offset = Math.floor(time / 5000) * 5000;
  try {
    const upstream = new URL(`/library/parts/${partId}/indexes/sd/${offset}`, env.PLEX_SERVER_URL);
    const response = await fetch(upstream, {
      headers: { "X-Plex-Token": token, "X-Plex-Client-Identifier": env.PLEX_CLIENT_ID },
      redirect: "error",
      signal: AbortSignal.any([request.signal, AbortSignal.timeout(4500)]),
    });
    const type = response.headers.get("content-type")?.split(";")[0];
    if (!response.ok || !type || !imageTypes.has(type) || !response.body) {
      await response.body?.cancel();
      return missingFrame();
    }
    return new Response(response.body, {
      headers: { "Content-Type": type, "Cache-Control": "private, max-age=300", Vary: "Cookie", "X-Content-Type-Options": "nosniff" },
    });
  } catch {
    return missingFrame();
  }
}
