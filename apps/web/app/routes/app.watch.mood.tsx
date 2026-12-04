import { json, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from "@remix-run/node";
import { Form, Link, useLoaderData, useNavigation } from "@remix-run/react";
import { Play, Shuffle, X } from "lucide-react";
import { Container } from "~/components/layout";
import WatchNavigation from "~/components/library/WatchNavigation";
import { Button, buttonStyles, ProxiedImage } from "~/components/ui";
import { requireServerToken } from "~/lib/auth/session.server";
import { env } from "~/lib/env.server";
import { MOODS, MOOD_PATH, moodHref } from "~/lib/mood";
import { loadMood } from "~/lib/mood.server";
import { PlexClient } from "~/lib/plex/client.server";

const privateHeaders = { "Cache-Control": "private, no-store" };

export const headers: HeadersFunction = () => privateHeaders;

export const meta: MetaFunction = () => [{ title: "Pick by Mood | Watchtower" }];

export async function loader({ request }: LoaderFunctionArgs) {
  const token = await requireServerToken(request);
  const client = new PlexClient({ serverUrl: env.PLEX_SERVER_URL, clientId: env.PLEX_CLIENT_ID, token });
  const data = await loadMood(client, token, new URL(request.url).searchParams);
  return json(data, {
    status: data.error ? 503 : 200,
    headers: privateHeaders,
  });
}

const selectClass = "min-h-11 rounded-md border border-border-emphasis bg-background-elevated px-3 text-sm focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary";

export default function MoodPage() {
  const { filters, matches, picking, suggestion, error } = useLoaderData<typeof loader>();
  const navigation = useNavigation();
  const busy = navigation.location?.pathname === MOOD_PATH;
  const shuffleHref = moodHref({ ...filters, pick: true, after: suggestion?.ratingKey });

  return (
    <>
      <WatchNavigation />
      <Container size="wide" className="space-y-6 pb-16 pt-6">
        <header className="space-y-3">
          <h2 className="text-2xl font-semibold">Pick by Mood</h2>
          <nav aria-label="Moods" className="flex flex-wrap gap-2">
            {Object.entries(MOODS).map(([id, mood]) => (
              <Link key={id}
                to={moodHref({ ...filters, mood: id as typeof filters.mood })}
                preventScrollReset
                aria-current={id === filters.mood ? "true" : undefined}
                className={buttonStyles({ variant: id === filters.mood ? "primary" : "secondary", size: "sm" })}
              >
                {mood.label}
              </Link>
            ))}
          </nav>
          <p className="text-sm text-foreground-secondary">{MOODS[filters.mood].description}</p>
        </header>

        <Form key={moodHref(filters)} method="get" action={MOOD_PATH} preventScrollReset
          className="flex flex-wrap items-end gap-x-3 gap-y-2 border-b border-border-subtle pb-5"
        >
          <input type="hidden" name="mood" value={filters.mood} />
          {filters.genre && <input type="hidden" name="genre" value={filters.genre} />}
          {filters.year && <input type="hidden" name="year" value={filters.year} />}
          <label className="grid gap-1 text-sm text-foreground-secondary">
            Library
            <select className={selectClass} name="type" defaultValue={filters.type}>
              <option value="all">Movies and Series</option>
              <option value="movie">Movies</option>
              <option value="show">Series</option>
            </select>
          </label>
          <label className="grid gap-1 text-sm text-foreground-secondary">
            Watch State
            <select className={selectClass} name="filter" defaultValue={filters.filter}>
              <option value="all">All</option>
              <option value="unwatched">Unwatched</option>
              <option value="inProgress">In Progress</option>
            </select>
          </label>
          <Button type="submit" size="sm" variant="secondary" disabled={busy}>Apply Filters</Button>
          {(filters.genre || filters.year) && (
            <Link to={moodHref({ ...filters, genre: undefined, year: undefined })}
              preventScrollReset
              className={buttonStyles({ variant: "ghost", size: "sm", className: "max-w-full gap-2" })}
              aria-label={`Remove ${[filters.genre, filters.year].filter(Boolean).join(", ")} Filters`}
            >
              <span className="break-all">{[filters.genre, filters.year].filter(Boolean).join(", ")}</span>
              <X size={16} aria-hidden="true" className="shrink-0" />
            </Link>
          )}
        </Form>

        <div role="status" className="sr-only">
          {busy ? "Looking for Matches…" : suggestion ? `Suggested title: ${suggestion.title}` : ""}
        </div>

        {error ? (
          <div className="space-y-3">
            <p role="alert" className="text-red-400">{error}</p>
            <Link className={buttonStyles({ variant: "secondary", size: "sm" })}
              to={moodHref({ ...filters, pick: picking })} preventScrollReset>Try Again</Link>
          </div>
        ) : matches.length === 0 ? (
          <div className="space-y-2 py-5">
            <h3 className="text-xl font-semibold">No Matches for This Mood</h3>
            <p className="text-foreground-secondary">Choose another mood or change your filters to find more titles.</p>
          </div>
        ) : (
          <>
            {suggestion && (
              <article aria-labelledby="mood-suggestion-title" className="grid overflow-hidden rounded-lg bg-background-secondary md:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)]">
                <div className="relative aspect-video overflow-hidden bg-background-elevated md:aspect-auto md:min-h-64">
                  <ProxiedImage src={suggestion.backdropUrl} alt="" loading="eager" />
                </div>
                <div className="min-w-0 space-y-3 p-5 [overflow-wrap:anywhere] sm:p-6">
                  <h3 id="mood-suggestion-title" className="text-2xl font-semibold sm:text-3xl">{suggestion.title}</h3>
                  <p className="text-sm text-foreground-secondary">
                    {[suggestion.type === "show" ? "Series" : "Movie", suggestion.year].filter(Boolean).join(", ")}
                  </p>
                  {suggestion.summary && <p className="max-w-prose text-sm leading-relaxed text-foreground-secondary">{suggestion.summary}</p>}
                  <div className="flex flex-wrap gap-2 pt-2">
                    {suggestion.playHref && (
                      <Link className={buttonStyles({ size: "sm", className: "gap-2" })} to={suggestion.playHref}>
                        <Play size={16} fill="currentColor" aria-hidden="true" />{suggestion.playLabel}
                      </Link>
                    )}
                    <Link className={buttonStyles({ variant: "secondary", size: "sm" })} to={suggestion.detailsHref}>Details</Link>
                    <Link className={buttonStyles({ variant: "secondary", size: "sm", className: "gap-2" })} to={shuffleHref} preventScrollReset>
                      <Shuffle size={16} aria-hidden="true" />Shuffle Again
                    </Link>
                  </div>
                  {!suggestion.playHref && <p className="text-sm text-foreground-secondary">Open Details to choose an episode.</p>}
                </div>
              </article>
            )}

            <section aria-labelledby="mood-matches-title" className="space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h3 id="mood-matches-title" className="text-xl font-semibold">Shortlist</h3>
                {!suggestion && (
                  <Link to={shuffleHref} preventScrollReset className={buttonStyles({ className: "gap-2" })}>
                    <Shuffle size={18} aria-hidden="true" />Shuffle
                  </Link>
                )}
              </div>
              <ul className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6">
                {matches.map((item) => (
                  <li key={item.ratingKey} className="min-w-0">
                    <Link to={item.detailsHref}
                      className="block rounded-md focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary"
                    >
                      <div className="relative aspect-[2/3] overflow-hidden rounded-md bg-background-elevated">
                        <ProxiedImage src={item.posterUrl} alt="" />
                      </div>
                      <span className="mt-2 line-clamp-2 text-sm font-semibold [overflow-wrap:anywhere]">{item.title}</span>
                      {item.year && <span className="text-sm text-foreground-muted">{item.year}</span>}
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          </>
        )}
      </Container>
    </>
  );
}
