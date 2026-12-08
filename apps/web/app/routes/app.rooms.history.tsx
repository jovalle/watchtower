import type { LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json } from "@remix-run/node";
import { Link, useLoaderData } from "@remix-run/react";
import { Calendar, Film, MessageSquare, Users } from "lucide-react";
import { Container, PageHeader } from "~/components/layout";
import { requireUser } from "~/lib/auth/user.server";
import { isServerOwner } from "~/lib/auth/session.server";
import { listArchivedRooms } from "~/lib/rooms/history.server";

export const meta: MetaFunction = () => [
  { title: "Watch Together History | Watchtower" },
];

export async function loader({ request }: LoaderFunctionArgs) {
  const user = await requireUser(request);
  const owner = await isServerOwner(request);
  const rooms = await listArchivedRooms(String(user.id), owner);
  return json({ rooms, isOwner: owner });
}

function formatDate(ms: number): string {
  return new Date(ms).toLocaleDateString(undefined, {
    month: "short",
    day: "numeric",
    year: "numeric",
    hour: "numeric",
    minute: "2-digit",
  });
}

export default function WatchTogetherHistoryPage() {
  const { rooms } = useLoaderData<typeof loader>();

  return (
    <Container size="wide" className="pb-16 pt-8">
      <PageHeader
        title="Watch Together History"
        description="Archived Watch Together showings and chat transcripts you participated in."
      />

      {rooms.length === 0 ? (
        <div className="max-w-xl rounded-xl border border-border-subtle bg-background-secondary p-8 text-center">
          <MessageSquare className="mx-auto h-8 w-8 text-foreground-muted" />
          <h2 className="mt-3 text-lg font-semibold text-foreground-primary">
            No archived showings yet
          </h2>
          <p className="mt-1.5 text-sm text-foreground-muted">
            When a Watch Together session ends, its chat transcript is saved here for participants and the server owner.
          </p>
        </div>
      ) : (
        <div className="grid gap-4 md:grid-cols-2">
          {rooms.map((room) => {
            const leadTitle = room.titles[0];
            const extraCount = Math.max(0, room.titles.length - 1);
            return (
              <Link
                key={room.roomId}
                to={`/app/rooms/history/${encodeURIComponent(room.roomId)}`}
                className="flex items-start gap-4 rounded-xl border border-border-subtle bg-background-secondary p-4 transition-colors hover:border-accent-primary/60 hover:bg-background-elevated"
              >
                {leadTitle?.posterUrl ? (
                  <img
                    src={leadTitle.posterUrl}
                    alt=""
                    className="h-24 w-16 shrink-0 rounded-md object-cover ring-1 ring-white/10"
                  />
                ) : (
                  <div className="flex h-24 w-16 shrink-0 items-center justify-center rounded-md bg-background-elevated text-foreground-muted">
                    <Film className="h-6 w-6" />
                  </div>
                )}

                <div className="min-w-0 flex-1 space-y-1.5">
                  <div className="flex items-start justify-between gap-2">
                    <h2 className="truncate text-base font-semibold text-foreground-primary">
                      {leadTitle?.title ?? "Watch Together Session"}
                      {extraCount > 0 ? ` (+${extraCount} more)` : ""}
                    </h2>
                  </div>
                  {leadTitle?.subtitle && (
                    <p className="truncate text-xs text-foreground-secondary">
                      {leadTitle.subtitle}
                    </p>
                  )}
                  <p className="text-xs text-foreground-muted">
                    Hosted by {room.hostName}
                  </p>
                  <div className="flex flex-wrap items-center gap-x-4 gap-y-1 pt-1 text-xs text-foreground-muted">
                    <span className="inline-flex items-center gap-1">
                      <Calendar className="h-3.5 w-3.5" />
                      {formatDate(room.endedAtMs)}
                    </span>
                    <span className="inline-flex items-center gap-1">
                      <Users className="h-3.5 w-3.5" />
                      {room.participants.length}
                    </span>
                    <span className="inline-flex items-center gap-1">
                      <MessageSquare className="h-3.5 w-3.5" />
                      {room.messageCount} {room.messageCount === 1 ? "message" : "messages"}
                    </span>
                  </div>
                </div>
              </Link>
            );
          })}
        </div>
      )}
    </Container>
  );
}
