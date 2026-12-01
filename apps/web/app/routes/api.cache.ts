/**
 * API endpoint for cache management (server owner only).
 * GET /api/cache - Artwork disk cache stats and warmer status
 * POST /api/cache - Control artwork warmer (warm, stop) or prune disk cache
 * DELETE /api/cache?scope=plex|images|all - Clear Plex JSON cache, artwork cache, or both
 */

import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { json } from "@remix-run/node";
import * as fs from "node:fs/promises";
import * as path from "node:path";
import { requireServerToken, isServerOwner } from "~/lib/auth/session.server";
import {
  clearCache,
  getDiskCacheStats,
  pruneImageCache,
} from "~/lib/cache/image-cache.server";
import {
  getArtworkWarmStatus,
  startArtworkWarm,
  stopArtworkWarm,
} from "~/lib/cache/warmer.server";
import { env } from "~/lib/env.server";

type CacheScope = "plex" | "images" | "all";

async function requireOwner(request: Request): Promise<Response | null> {
  await requireServerToken(request);

  const isOwner = await isServerOwner(request);
  if (!isOwner) {
    return json(
      { error: "Only the server owner can manage the cache" },
      { status: 403 }
    );
  }

  return null;
}

/**
 * Clear all cached Plex JSON files.
 */
async function clearPlexJsonCaches(): Promise<{ cleared: number; errors: string[] }> {
  const cacheDir = path.join(env.DATA_PATH, "plex");
  const errors: string[] = [];
  let cleared = 0;

  try {
    const files = await fs.readdir(cacheDir);

    for (const file of files) {
      if (file.endsWith(".json")) {
        try {
          await fs.unlink(path.join(cacheDir, file));
          cleared++;
        } catch (err) {
          errors.push(
            `Failed to delete ${file}: ${err instanceof Error ? err.message : "Unknown error"}`
          );
        }
      }
    }
  } catch (err) {
    // Cache directory might not exist
    if ((err as NodeJS.ErrnoException).code !== "ENOENT") {
      errors.push(
        `Failed to read cache directory: ${err instanceof Error ? err.message : "Unknown error"}`
      );
    }
  }

  return { cleared, errors };
}

async function handlePost(request: Request) {
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return json({ error: "Invalid JSON body" }, { status: 400 });
  }

  if (!body || typeof body !== "object" || Array.isArray(body)) {
    return json({ error: "Invalid request body" }, { status: 400 });
  }

  const payload = body as Record<string, unknown>;

  switch (payload.action) {
    case "warm": {
      if (
        payload.includeEpisodes !== undefined &&
        typeof payload.includeEpisodes !== "boolean"
      ) {
        return json(
          { error: "includeEpisodes must be a boolean" },
          { status: 400 }
        );
      }

      const { status } =
        payload.includeEpisodes === undefined
          ? startArtworkWarm()
          : startArtworkWarm({ includeEpisodes: payload.includeEpisodes });

      return json({ ok: true, warmer: status });
    }

    case "stop": {
      const warmer = stopArtworkWarm();
      return json({ ok: true, warmer });
    }

    case "prune": {
      const pruned = await pruneImageCache();
      const warmer = getArtworkWarmStatus();
      return json({ ok: true, warmer, pruned });
    }

    default:
      return json({ error: "Unknown cache action" }, { status: 400 });
  }
}

async function handleDelete(request: Request) {
  const scopeParam = new URL(request.url).searchParams.get("scope") ?? "plex";
  if (scopeParam !== "plex" && scopeParam !== "images" && scopeParam !== "all") {
    return json({ error: "Invalid cache scope" }, { status: 400 });
  }
  const scope: CacheScope = scopeParam;

  if ((scope === "images" || scope === "all") && getArtworkWarmStatus().running) {
    return json(
      { error: "Stop artwork warming before clearing the artwork cache." },
      { status: 409 }
    );
  }

  if (scope === "images") {
    await clearCache();
    console.log("[Cache API] Cleared artwork disk cache");
    return json({ success: true, scope: "images" });
  }

  const [result] = await Promise.all([
    clearPlexJsonCaches(),
    scope === "all" ? clearCache() : Promise.resolve(),
  ]);

  if (result.errors.length > 0) {
    console.error("[Cache API] Errors during cache clear:", result.errors);
  }

  console.log(`[Cache API] Cleared ${result.cleared} cache files (scope=${scope})`);

  return json({
    success: true,
    ...(scope === "all" ? { scope: "all" } : {}),
    cleared: result.cleared,
    errors: result.errors.length > 0 ? result.errors : undefined,
  });
}

export async function loader({ request }: LoaderFunctionArgs) {
  const denied = await requireOwner(request);
  if (denied) return denied;

  const [images, warmer] = await Promise.all([
    getDiskCacheStats(),
    Promise.resolve(getArtworkWarmStatus()),
  ]);

  return json({ images, warmer });
}

export async function action({ request }: ActionFunctionArgs) {
  const denied = await requireOwner(request);
  if (denied) return denied;

  if (request.method === "POST") {
    return handlePost(request);
  }

  if (request.method === "DELETE") {
    return handleDelete(request);
  }

  return json({ error: "Method not allowed" }, { status: 405 });
}
