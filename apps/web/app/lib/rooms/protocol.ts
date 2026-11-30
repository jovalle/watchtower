/**
 * Watch Together room protocol v1: the wire contract shared by the web client,
 * the room coordinator and the Android TV client. Golden fixtures live in
 * test/fixtures/rooms/v1. Times are integer milliseconds; positions are absolute
 * content time of the whole media item. Server times are the coordinator's
 * monotonic clock and are only comparable within one `epoch`.
 */

export const PROTOCOL_VERSION = 1 as const;

/** Tunable starting policy values from the shared contract, not measured guarantees. */
export const ROOM_POLICY = {
  pairwiseTargetMs: 250,
  alignmentToleranceMs: 125,
  hardSeekMs: 1500,
  minRate: 0.97,
  maxRate: 1.03,
  rateCorrectionTimeMs: 10000,
  hardSeekCooldownMs: 5000,
  startLeadMs: 1000,
  observationIntervalMs: 2000,
  presenceHeartbeatMs: 5000,
  presenceStaleMs: 15000,
  sseHeartbeatMs: 5000,
  clientStaleMs: 15000,
  bufferingReportDelayMs: 1500,
  syncCaptureMs: 2000,
  largeDriftMs: 3000,
  largeDriftDurationMs: 5000,
  maxPositionSampleAgeMs: 7500,
  positionClockSkewMs: 250,
  hostGraceMs: 60000,
  blockerTimeoutMs: 30000,
  nextCountdownMs: 10000,
  maxParticipants: 8,
  maxRooms: 100,
  roomLifetimeMs: 24 * 60 * 60 * 1000,
  emptyRoomMs: 30 * 60 * 1000,
  endedRetentionMs: 5 * 60 * 1000,
  maxBodyBytes: 16 * 1024,
  commandResultsPerRoom: 256,
  mutationWindowMs: 60000,
  authRevalidateMs: 60000,
  mediaRevalidateMs: 5 * 60 * 1000,
  maxDisplayNameLength: 64,
  maxChatCompanions: 24,
  maxChatBodyLength: 500,
  maxChatMessagesPerRoom: 2000,
  maxChatNicknameLength: 32,
  maxFloatingReactionsPerSender: 20,
  floatingReactionWindowMs: 1000,
} as const;

export const CHAT_ACCENT_COLORS = [
  "#f59e0b",
  "#10b981",
  "#38bdf8",
  "#fb7185",
  "#a78bfa",
  "#fb923c",
  "#2dd4bf",
  "#f472b6",
] as const;
export type ChatAccentColor = (typeof CHAT_ACCENT_COLORS)[number];

export const CHAT_QUICK_REACTIONS = ["😂", "🔥", "😱", "❤️", "👏", "🍿"] as const;
export type ChatQuickReaction = (typeof CHAT_QUICK_REACTIONS)[number];

export type ChatSender = {
  senderId: string;
  kind: "plex" | "guest" | "system";
  plexUserId?: string;
  displayName: string;
  avatarUrl: string | null;
  accentColor: string;
};

export type ReactionSender = Pick<ChatSender, "displayName" | "avatarUrl" | "accentColor">;

export type ChatMessage = {
  id: string;
  seq: number;
  kind: "text" | "system";
  sender: ChatSender;
  body: string;
  mediaTitle?: string;
  mediaPositionMs: number | null;
  createdAtMs: number;
  reactions: Record<string, string[]>;
  reactionSenders?: Record<string, ReactionSender>;
  deleted?: boolean;
};

export type ChatReactionUpdate = {
  messageId: string;
  reactions: Record<string, string[]>;
  reactionSenders?: Record<string, ReactionSender>;
};

export type ChatDeletedEvent = {
  messageId: string;
};

export type FloatingReactionEvent = {
  id: string;
  emoji: string;
  senderId: string;
  senderName: string;
  senderAvatarUrl?: string | null;
  senderAccentColor?: string;
  originId?: string;
  atMs: number;
};

export type ChatRosterMember = {
  senderId: string;
  kind: "plex" | "guest";
  displayName: string;
  avatarUrl: string | null;
  accentColor: string;
  isHost: boolean;
  watching: boolean;
};

export type ShowingTitleEntry = {
  ratingKey: string;
  title: string;
  subtitle: string | null;
  posterUrl: string | null;
  startedAtMs: number;
};

export type ChatNowPlaying = {
  roomId: string;
  shortCode: string | null;
  phase: RoomPhase;
  ratingKey: string;
  title: string;
  subtitle: string | null;
  posterUrl: string | null;
  durationMs: number;
  anchor: RoomAnchor;
  serverNowMs: number;
  hostName: string;
  watchingCount: number;
  chatCount: number;
  privateShowingId: string | null;
};

