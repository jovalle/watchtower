import { useEffect, useState } from "react";
import {
  json,
  type ActionFunctionArgs,
  type LoaderFunctionArgs,
} from "@remix-run/node";
import {
  Form,
  Link,
  useActionData,
  useLoaderData,
  useNavigation,
} from "@remix-run/react";
import { requireUser } from "~/lib/auth/user.server";
import { seerrForUser } from "~/lib/integrations/seerr.server";
import { requestState } from "~/lib/integrations/request-state";
import { buildProxiedExternalImageUrl } from "~/lib/plex/images";
import { MediaPoster, MediaStatus, mediaLinkClass, mediaRowClass } from "~/components/seerr/media";
import {
  listParams,
  mediaTitles,
  positiveId,
} from "~/lib/integrations/seerr-pages.server";
import {
  controlClass,
  ListFilter,
  Pagination,
  SeerrError,
  SeerrPage,
} from "~/components/seerr/SeerrPage";

export const meta = () => [{ title: "Requests | Watchtower" }];
const filters = ["all", "pending", "processing", "available", "failed"];

export async function loader({ request }: LoaderFunctionArgs) {
  const user = await requireUser(request);
  const { page, filter } = listParams(request, filters);
  try {
    const { client, userId } = await seerrForUser(user.id);
    const data = await client.getRequests(userId, page, filter);
    return json({
      items: (await mediaTitles(client, userId, data.results)).map((item) => ({
        ...item,
        posterUrl: buildProxiedExternalImageUrl(item.posterUrl),
      })),
      pages: data.pageInfo.pages,
      page,
      filter,
      error: null as string | null,
    });
  } catch (error) {
    return json({
      items: [],
      pages: 0,
      page,
      filter,
      error: error instanceof Error ? error.message : "Couldn't load requests.",
    });
  }
}

export async function action({ request }: ActionFunctionArgs) {
  const user = await requireUser(request);
  if (request.method !== "POST")
    return json({ error: "Method not allowed" }, { status: 405 });
  try {
    const data = await request.formData();
    if (data.get("intent") !== "cancel")
      return json({ error: "Invalid action" }, { status: 400 });
    const id = positiveId(data.get("id"));
    const { client, userId } = await seerrForUser(user.id);
    await client.cancelRequest(id, userId);
    return json({ error: null });
  } catch (error) {
    return json(
      {
        error:
          error instanceof Error
            ? error.message
            : "Couldn't cancel this request.",
      },
      { status: 400 }
    );
  }
}

export default function RequestsPage() {
  const { items, pages, page, filter, error } = useLoaderData<typeof loader>();
  const result = useActionData<typeof action>();
  const navigation = useNavigation();
  const [confirmCancelId, setConfirmCancelId] = useState<number | null>(null);
  const busy = navigation.state !== "idle";

  useEffect(() => {
    setConfirmCancelId(null);
  }, [items, result]);
  return (
    <SeerrPage
      title="Requests"
      description="Track the movies and series you’ve asked for."
    >
      <ListFilter value={filter} options={filters} label="Request Status" />
      {error && <SeerrError error={error} />}
      {result?.error && (
        <p role="alert" className="mb-4 text-red-400">
          {result.error}
        </p>
      )}
      {!error && !items.length && (
        <div className="rounded-xl border border-border-subtle bg-background-secondary px-5 py-10 text-center">
          <h2 className="text-lg font-semibold">{filter === "all" ? "No Requests Yet" : "No Matching Requests"}</h2>
          {filter === "all" ? (
            <Link to="/app/discover" className={`${controlClass} mt-4`}>Browse Movies and Series</Link>
          ) : (
            <Link to="/app/requests" className={`${controlClass} mt-4`}>View All Requests</Link>
          )}
        </div>
      )}
      <ul className="space-y-2">
        {items.map((item) => (
          <li key={item.id} className={`${mediaRowClass} bg-background-secondary md:flex md:items-center`}>
            <Link to={`/app/media/${item.media.mediaType === "tv" ? "show" : "movie"}/tmdb-${item.media.tmdbId}`} className={`${mediaLinkClass} flex-1`}>
              <MediaPoster src={item.posterUrl} />
              <div className="min-w-0">
                <h2 title={item.title} className="line-clamp-2 font-semibold [overflow-wrap:anywhere] group-hover:underline">{item.title}</h2>
                <div className="mt-1.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-foreground-muted">
                  <MediaStatus state={requestState(item)} />
                  <span>{item.media.mediaType === "tv" ? "Series" : "Movie"}</span>
                  {item.is4k && <span className="rounded bg-white/10 px-1.5 py-0.5 font-medium text-foreground-primary">4K</span>}
                  <time dateTime={item.createdAt}>{item.createdAt.slice(0, 10)}</time>
                </div>
                {!!item.seasons?.length && (
                  <p className="mt-1 text-xs text-foreground-secondary [overflow-wrap:anywhere]">
                    Seasons {item.seasons.map((season) => season.seasonNumber).join(", ")}
                  </p>
                )}
              </div>
            </Link>
            <div className="flex flex-wrap justify-end gap-2 border-t border-border-subtle p-2 md:shrink-0 md:border-0 md:pr-3">
              {item.status === 1 && (
                confirmCancelId === item.id ? (
                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => setConfirmCancelId(null)}
                      className={controlClass}
                    >
                      Keep Request
                    </button>
                    <Form method="post">
                      <input type="hidden" name="id" value={item.id} />
                      <button
                        type="submit"
                        name="intent"
                        value="cancel"
                        disabled={busy}
                        className="inline-flex min-h-11 items-center justify-center rounded-md bg-red-600 px-3.5 text-sm font-medium text-white transition-colors hover:bg-red-700 disabled:opacity-50"
                      >
                        Confirm Cancel
                      </button>
                    </Form>
                  </div>
                ) : (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => setConfirmCancelId(item.id)}
                    className={controlClass}
                  >
                    Cancel Request
                  </button>
                )
              )}
              <Link
                to={`/app/issues?type=${item.media.mediaType}&tmdbId=${item.media.tmdbId}`}
                className={controlClass}
              >
                Report Issue
              </Link>
            </div>
          </li>
        ))}
      </ul>
      {!error && <Pagination page={page} pages={pages} />}
    </SeerrPage>
  );
}
