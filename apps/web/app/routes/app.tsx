/**
 * Authenticated layout - requires valid Plex token AND server access.
 * All routes under _app/ are protected and require authentication.
 *
 * SECURITY: This layout performs TWO critical checks:
 * 1. Valid Plex account (token validation against plex.tv)
 * 2. Access to THIS specific Plex server (server access verification)
 *
 * A user must pass BOTH checks to access the application.
 */

import type { LoaderFunctionArgs, SerializeFrom } from "@remix-run/node";
import { json, redirect } from "@remix-run/node";
import { Outlet, useLoaderData, useLocation, useMatches, useRouteLoaderData, useRouteError, isRouteErrorResponse, Link } from "@remix-run/react";
import { useCallback, useEffect, useRef, useState } from "react";
import { Header, Container, PageHeader } from "~/components/layout";
import { MobileBottomNavigation } from "~/components/layout/bottom";
import { VideoPlayer } from "~/components/player";
import type { TrackReloadState } from "~/components/player/VideoPlayer";
import { buttonStyles, Toaster } from "~/components/ui";
import type { loader as watchLoader } from "./app.watch.$ratingKey";
import {
  requirePlexToken,
  clearSession,
  getSession,
  commitSession,
} from "~/lib/auth/session.server";
import {
  getPlexUser,
  verifyServerAccess,
  type PlexUser,
} from "~/lib/auth/plex.server";
import { getServerConfig } from "~/lib/config/server-config.server";
import { getUserSettings } from "~/lib/settings/storage.server";
import { applyUserProfile } from "~/lib/auth/user.server";
import { useRouteFocus } from "~/hooks/useRouteFocus";
import { useRemoteNavigation } from "~/hooks/useRemoteNavigation";
import { saveClientPlaybackCaps } from "~/lib/playback-caps";

const browseFrame = "pt-[var(--app-header-offset)] pb-[calc(3.5rem+env(safe-area-inset-bottom,0px))] lg:pb-0";

export async function loader({ request }: LoaderFunctionArgs) {
  // Require authentication - redirects to Plex login if no token
  const token = await requirePlexToken(request);

  // Validate token by fetching user profile from plex.tv
  // This ensures the token is still valid (not revoked on plex.tv)
  const user = await getPlexUser(token);
  console.log(`[App Loader] User: ${user?.username} (ID: ${user?.id})`);

  if (!user) {
    // Token is invalid or expired - clear session and redirect to login
    throw await clearSession(request);
  }

  const config = getServerConfig();
  if (!config) {
    throw redirect("/setup");
  }

  const session = await getSession(request);
  let serverToken = session.get("serverToken");

  // Verify access if we have no server token or it was issued for a previously configured server
  if (
    !serverToken ||
    session.get("serverMachineId") !== config.machineIdentifier
  ) {
    // SECURITY CHECK: Verify user has access to THIS Plex server's libraries
    const serverAccess = await verifyServerAccess(token);

    if (!serverAccess.hasAccess) {
      // User is a valid Plex user but NOT authorized for this server
      const errorMessage = encodeURIComponent(
        serverAccess.error || "You do not have access to this Plex server."
      );
      throw redirect(`/access-denied?error=${errorMessage}`);
    }

    // Store server token and owner status in session
    serverToken = serverAccess.serverToken || token;
    session.set("serverToken", serverToken);
    session.set("isOwner", serverAccess.isOwner === true);
    session.set("serverMachineId", config.machineIdentifier);

    // Redirect to same URL with updated session
    const url = new URL(request.url);
    throw redirect(url.pathname + url.search, {
      headers: {
        "Set-Cookie": await commitSession(session),
      },
    });
  }

  const settings = await getUserSettings(user.id);
  return json({
    user: applyUserProfile(user, settings?.profile),
    isOwner: session.get("isOwner") === true,
    discoveryDisabled: settings?.preferences.discoveryDisabled ?? false,
  });
}