export type ChatBootstrap = {
  roomId: string;
  epoch: string;
  self: ChatSender & { isHost: boolean };
  nowPlaying: ChatNowPlaying;
  messages: ChatMessage[];
  roster: ChatRosterMember[];
  canWatchOnDevice: boolean;
  joinPath: string | null;
};

export type ArchivedRoomParticipant = {
  senderId: string;
  kind: "plex" | "guest";
  plexUserId?: string;
  displayName: string;
  avatarUrl: string | null;
};

export type ArchivedRoomSummary = {
  roomId: string;
  startedAtMs: number;
  endedAtMs: number;
  endReason: RoomReason | TerminalReason;
  hostUserId: string;
  hostName: string;
  privateShowingId: string | null;
  titles: ShowingTitleEntry[];
  participantUserIds: string[];
  participants: ArchivedRoomParticipant[];
  messageCount: number;
};

export type ArchivedRoomDetail = ArchivedRoomSummary & {
  messages: ChatMessage[];
};

export type RoomPhase = "lobby" | "preparing" | "paused" | "playing" | "ended";

export const ROOM_REASONS = [
  "created",
  "host_played",
  "host_paused",
  "host_seeked",
  "prepared",
  "buffering",
  "blocker_timeout",
  "host_disconnected",
  "host_reconnected",
  "host_transferred",
  "host_left",
  "host_lost",
  "participant_joined",
  "participant_left",
  "participant_removed",
  "next_scheduled",
  "next_cancelled",
  "next_selected",
  "next_unavailable",
  "media_ended",
  "policy_changed",
  "host_ended",
  "expired",
  "server_changed",
  "feature_disabled",
] as const;
export type RoomReason = (typeof ROOM_REASONS)[number];

/** Reasons carried by a terminal `ended` event. Minimal ones carry no snapshot. */
export const TERMINAL_REASONS = [
  "host_ended",
  "host_lost",
  "expired",
  "server_changed",
  "feature_disabled",
  "left",
  "removed",
  "access_denied",
  "replaced",
  "identity_changed",
] as const;
export type TerminalReason = (typeof TERMINAL_REASONS)[number];
export const MINIMAL_TERMINAL_REASONS: readonly TerminalReason[] = ["removed", "access_denied", "replaced", "identity_changed"];

export const PRESENCE_ERRORS = [
  "autoplay_blocked",
  "media_error",
  "network_error",
  "unsupported_media",
  "access_denied",
  "stream_unavailable",
] as const;
export type PresenceError = (typeof PRESENCE_ERRORS)[number];

export type MediaIdentity = {
  serverMachineId: string;
  ratingKey: string;
  mediaId: string;
  partId: string;
};

export type RoomAnchor = { positionMs: number; effectiveAtMs: number; rate: 1 };

export type RoomParticipant = {
  participantId: string;
  displayName: string;
  connected: boolean;
  ready: boolean;
  buffering: boolean;
  blocking: boolean;
  inLobby?: boolean;
  /** v1 addition to the shared contract sketch: last reported bounded local error. */
  error: PresenceError | null;
};

export type RoomControlMode = "everyone" | "host_only";

export type RoomLastAction = {
  actorName: string;
  type: "play" | "pause" | "seek";
  positionMs?: number;
  atMs: number;
};

export type RoomSyncStatus = {
  stage: "capturing" | "aligning" | "decision";
  missingParticipantIds: string[];
  canContinue: boolean;
  needsPosition: boolean;
  lastConfirmedPositionMs?: number;
};

export type RoomSnapshot = {
  protocolVersion: 1;
  roomId: string;
  epoch: string;
  revision: number;
  presenceRevision: number;
  mediaGeneration: number;
  preparationGeneration: number;
  serverNowMs: number;
  hostParticipantId: string | null;
  phase: RoomPhase;
  reason: RoomReason | null;
  resumeAfterPrepare: boolean;
  nextCountdown: { deadlineMs: number } | null;
  /** v1 addition: room auto-advance policy & playback control mode. */
  policy: { autoAdvance: boolean; controlMode?: RoomControlMode };
  media: MediaIdentity;
  durationMs: number;
  anchor: RoomAnchor;
  sync?: RoomSyncStatus;
  largeDrift?: boolean;
  /** Ordered by server join ordinal, participant ID tie-break. */
  participants: RoomParticipant[];
  lastAction?: RoomLastAction | null;
  invitedUserIds?: string[];
  openToServer?: boolean;
  privateShowingId?: string;
};

