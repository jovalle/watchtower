import type { HeadersFunction, LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json, redirect } from "@remix-run/node";
import { Link, Outlet, useLoaderData } from "@remix-run/react";
import { Container } from "~/components/layout";
import { ChatSignIn } from "~/components/rooms/login";
import { Logo, buttonStyles } from "~/components/ui";
import { checkServerAccessDetailed } from "~/lib/auth/plex.server";
import { commitSession, getSession } from "~/lib/auth/session.server";
import { useBrand } from "~/lib/brand";
import { getServerConfig } from "~/lib/config/server-config.server";
import { resolveChatIdentity } from "~/lib/rooms/chat.server";
import { getRoomCoordinator, type ActiveRoomSummary } from "~/lib/rooms/coordinator.server";
import { resolveRoomPrincipal } from "~/lib/rooms/principal.server";

const chatHeaders = {
  "Cache-Control": "private, no-store",
  "Referrer-Policy": "no-referrer",
};

export const headers: HeadersFunction = () => chatHeaders;

export const meta: MetaFunction = () => [
  { title: "Watch Together Chat | Watchtower" },
  { name: "description", content: "Join live Watch Together chat from your phone or browser." },
];

export type ChatOutletContext = {
  signedIn: boolean;
  displayName: string;
  avatarUrl: string | null;
  activeRooms: ActiveRoomSummary[];
  authError: string | null;
};

export async function loader({ request }: LoaderFunctionArgs) {
  const session = await getSession(request);
  const token = session.get("plexToken");
  const config = getServerConfig();
  let authError: string | null = null;

  if (token && config && !request.headers.has("Authorization") && (
    !session.get("serverToken") || session.get("serverMachineId") !== config.machineIdentifier
  )) {
    const access = await checkServerAccessDetailed(token);
    if (access.status === "granted") {
      session.set("serverToken", access.serverToken);
      session.set("serverMachineId", config.machineIdentifier);
      session.set("isOwner", access.isOwner);
      return redirect(new URL(request.url).pathname, {
        headers: { ...chatHeaders, "Set-Cookie": await commitSession(session) },
      });
    }
    authError = access.status === "denied"
      ? "This Plex account doesn’t have access to the Watchtower server. You can join as a guest."
      : "Watchtower couldn’t verify Plex server access. Try signing in again or join as a guest.";
  }

  const { identity, setCookie } = await resolveChatIdentity(request);
  if (token && identity.kind === "guest") {
    authError ??= "Watchtower couldn’t verify your Plex sign-in. Try signing in again or join as a guest.";
  }
  let activeRooms: ActiveRoomSummary[] = [];

  // Only authenticated Plex server members can see their active/invited rooms.
  if (identity.kind === "plex") {
    const principalResult = await resolveRoomPrincipal(request);
    if (principalResult.ok) {
      const list = await getRoomCoordinator().listActive(principalResult.principal);
      if (list.status === 200 && list.body && "items" in list.body) {
        activeRooms = list.body.items;
      }
    }
  }

  const responseHeaders = new Headers(chatHeaders);
  if (setCookie) responseHeaders.append("Set-Cookie", setCookie);

  return json<ChatOutletContext>(
    {
      signedIn: identity.kind === "plex",
      displayName: identity.displayName,
      avatarUrl: identity.avatarUrl,
      activeRooms,
      authError,
    },
    { headers: responseHeaders }
  );
}

export default function ChatLayout() {
  const context = useLoaderData<typeof loader>();
  const brand = useBrand();

  return (
    <div className="group flex min-h-[100dvh] flex-col bg-background-primary text-foreground-primary">
      <header className="sticky top-0 z-30 shrink-0 border-b border-border-subtle bg-background-primary/95 pt-safe backdrop-blur-md group-has-[[data-live-chat]]:hidden">
        <Container size="wide">
          <div className="flex h-[var(--app-header-height)] items-center justify-between gap-4">
            <div className="flex min-w-0 items-center gap-4 sm:gap-6">
              <Link
                to={context.signedIn ? "/app" : "/chat"}
                aria-label={`${brand.name} Home`}
                className="flex h-11 shrink-0 items-center"
              >
                <Logo />
              </Link>
              <span className="hidden h-5 w-px bg-border-emphasis sm:block" aria-hidden="true" />
              <span className="hidden truncate text-sm font-medium text-foreground-secondary sm:block">
                Watch Together Chat
              </span>
            </div>

            <div className="flex shrink-0 items-center gap-2">
              {context.signedIn ? (
                <Link
                  to="/app"
                  className={buttonStyles({ variant: "ghost", size: "sm" })}
                >
                  Open Watchtower
                </Link>
              ) : (
                <ChatSignIn />
              )}
            </div>
          </div>
          {context.authError && (
            <p role="alert" className="pb-3 text-sm text-foreground-secondary">{context.authError}</p>
          )}
        </Container>
      </header>

      <main className="flex min-h-0 flex-1 flex-col">
        <Outlet context={context} />
      </main>
    </div>
  );
}
