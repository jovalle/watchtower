import { json, type ActionFunctionArgs, type LoaderFunctionArgs } from "@remix-run/node";
import { Form, Link, useActionData, useLoaderData, useNavigation } from "@remix-run/react";
import { Container, PageHeader } from "~/components/layout";
import { actionClass, controlClass, inputClass } from "~/components/seerr/SeerrPage";
import { positiveId } from "~/lib/integrations/seerr-pages.server";
import { nativePlexClient } from "~/lib/native/catalog.server";
import { NativeError } from "~/lib/native/http.server";
import { resolveRequestPrincipal } from "~/lib/native/principal.server";
import { recordOperationsJobOutcome } from "~/lib/operations/runtime.server";
import { importDestinations, resumeImport, startImport } from "~/lib/requests/import.server";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { importJobs } from "~/lib/requests/store.server";

const headers = { "Cache-Control": "private, no-store" };

async function owner(request: Request) {
  try {
    const principal = await resolveRequestPrincipal(request, { allowCookie: true });
    if (!principal.isOwner) throw new NativeError(403, "forbidden", "Only the server owner can import request files.");
    if (!nativeRequestsEnabled()) throw new NativeError(404, "not_found", "Native requests are unavailable.");
    return principal;
  } catch (error) {
    if (error instanceof NativeError) throw new Response(error.message, { status: error.status, headers });
    throw error;
  }
}

export async function loader({ request, params }: LoaderFunctionArgs) {
  const principal = await owner(request);
  let requestId: number;
  try { requestId = positiveId(params.id); }
  catch { throw new Response("Invalid request ID.", { status: 400, headers }); }
  try {
    const jobs = importJobs(principal, requestId).map(({ id, title, season, is4k, type, state, files }) => ({
      id, title, season, is4k, type, state,
      files: files.map(({ id, rootId, source, relativePath, state, episode }) => ({ id, rootId, source, relativePath, state, episode })),
    }));
    return json({ jobs, destinations: importDestinations() }, { headers });
  } catch (error) {
    if (error instanceof NativeError) throw new Response(error.message, { status: error.status, headers });
    throw error;
  }
}

export async function action({ request, params }: ActionFunctionArgs) {
  const principal = await owner(request);
  if (request.method !== "POST") return json({ error: "Method not allowed.", message: null }, { status: 405, headers });
  try {
    const data = await request.formData();
    const requestId = positiveId(params.id);
    const jobId = positiveId(data.get("jobId"));
    const plex = nativePlexClient(principal);
    const intent = data.get("intent");
    let result;
    if (intent === "resume") {
      result = await resumeImport(principal, requestId, jobId, positiveId(data.get("fileId")), plex);
    } else if (intent === "approve") {
      const source = data.get("source");
      const rootId = data.get("rootId");
      const episode = data.get("episode");
      if (typeof source !== "string" || typeof rootId !== "string" || (episode !== null && (typeof episode !== "string" || !/^\d+$/.test(episode)))) {
        throw new NativeError(400, "invalid_request", "Choose a staging file, library destination, and an episode when applicable.");
      }
      result = await startImport(principal, requestId, jobId, { source, rootId, episode: episode === null ? undefined : Number(episode) }, plex);
    } else {
      throw new NativeError(400, "invalid_request", "Invalid import action.");
    }
    if (result.jobAvailable) {
      recordOperationsJobOutcome({ serverMachineId: principal.serverMachineId, attemptId: `import:${jobId}`, result: "succeeded" });
    }
    const message = result.jobAvailable ? "Plex verified the requested media." : result.state === "verified"
      ? "Plex verified this file. The season still has episodes to verify."
      : "The file is in the library. Verify it after Plex scans the library.";
    return json({ error: null, message }, { headers });
  } catch (error) {
    return json({ error: error instanceof NativeError ? error.message : "The import could not be completed. Check the file and resume the import.", message: null }, {
      status: error instanceof NativeError ? error.status : 400, headers,
    });
  }
}

const importLabels = { planned: "Ready to Resume", published: "Awaiting Plex Verification", verified: "Verified in Plex" };

export default function RequestImportPage() {
  const { jobs, destinations } = useLoaderData<typeof loader>();
  const result = useActionData<typeof action>();
  const busy = useNavigation().state !== "idle";
  return (
    <Container size="wide" className="pb-16 pt-8">
      <PageHeader title="Import Request" description={jobs[0]?.title} actions={
        <Link to="/app/requests?view=queue" className={controlClass}>Request Queue</Link>
      } />
      {result?.error && <p role="alert" className="mb-5 text-red-400">{result.error}</p>}
      {result?.message && <p role="status" className="mb-5">{result.message}</p>}
      {destinations.length === 0 && <p className="mb-5">Configure a staging folder and a library destination to import files.</p>}
      <ul className="max-w-3xl space-y-4">
        {jobs.map((job) => {
          const roots = destinations.filter((root) => root.type === job.type && (!job.files.length || job.files[0].rootId === root.id));
          return (
            <li key={job.id} className="rounded-lg border border-border-subtle bg-background-secondary p-5">
              <h2 className="mb-3 text-lg font-semibold">
                {job.type === "movie" ? "Movie" : `Season ${job.season}`}{job.is4k ? " · 4K" : " · Standard"}
              </h2>
              {job.files.length > 0 && (
                <ul className="mb-4 space-y-2">
                  {job.files.map((file) => (
                    <li key={file.id} className="flex min-w-0 flex-wrap items-center justify-between gap-2">
                      <div className="min-w-0 break-words">
                        {job.type === "tv" && <p>Episode {file.episode}</p>}
                        <p className="text-sm text-foreground-secondary">{file.relativePath}</p>
                        <p className="text-sm">{importLabels[file.state]}</p>
                      </div>
                      <Form method="post">
                        <input type="hidden" name="jobId" value={job.id} />
                        <input type="hidden" name="fileId" value={file.id} />
                        <button type="submit" name="intent" value="resume" className={controlClass} disabled={busy}>
                          {file.state === "planned" ? "Resume Import" : "Verify in Plex"}
                        </button>
                      </Form>
                    </li>
                  ))}
                </ul>
              )}
              {job.state !== "available" && roots.length > 0 && (job.type === "tv" || job.files.length === 0) && (
                <Form method="post" className="grid gap-3">
                  <input type="hidden" name="jobId" value={job.id} />
                  <label className="grid gap-1">
                    Staging File
                    <input className={inputClass} type="text" autoComplete="off" name="source" placeholder="folder/video.mkv" maxLength={1024} required />
                  </label>
                  {job.type === "tv" && <label className="grid gap-1">
                    Episode Number
                    <input className={inputClass} type="number" name="episode" min="0" step="1" required />
                  </label>}
                  <label className="grid gap-1">
                    Library Destination
                    <select className={inputClass} name="rootId" required>
                      {roots.map(({ id }) => <option key={id} value={id}>{id}</option>)}
                    </select>
                  </label>
                  <div>
                    <button type="submit" name="intent" value="approve" className={actionClass} disabled={busy}>Approve Import</button>
                  </div>
                </Form>
              )}
            </li>
          );
        })}
      </ul>
    </Container>
  );
}