export type RoomMembership = {
  participantId: string;
  membershipVersion: number;
  nextCommandSequence: number;
  nextPresenceSequence: number;
};

/** High-entropy invite secret plus human-friendly 6-char TV room code. */
export type RoomInvitation = { secret: string; shortCode?: string; expiresAtMs: number };

/** Response of create, join, GET room and takeover. */
export type RoomEnvelope = {
  snapshot: RoomSnapshot;
  membership: RoomMembership;
  invitation: RoomInvitation | null;
};

export type ClockSample = {
  protocolVersion: 1;
  epoch: string;
  receivedAtMs: number;
  sentAtMs: number;
};

/** Retry envelope for create/join/invitation mutations. */
export type MutationEnvelope = { requestId: string; epoch: string; expiresAtMs: number };

export type CreateRoomRequest = MutationEnvelope & {
  media: { ratingKey: string; mediaId: string; partId: string };
  startPositionMs: number;
  autoAdvance?: boolean;
  invitedUserIds?: string[];
  openToServer?: boolean;
  controlMode?: RoomControlMode;
  privateShowingId?: string;
};

export type JoinRoomRequest = MutationEnvelope &
  ({ invite: string } | { code: string } | { roomId: string; takeover: true });

export type InvitationRequest = MutationEnvelope & {
  membershipVersion: number;
  action: "rotate" | "revoke";
};

export type LeaveRequest = { epoch: string; membershipVersion: number };

export type RoomCommand =
  | { type: "play"; payload: Record<string, never> }
  | { type: "pause"; payload: Record<string, never> }
  | { type: "resync"; payload: Record<string, never> }
  | { type: "continue-without"; payload: Record<string, never> }
  | { type: "seek"; payload: { positionMs: number } }
  | { type: "select-next"; payload: { delayMs: number } }
  | { type: "cancel-next"; payload: Record<string, never> }
  | { type: "transfer-host"; payload: { participantId: string } }
  | { type: "remove-participant"; payload: { participantId: string } }
  | { type: "set-policy"; payload: { autoAdvance: boolean; controlMode?: RoomControlMode; openToServer?: boolean } }
  | { type: "delete-chat-message"; payload: { messageId: string } }
  | { type: "kick-chatter"; payload: { senderId: string } }
  | { type: "end"; payload: Record<string, never> };
export type RoomCommandType = RoomCommand["type"];

export type CommandEnvelope = {
  commandId: string;
  commandSequence: number;
  membershipVersion: number;
  epoch: string;
  mediaGeneration: number;
  expectedRevision: number;
} & RoomCommand;

export type CommandResult = { accepted: true; snapshot: RoomSnapshot };

export type PresenceReport = {
  epoch: string;
  membershipVersion: number;
  mediaGeneration: number;
  preparationGeneration: number;
  presenceSequence: number;
  /** Owned Plex playback session of this device's current player; validated server-side. */
  playbackSessionId: string | null;
  positionMs: number | null;
  positionObservedAtMs?: number;
  captureGeneration?: number;
  ready: boolean;
  buffering: boolean;
  /** Deliberate local quality/track replacement: become nonblocking and unready first. */
  replacingSource: boolean;
  /** The user is still in the room, with no active room player. */
  inLobby?: boolean;
  error: PresenceError | null;
};

export type PresenceResult = {
  ack: { presenceSequence: number; epoch: string; serverNowMs: number; ignored: boolean };
  snapshot: RoomSnapshot;
};

export type HeartbeatEvent = {
  protocolVersion: 1;
  roomId: string;
  epoch: string;
  serverNowMs: number;
  revision: number;
  presenceRevision: number;
};

export type EndedEvent = {
  protocolVersion: 1;
  roomId: string;
  epoch: string;
  reason: TerminalReason;
  /** Present only for non-minimal reasons (final authorized snapshot). */
  snapshot?: RoomSnapshot;
};

export const SSE_EVENTS = [
  "snapshot",
  "heartbeat",
  "ended",
  "chat_message",
  "chat_reaction",
  "chat_deleted",
  "floating_reaction",
  "chat_roster",
  "now_playing",
] as const;

