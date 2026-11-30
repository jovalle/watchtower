import { json, type LoaderFunctionArgs } from "@remix-run/node";
import { Link, useLoaderData } from "@remix-run/react";
import { Container } from "~/components/layout";
import WatchNavigation from "~/components/library/WatchNavigation";
import { MediaRow } from "~/components/media";
import { ProxiedImage } from "~/components/ui";
import { requireServerToken } from "~/lib/auth/session.server";
import { PlexClient } from "~/lib/plex/client.server";
import { buildPosterUrl } from "~/lib/plex/images";
import { env } from "~/lib/env.server";

export const meta = () => [{ title: "New in Library | Watchtower" }];
export async function loader({ request }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const client = new PlexClient({ serverUrl: env.PLEX_SERVER_URL, token, clientId: env.PLEX_CLIENT_ID });
  const result = await client.getRecentlyAdded(undefined, 100);
  const items = result.success ? result.data.filter((item) => ["movie", "show", "episode"].includes(item.type)) : [];
  return json({
    items: items.map((item) => ({
      ratingKey: item.ratingKey,
      type: item.type,
      title: item.type === "episode" ? `${item.grandparentTitle} (S${item.parentIndex} E${item.index})` : item.title,
      poster: buildPosterUrl(item.type === "episode" ? (item.grandparentThumb || item.thumb) : item.thumb),
      score: item.audienceRating ?? 0,
    })),
    error: result.success ? null : "Couldn't load recently added titles. Try refreshing this page.",
  });
}
export default function RecentLibrary() {
  const { items, error } = useLoaderData<typeof loader>();
  const ranked = [...items].filter((item) => item.score > 0).sort((a, b) => b.score - a.score).slice(0, 10);
  return (
    <>
      <WatchNavigation />
      <Container size="wide" className="pb-16 pt-6">
        {error && <p role="alert" className="text-red-400">{error}</p>}
        {!error && !items.length && <p className="text-foreground-secondary">No recently added titles yet.</p>}
        {[{ title: "Recently Added", entries: items }, { title: "Highest Rated Recent Additions", entries: ranked }].map(({ title, entries }) => (
          <MediaRow
            key={title}
            title={title}
            items={entries}
            getKey={(item) => item.ratingKey}
            renderItem={(item) => (
              <Link
                to={`/app/media/${item.type}/${item.ratingKey}`}
                className="group block w-36 rounded-lg focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary sm:w-44"
              >
                <div className="relative aspect-[2/3] w-full overflow-hidden rounded-lg bg-background-elevated shadow-lg ring-1 ring-white/10 transition-all duration-300 ease-out group-hover:-translate-y-1 group-hover:scale-[1.02] group-hover:shadow-xl group-hover:ring-2 group-hover:ring-white/30">
                  <ProxiedImage
                    src={item.poster}
                    alt={item.title}
                    className="h-full w-full"
                    loading="lazy"
                  />
                </div>
                <p className="mt-2 truncate text-sm font-medium text-foreground-primary transition-colors group-hover:text-accent-primary">
                  {item.title}
                </p>
              </Link>
            )}
          />
        ))}
      </Container>
    </>
  );
}
