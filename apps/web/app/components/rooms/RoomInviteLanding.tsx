import { useCallback, useEffect, useState } from "react";
import { useNavigate } from "@remix-run/react";
import { Button, buttonStyles } from "~/components/ui";
import { parseRoomInvite, pendingRoomInvite, storeRoomInvite, watchtowerInviteUrl, type RoomInvite } from "~/lib/rooms/invites";

const joinPath = "/app/rooms/join";

export function RoomInviteLanding({ signedIn, code }: { signedIn: boolean; code?: string }) {
  const navigate = useNavigate();
  const [handoff, setHandoff] = useState<{ payload: RoomInvite; url: string } | null>(null);
  const [error, setError] = useState<string | null>(null);

  const continueInBrowser = useCallback((payload: RoomInvite) => {
    storeRoomInvite(payload);
    navigate(signedIn ? joinPath : `/auth/redirect?redirectTo=${encodeURIComponent(joinPath)}`, { replace: true });
  }, [navigate, signedIn]);

  useEffect(() => {
    const fragment = window.location.hash;
    let payload = parseRoomInvite(code, fragment);
    if (code === undefined && fragment) {
      if (payload) storeRoomInvite(payload);
      window.history.replaceState(
        { ...window.history.state, watchtowerInvite: payload !== null },
        "",
        window.location.pathname + window.location.search,
      );
    } else if (code === undefined && window.history.state?.watchtowerInvite) {
      const pending = pendingRoomInvite();
      if (pending && "invite" in pending) payload = pending;
    }

    if (!payload) {
      setHandoff(null);
      setError(code === undefined
        ? "This invite link is incomplete or invalid. Ask the host for a new link."
        : "This room link is invalid. Ask the host for a fresh invite link or code.");
    } else if (/Android/i.test(navigator.userAgent)) {
      setError(null);
      setHandoff({ payload, url: watchtowerInviteUrl(window.location.origin, payload) });
    } else {
      continueInBrowser(payload);
    }
  }, [code, continueInBrowser]);

  return (
    <main className="flex min-h-screen items-center justify-center bg-background-primary p-6 text-foreground-primary">
      <div className="w-full max-w-sm text-center">
        <h1 className="text-2xl font-semibold">{handoff ? "Join Watch Together" : "Joining Watch Together"}</h1>
        {handoff ? (
          <div className="mt-6 flex flex-col gap-3">
            <a href={handoff.url} rel="noreferrer" className={buttonStyles()}>Open in Watchtower</a>
            <Button type="button" variant="secondary" onClick={() => continueInBrowser(handoff.payload)}>
              Continue in Browser
            </Button>
          </div>
        ) : (
          <p role="status" className="mt-3 text-foreground-secondary">
            {error ?? "Checking your invitation…"}
          </p>
        )}
      </div>
    </main>
  );
}
