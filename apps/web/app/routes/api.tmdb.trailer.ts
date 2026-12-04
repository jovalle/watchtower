import { json, type LoaderFunctionArgs } from "@remix-run/node";
import { requireServerToken } from "~/lib/auth/session.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";

export async function loader({ request }: LoaderFunctionArgs) {
  await requireServerToken(request);
  const params = new URL(request.url).searchParams;
  const type = params.get("type");
  const rawId = params.get("id") ?? "";
  const id = /^\d+$/.test(rawId) ? Number(rawId) : NaN;
  if ((type !== "movie" && type !== "show") || !Number.isSafeInteger(id) || id < 1) {
    return json({ id: null, type: null, trailer: null }, { status: 400 });
  }
  const trailer = await createTMDBClient()?.getTrailerKey(type, id, true);
  return json({ id, type, trailer: trailer && /^[\w-]{11}$/.test(trailer) ? trailer : null });
}
