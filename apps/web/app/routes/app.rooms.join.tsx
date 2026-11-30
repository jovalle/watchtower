import { useCallback, useEffect, useState } from "react";
import { useNavigate } from "@remix-run/react";
import { Container, PageHeader } from "~/components/layout";
import { Button } from "~/components/ui";
import { joinRoom, leaveRoomMembership, listActiveRooms, recoverRoom, RoomApiError } from "~/lib/rooms/client";
import {
  activeBrowserRoom,
  clearRoomInvite,
  joinedRoomPath,
  matchesRoomInvite,
  pendingRoomInvite,
  updateActiveBrowserRoom,
  type RoomInvite,
} from "~/lib/rooms/invites";
import type { RoomEnvelope } from "~/lib/rooms/protocol";

const pendingJoins = new Map<string, ReturnType<typeof joinRoom>>();

function joinWithPayload(payload: RoomInvite) {
  const key = "invite" in payload ? `invite:${payload.invite}` : `code:${payload.code}`;
  const pending = pendingJoins.get(key);
  if (pending) return pending;
  const request = joinRoom(payload);
  pendingJoins.set(key, request);
  const clear = () => {
    if (pendingJoins.get(key) === request) pendingJoins.delete(key);
  };
  void request.then(clear, clear);
  return request;
}

function joinError(error: unknown) {
  if (!(error instanceof RoomApiError)) {
    return "The room could not be reached. Check your connection and try again.";
  }
  switch (error.code) {
    case "invalid_request":
    case "not_found":
    case "request_expired":
    case "room_ended":
      return "This invite is invalid or expired. Ask the host for a new link.";
    case "media_forbidden":
      return "Your Plex profile does not have access to this title.";
    case "capacity_exceeded":
      return "This room is full.";
    case "rate_limited":
      return "Too many join attempts. Wait a moment and try again.";
    case "feature_disabled":
      return "Watch Together is currently disabled.";
    default:
      return error.message;
  }
}

function membershipEnded(error: unknown) {
  return error instanceof RoomApiError && (
    error.code === "not_found" || error.code === "room_ended" ||
    error.code === "removed" || error.code === "membership_ended"
  );
}

async function activeMembership(): Promise<RoomEnvelope | null> {
  const roomId = activeBrowserRoom();
  if (!roomId) return null;

  try {
    return await recoverRoom(roomId);
  } catch (error) {
    if (!membershipEnded(error)) throw error;
    updateActiveBrowserRoom(roomId, false);
    return null;
  }
}

async function isCurrentInvitation(payload: RoomInvite, current: RoomEnvelope) {
  if (current.invitation) return matchesRoomInvite(payload, current.invitation);
  const activeRooms = await listActiveRooms();
  const match = activeRooms.find((room) => room.roomId === current.snapshot.roomId);
  return match ? matchesRoomInvite(payload, { secret: match.joinSecret, shortCode: match.shortCode }) : false;
}

type SwitchPlan = { payload: RoomInvite; current: RoomEnvelope };
type JoinStatus =
  | { kind: "checking" }
  | { kind: "switch"; plan: SwitchPlan }
  | { kind: "leaving"; plan: SwitchPlan; target: RoomEnvelope }
  | { kind: "error"; message: string; payload: RoomInvite | null; current?: RoomEnvelope };

export default function JoinRoomPage() {
  const navigate = useNavigate();
  const [status, setStatus] = useState<JoinStatus>({ kind: "checking" });
  const [attempt, setAttempt] = useState(0);

  const enterRoom = useCallback((payload: RoomInvite, envelope: RoomEnvelope) => {
    clearRoomInvite(payload);
    const roomId = envelope.snapshot.roomId;
    updateActiveBrowserRoom(roomId, true);
    sessionStorage.setItem(`wt:member:${roomId}`, String(envelope.membership.membershipVersion));
    navigate(joinedRoomPath(envelope), { replace: true });
  }, [navigate]);

  useEffect(() => {
    let cancelled = false;
    const payload = pendingRoomInvite();
    if (!payload) {
      setStatus({
        kind: "error",
        message: "No invitation was found. Open the link or enter the room code the host shared with you.",
        payload: null,
      });
      return;
    }

    let current: RoomEnvelope | null = null;
    async function prepare(invite: RoomInvite) {
      current = await activeMembership();
      if (cancelled) return;
      if (current) {
        const sameRoom = await isCurrentInvitation(invite, current);
        if (cancelled) return;
        if (sameRoom) enterRoom(invite, current);
        else setStatus({ kind: "switch", plan: { payload: invite, current } });
        return;
      }
      const target = await joinWithPayload(invite);
      if (!cancelled) enterRoom(invite, target);
    }

    void prepare(payload).catch((error) => {
      if (!cancelled) setStatus({ kind: "error", message: joinError(error), payload, current: current ?? undefined });
    });
    return () => { cancelled = true; };
  }, [attempt, enterRoom]);

  async function finishSwitch(plan: SwitchPlan, target: RoomEnvelope) {
    setStatus({ kind: "checking" });
    if (target.snapshot.roomId !== plan.current.snapshot.roomId) {
      try {
        await leaveRoomMembership(plan.current);
      } catch (error) {
        if (!membershipEnded(error)) {
          setStatus({ kind: "leaving", plan, target });
          return;
        }
      }
    }
    enterRoom(plan.payload, target);
  }

  async function requestSwitch(plan: SwitchPlan) {
    setStatus({ kind: "checking" });
    try {
      await finishSwitch(plan, await joinWithPayload(plan.payload));
    } catch (error) {
      setStatus({ kind: "error", message: joinError(error), payload: plan.payload, current: plan.current });
    }
  }

  return (
    <Container size="wide" className="pb-16 pt-8">
      <PageHeader title={status.kind === "switch" ? "Switch Watch Together Rooms" : "Join Room"} />
      <div className="max-w-lg">
        {status.kind === "switch" ? (
          <>
            <p className="text-foreground-secondary">You’re already in a Watch Together room. Leave it to join this one?</p>
            <div className="mt-5 flex flex-wrap gap-3">
              <Button type="button" variant="secondary" onClick={() => enterRoom(status.plan.payload, status.plan.current)}>
                Stay in Current Room
              </Button>
              <Button type="button" onClick={() => void requestSwitch(status.plan)}>Leave and Join</Button>
            </div>
          </>
        ) : status.kind === "leaving" ? (
          <>
            <p role="status" className="text-foreground-secondary">You joined the new room, but the previous room could not be left.</p>
            <Button type="button" className="mt-5" onClick={() => void finishSwitch(status.plan, status.target)}>Finish Switching Rooms</Button>
          </>
        ) : status.kind === "error" ? (
          <>
            <p role="status" className="text-foreground-secondary">{status.message}</p>
            <div className="mt-5 flex flex-wrap gap-3">
              {status.payload && (
                <Button type="button" onClick={() => { setStatus({ kind: "checking" }); setAttempt((value) => value + 1); }}>
                  Try Again
                </Button>
              )}
              <Button
                variant="secondary"
                type="button"
                onClick={() => {
                  if (status.payload && status.current) enterRoom(status.payload, status.current);
                  else {
                    if (status.payload) clearRoomInvite(status.payload);
                    navigate("/app", { replace: true });
                  }
                }}
              >
                {status.current ? "Return to Current Room" : "Return Home"}
              </Button>
            </div>
          </>
        ) : (
          <p role="status" className="text-foreground-secondary">Joining the room…</p>
        )}
      </div>
    </Container>
  );
}