export const ERROR_STATUS = {
  invalid_request: 400,
  unsupported_protocol: 400,
  unauthenticated: 401,
  bearer_unsupported: 401,
  identity_ambiguous: 401,
  server_changed: 401,
  csrf_rejected: 403,
  forbidden: 403,
  not_host: 403,
  media_forbidden: 403,
  removed: 403,
  not_found: 404,
  method_not_allowed: 405,
  stale_epoch: 409,
  stale_revision: 409,
  stale_membership: 409,
  stale_generation: 409,
  identity_version_mismatch: 409,
  wrong_phase: 409,
  participants_not_ready: 409,
  command_conflict: 409,
  command_result_expired: 409,
  request_conflict: 409,
  takeover_required: 409,
  room_ended: 410,
  membership_ended: 410,
  request_expired: 410,
  payload_too_large: 413,
  unsupported_media_type: 415,
  media_unsupported: 422,
  media_mismatch: 422,
  rate_limited: 429,
  capacity_exceeded: 429,
  feature_disabled: 503,
  upstream_unavailable: 503,
} as const;
export type RoomErrorCode = keyof typeof ERROR_STATUS;

export type RoomErrorBody = {
  error: { code: RoomErrorCode; message: string };
  /** Current authorized snapshot for stale/conflict errors. */
  snapshot?: RoomSnapshot;
};

// ---------------------------------------------------------------------------
// Time helpers shared by coordinator and clients.

/** Authoritative content position at `serverNowMs`; never earlier than the anchor. */
export function targetPositionMs(
  snapshot: Pick<RoomSnapshot, "phase" | "anchor" | "durationMs">,
  serverNowMs: number
): number {
  const { positionMs, effectiveAtMs } = snapshot.anchor;
  const elapsed = snapshot.phase === "playing" ? Math.max(0, serverNowMs - effectiveAtMs) : 0;
  return Math.min(Math.max(positionMs + elapsed, 0), snapshot.durationMs);
}

/** Four-timestamp estimate; returns null for implausible samples. */
export function estimateClock(sample: Pick<ClockSample, "receivedAtMs" | "sentAtMs">, c0: number, c3: number) {
  const { receivedAtMs: s1, sentAtMs: s2 } = sample;
  const rttMs = c3 - c0 - (s2 - s1);
  if (![s1, s2, c0, c3].every(Number.isFinite) || c3 < c0 || s2 < s1 || rttMs < 0) return null;
  return { offsetMs: (s1 - c0 + (s2 - c3)) / 2, rttMs, uncertaintyMs: rttMs / 2 };
}

// ---------------------------------------------------------------------------
// Runtime validation. Every parser rejects unknown extra shapes it cannot use.

export type Parsed<T> = { ok: true; value: T } | { ok: false; message: string };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const RATING_KEY = /^[0-9]{1,12}$/;
const INVITE = /^[A-Za-z0-9_-]{43}$/;
const ROOM_CODE = /^[A-HJ-NP-Z2-9]{6}$/;

export const isUuid = (value: unknown): value is string => typeof value === "string" && UUID.test(value);
export const isInviteSecret = (value: unknown): value is string => typeof value === "string" && INVITE.test(value);
export const normalizeRoomCode = (value: string): string => value.toUpperCase().replace(/[^A-Z0-9]/g, "");
export const isRoomCode = (value: unknown): value is string =>
  typeof value === "string" && ROOM_CODE.test(normalizeRoomCode(value));
export const isRatingKey = (value: unknown): value is string => typeof value === "string" && RATING_KEY.test(value);
const isCount = (value: unknown, max = Number.MAX_SAFE_INTEGER): value is number =>
  typeof value === "number" && Number.isSafeInteger(value) && value >= 0 && value <= max;
const isRecord = (value: unknown): value is Record<string, unknown> =>
  !!value && typeof value === "object" && !Array.isArray(value);
const isEmptyPayload = (value: unknown) => isRecord(value) && Object.keys(value).length === 0;

const fail = <T>(message: string): Parsed<T> => ({ ok: false, message });

function parseMutation(body: Record<string, unknown>): Parsed<MutationEnvelope> {
  if (!isUuid(body.requestId)) return fail("requestId must be a UUID");
  if (!isUuid(body.epoch)) return fail("epoch must be a UUID");
  if (!isCount(body.expiresAtMs)) return fail("expiresAtMs must be a non-negative integer");
  return { ok: true, value: { requestId: body.requestId, epoch: body.epoch, expiresAtMs: body.expiresAtMs } };
}

