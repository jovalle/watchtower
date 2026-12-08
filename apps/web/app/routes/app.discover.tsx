import { json, type LoaderFunctionArgs } from "@remix-run/node";
import { Link, useLoaderData } from "@remix-run/react";
import { Container, PageHeader } from "~/components/layout";
import { MediaRow } from "~/components/media/MediaRow";
import { SeerrError } from "~/components/seerr/SeerrPage";
import { getUserSettings } from "~/lib/settings/storage.server";
import { redirect } from "@remix-run/node";
import { requireUser } from "~/lib/auth/user.server";
import { seerrForUser, type SeerrTitle } from "~/lib/integrations/seerr.server";
import { buildProxiedExternalImageUrl } from "~/lib/plex/images";
import { boxOfficeEnabled } from "~/lib/boxoffice/chart.server";

export const meta = () => [{ title: "Discover | Watchtower" }];
const feeds = [
  ["Trending", "trending"],
  ["Popular Movies", "movies"],
  ["Popular Series", "tv"],
  ["Upcoming Movies", "movies/upcoming"],
  ["Upcoming Series", "tv/upcoming"],
] as const;
const statuses: Record<number, string> = {
  2: "Requested",
  3: "Processing",
  4: "Partially available",
  5: "Available",
  6: "Blocked",
};

export async function loader({ request }: LoaderFunctionArgs) {
  const user = await requireUser(request);
  if ((await getUserSettings(user.id))?.preferences.discoveryDisabled) throw redirect("/app/watch");
  const showBoxOffice = boxOfficeEnabled();
  try {
    const { client, userId } = await seerrForUser(user.id);
    const rows = await Promise.all(
      feeds.map(async ([title, feed]) => {
        try {
          const data = await client.discover(feed, userId);
          return {
            title,
            items: data.results.filter(
              (item) => item.mediaType === "movie" || item.mediaType === "tv"
            ),
            error: null as string | null,
          };
        } catch {
          return {
            title,
            items: [] as SeerrTitle[],
            error: `Couldn't load ${title.toLowerCase()}.`,
          };
        }
      })
    );
    return json({ rows, showBoxOffice, error: null as string | null });
  } catch (error) {
    return json({
      rows: [],
      showBoxOffice,
      error: error instanceof Error ? error.message : "Couldn't load Discover.",
    });
  }
}

export default function DiscoverPage() {
  const { rows, showBoxOffice, error } = useLoaderData<typeof loader>();
  return (
    <Container size="wide" className="pb-16 pt-8">
      <PageHeader title="Discover" description="Find your next watch. Request something new."
        actions={<>
          <Link to="/app/discover/releases" className="inline-flex min-h-11 items-center text-accent-primary">Releases</Link>
          {showBoxOffice && <Link to="/app/discover/boxoffice" className="inline-flex min-h-11 items-center text-accent-primary">Weekend Box Office</Link>}
          <Link to="/app/search" className="inline-flex min-h-11 items-center text-accent-primary">Search Movies and Series</Link>
        </>} />
      <div className="space-y-10">
      {error && <SeerrError error={error} />}
      {rows.map((row) => (
        <section key={row.title}>
          {(row.error || !row.items.length) && <h2 className="mb-4 text-2xl font-semibold">{row.title}</h2>}
          {row.error ? (
            <SeerrError error={row.error} />
          ) : row.items.length ? (
            <MediaRow title={row.title}>
              {row.items.map((item) => {
                const title = item.title || item.name || "Untitled";
                const year = (
                  item.releaseDate ||
                  item.firstAirDate ||
                  ""
                ).slice(0, 4);
                const posterUrl = buildProxiedExternalImageUrl(
                  item.posterPath
                    ? `https://image.tmdb.org/t/p/w342${item.posterPath}`
                    : null
                );
                return (
                  <Link
                    key={`${item.mediaType}-${item.id}`}
                    to={`/app/media/${item.mediaType === "tv" ? "show" : "movie"}/tmdb-${item.id}`}
                    className="group block w-36 shrink-0 rounded-md text-left focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary sm:w-44"
                  >
                    <div className="relative aspect-[2/3] overflow-hidden rounded-lg bg-background-elevated shadow-lg ring-1 ring-white/10 transition-all duration-300 ease-out group-hover:-translate-y-1 group-hover:scale-[1.02] group-hover:shadow-xl group-hover:ring-2 group-hover:ring-white/30">
                      {posterUrl ? (
                        <img
                          src={posterUrl}
                          alt=""
                          loading="lazy"
                          className="h-full w-full object-cover"
                        />
                      ) : (
                        <span className="flex h-full items-center justify-center p-4 text-center text-sm text-foreground-secondary">
                          {title}
                        </span>
                      )}
                      {item.mediaInfo && statuses[item.mediaInfo.status] && (
                        <span className="absolute inset-x-0 bottom-0 bg-black/85 px-2 py-1.5 text-center text-xs font-medium text-white">
                          {statuses[item.mediaInfo.status]}
                        </span>
                      )}
                    </div>
                    <h3 className="mt-3 truncate text-sm font-medium leading-5 transition-colors group-hover:text-accent-primary">
                      {title}
                    </h3>
                    <p className="mt-1 flex min-h-[1.25rem] items-center gap-2 truncate text-xs leading-5 text-foreground-secondary">
                      {year && <span>{year}</span>}
                      <span>{item.mediaType === "tv" ? "Series" : "Movie"}</span>
                    </p>
                  </Link>
                );
              })}
            </MediaRow>
          ) : (
            <p className="text-foreground-secondary">
              No titles in {row.title.toLowerCase()} yet.
            </p>
          )}
        </section>
      ))}

      </div>
    </Container>
  );
}
