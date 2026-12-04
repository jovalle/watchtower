import { createTMDBClient } from "~/lib/tmdb/client.server";
import { claimSeriesMonitoring, finishSeriesMonitoring, type FulfillmentScope, type RequestActor } from "./store.server";

interface Season { season_number: number; episode_count: number }

async function announcedSeasons(tmdbId: number): Promise<Season[] | null> {
  const result = await createTMDBClient()?.getRequestTitle("tv", tmdbId);
  return result?.success && result.data.id === tmdbId && Array.isArray(result.data.seasons) ? result.data.seasons : null;
}

export async function monitorNextSeries(
  actor: RequestActor, scopes: Array<FulfillmentScope & { monitor?: boolean }>,
  lookup = announcedSeasons, now = Date.now(),
) {
  const variants = scopes.filter(({ type, monitor }) => type === "tv" && monitor === true).map(({ is4k }) => is4k);
  if (!variants.length) return false;
  const claim = claimSeriesMonitoring(actor, variants, now);
  if (!claim) return false;
  const catalog = await lookup(claim.tmdbId).catch(() => null);
  if (catalog) {
    const seasons = [...new Set(catalog.flatMap(({ season_number, episode_count }) => (
      Number.isSafeInteger(season_number) && season_number > 0 && Number.isSafeInteger(episode_count) && episode_count > 0 ? [season_number] : []
    )))].sort((a, b) => a - b);
    finishSeriesMonitoring(actor, claim, seasons);
  }
  return true;
}