export function parseCreateRoom(body: unknown): Parsed<CreateRoomRequest> {
  if (!isRecord(body)) return fail("Body must be an object");
  const envelope = parseMutation(body);
  if (!envelope.ok) return envelope;
  const media = body.media;
  if (!isRecord(media) || !isRatingKey(media.ratingKey) || !isRatingKey(media.mediaId) || !isRatingKey(media.partId))
    return fail("media must identify ratingKey, mediaId and partId");
  if (!isCount(body.startPositionMs)) return fail("startPositionMs must be a non-negative integer");
  if (body.autoAdvance !== undefined && typeof body.autoAdvance !== "boolean") return fail("autoAdvance must be boolean");
  let invitedUserIds: string[] | undefined;
  if (body.invitedUserIds !== undefined) {
    if (!Array.isArray(body.invitedUserIds) || !body.invitedUserIds.every((id) => typeof id === "string" && id.trim().length > 0))
      return fail("invitedUserIds must be an array of user IDs");
    invitedUserIds = [...new Set(body.invitedUserIds.map((id) => id.trim()))].slice(0, 32);
  }
  let openToServer: boolean | undefined;
  if (body.openToServer !== undefined) {
    if (typeof body.openToServer !== "boolean") return fail("openToServer must be boolean");
    openToServer = body.openToServer;
  }
  let controlMode: RoomControlMode | undefined;
  if (body.controlMode !== undefined) {
    if (body.controlMode !== "everyone" && body.controlMode !== "host_only")
      return fail("controlMode must be everyone or host_only");
    controlMode = body.controlMode;
  }
  let privateShowingId: string | undefined;
  if (body.privateShowingId !== undefined) {
    if (typeof body.privateShowingId !== "string" || !/^[A-Za-z0-9_-]{1,64}$/.test(body.privateShowingId))
      return fail("privateShowingId must be a valid identifier");
    privateShowingId = body.privateShowingId;
  }
  return {
    ok: true,
    value: {
      ...envelope.value,
      media: { ratingKey: media.ratingKey, mediaId: media.mediaId, partId: media.partId },
      startPositionMs: body.startPositionMs,
      ...(body.autoAdvance !== undefined ? { autoAdvance: body.autoAdvance } : {}),
      ...(invitedUserIds !== undefined ? { invitedUserIds } : {}),
      ...(openToServer !== undefined ? { openToServer } : {}),
      ...(controlMode !== undefined ? { controlMode } : {}),
      ...(privateShowingId !== undefined ? { privateShowingId } : {}),
    },
  };
}

export function parseJoinRoom(body: unknown): Parsed<JoinRoomRequest> {
  if (!isRecord(body)) return fail("Body must be an object");
  const envelope = parseMutation(body);
  if (!envelope.ok) return envelope;
  if ("invite" in body) {
    if (!isInviteSecret(body.invite) || "roomId" in body || "code" in body) return fail("invite is invalid");
    return { ok: true, value: { ...envelope.value, invite: body.invite } };
  }
  if ("code" in body) {
    if (!isRoomCode(body.code) || "roomId" in body) return fail("code is invalid");
    return { ok: true, value: { ...envelope.value, code: normalizeRoomCode(body.code) } };
  }
  if (!isUuid(body.roomId) || body.takeover !== true) return fail("Provide an invite, room code, or roomId with takeover");
  return { ok: true, value: { ...envelope.value, roomId: body.roomId, takeover: true } };
}

export function parseInvitation(body: unknown): Parsed<InvitationRequest> {
  if (!isRecord(body)) return fail("Body must be an object");
  const envelope = parseMutation(body);
  if (!envelope.ok) return envelope;
  if (!isCount(body.membershipVersion)) return fail("membershipVersion must be an integer");
  if (body.action !== "rotate" && body.action !== "revoke") return fail("action must be rotate or revoke");
  return { ok: true, value: { ...envelope.value, membershipVersion: body.membershipVersion, action: body.action } };
}

export function parseLeave(body: unknown): Parsed<LeaveRequest> {
  if (!isRecord(body) || !isUuid(body.epoch) || !isCount(body.membershipVersion))
    return fail("epoch and membershipVersion are required");
  return { ok: true, value: { epoch: body.epoch, membershipVersion: body.membershipVersion } };
}

