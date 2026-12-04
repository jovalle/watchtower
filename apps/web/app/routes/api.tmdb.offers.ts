import { json, type LoaderFunctionArgs } from "@remix-run/node";
import { requireServerToken } from "~/lib/auth/session.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";
import { getRegionalOffers } from "~/lib/tmdb/offers.server";

export async function loader({ request }: LoaderFunctionArgs) {
  await requireServerToken(request);
  const params = new URL(request.url).searchParams;
  const type = params.get("type");
  const rawId = params.get("id") ?? "";
  const id = /^\d+$/.test(rawId) ? Number(rawId) : NaN;
  const region = (params.get("region") ?? "US").toUpperCase();
  if ((type !== "movie" && type !== "show") || !Number.isSafeInteger(id) || id < 1 || !/^[A-Z]{2}$/.test(region)) {
    return json({ region, availability: null }, { status: 400 });
  }
  const tmdb = createTMDBClient();
  return json({ region, availability: tmdb ? await getRegionalOffers(tmdb, type, id, region) : null });
}
