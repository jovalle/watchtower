import { redirect } from "@remix-run/node";
import { resolveAndroidRelease } from "~/lib/android.server";

export async function loader(): Promise<Response> {
  const download = await resolveAndroidRelease();
  const headers = { "Cache-Control": "no-store" };

  if (download) return redirect(download, { status: 302, headers });
  return new Response(null, {
    status: 503,
    headers: { ...headers, "Retry-After": "60" },
  });
}