export default function AppLayout() {
  useRemoteNavigation();
  const main = useRef<HTMLElement>(null);
  useRouteFocus(main);
  const { user, discoveryDisabled, isOwner } = useLoaderData<typeof loader>();
  const location = useLocation();
  const watchMatch = useMatches().find((match) => match.id === "routes/app.watch.$ratingKey");
  const watching = useRef(false);
  const autoFullscreen = Boolean(watchMatch && !watching.current);
  useEffect(() => { watching.current = Boolean(watchMatch); }, [watchMatch]);
  const watchData = watchMatch?.data as SerializeFrom<typeof watchLoader> | undefined;
  const [pipPlayback, setPipPlayback] = useState<{ data: NonNullable<typeof watchData>; floating: boolean }>();
  const restoredPlayer = !watchMatch && pipPlayback?.floating === false;
  const isPlayer = Boolean(watchMatch || restoredPlayer);
  const playback = watchMatch ? watchData : pipPlayback?.data;
  const trackReload = useRef<{ ratingKey: string; source: string; state: TrackReloadState } | undefined>(undefined);
  const saveTrackReload = useCallback((ratingKey: string, source: string, state: TrackReloadState) => {
    trackReload.current = { ratingKey, source, state };
  }, []);
  const savedTrack = trackReload.current;
  const trackReloadState = playback && savedTrack?.ratingKey === playback.ratingKey && savedTrack.source !== playback.streamUrl
    ? savedTrack.state : undefined;
  useEffect(() => {
    if (!playback || trackReload.current?.source !== playback.streamUrl) trackReload.current = undefined;
  }, [playback]);
  const handlePictureInPictureChange = useCallback((active: boolean, returnToPlayer = false) => {
    if ((active || (returnToPlayer && !watchMatch)) && playback) {
      setPipPlayback({ data: playback, floating: active });
    } else {
      setPipPlayback(undefined);
    }
  }, [playback, watchMatch]);
  useEffect(() => {
    if (watchMatch && pipPlayback && watchData?.streamUrl !== pipPlayback.data.streamUrl) {
      setPipPlayback(undefined);
    }
  }, [watchMatch, pipPlayback, watchData?.streamUrl]);
  useEffect(() => {
    if (restoredPlayer) main.current?.focus();
  }, [restoredPlayer]);
  useEffect(() => saveClientPlaybackCaps(), []);
  const playbackBackTo = useRef("/app");
  useEffect(() => {
    if (!watchMatch) {
      playbackBackTo.current = location.pathname + location.search + location.hash;
    }
  }, [location, watchMatch]);

  return (
    <div className="min-h-screen">
      {/* Header with navigation */}
      {!isPlayer && <Header user={user} discoveryDisabled={discoveryDisabled} isOwner={isOwner} />}

      {/* Main content - add top padding to account for fixed header */}
      <main ref={main} tabIndex={-1} className={isPlayer ? "" : browseFrame}>
        <div hidden={restoredPlayer}>
          <Outlet context={{ user, playbackBackTo: playbackBackTo.current }} />
        </div>
        {playback && (
          <div hidden={!isPlayer} data-player-page={isPlayer ? "" : undefined} className="fixed inset-0 z-50 bg-black">
            <VideoPlayer
              key={playback.streamUrl}
              {...playback}
              src={playback.streamUrl}
              title={playback.type === "episode" ? playback.grandparentTitle || playback.title : playback.title}
              subtitle={playback.type === "episode" && playback.grandparentTitle
                ? playback.title.replace(`${playback.grandparentTitle} - `, "")
                : undefined}
              seasonTitle={playback.parentTitle}
              seasonNumber={playback.parentIndex}
              episodeNumber={playback.index}
              backTo={playbackBackTo.current}
              background={!isPlayer}
              autoFullscreen={autoFullscreen}
              trackReloadState={trackReloadState}
              onBeforeTrackReload={saveTrackReload}
              onBack={restoredPlayer ? () => setPipPlayback(undefined) : undefined}
              onPictureInPictureChange={handlePictureInPictureChange}
            />
          </div>
        )}
      </main>
      {!isPlayer && <MobileBottomNavigation discoveryDisabled={discoveryDisabled} />}
      <Toaster />
    </div>
  );
}

/**
 * Hook to access authenticated user from child routes.
 */
export function useUser(): PlexUser {
  const { user } = useLoaderData<typeof loader>();
  return user;
}

export function ErrorBoundary() {
  const data = useRouteLoaderData<typeof loader>("routes/app");
  const error = useRouteError();
  const title = isRouteErrorResponse(error) && error.status === 404 ? "Page not found" : "Something went wrong";
  return (
    <div className="min-h-screen">
      {data?.user && <Header user={data.user} discoveryDisabled={data.discoveryDisabled} isOwner={data.isOwner} />}
      <main className={data?.user ? browseFrame : ""}>
        <Container size="wide" className="py-8">
          <PageHeader title={title} />
          <p className="text-foreground-secondary">This page could not be loaded. Try again or return home.</p>
          <Link to="/app" className={buttonStyles({ variant: "secondary", className: "mt-6" })}>Return Home</Link>
        </Container>
      </main>
      {data?.user && <MobileBottomNavigation discoveryDisabled={data.discoveryDisabled} />}
    </div>
  );
}
