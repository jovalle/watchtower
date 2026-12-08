/**
 * Lists page - Shows user's playlists and library collections.
 * GET /app/lists
 */

import { useState } from "react";
import type { LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json, redirect } from "@remix-run/node";
import { useLoaderData, Link } from "@remix-run/react";
import { ListVideo, FolderOpen, Film, Tv } from "lucide-react";
import { Container } from "~/components/layout";
import { Typography } from "~/components/ui";
import { requireServerToken } from "~/lib/auth/session.server";
import { PlexClient } from "~/lib/plex/client.server";
import { env } from "~/lib/env.server";
import type { PlexPlaylist } from "~/lib/plex/types";

export const meta: MetaFunction = () => {
  return [
    { title: "Lists | Watchtower" },
    { name: "description", content: "Your playlists and collections" },
  ];
};

interface ListCardData {
  ratingKey: string;
  title: string;
  itemCount: number;
  thumb: string | null;
  type: "playlist" | "collection";
  subtype?: "movie" | "show";
}

interface LoaderData {
  errors: string[];
  playlists: ListCardData[];
  collections: ListCardData[];
}

function buildImageUrl(
  path: string | undefined | null,
  width: number = 300,
  height: number = 450
): string | null {
  if (!path) return null;
  return `/api/plex/image?path=${encodeURIComponent(
    path
  )}&width=${width}&height=${height}`;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const url = new URL(request.url);
  if (url.pathname === "/app/lists") throw redirect(`/app/stuff/lists${url.search}`);

  const client = new PlexClient({
    serverUrl: env.PLEX_SERVER_URL,
    token,
    clientId: env.PLEX_CLIENT_ID,
  });

  // Fetch playlists
  const errors: string[] = [];
  const playlistsResult = await client.getPlaylists();
  if (!playlistsResult.success) errors.push("Could not load your playlists.");
  const playlists: ListCardData[] = playlistsResult.success
    ? playlistsResult.data.map((p: PlexPlaylist) => ({
        ratingKey: p.ratingKey,
        title: p.title,
        itemCount: p.leafCount,
        thumb: buildImageUrl(p.composite, 300, 300),
        type: "playlist" as const,
      }))
    : [];

  // Fetch collections from all video libraries
  const librariesResult = await client.getLibraries();
  const collections: ListCardData[] = [];
  if (!librariesResult.success) errors.push("Could not load your collections.");

  if (librariesResult.success) {
    for (const library of librariesResult.data) {
      if (library.type === "movie" || library.type === "show") {
        const collectionsResult = await client.getCollections(library.key);
        if (!collectionsResult.success) errors.push(`Could not load collections from ${library.title}.`);
        if (collectionsResult.success) {
          for (const c of collectionsResult.data) {
            collections.push({
              ratingKey: c.ratingKey,
              title: c.title,
              itemCount: c.childCount,
              thumb: buildImageUrl(c.thumb, 300, 450),
              type: "collection",
              subtype: c.subtype,
            });
          }
        }
      }
    }
  }

  return json<LoaderData>({
    playlists,
    collections,
    errors,
  });
}

function ListCard({ item }: { item: ListCardData }) {
  const [imageFailed, setImageFailed] = useState(false);
  const typeLabel = item.type === "playlist" ? "Playlist" : "Collection";

  return (
    <Link
      to={`/app/lists/${item.type}/${item.ratingKey}`}
      className="group relative"
    >
      {/* Card with aspect ratio */}
      <div className="relative aspect-square overflow-hidden rounded-lg bg-background-elevated shadow-lg ring-1 ring-white/10 transition-all duration-300 ease-out group-hover:-translate-y-1 group-hover:scale-[1.02] group-hover:shadow-xl group-hover:ring-2 group-hover:ring-white/30">
        {/* Thumbnail or placeholder */}
        {item.thumb && !imageFailed ? (
          <img
            src={item.thumb}
            alt={item.title}
            onError={() => setImageFailed(true)}
            className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
            loading="lazy"
          />
        ) : (
          <div className="flex h-full items-center justify-center bg-gradient-to-br from-background-elevated via-background-secondary to-background-primary">
            <div className="flex h-16 w-16 items-center justify-center rounded-2xl bg-white/5 ring-1 ring-white/10">
              {item.type === "playlist" ? (
                <ListVideo aria-hidden="true" className="h-8 w-8 text-accent-primary/80" />
              ) : item.subtype === "movie" ? (
                <Film aria-hidden="true" className="h-8 w-8 text-accent-primary/80" />
              ) : (
                <Tv aria-hidden="true" className="h-8 w-8 text-accent-primary/80" />
              )}
            </div>
          </div>
        )}

        {/* Gradient overlay */}
        <div className="absolute inset-0 bg-gradient-to-t from-black/80 via-black/20 to-transparent" />

        {/* Title and count */}
        <div className="absolute inset-x-0 bottom-0 p-3">
          <h3 className="line-clamp-2 text-sm font-semibold text-white drop-shadow-lg">
            {item.title}
          </h3>
          <span className="text-xs text-white/75">
            {item.itemCount} {item.itemCount === 1 ? "item" : "items"}
          </span>
        </div>

        {/* Type badge */}
        <div className="absolute right-2 top-2">
          <span className="rounded bg-black/75 px-1.5 py-0.5 text-xs font-medium text-white/90">
            {typeLabel}
          </span>
        </div>
      </div>
    </Link>
  );
}

export default function ListsPage() {
  const { playlists, collections, errors = [] } = useLoaderData<typeof loader>();
  const totalItems = playlists.length + collections.length;

  return (
    <Container size="wide" className="pb-16 pt-6">
      <h2 className="mb-8 flex min-h-11 items-center text-xl font-semibold">Lists</h2>

      {errors.map((message) => <p key={message} role="alert" className="mb-4 text-foreground-secondary">{message}</p>)}
      {totalItems === 0 && !errors.length ? (
        <div className="flex flex-col items-center justify-center py-20 text-center">
          <FolderOpen className="mb-4 h-16 w-16 text-foreground-muted" />
          <Typography variant="subtitle" className="mb-2">
            No lists found
          </Typography>
          <Typography
            variant="body"
            className="max-w-md text-foreground-secondary"
          >
            Create playlists or collections in Plex to organize your media.
            They&apos;ll appear here for easy access.
          </Typography>
        </div>
      ) : (
        <>
          {/* Playlists Section */}
          {playlists.length > 0 && (
            <div className="mb-10">
              <div className="mb-4 flex items-center gap-2">
                <ListVideo className="h-5 w-5 text-foreground-secondary" />
                <Typography variant="subtitle">Your Playlists</Typography>
                <span className="text-sm text-foreground-muted">
                  ({playlists.length})
                </span>
              </div>
              <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6">
                {playlists.map((playlist) => (
                  <ListCard key={playlist.ratingKey} item={playlist} />
                ))}
              </div>
            </div>
          )}

          {/* Collections Section */}
          {collections.length > 0 && (
            <div>
              <div className="mb-4 flex items-center gap-2">
                <FolderOpen className="h-5 w-5 text-foreground-secondary" />
                <Typography variant="subtitle">Collections</Typography>
                <span className="text-sm text-foreground-muted">
                  ({collections.length})
                </span>
              </div>
              <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6">
                {collections.map((collection) => (
                  <ListCard key={collection.ratingKey} item={collection} />
                ))}
              </div>
            </div>
          )}
        </>
      )}
    </Container>
  );
}