function parseCommandBody(type: unknown, payload: unknown): Parsed<RoomCommand> {
  switch (type) {
    case "play":
    case "pause":
    case "resync":
    case "continue-without":
    case "cancel-next":
    case "end":
      return isEmptyPayload(payload) ? { ok: true, value: { type, payload: {} } } : fail(`${type} takes no payload`);
    case "seek":
      return isRecord(payload) && isCount(payload.positionMs) && Object.keys(payload).length === 1
        ? { ok: true, value: { type, payload: { positionMs: payload.positionMs } } }
        : fail("seek requires an integer positionMs");
    case "select-next":
      return isRecord(payload) && isCount(payload.delayMs, 60000) && Object.keys(payload).length === 1
        ? { ok: true, value: { type, payload: { delayMs: payload.delayMs } } }
        : fail("select-next requires delayMs between 0 and 60000");
    case "transfer-host":
    case "remove-participant":
      return isRecord(payload) && isUuid(payload.participantId) && Object.keys(payload).length === 1
        ? { ok: true, value: { type, payload: { participantId: payload.participantId } } }
        : fail(`${type} requires a participantId`);
    case "set-policy": {
      if (!isRecord(payload) || typeof payload.autoAdvance !== "boolean") return fail("set-policy requires autoAdvance");
      const { autoAdvance, controlMode, openToServer } = payload;
      if (controlMode !== undefined && controlMode !== "everyone" && controlMode !== "host_only") return fail("controlMode must be everyone or host_only");
      if (openToServer !== undefined && typeof openToServer !== "boolean") return fail("openToServer must be boolean");
      if (Object.keys(payload).some((key) => key !== "autoAdvance" && key !== "controlMode" && key !== "openToServer")) return fail("Unknown room policy");
      return { ok: true, value: { type, payload: {
        autoAdvance,
        ...(controlMode !== undefined ? { controlMode } : {}),
        ...(openToServer !== undefined ? { openToServer } : {}),
      } } };
    }
    case "delete-chat-message":
      return isRecord(payload) && isUuid(payload.messageId) && Object.keys(payload).length === 1
        ? { ok: true, value: { type, payload: { messageId: payload.messageId } } }
        : fail("delete-chat-message requires a messageId");
    case "kick-chatter":
      return isRecord(payload) && typeof payload.senderId === "string" && payload.senderId.trim().length > 0 && payload.senderId.length <= 128 && Object.keys(payload).length === 1
        ? { ok: true, value: { type, payload: { senderId: payload.senderId.trim() } } }
        : fail("kick-chatter requires a senderId");
    default:
      return fail("Unknown command type");
  }
}

export function parseCommand(body: unknown): Parsed<CommandEnvelope> {
  if (!isRecord(body)) return fail("Body must be an object");
  if (!isUuid(body.commandId)) return fail("commandId must be a UUID");
  if (!isUuid(body.epoch)) return fail("epoch must be a UUID");
  for (const field of ["commandSequence", "membershipVersion", "mediaGeneration", "expectedRevision"] as const) {
    if (!isCount(body[field])) return fail(`${field} must be a non-negative integer`);
  }
  const command = parseCommandBody(body.type, body.payload);
  if (!command.ok) return command;
  return {
    ok: true,
    value: {
      commandId: body.commandId,
      commandSequence: body.commandSequence as number,
      membershipVersion: body.membershipVersion as number,
      epoch: body.epoch,
      mediaGeneration: body.mediaGeneration as number,
      expectedRevision: body.expectedRevision as number,
      ...command.value,
    },
  };
}

export function parsePresence(body: unknown): Parsed<PresenceReport> {
  if (!isRecord(body)) return fail("Body must be an object");
  if (!isUuid(body.epoch)) return fail("epoch must be a UUID");
  for (const field of ["membershipVersion", "mediaGeneration", "preparationGeneration", "presenceSequence"] as const) {
    if (!isCount(body[field])) return fail(`${field} must be a non-negative integer`);
  }
  if (body.playbackSessionId !== null && !isUuid(body.playbackSessionId)) return fail("playbackSessionId must be a UUID or null");
  if (body.positionMs !== null && !isCount(body.positionMs)) return fail("positionMs must be a non-negative integer or null");
  const { positionObservedAtMs, captureGeneration } = body;
  if (positionObservedAtMs !== undefined && !isCount(positionObservedAtMs)) return fail("positionObservedAtMs is invalid");
  if (captureGeneration !== undefined && !isCount(captureGeneration)) return fail("captureGeneration is invalid");
  for (const field of ["ready", "buffering", "replacingSource"] as const) {
    if (typeof body[field] !== "boolean") return fail(`${field} must be boolean`);
  }
  const { inLobby } = body;
  if (inLobby !== undefined && typeof inLobby !== "boolean") return fail("inLobby must be boolean");
  if (body.error !== null && !PRESENCE_ERRORS.includes(body.error as PresenceError)) return fail("error is not a known value");
  return {
    ok: true,
    value: {
      epoch: body.epoch,
      membershipVersion: body.membershipVersion as number,
      mediaGeneration: body.mediaGeneration as number,
      preparationGeneration: body.preparationGeneration as number,
      presenceSequence: body.presenceSequence as number,
      playbackSessionId: body.playbackSessionId as string | null,
      positionMs: body.positionMs as number | null,
      ...(positionObservedAtMs !== undefined ? { positionObservedAtMs } : {}),
      ...(captureGeneration !== undefined ? { captureGeneration } : {}),
      ready: body.ready as boolean,
      buffering: body.buffering as boolean,
      replacingSource: body.replacingSource as boolean,
      ...(inLobby !== undefined ? { inLobby } : {}),
      error: body.error as PresenceError | null,
    },
  };
}

