import {
  json,
  redirect,
  type ActionFunctionArgs,
  type LoaderFunctionArgs,
} from "@remix-run/node";
import {
  Form,
  Link,
  useActionData,
  useLoaderData,
  useNavigation,
  useSearchParams,
} from "@remix-run/react";
import { ChevronRight, MessageSquare } from "lucide-react";
import { requireUser } from "~/lib/auth/user.server";
import { seerrForUser, type SeerrTitle } from "~/lib/integrations/seerr.server";
import { seerrPosterUrl } from "~/lib/integrations/artwork";
import { buildProxiedExternalImageUrl } from "~/lib/plex/images";
import { MediaPoster, MediaStatus, mediaLinkClass, mediaRowClass } from "~/components/seerr/media";
import {
  listParams,
  mediaTitles,
  positiveId,
} from "~/lib/integrations/seerr-pages.server";
import {
  actionClass,
  controlClass,
  inputClass,
  ListFilter,
  Pagination,
  SeerrError,
  SeerrPage,
} from "~/components/seerr/SeerrPage";

export const meta = () => [{ title: "Issues | Watchtower" }];
const filters = ["all", "open", "resolved"];
export const issueTypes: Record<number, string> = {
  1: "Video",
  2: "Audio",
  3: "Subtitles",
  4: "Other",
};

export async function loader({ request }: LoaderFunctionArgs) {
  const user = await requireUser(request);
  const { page, filter } = listParams(request, filters);
  const params = new URL(request.url).searchParams;
  const q = (params.get("q") || "").trim().slice(0, 200);
  try {
    const { client, userId } = await seerrForUser(user.id);
    const type = params.get("type");
    const selected =
      (type === "movie" || type === "tv") && params.has("tmdbId")
        ? await client.getTitle(type, positiveId(params.get("tmdbId")), userId)
        : null;
    const [data, search] = await Promise.all([
      client.getIssues(userId, page, filter),
      q && !selected
        ? client.search(q, userId)
        : Promise.resolve({ results: [] as SeerrTitle[] }),
    ]);
    return json({
      items: (await mediaTitles(client, userId, data.results)).map((item) => ({
        ...item,
        posterUrl: buildProxiedExternalImageUrl(item.posterUrl),
      })),
      pages: data.pageInfo.pages,
      page,
      filter,
      q,
      selected,
      matches: search.results.filter(
        (item) =>
          (item.mediaType === "movie" || item.mediaType === "tv") &&
          item.mediaInfo
      ),
      error: null as string | null,
    });
  } catch (error) {
    return json({
      items: [],
      pages: 0,
      page,
      filter,
      q,
      selected: null,
      matches: [],
      error: error instanceof Error ? error.message : "Couldn't load issues.",
    });
  }
}

export async function action({ request }: ActionFunctionArgs) {
  const user = await requireUser(request);
  if (request.method !== "POST")
    return json({ error: "Method not allowed" }, { status: 405 });
  try {
    const data = await request.formData();
    const mediaId = positiveId(data.get("mediaId"));
    const issueType = Number(data.get("issueType"));
    const message = String(data.get("message") || "").trim();
    if (!issueTypes[issueType] || !message || message.length > 5000)
      return json(
        {
          error:
            "Choose an issue type and describe the problem (up to 5,000 characters).",
        },
        { status: 400 }
      );
    const { client, userId } = await seerrForUser(user.id);
    const issue = await client.createIssue(mediaId, issueType, message, userId);
    return redirect(`/app/issues/${issue.id}`);
  } catch (error) {
    return json(
      {
        error:
          error instanceof Error
            ? error.message
            : "Couldn't report this issue.",
      },
      { status: 400 }
    );
  }
}

