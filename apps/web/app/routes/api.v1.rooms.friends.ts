import type { LoaderFunctionArgs } from "@remix-run/node";
import { getServerConfig } from "~/lib/config/server-config.server";
import { imageUrl } from "~/lib/native/catalog.server";
import { buildPlexImageUrl } from "~/lib/plex/images";
import { getAvatarSrc } from "~/lib/profile";
import { authenticateRoomRequest, requireMethod, roomJson } from "~/lib/rooms/http.server";
import { getUserSettings } from "~/lib/settings/storage.server";

export type RoomFriend = {
  userId: string;
  title: string;
  thumbUrl: string | null;
};

interface PlexAccountEntry {
  id?: number | string;
  name?: string;
  thumb?: string;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const methodError = requireMethod(request, "GET");
  if (methodError) return methodError;
  const auth = await authenticateRoomRequest(request);
  if (!auth.ok) return auth.response;

  const friends = new Map<string, RoomFriend>();
  const config = getServerConfig();
  if (config?.serverUrl && config.token) {
    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 4000);
      try {
        const res = await fetch(`${config.serverUrl.replace(/\/$/, "")}/accounts`, {
          headers: {
            Accept: "application/json",
            "X-Plex-Token": config.token,
          },
          signal: controller.signal,
        });
        if (res.ok) {
          const json = (await res.json()) as {
            MediaContainer?: { Account?: PlexAccountEntry[] };
          };
          const accounts = json?.MediaContainer?.Account ?? [];
          for (const acct of accounts) {
            const id = acct.id != null ? String(acct.id) : "";
            const name = acct.name?.trim() || "";
            if (
              !id ||
              !name ||
              id === "0" ||
              id === auth.principal.userId ||
              name.toLowerCase() === auth.principal.displayName.toLowerCase()
            ) continue;
            const numericId = Number(id);
            const settings = Number.isInteger(numericId)
              ? await getUserSettings(numericId).catch(() => null)
              : null;
            const customThumb = getAvatarSrc(settings?.profile?.avatarId);
            friends.set(id, {
              userId: id,
              title: settings?.profile?.nickname || name,
              thumbUrl:
                customThumb ??
                (acct.thumb
                  ? auth.principal.kind === "native"
                    ? imageUrl(acct.thumb, 128, 128)
                    : buildPlexImageUrl(acct.thumb, { width: 128, height: 128 })
                  : null),
            });
          }
        }
      } finally {
        clearTimeout(timer);
      }
    } catch {
      // Non-fatal: return whatever users were discovered.
    }
  }

  return roomJson({
    status: 200,
    body: { items: [...friends.values()].sort((a, b) => a.title.localeCompare(b.title)) },
  }, auth.setCookie);
}