/** Client-side guard for received snapshots (rejects unknown protocol versions). */
export function parseSnapshot(value: unknown): Parsed<RoomSnapshot> {
  if (!isRecord(value)) return fail("Snapshot must be an object");
  if (value.protocolVersion !== PROTOCOL_VERSION) return fail("Unsupported room protocol version");
  if (!isUuid(value.roomId) || !isUuid(value.epoch)) return fail("Snapshot identity is invalid");
  for (const field of ["revision", "presenceRevision", "mediaGeneration", "preparationGeneration", "serverNowMs", "durationMs"] as const) {
    if (!isCount(value[field])) return fail(`${field} is invalid`);
  }
  if (!["lobby", "preparing", "paused", "playing", "ended"].includes(value.phase as string)) return fail("phase is invalid");
  const anchor = value.anchor;
  if (!isRecord(anchor) || !isCount(anchor.positionMs) || !isCount(anchor.effectiveAtMs) || anchor.rate !== 1)
    return fail("anchor is invalid");
  const media = value.media;
  if (!isRecord(media) || !(["serverMachineId", "ratingKey", "mediaId", "partId"] as const).every((key) => typeof media[key] === "string" && media[key] !== ""))
    return fail("media is invalid");
  if (value.hostParticipantId !== null && !isUuid(value.hostParticipantId)) return fail("hostParticipantId is invalid");
  if (
    !Array.isArray(value.participants) ||
    value.participants.length > ROOM_POLICY.maxParticipants ||
    !value.participants.every(
      (participant) =>
        isRecord(participant) &&
        isUuid(participant.participantId) &&
        typeof participant.displayName === "string" &&
        (participant.inLobby === undefined || typeof participant.inLobby === "boolean") &&
        (["connected", "ready", "buffering", "blocking"] as const).every((key) => typeof participant[key] === "boolean")
    )
  )
    return fail("participants are invalid");
  const { sync, largeDrift } = value;
  if (largeDrift !== undefined && typeof largeDrift !== "boolean") return fail("largeDrift is invalid");
  if (sync !== undefined && (!isRecord(sync) ||
      (sync.stage !== "capturing" && sync.stage !== "aligning" && sync.stage !== "decision") ||
      !Array.isArray(sync.missingParticipantIds) || sync.missingParticipantIds.length > ROOM_POLICY.maxParticipants ||
      !sync.missingParticipantIds.every(isUuid) || typeof sync.canContinue !== "boolean" ||
      typeof sync.needsPosition !== "boolean" ||
      (sync.lastConfirmedPositionMs !== undefined && !isCount(sync.lastConfirmedPositionMs)))) return fail("sync is invalid");
  return { ok: true, value: value as RoomSnapshot };
}

// ---------------------------------------------------------------------------
// Companion Chat parsers.

const ALLOWED_ACCENTS = new Set<string>(CHAT_ACCENT_COLORS);

export function sanitizeChatNickname(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const cleaned = value.replace(/[\r\n\t]+/g, " ").replace(/\s+/g, " ").trim();
  if (!cleaned || cleaned.length > ROOM_POLICY.maxChatNicknameLength) return null;
  return cleaned;
}

export function isChatAccentColor(value: unknown): value is ChatAccentColor {
  return typeof value === "string" && ALLOWED_ACCENTS.has(value);
}

export function isChatEmoji(value: unknown): value is string {
  if (typeof value !== "string") return false;
  const trimmed = value.trim();
  if (!trimmed || trimmed.length > 16) return false;
  // Reject control characters and ASCII alphanumerics so reaction keys are actual emoji/symbols.
  return !/[\p{Cc}\p{Cs}a-zA-Z0-9\s]/u.test(trimmed);
}

export type ChatJoinRequest = (
  | { code: string }
  | { invite: string }
  | { roomId: string }
) & {
  displayName?: string;
  accentColor?: ChatAccentColor;
};

export type FloatingReactionRequest = { action: "floating-reaction"; emoji: string; originId?: string };

export type ChatActionRequest =
  | { action: "send"; body: string }
  | { action: "react"; messageId: string; emoji: string }
  | FloatingReactionRequest
  | { action: "profile"; displayName?: string; accentColor?: ChatAccentColor }
  | { action: "delete"; messageId: string }
  | { action: "kick"; senderId: string };

