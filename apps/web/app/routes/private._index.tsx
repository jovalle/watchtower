/**
 * Vote Dashboard — /vote
 *
 * Lists all showings the user can see in a movie-theater marquee style.
 * Movie posters scroll horizontally in a carousel.
 */

import type { LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json } from "@remix-run/node";
import {
  Link,
  useLoaderData,
  useFetcher,
  useRevalidator,
 useOutletContext } from "@remix-run/react";
import { useEffect } from "react";
import { PosterCarousel } from "~/components/vote/carousel";
import { getPlexToken, getSession } from "~/lib/auth/session.server";
import { getPlexUser } from "~/lib/auth/plex.server";
import { listShowings, getGuestShowings } from "~/lib/vote/storage.server";
import type { ShowingSummary , ShowingStatus } from "~/lib/vote/types";
import {
  SHOWING_STATUS_LABELS,
  SHOWING_STATUS_COLORS,
  SHOWING_STATUS_SORT_ORDER,
} from "~/lib/vote/types";
import { buttonStyles } from "~/components/ui";
import type { VoteContext } from "~/routes/private";

export const meta: MetaFunction = () => {
  return [
    { title: "Private Cinema - Watchtower" },
    { name: "description", content: "Your Private Cinema dashboard" },
  ];
};

function relativeTime(ts: number): string {
  const seconds = Math.floor((Date.now() - ts) / 1000);
  if (seconds < 60) return "just now";
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes}m ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours}h ago`;
  const days = Math.floor(hours / 24);
  if (days < 30) return `${days}d ago`;
  const months = Math.floor(days / 30);
  if (months < 12) return `${months}mo ago`;
  return `${Math.floor(months / 12)}y ago`;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const allShowings = await listShowings();
  const url = new URL(request.url);
  const guestNameParam = url.searchParams.get("guest");

  const token = await getPlexToken(request);
  let userId: number | null = null;
  let isOwner = false;

  if (token) {
    const user = await getPlexUser(token);
    if (user) userId = user.id;
    const session = await getSession(request);
    isOwner = session.get("isOwner") === true;
  }

  let showings: ShowingSummary[];
  if (isOwner) {
    showings = allShowings;
  } else if (userId) {
    showings = allShowings.filter((s) => s.createdBy.plexUserId === userId);
  } else if (guestNameParam) {
    showings = await getGuestShowings(guestNameParam);
  } else {
    showings = [];
  }

  return json({ showings, isAuthenticated: !!userId, isOwner });
}

export default function VoteDashboard() {
  const { showings: serverShowings, isAuthenticated } =
    useLoaderData<typeof loader>();
  const { guestName } = useOutletContext<VoteContext>();
  const guestFetcher = useFetcher<{ showings: ShowingSummary[] }>();
  const revalidator = useRevalidator();

  // Poll for live updates every 5 seconds
  useEffect(() => {
    const interval = setInterval(() => {
      if (revalidator.state === "idle") {
        revalidator.revalidate();
      }
    }, 5000);
    return () => clearInterval(interval);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!isAuthenticated && guestName) {
      guestFetcher.load(
        `/private?index&guest=${encodeURIComponent(guestName)}`,
      );
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isAuthenticated, guestName]);

  const showings = isAuthenticated
    ? serverShowings
    : (guestFetcher.data?.showings ?? serverShowings);

  const sortedShowings = [...showings].sort((a, b) => {
    const statusA =
      SHOWING_STATUS_SORT_ORDER[
        (a.status as ShowingStatus) ?? "work_in_progress"
      ];
    const statusB =
      SHOWING_STATUS_SORT_ORDER[
        (b.status as ShowingStatus) ?? "work_in_progress"
      ];
    if (statusA !== statusB) return statusA - statusB;
    return (b.updatedAt ?? b.createdAt) - (a.updatedAt ?? a.createdAt);
  });

  // Guest with no identity
  if (!isAuthenticated && !guestName) {
    return (
      <div className="flex flex-col items-center justify-center py-32 text-center">
        <div className="text-5xl mb-4">🎬</div>
        <h1 className="text-2xl font-bold text-amber-100 tracking-wide">
          Private Cinema
        </h1>
        <p className="mt-3 max-w-sm text-amber-200/60">
          Got a link to a showing? <br /> Open it directly to join and vote.
        </p>
        <Link
          to="/auth/redirect?redirectTo=/private"
          className={buttonStyles({ className: "mt-6 gap-2" })}
        >
          Sign In
        </Link>
      </div>
    );
  }

  // Guest with name but no participated showings
  if (!isAuthenticated && guestName && showings.length === 0) {
    return (
      <div className="flex flex-col items-center justify-center py-32 text-center">
        <div className="text-5xl mb-4">🎟️</div>
        <h1 className="text-2xl font-bold text-amber-100 tracking-wide">
          No showings yet
        </h1>
        <p className="mt-3 max-w-sm text-amber-200/60">
          Ask for a showing link to start voting on movies.
        </p>
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center w-full">
      <h1 className="sr-only">Private Cinema</h1>
      {/* Showings */}
      {sortedShowings.length > 0 ? (
        <div className="w-full max-w-2xl flex flex-col gap-12 items-center">
          {sortedShowings.map((s: ShowingSummary) => {
            const status: ShowingStatus = s.status ?? "work_in_progress";
            const statusLabel = SHOWING_STATUS_LABELS[status];
            const colors = SHOWING_STATUS_COLORS[status];

            return (
              <article
                key={s.id}
                className="group w-full min-w-0 text-center"
              >
                {/* Status label */}
                <div className="flex items-center justify-center gap-3 mb-3">
                  <div
                    className={`h-px flex-1 max-w-16 bg-gradient-to-r from-transparent ${colors.line}`}
                  />
                  <span
                    className={`${colors.text} text-xs tracking-[0.25em] font-medium`}
                  >
                    {statusLabel}
                  </span>
                  <div
                    className={`h-px flex-1 max-w-16 bg-gradient-to-l from-transparent ${colors.line}`}
                  />
                </div>

                {/* Showing name as the headline */}
                <h2 className="text-3xl sm:text-4xl font-bold text-amber-50 tracking-wide break-words group-hover:text-amber-300 transition-colors">
                  <Link to={`/private/${s.id}`}>{s.name}</Link>
                </h2>

                {/* Poster carousel */}
                <div className="mt-5">
                  <PosterCarousel movies={s.moviePreviews ?? []} />
                </div>

                {/* Details */}
                <div className="mt-4 flex flex-wrap items-center justify-center gap-x-4 gap-y-1 break-words text-xs text-amber-100/80">
                  <span>
                    {s.movieCount} {s.movieCount === 1 ? "movie" : "movies"}
                  </span>
                  <span>
                    {s.voterCount} {s.voterCount === 1 ? "voter" : "voters"}
                  </span>
                  <span>by {s.createdBy.name}</span>
                  <span>{relativeTime(s.updatedAt ?? s.createdAt)}</span>
                </div>

                {/* Subtle divider at bottom */}
                <div className="mt-8 h-px bg-gradient-to-r from-transparent via-amber-500/15 to-transparent" />
              </article>
            );
          })}
        </div>
      ) : isAuthenticated ? (
        <div className="flex flex-col items-center justify-center py-20 text-center">
          <div className="text-5xl mb-4">🎬</div>
          <h2 className="text-xl font-bold text-amber-100 tracking-wide">
            No showings yet
          </h2>
          <p className="mt-2 max-w-sm text-amber-200/50">
            Create your first showing to start picking and voting on movies with
            friends.
          </p>
        </div>
      ) : null}
    </div>
  );
}