export default function IssuesPage() {
  const { items, pages, page, filter, q, selected, matches, error } =
    useLoaderData<typeof loader>();
  const result = useActionData<typeof action>();
  const navigation = useNavigation();
  const [params] = useSearchParams();
  return (
    <SeerrPage
      title="Issues"
      description="Report a problem with a title and follow up with your server administrator."
    >
      {error && <SeerrError error={error} />}
      {!error && (
        <>
          <section className="mb-9 rounded-xl border border-border-subtle bg-background-secondary p-4 sm:p-5">
            <h2 className="mb-4 text-lg font-semibold">Report an Issue</h2>
            <Form method="get" className="flex flex-wrap items-end gap-3">
              {filter !== "all" && <input type="hidden" name="filter" value={filter} />}
              <label className="flex min-w-0 flex-1 flex-col gap-2 text-sm">
                Find a Movie or Series
                <input
                  name="q"
                  defaultValue={q}
                  required
                  maxLength={200}
                  className={inputClass}
                />
              </label>
              <button className={controlClass}>Search</button>
            </Form>
            {q && !selected && !matches.length && (
              <p className="mt-4 text-sm text-foreground-secondary">
                No tracked titles found. Try another title.
              </p>
            )}
            {!selected && !!matches.length && (
              <ul aria-label="Matching Titles" className="mt-4 grid gap-2 sm:grid-cols-2">
                {matches.map((item) => {
                  const query = new URLSearchParams(params);
                  query.set("type", item.mediaType);
                  query.set("tmdbId", String(item.id));
                  return (
                    <li key={`${item.mediaType}-${item.id}`} className={`${mediaRowClass} min-w-0 bg-background-primary`}>
                      <Link to={{ search: query.toString() }} className={mediaLinkClass}>
                        <MediaPoster src={buildProxiedExternalImageUrl(seerrPosterUrl(item.posterPath))} />
                        <span className="min-w-0 flex-1">
                          <span className="line-clamp-2 font-medium [overflow-wrap:anywhere] group-hover:underline">{item.title || item.name || `Title #${item.id}`}</span>
                          <span className="text-xs text-foreground-muted">{item.mediaType === "tv" ? "Series" : "Movie"}</span>
                        </span>
                        <ChevronRight aria-hidden="true" className="size-4 shrink-0 text-foreground-muted" />
                      </Link>
                    </li>
                  );
                })}
              </ul>
            )}
            {selected?.mediaInfo && (
              <Form method="post" className="mt-5 space-y-4 border-t border-border-emphasis pt-5">
                <div className="flex items-center gap-3">
                  <MediaPoster src={buildProxiedExternalImageUrl(seerrPosterUrl(selected.posterPath))} />
                  <div className="min-w-0">
                    <h3 className="font-semibold [overflow-wrap:anywhere]">{selected.title || selected.name || `Title #${selected.id}`}</h3>
                    <p className="mt-1 text-xs text-foreground-muted">{selected.mediaInfo.mediaType === "tv" ? "Series" : "Movie"}</p>
                  </div>
                </div>
                <input
                  type="hidden"
                  name="mediaId"
                  value={selected.mediaInfo.id}
                />
                <label className="flex flex-col gap-2 text-sm">
                  Problem
                  <select name="issueType" className={inputClass}>
                    {Object.entries(issueTypes).map(([id, label]) => (
                      <option key={id} value={id}>
                        {label}
                      </option>
                    ))}
                  </select>
                </label>
                <label className="flex flex-col gap-2 text-sm">
                  Description
                  <textarea
                    name="message"
                    required
                    maxLength={5000}
                    rows={3}
                    placeholder="What went wrong? For series, include the season and episode."
                    className={inputClass}
                  />
                </label>
                <button
                  disabled={navigation.state !== "idle"}
                  className={actionClass}
                >
                  {navigation.state === "submitting"
                    ? "Reporting…"
                    : "Report Issue"}
                </button>
              </Form>
            )}
            {selected && !selected.mediaInfo && (
              <p className="mt-4">
                This title is not tracked by your server yet.
              </p>
            )}
            {result?.error && (
              <p role="alert" className="mt-3 text-red-400">
                {result.error}
              </p>
            )}
          </section>
          <h2 className="mb-2 text-xl font-semibold">Reported Issues</h2>
          <ListFilter value={filter} options={filters} label="Issue Status" />
          {!items.length && (
            <div className="rounded-xl border border-border-subtle bg-background-secondary px-5 py-10 text-center">
              <MessageSquare aria-hidden="true" className="mx-auto mb-3 size-6 text-foreground-muted" />
              <h3 className="text-lg font-semibold">{filter === "all" ? "No issues reported" : "No matching issues"}</h3>
              <p className="mt-1 text-sm text-foreground-secondary">{filter === "all" ? "Issues you report will appear here." : "Choose another status to see more issues."}</p>
            </div>
          )}
          <ul className="space-y-2">
            {items.map((item) => (
              <li key={item.id} className={`${mediaRowClass} bg-background-secondary`}>
                <Link to={`/app/issues/${item.id}`} className={mediaLinkClass}>
                  <MediaPoster src={item.posterUrl} />
                  <div className="min-w-0 flex-1">
                    <h3 title={item.title} className="line-clamp-2 font-semibold [overflow-wrap:anywhere] group-hover:underline">{item.title}</h3>
                    <div className="mt-1.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-foreground-muted">
                      <MediaStatus state={item.status === 2 ? "Resolved" : "Open"} />
                      <span>{issueTypes[item.issueType] || "Other"}</span>
                      <time dateTime={item.createdAt}>{item.createdAt.slice(0, 10)}</time>
                    </div>
                    {item.comments[0]?.message && (
                      <p className="mt-1.5 line-clamp-2 text-sm text-foreground-secondary [overflow-wrap:anywhere]">{item.comments[0].message}</p>
                    )}
                  </div>
                  <ChevronRight aria-hidden="true" className="size-4 shrink-0 text-foreground-muted" />
                </Link>
              </li>
            ))}
          </ul>
          <Pagination page={page} pages={pages} />
        </>
      )}
    </SeerrPage>
  );
}