export function parseChatJoin(body: unknown): Parsed<ChatJoinRequest> {
  if (!isRecord(body)) return fail("Body must be an object");
  let displayName: string | undefined;
  if (body.displayName !== undefined && body.displayName !== "") {
    const clean = sanitizeChatNickname(body.displayName);
    if (!clean) return fail(`displayName must be 1 to ${ROOM_POLICY.maxChatNicknameLength} characters`);
    displayName = clean;
  }
  let accentColor: ChatAccentColor | undefined;
  if (body.accentColor !== undefined) {
    if (!isChatAccentColor(body.accentColor)) return fail("accentColor is invalid");
    accentColor = body.accentColor;
  }
  const extra = {
    ...(displayName !== undefined ? { displayName } : {}),
    ...(accentColor !== undefined ? { accentColor } : {}),
  };
  if ("code" in body) {
    if (!isRoomCode(body.code) || "invite" in body || "roomId" in body) return fail("Enter a valid 6-character room code.");
    return { ok: true, value: { code: normalizeRoomCode(body.code), ...extra } };
  }
  if ("invite" in body) {
    if (!isInviteSecret(body.invite) || "roomId" in body) return fail("Invitation is invalid.");
    return { ok: true, value: { invite: body.invite, ...extra } };
  }
  if ("roomId" in body && isUuid(body.roomId)) {
    return { ok: true, value: { roomId: body.roomId, ...extra } };
  }
  return fail("Provide a 6-character room code, invite secret, or roomId.");
}

export function parseChatAction(body: unknown): Parsed<ChatActionRequest> {
  if (!isRecord(body) || typeof body.action !== "string") return fail("action is required");
  switch (body.action) {
    case "send": {
      if (typeof body.body !== "string") return fail("Message text is required.");
      const text = body.body.replace(/\r\n?/g, "\n").trim();
      if (!text) return fail("Message cannot be empty.");
      if (text.length > ROOM_POLICY.maxChatBodyLength) {
        return fail(`Message cannot exceed ${ROOM_POLICY.maxChatBodyLength} characters.`);
      }
      return { ok: true, value: { action: "send", body: text } };
    }
    case "react": {
      if (!isUuid(body.messageId)) return fail("messageId must be a UUID.");
      if (!isChatEmoji(body.emoji)) return fail("emoji is invalid.");
      return { ok: true, value: { action: "react", messageId: body.messageId, emoji: body.emoji.trim() } };
    }
    case "floating-reaction": {
      if (!isChatEmoji(body.emoji)) return fail("emoji is invalid.");
      const originId = body.originId;
      if (originId !== undefined && (typeof originId !== "string" || !/^[a-f0-9]{32}$/.test(originId))) {
        return fail("originId is invalid.");
      }
      return {
        ok: true,
        value: { action: "floating-reaction", emoji: body.emoji.trim(), ...(originId ? { originId } : {}) },
      };
    }
    case "profile": {
      let displayName: string | undefined;
      if (body.displayName !== undefined) {
        const clean = sanitizeChatNickname(body.displayName);
        if (!clean) return fail(`displayName must be 1 to ${ROOM_POLICY.maxChatNicknameLength} characters`);
        displayName = clean;
      }
      let accentColor: ChatAccentColor | undefined;
      if (body.accentColor !== undefined) {
        if (!isChatAccentColor(body.accentColor)) return fail("accentColor is invalid");
        accentColor = body.accentColor;
      }
      if (displayName === undefined && accentColor === undefined) {
        return fail("Provide displayName or accentColor to update.");
      }
      return {
        ok: true,
        value: {
          action: "profile",
          ...(displayName !== undefined ? { displayName } : {}),
          ...(accentColor !== undefined ? { accentColor } : {}),
        },
      };
    }
    case "delete": {
      if (!isUuid(body.messageId)) return fail("messageId must be a UUID.");
      return { ok: true, value: { action: "delete", messageId: body.messageId } };
    }
    case "kick": {
      if (typeof body.senderId !== "string" || !body.senderId.trim() || body.senderId.length > 128) {
        return fail("senderId is required.");
      }
      return { ok: true, value: { action: "kick", senderId: body.senderId.trim() } };
    }
    default:
      return fail("Unknown chat action.");
  }
}

export function formatPlaybackTimestamp(ms: number | null | undefined): string | null {
  if (ms === null || ms === undefined || !Number.isFinite(ms) || ms < 0) return null;
  const totalSeconds = Math.floor(ms / 1000);
  const hrs = Math.floor(totalSeconds / 3600);
  const mins = Math.floor((totalSeconds % 3600) / 60);
  const secs = totalSeconds % 60;
  if (hrs > 0) {
    return `${hrs}:${String(mins).padStart(2, "0")}:${String(secs).padStart(2, "0")}`;
  }
  return `${mins}:${String(secs).padStart(2, "0")}`;
}
