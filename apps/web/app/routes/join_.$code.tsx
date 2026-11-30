import type { HeadersFunction, LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json } from "@remix-run/node";
import { useLoaderData, useParams } from "@remix-run/react";
import { RoomInviteLanding } from "~/components/rooms/RoomInviteLanding";
import { getPlexToken } from "~/lib/auth/session.server";

export const headers: HeadersFunction = () => ({
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "private, no-store",
});

export const meta: MetaFunction = () => [
  { title: "Join Watch Together | Watchtower" },
  { name: "referrer", content: "no-referrer" },
];

export async function loader({ request }: LoaderFunctionArgs) {
  return json(
    { signedIn: Boolean(await getPlexToken(request)) },
    { headers: { "Cache-Control": "private, no-store" } }
  );
}

export default function JoinByCodeLanding() {
  const { signedIn } = useLoaderData<typeof loader>();
  const { code = "" } = useParams();
  return <RoomInviteLanding signedIn={signedIn} code={code} />;
}
