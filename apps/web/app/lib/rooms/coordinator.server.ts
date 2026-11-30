import { createHash, randomBytes, randomUUID } from "node:crypto";
import { getServerConfig } from "~/lib/config/server-config.server";
import { env } from "~/lib/env.server";
import { imageUrl } from "~/lib/native/catalog.server";
import { buildBackdropUrl, buildPosterUrl } from "~/lib/plex/images";
import { onDeviceIdentityEnded } from "~/lib/native/device-store.server";
import { ownedPlaybackSession } from "~/lib/plex/playback-session.server";
import { authorizeMedia, resolveNextMedia, type AuthorizedMedia } from "./media-access.server";
import { resolveRoomPrincipal, type PlaybackPrincipal } from "./principal.server";
import { defaultAccentColorFor, type ChatIdentity } from "./chat.server";
import { saveArchivedRoom } from "./history.server";
import {
  ERROR_STATUS,
  MINIMAL_TERMINAL_REASONS,
  PROTOCOL_VERSION,
  ROOM_POLICY,
  formatPlaybackTimestamp,
  normalizeRoomCode,
  targetPositionMs,
  type ArchivedRoomDetail,
  type ArchivedRoomParticipant,
  type ChatActionRequest,
  type ChatBootstrap,
  type ChatDeletedEvent,
  type ChatJoinRequest,
  type ChatMessage,
  type ChatNowPlaying,
  type ChatReactionUpdate,
  type ChatRosterMember,
  type ChatSender,
  type CommandEnvelope,
  type CommandResult,
  type CreateRoomRequest,
  type EndedEvent,
  type FloatingReactionEvent,
  type HeartbeatEvent,
  type InvitationRequest,
  type JoinRoomRequest,
  type LeaveRequest,
  type MediaIdentity,
  type PresenceReport,
  type PresenceResult,
  type RoomControlMode,
  type RoomEnvelope,
  type RoomErrorBody,
  type RoomErrorCode,
  type RoomInvitation,
  type RoomLastAction,
  type RoomParticipant,
  type RoomPhase,
  type RoomReason,
  type RoomSnapshot,
  type RoomSyncStatus,
  type ShowingTitleEntry,
  type TerminalReason,
} from "./protocol";

export type MemberPlaybackContext = {
  roomId: string;
  ratingKey: string;
  mediaId: string;
  partId: string;
  targetPositionMs: number;
  phase: RoomPhase;
  isHost: boolean;
  holdingPosition?: boolean;
};

export type ActiveRoomSummary = {
  roomId: string;
  phase: RoomPhase;
  ratingKey: string;
  title: string;
  subtitle: string | null;
  posterUrl: string | null;
  backdropUrl: string | null;
  hostName: string;
  memberCount: number;
  participants: string[];
  joinSecret: string;
  shortCode: string | null;
  invited: boolean;
  openToServer: boolean;
  controlMode: RoomControlMode;
  createdAtMs: number;
};

export type CoordinatorResponse<T = unknown> = { status: number; body: T };

type CachedResponse = CoordinatorResponse<unknown>;
type CommandCacheEntry = { digest: string; response: CachedResponse; expiresAtMs: number };
type MutationCacheEntry = { digest: string; expiresAtMs: number; response: Promise<CachedResponse> };

type Subscriber = {
  controller: ReadableStreamDefaultController<Uint8Array>;
  request: Request;
  principal: PlaybackPrincipal;
  closed: boolean;
  pendingSnapshot: RoomSnapshot | null;
  backedUpAtMs: number | null;
  nextHeartbeatAtMs: number;
  nextAuthAtMs: number;
  nextMediaAtMs: number;
  validatingAuth: boolean;
  validatingMedia: boolean;
  cleanup: () => void;
};

type ParticipantRecord = RoomParticipant & {
  userId: string;
  deviceSessionId: string;
  membershipVersion: number;
  joinOrdinal: number;
  active: boolean;
  principal: PlaybackPrincipal;
  lastPresenceAtMs: number;
  positionSample: { atMs: number; positionMs: number } | null;
  supportsSync: boolean;
  lastPresenceSequence: number;
  lastCommandSequence: number;
  playbackSessionId: string | null;
  playbackGeneration: number;
  blockerStartedAtMs: number | null;
  subscriber: Subscriber | null;
};

type FormerMembership = { userId: string; deviceSessionId: string; removed: boolean };

type ChatSubscriber = {
  controller: ReadableStreamDefaultController<Uint8Array>;
  closed: boolean;
  nextHeartbeatAtMs: number;
  cleanup: () => void;
};

type ChatCompanionRecord = {
  senderId: string;
  kind: "plex" | "guest";
  plexUserId?: string;
  displayName: string;
  avatarUrl: string | null;
  accentColor: string;
  joinedAtMs: number;
  subscriber: ChatSubscriber | null;
};

type ChatProfileOverride = {
  displayName?: string;
  accentColor?: string;
};

type SyncRound = {
  stage: RoomSyncStatus["stage"];
  required: Set<string>;
  positions: Map<string, number>;
  missingParticipantIds: string[];
  captureUntilMs: number;
  decisionAtMs: number;
  needsPosition: boolean;
};

type RoomRecord = {
  roomId: string;
  revision: number;
  presenceRevision: number;
  mediaGeneration: number;
  preparationGeneration: number;
  hostParticipantId: string | null;
  hostUserId: string;
  hostName: string;
  privateShowingId: string | null;
  startedWallClockMs: number;
  titles: ShowingTitleEntry[];
  participantUserIds: Set<string>;
  participantLedger: Map<string, ArchivedRoomParticipant>;
  messages: ChatMessage[];
  nextChatSeq: number;
  chatCompanions: Map<string, ChatCompanionRecord>;
  chatProfiles: Map<string, ChatProfileOverride>;
  bannedChatSenderIds: Set<string>;
  phase: RoomPhase;
  reason: RoomReason | null;
  resumeAfterPrepare: boolean;
  sync: SyncRound | null;
  lastConfirmedPositionMs: number | null;
  largeDriftSinceMs: number | null;
  largeDrift: boolean;
  nextCountdown: { deadlineMs: number } | null;
  pendingNext: AuthorizedMedia | null;
  /** mediaGeneration whose countdown the host cancelled; automatic scheduling stays off for it. */
  nextCancelledGeneration: number | null;
  advancing: boolean;
  policy: { autoAdvance: boolean; controlMode: RoomControlMode };
  media: MediaIdentity;
  durationMs: number;
  anchor: { positionMs: number; effectiveAtMs: number; rate: 1 };
  participants: Map<string, ParticipantRecord>;
  invitedUserIds: Set<string>;
  openToServer: boolean;
  lastAction: RoomLastAction | null;
  formerMemberships: FormerMembership[];
  bannedUserIds: Set<string>;
  nextJoinOrdinal: number;
  invite: (RoomInvitation & { hash: string; shortCode: string }) | null;
  createdAtMs: number;
  endedAtMs: number | null;
  emptySinceMs: number | null;
  hostGraceStartedAtMs: number | null;
  commandResults: Map<string, CommandCacheEntry>;
  lock: Promise<void>;
};

type RateBucket = { startedAtMs: number; count: number };

const MUTATION_CACHE_LIMIT = ROOM_POLICY.maxRooms * ROOM_POLICY.commandResultsPerRoom;
const SWEEP_INTERVAL_MS = 750;
const MAX_FORMER_MEMBERSHIPS = ROOM_POLICY.maxParticipants * 16;
// Bounded re-authorization when members join or leave while next-item access checks are in flight.
const ADVANCE_AUTHORIZATION_ATTEMPTS = 3;
// Due one sweep early so the observed gap stays within sseHeartbeatMs despite tick quantization.
const HEARTBEAT_DUE_MS = ROOM_POLICY.sseHeartbeatMs - SWEEP_INTERVAL_MS;
const encoder = new TextEncoder();

function digest(value: unknown): string {
  return createHash("sha256").update(JSON.stringify(value)).digest("hex");
}

function inviteHash(secret: string): string {
  return createHash("sha256").update(secret).digest("hex");
}

function failure(code: RoomErrorCode, message: string, snapshot?: RoomSnapshot): CoordinatorResponse<RoomErrorBody> {
  return { status: ERROR_STATUS[code], body: { error: { code, message }, ...(snapshot ? { snapshot } : {}) } };
}

function success<T>(body: T, status = 200): CoordinatorResponse<T> {
  return { status, body };
}

function bindingKey(userId: string, deviceSessionId: string): string {
  return `${userId}\u0000${deviceSessionId}`;
}

function commandKey(participantId: string, commandId: string): string {
  return `${participantId}:${commandId}`;
}

function samePrincipal(left: PlaybackPrincipal, right: PlaybackPrincipal): boolean {
  return left.userId === right.userId && left.deviceSessionId === right.deviceSessionId && left.identityVersion === right.identityVersion;
}

function titleEntryFromAuthorized(access: AuthorizedMedia, startedAtMs: number): ShowingTitleEntry {
  const meta = access.metadata as Partial<AuthorizedMedia["metadata"]> | undefined;
  const isEpisode = meta?.type === "episode";
  const subtitle = isEpisode && meta?.grandparentTitle
    ? `${meta.grandparentTitle}${meta.parentIndex != null && meta.index != null ? ` (S${meta.parentIndex} E${meta.index})` : ""}`
    : meta?.year
      ? String(meta.year)
      : null;
  const posterPath = isEpisode ? (meta?.grandparentThumb || meta?.thumb) : meta?.thumb;
  return {
    ratingKey: access.media.ratingKey,
    title: meta?.title || "Watch Together",
    subtitle,
    posterUrl: posterPath ? buildPosterUrl(posterPath) : null,
    startedAtMs,
  };
}

const SYSTEM_SENDER: ChatSender = {
  senderId: "system",
  kind: "system",
  displayName: "Watchtower",
  avatarUrl: null,
  accentColor: "#f59e0b",
};

export class RoomCoordinator {
  readonly epoch: string;
  private readonly rooms = new Map<string, RoomRecord>();
  private readonly invites = new Map<string, string>();
  private readonly shortCodes = new Map<string, string>();
  private readonly mutationResults = new Map<string, MutationCacheEntry>();
  private readonly rates = new Map<string, RateBucket>();
  private readonly nowFn: () => number;
  private readonly wallNowFn: () => number;
  private readonly idFn: () => string;
  private readonly secretFn: () => string;
  private readonly persistArchive: ((detail: ArchivedRoomDetail) => Promise<void> | void) | null;
  private sweepTimer: ReturnType<typeof setInterval> | null = null;
  private admissionLock: Promise<void> = Promise.resolve();

  constructor(options: {
    now?: () => number;
    wallNow?: () => number;
    id?: () => string;
    secret?: () => string;
    epoch?: string;
    startSweep?: boolean;
    persistArchive?: ((detail: ArchivedRoomDetail) => Promise<void> | void) | null;
  } = {}) {
    this.nowFn = options.now ?? (() => Math.round(performance.now()));
    this.wallNowFn = options.wallNow ?? (() => Date.now());
    this.idFn = options.id ?? randomUUID;
    this.secretFn = options.secret ?? (() => randomBytes(32).toString("base64url"));
    this.persistArchive = options.persistArchive === undefined ? saveArchivedRoom : options.persistArchive;
    this.epoch = options.epoch ?? this.idFn();
    if (options.startSweep !== false) {
      this.sweepTimer = setInterval(() => this.sweep(), SWEEP_INTERVAL_MS);
      this.sweepTimer.unref?.();
    }
  }

  now(): number {
    return Math.round(this.nowFn());
  }

  dispose(): void {
    if (this.sweepTimer) clearInterval(this.sweepTimer);
    this.sweepTimer = null;
    for (const room of this.rooms.values()) {
      for (const participant of room.participants.values()) this.closeSubscriber(room, participant, "feature_disabled");
      for (const companion of room.chatCompanions.values()) this.closeChatCompanion(room, companion, "feature_disabled");
    }
  }

  private snapshot(room: RoomRecord, now = this.now()): RoomSnapshot {
    return {
      protocolVersion: PROTOCOL_VERSION,
      roomId: room.roomId,
      epoch: this.epoch,
      revision: room.revision,
      presenceRevision: room.presenceRevision,
      mediaGeneration: room.mediaGeneration,
      preparationGeneration: room.preparationGeneration,
      serverNowMs: now,
      hostParticipantId: room.hostParticipantId,
      phase: room.phase,
      reason: room.reason,
      resumeAfterPrepare: room.resumeAfterPrepare,
      nextCountdown: room.nextCountdown,
      policy: { autoAdvance: room.policy.autoAdvance, controlMode: room.policy.controlMode },
      media: { ...room.media },
      durationMs: room.durationMs,
      anchor: { ...room.anchor },
      ...(room.sync ? { sync: {
        stage: room.sync.stage,
        missingParticipantIds: room.sync.missingParticipantIds,
        canContinue: room.sync.stage === "decision" && !room.sync.needsPosition,
        needsPosition: room.sync.needsPosition,
        ...(room.lastConfirmedPositionMs !== null ? { lastConfirmedPositionMs: room.lastConfirmedPositionMs } : {}),
      } } : {}),
      ...(room.largeDrift && room.phase === "playing" ? { largeDrift: true } : {}),
      participants: [...room.participants.values()]
        .filter((participant) => participant.active)
        .sort((left, right) => left.joinOrdinal - right.joinOrdinal || left.participantId.localeCompare(right.participantId))
        .map(({ participantId, displayName, connected, ready, buffering, blocking, inLobby, error }) => ({
          participantId,
          displayName,
          connected,
          ready,
          buffering,
          blocking,
          ...(inLobby ? { inLobby } : {}),
          error,
        })),
      lastAction: room.lastAction,
      invitedUserIds: [...room.invitedUserIds],
      openToServer: room.openToServer,
      ...(room.privateShowingId ? { privateShowingId: room.privateShowingId } : {}),
    };
  }

  private membership(participant: ParticipantRecord) {
    return {
      participantId: participant.participantId,
      membershipVersion: participant.membershipVersion,
      nextCommandSequence: participant.lastCommandSequence + 1,
      nextPresenceSequence: participant.lastPresenceSequence + 1,
    };
  }

  private envelope(room: RoomRecord, participant: ParticipantRecord): RoomEnvelope {
    const isHost = room.hostParticipantId === participant.participantId;
    return {
      snapshot: this.snapshot(room),
      membership: this.membership(participant),
      invitation: isHost && room.invite
        ? { secret: room.invite.secret, shortCode: room.invite.shortCode, expiresAtMs: room.invite.expiresAtMs }
        : null,
    };
  }

  private findParticipant(room: RoomRecord, principal: PlaybackPrincipal): ParticipantRecord | null {
    for (const participant of room.participants.values()) {
      if (participant.active && participant.userId === principal.userId && participant.deviceSessionId === principal.deviceSessionId) {
        return participant;
      }
    }
    return null;
  }

  private findFormer(room: RoomRecord, principal: PlaybackPrincipal): FormerMembership | null {
    return room.formerMemberships.find(
      (entry) => entry.userId === principal.userId && entry.deviceSessionId === principal.deviceSessionId
    ) ?? null;
  }

  private participant(principal: PlaybackPrincipal, blocking: boolean, now: number, joinOrdinal: number): ParticipantRecord {
    return {
      participantId: this.idFn(),
      userId: principal.userId,
      deviceSessionId: principal.deviceSessionId,
      membershipVersion: 1,
      joinOrdinal,
      active: true,
      principal: { ...principal },
      displayName: principal.displayName,
      connected: true,
      ready: false,
      buffering: false,
      blocking,
      error: null,
      lastPresenceAtMs: now,
      positionSample: null,
      supportsSync: false,
      lastPresenceSequence: 0,
      lastCommandSequence: 0,
      playbackSessionId: null,
      playbackGeneration: -1,
      blockerStartedAtMs: null,
      subscriber: null,
    };
  }

  private async withAdmissionLock<T>(work: () => Promise<T> | T): Promise<T> {
    const previous = this.admissionLock;
    let release!: () => void;
    this.admissionLock = new Promise<void>((resolve) => { release = resolve; });
    await previous;
    try { return await work(); } finally { release(); }
  }

  private async withRoomLock<T>(room: RoomRecord, work: () => Promise<T> | T): Promise<T> {
    const previous = room.lock;
    let release!: () => void;
    room.lock = new Promise<void>((resolve) => { release = resolve; });
    await previous;
    try { return await work(); } finally { release(); }
  }

  private mutationWindow(request: { epoch: string; expiresAtMs: number }, now: number): CachedResponse | null {
    if (request.epoch !== this.epoch) return failure("stale_epoch", "The coordinator restarted. Refresh and try again.");
    if (request.expiresAtMs <= now) return failure("request_expired", "This request expired. Try again.");
    if (request.expiresAtMs > now + ROOM_POLICY.mutationWindowMs) {
      return failure("invalid_request", "expiresAtMs is outside the allowed request window.");
    }
    return null;
  }

  private async dedupeMutation(
    principal: PlaybackPrincipal,
    request: { requestId: string; expiresAtMs: number },
    body: unknown,
    work: () => Promise<CachedResponse>
  ): Promise<CachedResponse> {
    this.expireDedupe(this.now());
    const key = `${bindingKey(principal.userId, principal.deviceSessionId)}\u0000${request.requestId}`;
    const bodyDigest = digest(body);
    const existing = this.mutationResults.get(key);
    if (existing) {
      if (existing.digest !== bodyDigest) {
        const prior = await existing.response;
        const priorSnapshot = (prior.body as { snapshot?: RoomSnapshot } | null)?.snapshot;
        const room = priorSnapshot ? this.rooms.get(priorSnapshot.roomId) : null;
        const currentSnapshot = room && this.findParticipant(room, principal) ? this.snapshot(room) : undefined;
        return failure("request_conflict", "requestId was already used for different data.", currentSnapshot);
      }
      return existing.response;
    }
    if (this.mutationResults.size >= MUTATION_CACHE_LIMIT) {
      return failure("capacity_exceeded", "The mutation retry cache is full. Try again later.");
    }
    const response = work();
    this.mutationResults.set(key, { digest: bodyDigest, expiresAtMs: request.expiresAtMs, response });
    return response;
  }

  private rateLimited(key: string, limit: number, windowMs: number, now: number): boolean {
    const bucket = this.rates.get(key);
    if (!bucket || now - bucket.startedAtMs >= windowMs) {
      this.rates.set(key, { startedAtMs: now, count: 1 });
      return false;
    }
    bucket.count += 1;
    return bucket.count > limit;
  }

  private generateShortCode(): string {
    const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    for (let attempt = 0; attempt < 16; attempt++) {
      const bytes = randomBytes(6);
      let code = "";
      for (let i = 0; i < 6; i++) code += alphabet[bytes[i] % alphabet.length];
      if (!this.shortCodes.has(code)) return code;
    }
    return randomBytes(4).toString("hex").slice(0, 6).toUpperCase().replace(/[01IO]/g, "K");
  }

  private makeInvite(room: RoomRecord, now: number): RoomInvitation & { hash: string; shortCode: string } {
    const secret = this.secretFn();
    const shortCode = this.generateShortCode();
    const invitation = {
      secret,
      shortCode,
      hash: inviteHash(secret),
      expiresAtMs: Math.min(room.createdAtMs + ROOM_POLICY.roomLifetimeMs, now + 24 * 60 * 60 * 1000),
    };
    this.invites.set(invitation.hash, room.roomId);
    this.shortCodes.set(shortCode, room.roomId);
    return invitation;
  }

  private clearInvite(room: RoomRecord): void {
    if (!room.invite) return;
    this.invites.delete(room.invite.hash);
    this.shortCodes.delete(room.invite.shortCode);
  }

  async create(principal: PlaybackPrincipal, request: CreateRoomRequest): Promise<CachedResponse> {
    const sampledNow = this.now();
    const invalid = this.mutationWindow(request, sampledNow);
    if (invalid) return invalid;
    return this.dedupeMutation(principal, request, request, async () => {
      if (!isWatchTogetherEnabled()) return failure("feature_disabled", "Watch Together is disabled.");
      if (this.rateLimited(`create:${principal.userId}`, 5, 60_000, sampledNow)) {
        return failure("rate_limited", "Too many rooms were created. Try again later.");
      }
      const access = await authorizeMedia(principal, request.media.ratingKey, request.media, false);
      if (!access.ok) return failure(access.code, access.message);
      return this.withAdmissionLock(() => {
        if (this.rooms.size >= ROOM_POLICY.maxRooms) return failure("capacity_exceeded", "The room coordinator is at capacity.");
        const now = this.now();
        const wallNow = this.wallNowFn();
        const roomId = this.idFn();
        const host = this.participant(principal, true, now, 1);
        const initialTitle = titleEntryFromAuthorized(access.value, wallNow);
        const hostSenderId = `plex:${principal.userId}`;
        const room: RoomRecord = {
          roomId,
          revision: 1,
          presenceRevision: 1,
          mediaGeneration: 1,
          preparationGeneration: 1,
          hostParticipantId: host.participantId,
          hostUserId: principal.userId,
          hostName: host.displayName,
          privateShowingId: request.privateShowingId ?? null,
          startedWallClockMs: wallNow,
          titles: [initialTitle],
          participantUserIds: new Set([principal.userId]),
          participantLedger: new Map([
            [
              hostSenderId,
              {
                senderId: hostSenderId,
                kind: "plex",
                plexUserId: principal.userId,
                displayName: host.displayName,
                avatarUrl: null,
              },
            ],
          ]),
          messages: [],
          nextChatSeq: 1,
          chatCompanions: new Map(),
          chatProfiles: new Map(),
          bannedChatSenderIds: new Set(),
          phase: "lobby",
          reason: "created",
          resumeAfterPrepare: false,
          sync: null,
          lastConfirmedPositionMs: null,
          largeDriftSinceMs: null,
          largeDrift: false,
          nextCountdown: null,
          pendingNext: null,
          nextCancelledGeneration: null,
          advancing: false,
          policy: {
            autoAdvance: request.autoAdvance ?? false,
            controlMode: request.controlMode ?? "everyone",
          },
          media: access.value.media,
          durationMs: access.value.durationMs,
          anchor: { positionMs: Math.min(request.startPositionMs, access.value.durationMs), effectiveAtMs: now, rate: 1 },
          participants: new Map([[host.participantId, host]]),
          invitedUserIds: new Set(request.invitedUserIds ?? []),
          openToServer: request.openToServer ?? false,
          lastAction: null,
          formerMemberships: [],
          bannedUserIds: new Set(),
          nextJoinOrdinal: 2,
          invite: null,
          createdAtMs: now,
          endedAtMs: null,
          emptySinceMs: null,
          hostGraceStartedAtMs: null,
          commandResults: new Map(),
          lock: Promise.resolve(),
        };
        room.invite = this.makeInvite(room, now);
        this.appendSystemMessage(
          room,
          `${host.displayName} started Watch Together for ${initialTitle.title}`,
          Math.min(request.startPositionMs, access.value.durationMs),
          initialTitle.title
        );
        this.rooms.set(roomId, room);
        return success(this.envelope(room, host), 201);
      });
    });
  }

  async join(principal: PlaybackPrincipal, request: JoinRoomRequest): Promise<CachedResponse> {
    const sampledNow = this.now();
    const invalid = this.mutationWindow(request, sampledNow);
    if (invalid) return invalid;
    return this.dedupeMutation(principal, request, request, async () => {
      if (!isWatchTogetherEnabled()) return failure("feature_disabled", "Watch Together is disabled.");
      if ("roomId" in request) {
        const room = this.rooms.get(request.roomId);
        if (!room) return failure("not_found", "Room not found.");
        return this.withRoomLock(room, () => {
          const participant = this.findParticipant(room, principal);
          if (!participant) return failure("not_found", "Room not found.");
          participant.membershipVersion += 1;
          participant.principal = { ...principal };
          this.closeSubscriber(room, participant, "replaced");
          return success(this.envelope(room, participant));
        });
      }

      let room: RoomRecord | undefined;
      let expectedHash: string | null = null;
      if ("code" in request) {
        const normalized = normalizeRoomCode(request.code);
        const roomId = this.shortCodes.get(normalized);
        const candidate = roomId ? this.rooms.get(roomId) : undefined;
        if (candidate?.invite && candidate.invite.shortCode === normalized && candidate.invite.expiresAtMs > sampledNow && candidate.phase !== "ended") {
          room = candidate;
          expectedHash = candidate.invite.hash;
        }
      } else {
        const hash = inviteHash(request.invite);
        const roomId = this.invites.get(hash);
        const candidate = roomId ? this.rooms.get(roomId) : undefined;
        if (candidate?.invite && candidate.invite.hash === hash && candidate.invite.expiresAtMs > sampledNow && candidate.phase !== "ended") {
          room = candidate;
          expectedHash = hash;
        }
      }
      if (!room || !room.invite || !expectedHash) {
        // Only invalid attempts count, so a flood of guesses cannot block valid invitations.
        const globallyLimited = this.rateLimited("invite:*", 300, 60_000, sampledNow);
        if (this.rateLimited(`invite:${principal.userId}`, 20, 60_000, sampledNow) || globallyLimited) {
          return failure("rate_limited", "Too many invitation attempts. Try again later.");
        }
        return failure("not_found", "Invitation not found.");
      }
      if (room.media.serverMachineId !== principal.serverMachineId) return failure("not_found", "Invitation not found.");
      if (room.bannedUserIds.has(principal.userId)) return failure("removed", "You were removed from this room.");
      const generation = room.mediaGeneration;
      const access = await authorizeMedia(principal, room.media.ratingKey, { mediaId: room.media.mediaId, partId: room.media.partId }, true);
      if (!access.ok) return failure(access.code, access.message);
      return this.withRoomLock(room, () => {
        if (room.phase === "ended" || room.mediaGeneration !== generation) return failure("not_found", "Invitation not found.");
        if (!room.invite || room.invite.hash !== expectedHash || room.invite.expiresAtMs <= this.now()) return failure("not_found", "Invitation not found.");
        if (room.bannedUserIds.has(principal.userId)) return failure("removed", "You were removed from this room.");
        const existing = this.findParticipant(room, principal);
        if (existing) {
          existing.principal = { ...principal };
          return success(this.envelope(room, existing));
        }
        if (room.participants.size >= ROOM_POLICY.maxParticipants) return failure("capacity_exceeded", "This room is full.");
        const now = this.now();
        const participant = this.participant(principal, false, now, room.nextJoinOrdinal++);
        room.participants.set(participant.participantId, participant);
        room.participantUserIds.add(principal.userId);
        const senderId = `plex:${principal.userId}`;
        if (!room.participantLedger.has(senderId)) {
          room.participantLedger.set(senderId, {
            senderId,
            kind: "plex",
            plexUserId: principal.userId,
            displayName: participant.displayName,
            avatarUrl: null,
          });
        }
        // Roster changes are presence, not control: a join must not invalidate the host's expectedRevision.
        room.presenceRevision += 1;
        room.emptySinceMs = null;
        this.appendSystemMessage(room, `${participant.displayName} joined`, targetPositionMs(this.snapshot(room, now), now));
        this.broadcastRoster(room);
        this.publish(room);
        return success(this.envelope(room, participant));
      });
    });
  }

  get(principal: PlaybackPrincipal, roomId: string): CachedResponse {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "Room not found.");
    const participant = this.findParticipant(room, principal);
    if (participant) {
      if (room.phase === "ended") return failure("room_ended", "This room has ended.", this.snapshot(room));
      return success(this.envelope(room, participant));
    }
    const former = this.findFormer(room, principal);
    if (former?.removed || room.bannedUserIds.has(principal.userId)) return failure("removed", "You were removed from this room.");
    return failure("not_found", "Room not found.");
  }

  async invitation(principal: PlaybackPrincipal, roomId: string, request: InvitationRequest): Promise<CachedResponse> {
    const sampledNow = this.now();
    const invalid = this.mutationWindow(request, sampledNow);
    if (invalid) return invalid;
    return this.dedupeMutation(principal, request, request, async () => {
      const room = this.rooms.get(roomId);
      if (!room) return failure("not_found", "Room not found.");
      return this.withRoomLock(room, () => {
        const participant = this.findParticipant(room, principal);
        if (!participant) return failure("not_found", "Room not found.");
        if (participant.membershipVersion !== request.membershipVersion) return failure("stale_membership", "This room membership was replaced.", this.snapshot(room));
        if (room.phase === "ended") return failure("room_ended", "This room has ended.", this.snapshot(room));
        if (room.hostParticipantId !== participant.participantId) return failure("not_host", "Only the host can manage invitations.");
        this.clearInvite(room);
        room.invite = request.action === "rotate" ? this.makeInvite(room, this.now()) : null;
        return success(this.envelope(room, participant));
      });
    });
  }

  private cacheCommand(room: RoomRecord, participant: ParticipantRecord, command: CommandEnvelope, bodyDigest: string, response: CachedResponse): CachedResponse {
    participant.lastCommandSequence = Math.max(participant.lastCommandSequence, command.commandSequence);
    room.commandResults.set(commandKey(participant.participantId, command.commandId), {
      digest: bodyDigest,
      response,
      expiresAtMs: this.now() + ROOM_POLICY.mutationWindowMs,
    });
    return response;
  }

  private commandPreflight(room: RoomRecord, participant: ParticipantRecord, command: CommandEnvelope, bodyDigest: string): CachedResponse | null {
    if (!participant.active || room.participants.get(participant.participantId) !== participant) return failure("not_found", "Room not found.");
    if (participant.membershipVersion !== command.membershipVersion) return failure("stale_membership", "This room membership was replaced.", this.snapshot(room));
    // A byte-identical retry gets its original result even after the room ended or during a burst.
    const cached = room.commandResults.get(commandKey(participant.participantId, command.commandId));
    if (cached) return cached.digest === bodyDigest ? cached.response : failure("command_conflict", "commandId was already used for a different command.", this.snapshot(room));
    if (room.phase === "ended") return failure("room_ended", "This room has ended.", this.snapshot(room));
    if (command.epoch !== this.epoch) return failure("stale_epoch", "The coordinator restarted.", this.snapshot(room));
    if (this.rateLimited(`command:${room.roomId}:${participant.participantId}`, 30, 2_000, this.now())) return failure("rate_limited", "Commands are arriving too quickly.");
    if (command.commandSequence <= participant.lastCommandSequence) {
      return this.cacheCommand(room, participant, command, bodyDigest, failure("command_result_expired", "This command sequence was already processed.", this.snapshot(room)));
    }
    if (room.commandResults.size >= ROOM_POLICY.commandResultsPerRoom) return failure("capacity_exceeded", "The command retry cache is full. Try again later.");
    const sharedPlaybackCommand =
      room.phase !== "lobby" && room.policy.controlMode === "everyone"
      && (command.type === "play" || command.type === "pause" || command.type === "seek");
    if (room.hostParticipantId !== participant.participantId && !sharedPlaybackCommand) {
      return failure("not_host", "Only the host can control the room.");
    }
    if (command.mediaGeneration !== room.mediaGeneration) return this.cacheCommand(room, participant, command, bodyDigest, failure("stale_generation", "The room media changed.", this.snapshot(room)));
    if (command.expectedRevision !== room.revision) return this.cacheCommand(room, participant, command, bodyDigest, failure("stale_revision", "The room changed. Try again.", this.snapshot(room)));
    return null;
  }

  async command(principal: PlaybackPrincipal, roomId: string, command: CommandEnvelope): Promise<CachedResponse> {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "Room not found.");
    const participant = this.findParticipant(room, principal);
    if (!participant) return failure("not_found", "Room not found.");
    participant.principal = { ...principal };
    const bodyDigest = digest(command);

    if (command.type === "select-next") {
      const initial = await this.withRoomLock(room, () => this.commandPreflight(room, participant, command, bodyDigest));
      if (initial) return initial;
      const expectedGeneration = room.mediaGeneration;
      const next = await resolveNextMedia(participant.principal, room.media.ratingKey);
      if (!next.ok) return failure(next.code, next.message);
      if (command.payload.delayMs === 0) return this.advanceResolved(room, participant, command, bodyDigest, next.value, expectedGeneration);
      return this.withRoomLock(room, () => {
        const rechecked = this.commandPreflight(room, participant, command, bodyDigest);
        if (rechecked) return rechecked;
        if (room.mediaGeneration !== expectedGeneration) return this.cacheCommand(room, participant, command, bodyDigest, failure("stale_generation", "The room media changed.", this.snapshot(room)));
        room.pendingNext = next.value;
        room.nextCountdown = { deadlineMs: this.now() + command.payload.delayMs };
        room.reason = "next_scheduled";
        room.revision += 1;
        const response = success<CommandResult>({ accepted: true, snapshot: this.snapshot(room) });
        this.cacheCommand(room, participant, command, bodyDigest, response);
        this.publish(room);
        return response;
      });
    }

    return this.withRoomLock(room, () => {
      const rejected = this.commandPreflight(room, participant, command, bodyDigest);
      if (rejected) return rejected;
      const now = this.now();
      let semanticError: CoordinatorResponse | null = null;
      switch (command.type) {
        case "play":
          if (room.sync?.needsPosition) semanticError = failure("wrong_phase", "Choose a playback position before resuming.", this.snapshot(room));
          else if (room.phase === "playing") semanticError = failure("wrong_phase", "The room is already playing.", this.snapshot(room));
          else if (room.sync?.stage === "decision") {
            if (room.hostParticipantId !== participant.participantId) semanticError = failure("not_host", "Only the host can resume after a failed restart.", this.snapshot(room));
            else this.alignSync(room, room.sync, room.anchor.positionMs, true, now);
          }
          else if (room.phase === "preparing" || !this.barrierReady(room)) {
            room.phase = "preparing";
            room.resumeAfterPrepare = true;
            if (!room.sync) {
              for (const member of room.participants.values()) {
                if (member.blocking && !member.ready) member.blockerStartedAtMs ??= now;
              }
            }
          }
          else {
            const { positionMs } = room.anchor;
            this.startPlayback(room, now);
            room.reason = "host_played";
            room.lastAction = { actorName: participant.displayName, type: "play", positionMs, atMs: now };
            const ts = formatPlaybackTimestamp(positionMs);
            this.appendSystemMessage(
              room,
              ts && positionMs > 0 ? `${participant.displayName} resumed playback at ${ts}` : `${participant.displayName} started playback`,
              positionMs
            );
          }
          break;
        case "pause": {
          if (room.phase === "lobby") {
            semanticError = failure("wrong_phase", "The host has not started playback.", this.snapshot(room));
            break;
          }
          const positionMs = targetPositionMs(this.snapshot(room, now), now);
          if (room.phase === "playing" && now >= room.anchor.effectiveAtMs && this.canCapture(room)) {
            this.captureSync(room, now, false);
          } else if (room.phase !== "preparing") {
            room.phase = "paused";
            room.anchor = { positionMs, effectiveAtMs: now, rate: 1 };
          }
          room.reason = "host_paused";
          room.resumeAfterPrepare = false;
          const pausedPosition = room.sync?.stage === "capturing" || room.sync?.stage === "decision" ? undefined : positionMs;
          room.lastAction = { actorName: participant.displayName, type: "pause", positionMs: pausedPosition, atMs: now };
          const ts = pausedPosition !== undefined ? formatPlaybackTimestamp(pausedPosition) : null;
          this.appendSystemMessage(
            room,
            ts ? `${participant.displayName} paused at ${ts}` : `${participant.displayName} paused`,
            pausedPosition ?? null
          );
          break;
        }
        case "resync":
          if ((room.phase !== "playing" && room.phase !== "paused") || room.sync?.stage === "decision" || !this.canCapture(room)) {
            semanticError = failure("wrong_phase", "Resync Playback is unavailable right now.", this.snapshot(room));
          } else {
            this.captureSync(room, now, room.phase === "playing");
            room.reason = "host_paused";
          }
          break;
        case "continue-without": {
          const sync = room.sync;
          if (sync?.stage !== "decision" || sync.needsPosition || !participant.ready || !participant.connected) {
            semanticError = failure("wrong_phase", "A ready host and a saved position are required to continue.", this.snapshot(room));
          } else {
            sync.required = new Set([...sync.required].filter((id) => {
              const member = room.participants.get(id);
              if (member?.connected && member.ready) return true;
              if (member) member.blocking = false;
              return false;
            }));
            this.alignSync(room, sync, room.anchor.positionMs, true, now);
          }
          break;
        }
        case "seek": {
          if (room.sync?.stage === "decision" && room.hostParticipantId !== participant.participantId) {
            semanticError = failure("not_host", "Only the host can choose a position during recovery.", this.snapshot(room));
            break;
          }
          if (command.payload.positionMs > room.durationMs) {
            semanticError = failure("invalid_request", "Seek position exceeds the media duration.");
            break;
          }
          const wasResuming = room.phase === "playing" || (room.phase === "preparing" && room.resumeAfterPrepare);
          room.sync = null;
          room.preparationGeneration += 1;
          room.anchor = { positionMs: command.payload.positionMs, effectiveAtMs: now, rate: 1 };
          room.resumeAfterPrepare = room.phase === "lobby" ? false : wasResuming;
          if (room.phase !== "lobby") room.phase = "preparing";
          for (const member of room.participants.values()) {
            member.ready = false;
            member.buffering = false;
            member.blockerStartedAtMs = member.blocking && room.phase === "preparing" ? now : null;
          }
          room.presenceRevision += 1;
          room.reason = "host_seeked";
          room.lastAction = { actorName: participant.displayName, type: "seek", positionMs: command.payload.positionMs, atMs: now };
          const ts = formatPlaybackTimestamp(command.payload.positionMs);
          this.appendSystemMessage(
            room,
            ts ? `${participant.displayName} jumped to ${ts}` : `${participant.displayName} seeked`,
            command.payload.positionMs
          );
          break;
        }
        case "cancel-next":
          room.nextCountdown = null;
          room.pendingNext = null;
          room.nextCancelledGeneration = room.mediaGeneration;
          room.reason = "next_cancelled";
          break;
        case "transfer-host": {
          const target = room.participants.get(command.payload.participantId);
          if (!target?.active || !target.connected) semanticError = failure("wrong_phase", "The new host must be connected.", this.snapshot(room));
          else if (room.sync?.stage === "decision" && !target.ready) semanticError = failure("wrong_phase", "The new host must be ready during recovery.", this.snapshot(room));
          else {
            room.hostParticipantId = target.participantId;
            room.hostGraceStartedAtMs = null;
            room.reason = "host_transferred";
          }
          break;
        }
        case "remove-participant": {
          if (command.payload.participantId === participant.participantId) semanticError = failure("invalid_request", "The host cannot remove themselves.");
          else {
            const target = room.participants.get(command.payload.participantId);
            if (!target?.active) semanticError = failure("not_found", "Participant not found.");
            else {
              this.removeParticipant(room, target, true, "removed");
              room.reason = "participant_removed";
            }
          }
          break;
        }
        case "set-policy":
          room.policy = {
            autoAdvance: command.payload.autoAdvance,
            controlMode: command.payload.controlMode ?? room.policy.controlMode,
          };
          room.openToServer = command.payload.openToServer ?? room.openToServer;
          room.reason = "policy_changed";
          break;
        case "delete-chat-message": {
          const deleted = this.deleteChatMessageInternal(room, command.payload.messageId);
          if (!deleted) semanticError = failure("not_found", "Chat message not found.");
          break;
        }
        case "kick-chatter": {
          if (command.payload.senderId === `plex:${participant.userId}`) {
            semanticError = failure("invalid_request", "The host cannot remove themselves.");
            break;
          }
          const kicked = this.kickChatterInternal(room, command.payload.senderId);
          if (!kicked) semanticError = failure("not_found", "Participant not found.");
          break;
        }
        case "end":
          this.endRoom(room, "host_ended", "host_ended");
          break;
      }
      if (semanticError) return semanticError.status === 409 ? this.cacheCommand(room, participant, command, bodyDigest, semanticError) : semanticError;
      if (command.type !== "end") room.revision += 1;
      const response = success<CommandResult>({ accepted: true, snapshot: this.snapshot(room) });
      this.cacheCommand(room, participant, command, bodyDigest, response);
      if (command.type !== "end") this.publish(room);
      return response;
    });
  }

  private async advanceResolved(room: RoomRecord, host: ParticipantRecord, command: CommandEnvelope | null, bodyDigest: string | null, next: AuthorizedMedia, expectedGeneration: number, attempt = 1): Promise<CachedResponse> {
    const checks = await Promise.all([...room.participants.values()].filter((participant) => participant.active).map(async (participant) => ({
      participant,
      access: await authorizeMedia(participant.principal, next.media.ratingKey, { mediaId: next.media.mediaId, partId: next.media.partId }, true),
    })));
    const result = await this.withRoomLock(room, (): CachedResponse | null => {
      if (room.phase === "ended" || room.mediaGeneration !== expectedGeneration) {
        const response = failure("stale_generation", "The room media changed.", this.snapshot(room));
        return command && bodyDigest ? this.cacheCommand(room, host, command, bodyDigest, response) : response;
      }
      // Members who joined while access was being checked have not been authorized for the next item.
      const checked = new Set(checks.map((entry) => entry.participant.participantId));
      const unchecked = [...room.participants.values()].some((participant) => participant.active && !checked.has(participant.participantId));
      if (unchecked && attempt < ADVANCE_AUTHORIZATION_ATTEMPTS) return null;
      if (command && bodyDigest) {
        const rejected = this.commandPreflight(room, host, command, bodyDigest);
        if (rejected) return rejected;
      }
      // Departed members no longer affect the advance.
      const current = checks.filter((entry) => entry.participant.active && room.participants.get(entry.participant.participantId) === entry.participant);
      const hostCheck = current.find((entry) => entry.participant.participantId === room.hostParticipantId);
      if (!hostCheck?.access.ok) {
        const now = this.now();
        room.anchor = { positionMs: targetPositionMs(this.snapshot(room, now), now), effectiveAtMs: now, rate: 1 };
        room.phase = "paused";
        room.resumeAfterPrepare = false;
        room.sync = null;
        room.nextCountdown = null;
        room.pendingNext = null;
        room.reason = "next_unavailable";
        room.revision += 1;
        this.publish(room);
        return command ? failure("not_found", "The next episode is unavailable.") : success({ advanced: false });
      }
      const indeterminate = unchecked || current.some(
        (entry) => entry.participant.participantId !== room.hostParticipantId && !entry.access.ok && entry.access.code !== "media_forbidden"
      );
      if (indeterminate) {
        const now = this.now();
        room.anchor = { positionMs: targetPositionMs(this.snapshot(room, now), now), effectiveAtMs: now, rate: 1 };
        room.phase = "paused";
        room.resumeAfterPrepare = false;
        room.sync = null;
        room.nextCountdown = null;
        room.pendingNext = null;
        room.reason = "next_unavailable";
        room.revision += 1;
        this.publish(room);
        return command ? failure("upstream_unavailable", "Plex is temporarily unavailable.") : success({ advanced: false });
      }
      for (const check of current) {
        if (check.participant.participantId !== room.hostParticipantId && !check.access.ok && check.access.code === "media_forbidden") {
          this.removeParticipant(room, check.participant, false, "access_denied");
        }
      }
      const now = this.now();
      const wallNow = this.wallNowFn();
      room.media = next.media;
      room.durationMs = next.durationMs;
      room.mediaGeneration += 1;
      room.preparationGeneration += 1;
      room.phase = "preparing";
      room.resumeAfterPrepare = true;
      room.sync = null;
      room.lastConfirmedPositionMs = null;
      room.anchor = { positionMs: 0, effectiveAtMs: now, rate: 1 };
      room.nextCountdown = null;
      room.pendingNext = null;
      room.reason = "next_selected";
      const nextTitle = titleEntryFromAuthorized(next, wallNow);
      room.titles.push(nextTitle);
      this.appendSystemMessage(
        room,
        `Now Playing: ${nextTitle.subtitle ? `${nextTitle.subtitle} — ` : ""}${nextTitle.title}`,
        0,
        nextTitle.title
      );
      for (const participant of room.participants.values()) {
        participant.ready = false;
        participant.buffering = false;
        participant.blocking = participant.connected && !participant.inLobby;
        participant.blockerStartedAtMs = participant.blocking ? now : null;
        participant.playbackSessionId = null;
        participant.playbackGeneration = -1;
        participant.positionSample = null;
      }
      room.presenceRevision += 1;
      room.revision += 1;
      const response = command ? success<CommandResult>({ accepted: true, snapshot: this.snapshot(room) }) : success({ advanced: true });
      if (command && bodyDigest) this.cacheCommand(room, host, command, bodyDigest, response);
      this.publish(room);
      return response;
    });
    return result ?? this.advanceResolved(room, host, command, bodyDigest, next, expectedGeneration, attempt + 1);
  }

  async presence(principal: PlaybackPrincipal, roomId: string, report: PresenceReport): Promise<CachedResponse> {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "Room not found.");
    return this.withRoomLock(room, () => {
      const participant = this.findParticipant(room, principal);
      if (!participant) return failure("not_found", "Room not found.");
      if (participant.membershipVersion !== report.membershipVersion) return failure("stale_membership", "This room membership was replaced.", this.snapshot(room));
      if (room.phase === "ended") return failure("room_ended", "This room has ended.", this.snapshot(room));
      if (report.epoch !== this.epoch) return failure("stale_epoch", "The coordinator restarted.", this.snapshot(room));
      const now = this.now();
      if (this.rateLimited(`presence:${roomId}:${participant.participantId}`, 20, 5_000, now)) return failure("rate_limited", "Presence reports are arriving too quickly.");
      if (report.presenceSequence <= participant.lastPresenceSequence) {
        return success<PresenceResult>({ ack: { presenceSequence: report.presenceSequence, epoch: this.epoch, serverNowMs: now, ignored: true }, snapshot: this.snapshot(room, now) });
      }

      participant.lastPresenceSequence = report.presenceSequence;
      participant.lastPresenceAtMs = now;
      participant.principal = { ...principal };
      let presenceChanged = false;
      let controlChanged = false;
      if (!participant.connected) {
        participant.connected = true;
        room.emptySinceMs = null;
        presenceChanged = true;
        if (participant.participantId === room.hostParticipantId && room.hostGraceStartedAtMs !== null) {
          room.hostGraceStartedAtMs = null;
          room.reason = "host_reconnected";
          room.revision += 1;
          controlChanged = true;
        }
      }

      let claimsAllowed = report.playbackSessionId !== null && report.playbackSessionId === participant.playbackSessionId;
      const currentGeneration = report.mediaGeneration === room.mediaGeneration && report.preparationGeneration === room.preparationGeneration;
      if (currentGeneration && report.playbackSessionId && report.playbackSessionId !== participant.playbackSessionId) {
        const owned = ownedPlaybackSession(report.playbackSessionId, room.media.ratingKey, env.PLEX_SERVER_URL, principal.serverToken);
        if (owned && owned.scope === principal.deviceSessionId && owned.generation > participant.playbackGeneration) {
          if (participant.supportsSync && participant.playbackSessionId && room.phase === "playing" && participant.blocking) {
            participant.blocking = false;
            presenceChanged = true;
          }
          participant.playbackSessionId = report.playbackSessionId;
          participant.playbackGeneration = owned.generation;
          participant.positionSample = null;
          claimsAllowed = true;
        } else claimsAllowed = false;
      }

      const inLobby = report.inLobby ?? (participant.inLobby === true && !claimsAllowed);
      const lobbyChanged = inLobby !== (participant.inLobby === true);
      participant.inLobby = inLobby;
      if (lobbyChanged) presenceChanged = true;
      if (inLobby) {
        this.removePlaybackBlocker(room, participant);
        participant.error = null;
      } else if (currentGeneration && report.replacingSource) {
        const heldForAlignment = room.sync?.required.has(participant.participantId) || (room.phase === "preparing" && participant.supportsSync && participant.blocking);
        if (participant.ready || (participant.blocking && !heldForAlignment) || participant.buffering) presenceChanged = true;
        participant.ready = false;
        if (!heldForAlignment) participant.blocking = false;
        participant.buffering = false;
        participant.positionSample = null;
        participant.blockerStartedAtMs = heldForAlignment ? participant.blockerStartedAtMs ?? now : null;
      } else if (claimsAllowed && currentGeneration) {
        const sample = this.readPositionSample(room, report, now);
        if (report.positionObservedAtMs !== undefined) participant.supportsSync = true;
        if (sample) participant.positionSample = sample;
        const sync = room.sync;
        if (sync?.stage === "capturing" && now < sync.captureUntilMs && report.captureGeneration === room.preparationGeneration && sample &&
            sample.atMs >= room.anchor.effectiveAtMs - ROOM_POLICY.positionClockSkewMs &&
            sync.required.has(participant.participantId) && !sync.positions.has(participant.participantId)) {
          sync.positions.set(participant.participantId, sample.positionMs);
        }
        const mustConfirmPosition = participant.supportsSync && (
          (sync?.stage === "aligning" && room.phase !== "playing") || (room.phase === "playing" && !participant.blocking)
        );
        const ready = report.ready && !report.buffering && report.error === null && sync?.stage !== "capturing" && (!mustConfirmPosition || (sample !== null &&
          sample.atMs >= room.anchor.effectiveAtMs - ROOM_POLICY.positionClockSkewMs &&
          Math.abs(sample.positionMs - targetPositionMs(room, sample.atMs)) <= ROOM_POLICY.alignmentToleranceMs));
        const canBlock = room.phase !== "playing" || (!report.buffering && report.error === null);
        const blocking = canBlock && (participant.blocking || (ready && (!sync || sync.required.has(participant.participantId))));
        if (participant.ready !== ready || participant.buffering !== report.buffering || participant.error !== report.error || participant.blocking !== blocking) presenceChanged = true;
        participant.ready = ready;
        participant.buffering = report.buffering;
        participant.error = report.error;
        participant.blocking = blocking;
        if (participant.ready) participant.blockerStartedAtMs = null;
        // Every unready blocker of a paused/preparing room is individually bounded, not only the first reporter.
        else if (participant.blocking && (room.phase === "paused" || room.phase === "preparing")) participant.blockerStartedAtMs ??= now;
      }
      if (this.updatePlaybackMeasurements(room, now)) presenceChanged = true;
      if (presenceChanged) room.presenceRevision += 1;
      if (this.releaseBarrier(room, now)) controlChanged = true;
      if (presenceChanged || controlChanged) this.publish(room);
      return success<PresenceResult>({ ack: { presenceSequence: report.presenceSequence, epoch: this.epoch, serverNowMs: now, ignored: false }, snapshot: this.snapshot(room, now) });
    });
  }

  private readPositionSample(room: RoomRecord, report: PresenceReport, now: number): ParticipantRecord["positionSample"] {
    const { positionMs, positionObservedAtMs: atMs } = report;
    if (positionMs === null || positionMs > room.durationMs || atMs === undefined ||
        atMs > now + 1000 || atMs < now - ROOM_POLICY.maxPositionSampleAgeMs) return null;
    return { positionMs, atMs };
  }

  private participantsInPlayback(room: RoomRecord): ParticipantRecord[] {
    return [...room.participants.values()].filter((member) => member.active && member.connected && member.blocking);
  }

  private canCapture(room: RoomRecord): boolean {
    const participants = this.participantsInPlayback(room);
    return participants.length > 0 && participants.every((member) => member.supportsSync);
  }

  private captureSync(room: RoomRecord, now: number, resume: boolean): void {
    const sync: SyncRound = {
      stage: "capturing",
      required: new Set(this.participantsInPlayback(room).map((member) => member.participantId)),
      positions: new Map(),
      missingParticipantIds: [],
      captureUntilMs: now + ROOM_POLICY.syncCaptureMs,
      decisionAtMs: now + ROOM_POLICY.blockerTimeoutMs,
      needsPosition: false,
    };
    room.anchor = { positionMs: targetPositionMs(room, now), effectiveAtMs: now, rate: 1 };
    room.phase = "preparing";
    room.sync = sync;
    room.resumeAfterPrepare = resume;
    this.invalidateReadiness(room);
  }

  private invalidateReadiness(room: RoomRecord): void {
    room.preparationGeneration += 1;
    room.presenceRevision += 1;
    for (const member of room.participants.values()) {
      member.ready = false;
      member.buffering = false;
    }
  }

  private alignSync(room: RoomRecord, sync: SyncRound, positionMs: number, resume: boolean, now: number): void {
    if (sync.stage === "decision") sync.decisionAtMs = now + ROOM_POLICY.blockerTimeoutMs;
    sync.stage = "aligning";
    room.phase = "preparing";
    room.anchor = { positionMs, effectiveAtMs: now, rate: 1 };
    room.resumeAfterPrepare = resume;
    this.invalidateReadiness(room);
  }

  private requireSyncDecision(room: RoomRecord, sync: SyncRound, needsPosition: boolean): void {
    sync.stage = "decision";
    sync.needsPosition = needsPosition;
    room.phase = "paused";
    room.resumeAfterPrepare = false;
    this.invalidateReadiness(room);
  }

  private removePlaybackBlocker(room: RoomRecord, participant: ParticipantRecord): void {
    participant.ready = false;
    participant.buffering = false;
    participant.blocking = false;
    participant.blockerStartedAtMs = null;
    participant.positionSample = null;
    if (room.sync?.required.delete(participant.participantId)) {
      room.sync.positions.delete(participant.participantId);
      room.sync.missingParticipantIds = room.sync.missingParticipantIds.filter((id) => id !== participant.participantId);
    }
  }

  private startPlayback(room: RoomRecord, now: number): void {
    room.phase = "playing";
    room.anchor = { ...room.anchor, effectiveAtMs: now + ROOM_POLICY.startLeadMs };
    room.lastConfirmedPositionMs = room.anchor.positionMs;
    room.sync = null;
    room.resumeAfterPrepare = false;
    room.largeDriftSinceMs = null;
    room.largeDrift = false;
  }

  private barrierReady(room: RoomRecord): boolean {
    const host = room.hostParticipantId ? room.participants.get(room.hostParticipantId) : null;
    if (host?.active && host.connected && !host.inLobby && !host.ready) return false;
    if (room.sync) {
      return [...room.sync.required].every((id) => {
        const member = room.participants.get(id);
        return !member?.active || (member.connected && member.ready);
      });
    }
    return [...room.participants.values()].every((participant) => !participant.active || !participant.blocking || (participant.connected && participant.ready));
  }

  private releaseBarrier(room: RoomRecord, now: number): boolean {
    if (room.phase !== "preparing") return false;
    const sync = room.sync;
    if (sync?.stage === "capturing") {
      const missing = [...sync.required].filter((id) => room.participants.has(id) && !sync.positions.has(id));
      if (missing.length && now < sync.captureUntilMs) return false;
      sync.missingParticipantIds = missing;
      const positions = [...sync.positions].flatMap(([id, position]) => room.participants.has(id) ? [position] : []);
      if (positions.length) {
        this.alignSync(room, sync, Math.min(...positions), room.resumeAfterPrepare, now);
      } else {
        this.requireSyncDecision(room, sync, true);
      }
      room.revision += 1;
      return true;
    }
    if (!this.barrierReady(room)) {
      if (!sync || now < sync.decisionAtMs) return false;
      this.requireSyncDecision(room, sync, false);
      room.reason = "blocker_timeout";
      room.revision += 1;
      return true;
    }
    if (room.resumeAfterPrepare) this.startPlayback(room, now);
    else {
      room.phase = "paused";
      room.lastConfirmedPositionMs = room.anchor.positionMs;
    }
    room.reason = "prepared";
    room.revision += 1;
    return true;
  }

  private sampledPlayback(room: RoomRecord, now: number, members = this.participantsInPlayback(room)) {
    if (room.phase !== "playing") return [];
    return members.flatMap(({ positionSample }) => {
      if (!positionSample || positionSample.atMs < room.anchor.effectiveAtMs ||
          now - positionSample.atMs > ROOM_POLICY.maxPositionSampleAgeMs) return [];
      return [{ ...positionSample, driftMs: targetPositionMs(room, positionSample.atMs) - positionSample.positionMs }];
    });
  }

  private updatePlaybackMeasurements(room: RoomRecord, now: number): boolean {
    const members = this.participantsInPlayback(room);
    const samples = this.sampledPlayback(room, now, members);
    const estimates = samples.map((sample) => sample.driftMs);
    const gap = estimates.length ? Math.max(...estimates) - Math.min(...estimates) : 0;
    const allPlaying = samples.length > 0 && samples.length === members.length &&
      members.some((member) => member.participantId === room.hostParticipantId) && members.every((member) => member.ready && !member.buffering);
    if (allPlaying && gap <= ROOM_POLICY.pairwiseTargetMs) {
      room.lastConfirmedPositionMs = Math.max(room.lastConfirmedPositionMs ?? 0, Math.min(...samples.map((sample) => sample.positionMs)));
    }
    const latestSampleAtMs = Math.max(...samples.map((sample) => sample.atMs));
    room.largeDriftSinceMs = gap >= ROOM_POLICY.largeDriftMs ? room.largeDriftSinceMs ?? latestSampleAtMs : null;
    const visible = room.largeDriftSinceMs !== null &&
      Math.min(...samples.map((sample) => sample.atMs)) - room.largeDriftSinceMs >= ROOM_POLICY.largeDriftDurationMs;
    if (room.largeDrift === visible) return false;
    room.largeDrift = visible;
    return true;
  }

  async leave(principal: PlaybackPrincipal, roomId: string, request: LeaveRequest): Promise<CachedResponse> {
    const room = this.rooms.get(roomId);
    if (!room) return success({ left: true });
    return this.withRoomLock(room, () => {
      const participant = this.findParticipant(room, principal);
      if (!participant) {
        const former = this.findFormer(room, principal);
        return former?.removed ? failure("removed", "You were removed from this room.") : success({ left: true });
      }
      if (participant.membershipVersion !== request.membershipVersion) return failure("stale_membership", "This room membership was replaced.", this.snapshot(room));
      if (request.epoch !== this.epoch) return failure("stale_epoch", "The coordinator restarted.", this.snapshot(room));
      const wasHost = room.hostParticipantId === participant.participantId;
      this.removeParticipant(room, participant, false, "left");
      if (wasHost) this.electHost(room, "host_left");
      else if (room.phase !== "ended") {
        this.releaseBarrier(room, this.now());
        this.publish(room);
      }
      return success({ left: true });
    });
  }

  private removeParticipant(room: RoomRecord, participant: ParticipantRecord, banned: boolean, reason: TerminalReason): void {
    this.closeSubscriber(room, participant, reason);
    participant.active = false;
    room.participants.delete(participant.participantId);
    room.formerMemberships = room.formerMemberships.filter(
      (entry) => entry.userId !== participant.userId || entry.deviceSessionId !== participant.deviceSessionId || entry.removed
    );
    room.formerMemberships.push({ userId: participant.userId, deviceSessionId: participant.deviceSessionId, removed: banned });
    // New device cookies make cumulative identities unbounded; bans stay enforced by bannedUserIds.
    if (room.formerMemberships.length > MAX_FORMER_MEMBERSHIPS) room.formerMemberships.shift();
    if (banned) room.bannedUserIds.add(participant.userId);
    room.presenceRevision += 1;
    if (room.phase !== "ended") {
      const label = reason === "removed" ? `${participant.displayName} was removed` : `${participant.displayName} left`;
      this.appendSystemMessage(room, label, targetPositionMs(this.snapshot(room), this.now()));
      this.broadcastRoster(room);
    }
    if (![...room.participants.values()].some((member) => member.active && member.connected)) room.emptySinceMs ??= this.now();
  }

  private electHost(room: RoomRecord, reason: "host_left" | "host_transferred"): void {
    const now = this.now();
    const candidate = [...room.participants.values()]
      .filter((participant) => participant.active && participant.connected && now - participant.lastPresenceAtMs <= ROOM_POLICY.presenceStaleMs)
      .sort((left, right) => left.joinOrdinal - right.joinOrdinal || left.participantId.localeCompare(right.participantId))[0];
    if (!candidate) {
      this.endRoom(room, "host_lost", "host_lost");
      return;
    }
    room.hostParticipantId = candidate.participantId;
    room.hostGraceStartedAtMs = null;
    room.reason = reason;
    room.revision += 1;
    this.releaseBarrier(room, now);
    this.publish(room);
  }

  private endRoom(room: RoomRecord, reason: RoomReason, terminalReason: TerminalReason): void {
    if (room.phase === "ended") return;
    const now = this.now();
    const endedWallClockMs = this.wallNowFn();
    room.anchor = { positionMs: targetPositionMs(this.snapshot(room, now), now), effectiveAtMs: now, rate: 1 };
    room.phase = "ended";
    room.reason = reason;
    room.sync = null;
    room.resumeAfterPrepare = false;
    room.nextCountdown = null;
    room.pendingNext = null;
    room.hostGraceStartedAtMs = null;
    room.endedAtMs = now;
    room.revision += 1;
    this.clearInvite(room);
    room.invite = null;
    for (const participant of room.participants.values()) this.closeSubscriber(room, participant, terminalReason);
    for (const companion of room.chatCompanions.values()) this.closeChatCompanion(room, companion, terminalReason);
    room.chatCompanions.clear();

    if (this.persistArchive) {
      const archive: ArchivedRoomDetail = {
        roomId: room.roomId,
        startedAtMs: room.startedWallClockMs,
        endedAtMs: endedWallClockMs,
        endReason: reason,
        hostUserId: room.hostUserId,
        hostName: room.hostName,
        privateShowingId: room.privateShowingId,
        titles: [...room.titles],
        participantUserIds: [...room.participantUserIds],
        participants: [...room.participantLedger.values()],
        messageCount: room.messages.filter((m) => m.kind === "text" && !m.deleted).length,
        messages: room.messages.map((m) => ({ ...m, reactions: { ...m.reactions } })),
      };
      void Promise.resolve(this.persistArchive(archive)).catch((error) => {
        console.error(`[Room ${room.roomId.slice(0, 8)}] Failed to archive room history:`, error);
      });
    }
  }

  leaveDeviceMemberships(userId: string, deviceSessionId: string): void {
    for (const room of this.rooms.values()) {
      const participant = [...room.participants.values()].find((member) => member.active && member.userId === userId && member.deviceSessionId === deviceSessionId);
      if (!participant || room.phase === "ended") continue;
      void this.withRoomLock(room, () => {
        if (!participant.active) return;
        const wasHost = room.hostParticipantId === participant.participantId;
        this.removeParticipant(room, participant, false, "left");
        if (wasHost) this.electHost(room, "host_left");
        else {
          this.releaseBarrier(room, this.now());
          this.publish(room);
        }
      });
    }
  }

  memberPlaybackContext(roomId: string, principal: PlaybackPrincipal): MemberPlaybackContext | null {
    const room = this.rooms.get(roomId);
    if (!room || room.phase === "ended" || !this.findParticipant(room, principal)) return null;
    return {
      roomId,
      ratingKey: room.media.ratingKey,
      mediaId: room.media.mediaId,
      partId: room.media.partId,
      targetPositionMs: targetPositionMs(this.snapshot(room), this.now()),
      phase: room.phase,
      isHost: room.hostParticipantId === this.findParticipant(room, principal)?.participantId,
      ...(room.sync?.stage === "capturing" || room.sync?.stage === "decision" ? { holdingPosition: true } : {}),
    };
  }

  subscribe(principal: PlaybackPrincipal, roomId: string, request: Request): CoordinatorResponse<ReadableStream<Uint8Array> | RoomErrorBody> {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "Room not found.");
    const participant = this.findParticipant(room, principal);
    if (!participant) return failure("not_found", "Room not found.");
    if (room.phase === "ended") return failure("room_ended", "This room has ended.", this.snapshot(room));
    participant.principal = { ...principal };
    this.closeSubscriber(room, participant, "replaced");
    let subscriber!: Subscriber;
    const stream = new ReadableStream<Uint8Array>({
      start: (controller) => {
        const now = this.now();
        subscriber = {
          controller,
          request,
          principal: { ...principal },
          closed: false,
          pendingSnapshot: null,
          backedUpAtMs: null,
          nextHeartbeatAtMs: now + HEARTBEAT_DUE_MS,
          nextAuthAtMs: now + ROOM_POLICY.authRevalidateMs,
          nextMediaAtMs: now + ROOM_POLICY.mediaRevalidateMs,
          validatingAuth: false,
          validatingMedia: false,
          cleanup: () => {
            if (participant.subscriber === subscriber) participant.subscriber = null;
          },
        };
        participant.subscriber = subscriber;
        this.enqueueRaw(subscriber, "retry: 3000\n\n");
        const initial = this.snapshot(room, now);
        this.enqueueRaw(subscriber, this.frame("snapshot", initial, `${initial.epoch}:${initial.revision}:${initial.presenceRevision}`));
      },
      cancel: () => {
        if (subscriber) subscriber.closed = true;
        subscriber?.cleanup();
      },
    });
    request.signal.addEventListener("abort", () => {
      this.closeStream(subscriber);
    }, { once: true });
    return success(stream);
  }

  private frame(event: string, value: unknown, id?: string): string {
    return `event: ${event}\n${id ? `id: ${id}\n` : ""}data: ${JSON.stringify(value)}\n\n`;
  }

  private enqueueRaw(subscriber: Subscriber, frame: string): boolean {
    if (subscriber.closed) return false;
    try {
      subscriber.controller.enqueue(encoder.encode(frame));
      return true;
    } catch {
      this.closeStream(subscriber);
      return false;
    }
  }

  private enqueueSnapshot(subscriber: Subscriber, snapshot: RoomSnapshot): void {
    if (subscriber.closed) return;
    if ((subscriber.controller.desiredSize ?? 1) <= 0) {
      subscriber.pendingSnapshot = snapshot;
      subscriber.backedUpAtMs ??= this.now();
      return;
    }
    subscriber.pendingSnapshot = null;
    subscriber.backedUpAtMs = null;
    this.enqueueRaw(subscriber, this.frame("snapshot", snapshot, `${snapshot.epoch}:${snapshot.revision}:${snapshot.presenceRevision}`));
  }

  private publish(room: RoomRecord): void {
    const snapshot = this.snapshot(room);
    for (const participant of room.participants.values()) if (participant.active && participant.subscriber) this.enqueueSnapshot(participant.subscriber, snapshot);
    if (room.chatCompanions.size > 0) {
      const nowPlaying = this.buildNowPlaying(room, snapshot.serverNowMs);
      const frame = this.frame("now_playing", nowPlaying);
      for (const companion of room.chatCompanions.values()) {
        if (companion.subscriber && !companion.subscriber.closed) {
          this.enqueueChatRaw(companion.subscriber, frame);
        }
      }
    }
  }

  private closeStream(subscriber: Subscriber | null): void {
    if (!subscriber || subscriber.closed) return;
    subscriber.closed = true;
    subscriber.cleanup();
    try { subscriber.controller.close(); } catch { /* already closed */ }
  }

  private closeSubscriber(room: RoomRecord, participant: ParticipantRecord, reason: TerminalReason): void {
    const subscriber = participant.subscriber;
    if (!subscriber) return;
    const event: EndedEvent = {
      protocolVersion: PROTOCOL_VERSION,
      roomId: room.roomId,
      epoch: this.epoch,
      reason,
      ...(MINIMAL_TERMINAL_REASONS.includes(reason) ? {} : { snapshot: this.snapshot(room) }),
    };
    this.enqueueRaw(subscriber, this.frame("ended", event));
    this.closeStream(subscriber);
    participant.subscriber = null;
  }

  private async revalidateSubscriber(room: RoomRecord, participant: ParticipantRecord, subscriber: Subscriber): Promise<void> {
    if (subscriber.closed || subscriber.validatingAuth) return;
    subscriber.validatingAuth = true;
    try {
      const request = new Request(subscriber.request.url, { method: "GET", headers: new Headers(subscriber.request.headers) });
      const resolved = await resolveRoomPrincipal(request);
      if (!resolved.ok || !samePrincipal(resolved.principal, subscriber.principal) || !participant.active) {
        this.closeSubscriber(room, participant, participant.active ? "identity_changed" : "removed");
        return;
      }
      participant.principal = { ...resolved.principal };
      subscriber.principal = { ...resolved.principal };
    } catch {
      this.closeSubscriber(room, participant, "identity_changed");
    } finally {
      subscriber.validatingAuth = false;
      subscriber.nextAuthAtMs = this.now() + ROOM_POLICY.authRevalidateMs;
    }
  }

  private async revalidateMedia(room: RoomRecord, participant: ParticipantRecord, subscriber: Subscriber): Promise<void> {
    if (subscriber.closed || subscriber.validatingMedia) return;
    subscriber.validatingMedia = true;
    const generation = room.mediaGeneration;
    try {
      const access = await authorizeMedia(participant.principal, room.media.ratingKey, { mediaId: room.media.mediaId, partId: room.media.partId }, true);
      if (access.ok || room.mediaGeneration !== generation || !participant.active) return;
      // A changed Plex media/part is never silently substituted for the room's exact edition.
      if (access.code === "media_forbidden" || access.code === "media_mismatch") {
        await this.withRoomLock(room, () => {
          if (!participant.active || room.mediaGeneration !== generation) return;
          const wasHost = room.hostParticipantId === participant.participantId;
          this.removeParticipant(room, participant, false, "access_denied");
          if (wasHost) this.electHost(room, "host_left");
          else {
            room.reason = "participant_removed";
            room.revision += 1;
            this.publish(room);
          }
        });
      } else if (access.code === "upstream_unavailable") console.error(`[Room ${room.roomId.slice(0, 8)}] Plex media revalidation failed`);
    } finally {
      subscriber.validatingMedia = false;
      subscriber.nextMediaAtMs = this.now() + ROOM_POLICY.mediaRevalidateMs;
    }
  }

  sweep(): void {
    const now = this.now();
    this.expireDedupe(now);
    const machineId = getServerConfig()?.machineIdentifier;
    for (const room of this.rooms.values()) {
      for (const [key, cached] of room.commandResults) if (cached.expiresAtMs <= now) room.commandResults.delete(key);
      if (room.phase === "ended") {
        if (room.endedAtMs !== null && now - room.endedAtMs >= ROOM_POLICY.endedRetentionMs) this.rooms.delete(room.roomId);
        continue;
      }
      if (machineId !== room.media.serverMachineId) {
        this.endRoom(room, "server_changed", "server_changed");
        continue;
      }
      if (now - room.createdAtMs >= ROOM_POLICY.roomLifetimeMs || (room.emptySinceMs !== null && now - room.emptySinceMs >= ROOM_POLICY.emptyRoomMs)) {
        this.endRoom(room, "expired", "expired");
        continue;
      }

      let presenceChanged = false;
      for (const participant of room.participants.values()) {
        if (!participant.active) continue;
        if (participant.connected && now - participant.lastPresenceAtMs > ROOM_POLICY.presenceStaleMs) {
          participant.connected = false;
          this.removePlaybackBlocker(room, participant);
          presenceChanged = true;
          if (participant.participantId === room.hostParticipantId) {
            if (room.phase === "playing" || room.phase === "preparing") {
              room.reason = "host_disconnected";
              room.revision += 1;
            }
            room.hostGraceStartedAtMs ??= now;
          }
        }
        if (!room.sync && participant.blocking && !participant.ready && participant.blockerStartedAtMs !== null && (room.phase === "preparing" || room.phase === "paused") && now - participant.blockerStartedAtMs > ROOM_POLICY.blockerTimeoutMs) {
          participant.blocking = false;
          participant.buffering = false;
          participant.blockerStartedAtMs = null;
          room.reason = "blocker_timeout";
          room.revision += 1;
          presenceChanged = true;
        }

        const subscriber = participant.subscriber;
        if (!subscriber || subscriber.closed) continue;
        if (subscriber.pendingSnapshot) {
          if ((subscriber.controller.desiredSize ?? 1) > 0) this.enqueueSnapshot(subscriber, subscriber.pendingSnapshot);
          else if (subscriber.backedUpAtMs !== null && now - subscriber.backedUpAtMs > 10_000) this.closeStream(subscriber);
        }
        if (!subscriber.closed && now >= subscriber.nextHeartbeatAtMs) {
          const heartbeat: HeartbeatEvent = {
            protocolVersion: PROTOCOL_VERSION,
            roomId: room.roomId,
            epoch: this.epoch,
            serverNowMs: now,
            revision: room.revision,
            presenceRevision: room.presenceRevision,
          };
          this.enqueueRaw(subscriber, this.frame("heartbeat", heartbeat));
          subscriber.nextHeartbeatAtMs = now + HEARTBEAT_DUE_MS;
        }
        if (now >= subscriber.nextAuthAtMs) void this.revalidateSubscriber(room, participant, subscriber);
        if (now >= subscriber.nextMediaAtMs) void this.revalidateMedia(room, participant, subscriber);
      }
      if (this.updatePlaybackMeasurements(room, now)) presenceChanged = true;
      if (presenceChanged) room.presenceRevision += 1;
      room.emptySinceMs = [...room.participants.values()].some((participant) => participant.active && participant.connected)
        ? null
        : (room.emptySinceMs ?? now);
      if (room.hostGraceStartedAtMs !== null && now - room.hostGraceStartedAtMs >= ROOM_POLICY.hostGraceMs) {
        this.electHost(room, "host_transferred");
        continue;
      }
      if (this.releaseBarrier(room, now)) this.publish(room);
      else if (presenceChanged) this.publish(room);

      if (room.phase === "playing" && targetPositionMs(this.snapshot(room, now), now) >= room.durationMs) {
        room.phase = "paused";
        room.anchor = { positionMs: room.durationMs, effectiveAtMs: now, rate: 1 };
        room.resumeAfterPrepare = false;
        room.reason = "media_ended";
        room.revision += 1;
        const currentTitle = room.titles[room.titles.length - 1]?.title ?? "this title";
        this.appendSystemMessage(room, `Finished watching ${currentTitle}`, room.durationMs, currentTitle);
        this.publish(room);
        if (room.policy.autoAdvance && !room.advancing && !room.nextCountdown && room.nextCancelledGeneration !== room.mediaGeneration) {
          this.scheduleAutomaticNext(room, room.mediaGeneration, room.revision);
        }
      }
      for (const companion of room.chatCompanions.values()) {
        const sub = companion.subscriber;
        if (!sub || sub.closed) continue;
        if (now >= sub.nextHeartbeatAtMs) {
          const heartbeat: HeartbeatEvent = {
            protocolVersion: PROTOCOL_VERSION,
            roomId: room.roomId,
            epoch: this.epoch,
            serverNowMs: now,
            revision: room.revision,
            presenceRevision: room.presenceRevision,
          };
          this.enqueueChatRaw(sub, this.frame("heartbeat", heartbeat));
          sub.nextHeartbeatAtMs = now + HEARTBEAT_DUE_MS;
        }
      }
      if (room.nextCountdown && room.nextCountdown.deadlineMs <= now && room.pendingNext && !room.advancing) {
        room.advancing = true;
        const host = room.hostParticipantId ? room.participants.get(room.hostParticipantId) : null;
        const next = room.pendingNext;
        const generation = room.mediaGeneration;
        if (host) void this.advanceResolved(room, host, null, null, next, generation).finally(() => { room.advancing = false; });
        else room.advancing = false;
      }
    }
  }

  private scheduleAutomaticNext(room: RoomRecord, expectedGeneration: number, expectedRevision: number): void {
    const host = room.hostParticipantId ? room.participants.get(room.hostParticipantId) : null;
    if (!host) return;
    room.advancing = true;
    void resolveNextMedia(host.principal, room.media.ratingKey)
      .then((next) => this.withRoomLock(room, () => {
        if (!next.ok || room.phase === "ended" || room.mediaGeneration !== expectedGeneration || room.revision !== expectedRevision) return;
        room.pendingNext = next.value;
        room.nextCountdown = { deadlineMs: this.now() + ROOM_POLICY.nextCountdownMs };
        room.reason = "next_scheduled";
        room.revision += 1;
        this.publish(room);
      }))
      .catch(() => undefined)
      .finally(() => { room.advancing = false; });
  }

  private expireDedupe(now: number): void {
    for (const [key, entry] of this.mutationResults) if (entry.expiresAtMs <= now) this.mutationResults.delete(key);
    for (const [key, bucket] of this.rates) if (now - bucket.startedAtMs > 5 * 60_000) this.rates.delete(key);
  }

  async inviteUsers(principal: PlaybackPrincipal, roomId: string, userIds: string[]): Promise<CachedResponse> {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "Room not found.");
    return this.withRoomLock(room, () => {
      const participant = this.findParticipant(room, principal);
      if (!participant) return failure("not_found", "Room not found.");
      if (room.phase === "ended") return failure("room_ended", "This room has ended.", this.snapshot(room));
      if (room.hostParticipantId !== participant.participantId) return failure("not_host", "Only the host can invite users.");
      for (const id of userIds.slice(0, 32)) {
        if (typeof id === "string" && id.trim()) room.invitedUserIds.add(id.trim());
      }
      room.presenceRevision += 1;
      this.publish(room);
      return success({ invitedUserIds: [...room.invitedUserIds], snapshot: this.snapshot(room) });
    });
  }

  async listActive(principal: PlaybackPrincipal): Promise<CoordinatorResponse<{ items: ActiveRoomSummary[] } | RoomErrorBody>> {
    if (!isWatchTogetherEnabled()) return failure("feature_disabled", "Watch Together is currently disabled.");
    const canList = (room: RoomRecord, now: number) => (
      room.phase !== "ended"
      && room.endedAtMs === null
      && room.media.serverMachineId === principal.serverMachineId
      && !room.bannedUserIds.has(principal.userId)
      && room.invite !== null
      && room.invite.expiresAtMs > now
      && (
        room.openToServer
        || room.invitedUserIds.has(principal.userId)
        || this.findParticipant(room, principal) !== null
      )
    );
    const now = this.now();
    const candidates = [...this.rooms.values()]
      .filter((room) => canList(room, now))
      .sort((a, b) => {
        const aInvited = a.invitedUserIds.has(principal.userId) ? 1 : 0;
        const bInvited = b.invitedUserIds.has(principal.userId) ? 1 : 0;
        return bInvited - aInvited || b.createdAtMs - a.createdAtMs;
      });

    const items: ActiveRoomSummary[] = [];
    for (const room of candidates) {
      const mediaGeneration = room.mediaGeneration;
      const access = await authorizeMedia(
        principal,
        room.media.ratingKey,
        { mediaId: room.media.mediaId, partId: room.media.partId },
        true,
      );
      if (!access.ok || room.mediaGeneration !== mediaGeneration || !canList(room, this.now()) || !room.invite) continue;
      const activeParticipants = [...room.participants.values()].filter((p) => p.active);
      if (activeParticipants.length === 0) continue;
      const meta = access.value.metadata;
      const host = room.hostParticipantId ? room.participants.get(room.hostParticipantId) : null;
      const subtitle = meta.type === "episode" && meta.grandparentTitle
        ? `${meta.grandparentTitle}${meta.parentIndex != null && meta.index != null ? ` (S${meta.parentIndex} E${meta.index})` : ""}`
        : meta.year ? String(meta.year) : null;
      const posterPath = meta.type === "episode" ? (meta.grandparentThumb || meta.thumb) : meta.thumb;
      const backdropPath = meta.art || meta.thumb;
      const isNative = principal.kind === "native";
      items.push({
        roomId: room.roomId,
        phase: room.phase,
        ratingKey: room.media.ratingKey,
        title: meta.title || "Watch Together",
        subtitle,
        posterUrl: posterPath ? (isNative ? imageUrl(posterPath, 400, 600) : buildPosterUrl(posterPath)) : null,
        backdropUrl: backdropPath ? (isNative ? imageUrl(backdropPath, 1280, 720) : buildBackdropUrl(backdropPath)) : null,
        hostName: host?.displayName || activeParticipants[0].displayName,
        memberCount: activeParticipants.length,
        participants: activeParticipants.map((p) => p.displayName),
        joinSecret: room.invite.secret,
        shortCode: room.invite.shortCode,
        invited: room.invitedUserIds.has(principal.userId),
        openToServer: room.openToServer,
        controlMode: room.policy.controlMode,
        createdAtMs: room.createdAtMs,
      });
    }
    const listedAt = this.now();
    return success({ items: items.filter((item) => {
      const room = this.rooms.get(item.roomId);
      return room?.invite?.secret === item.joinSecret && canList(room, listedAt);
    }) });
  }

  // ---------------------------------------------------------------------------
  // Live Companion Chat & Room Chat Engine.

  private currentTitle(room: RoomRecord): ShowingTitleEntry {
    return room.titles[room.titles.length - 1] ?? {
      ratingKey: room.media.ratingKey,
      title: "Watch Together",
      subtitle: null,
      posterUrl: null,
      startedAtMs: room.startedWallClockMs,
    };
  }

  private isHostIdentity(room: RoomRecord, identity: Pick<ChatIdentity, "kind" | "plexUserId">): boolean {
    if (identity.kind !== "plex" || !identity.plexUserId) return false;
    const host = room.hostParticipantId ? room.participants.get(room.hostParticipantId) : null;
    if (host?.active) return host.userId === identity.plexUserId;
    return room.hostUserId === identity.plexUserId;
  }

  private resolveSender(room: RoomRecord, identity: ChatIdentity, overrideName?: string, overrideColor?: string): ChatSender {
    const saved = room.chatProfiles.get(identity.senderId);
    const companion = room.chatCompanions.get(identity.senderId);
    const displayName = overrideName ?? saved?.displayName ?? companion?.displayName ?? identity.displayName;
    const accentColor = overrideColor ?? saved?.accentColor ?? companion?.accentColor ?? identity.accentColor;
    return {
      senderId: identity.senderId,
      kind: identity.kind,
      ...(identity.plexUserId ? { plexUserId: identity.plexUserId } : {}),
      displayName,
      avatarUrl: identity.avatarUrl,
      accentColor,
    };
  }

  private buildNowPlaying(room: RoomRecord, now = this.now()): ChatNowPlaying {
    const title = this.currentTitle(room);
    const activeParticipants = [...room.participants.values()].filter((p) => p.active);
    const host = room.hostParticipantId ? room.participants.get(room.hostParticipantId) : null;
    return {
      roomId: room.roomId,
      shortCode: room.invite?.shortCode ?? null,
      phase: room.phase,
      ratingKey: room.media.ratingKey,
      title: title.title,
      subtitle: title.subtitle,
      posterUrl: title.posterUrl,
      durationMs: room.durationMs,
      anchor: { ...room.anchor },
      serverNowMs: now,
      hostName: host?.displayName ?? room.hostName,
      watchingCount: activeParticipants.length,
      chatCount: this.buildChatRoster(room).length,
      privateShowingId: room.privateShowingId,
    };
  }

  private buildChatRoster(room: RoomRecord): ChatRosterMember[] {
    const bySender = new Map<string, ChatRosterMember>();
    const host = room.hostParticipantId ? room.participants.get(room.hostParticipantId) : null;

    for (const participant of room.participants.values()) {
      if (!participant.active) continue;
      const senderId = `plex:${participant.userId}`;
      const profile = room.chatProfiles.get(senderId);
      const ledger = room.participantLedger.get(senderId);
      bySender.set(senderId, {
        senderId,
        kind: "plex",
        displayName: profile?.displayName ?? participant.displayName,
        avatarUrl: ledger?.avatarUrl ?? null,
        accentColor: profile?.accentColor ?? defaultAccentColorFor(senderId),
        isHost: host?.participantId === participant.participantId,
        watching: true,
      });
    }

    for (const companion of room.chatCompanions.values()) {
      const existing = bySender.get(companion.senderId);
      if (existing) {
        if (!existing.avatarUrl && companion.avatarUrl) existing.avatarUrl = companion.avatarUrl;
        continue;
      }
      const profile = room.chatProfiles.get(companion.senderId);
      bySender.set(companion.senderId, {
        senderId: companion.senderId,
        kind: companion.kind,
        displayName: profile?.displayName ?? companion.displayName,
        avatarUrl: companion.avatarUrl,
        accentColor: profile?.accentColor ?? companion.accentColor,
        isHost: companion.kind === "plex" && Boolean(companion.plexUserId && host?.userId === companion.plexUserId),
        watching: false,
      });
    }

    return [...bySender.values()].sort((a, b) => Number(b.isHost) - Number(a.isHost) || Number(b.watching) - Number(a.watching) || a.displayName.localeCompare(b.displayName));
  }

  private enqueueChatRaw(subscriber: ChatSubscriber, frame: string): boolean {
    if (subscriber.closed) return false;
    try {
      subscriber.controller.enqueue(encoder.encode(frame));
      return true;
    } catch {
      this.closeChatStream(subscriber);
      return false;
    }
  }

  private closeChatStream(subscriber: ChatSubscriber | null): void {
    if (!subscriber || subscriber.closed) return;
    subscriber.closed = true;
    subscriber.cleanup();
    try { subscriber.controller.close(); } catch { /* already closed */ }
  }

  private closeChatCompanion(room: RoomRecord, companion: ChatCompanionRecord, reason: TerminalReason): void {
    const subscriber = companion.subscriber;
    if (!subscriber) return;
    const event: EndedEvent = {
      protocolVersion: PROTOCOL_VERSION,
      roomId: room.roomId,
      epoch: this.epoch,
      reason,
    };
    this.enqueueChatRaw(subscriber, this.frame("ended", event));
    this.closeChatStream(subscriber);
    companion.subscriber = null;
  }

  private broadcastChatEvent(room: RoomRecord, event: string, payload: unknown, id?: string): void {
    const frame = this.frame(event, payload, id);
    for (const participant of room.participants.values()) {
      if (participant.active && participant.subscriber && !participant.subscriber.closed) {
        this.enqueueRaw(participant.subscriber, frame);
      }
    }
    for (const companion of room.chatCompanions.values()) {
      if (companion.subscriber && !companion.subscriber.closed) {
        this.enqueueChatRaw(companion.subscriber, frame);
      }
    }
  }

  private broadcastRoster(room: RoomRecord): void {
    this.broadcastChatEvent(room, "chat_roster", { roster: this.buildChatRoster(room) });
  }

  private appendChatMessage(room: RoomRecord, message: ChatMessage): void {
    room.messages.push(message);
    if (room.messages.length > ROOM_POLICY.maxChatMessagesPerRoom) {
      room.messages.splice(0, room.messages.length - ROOM_POLICY.maxChatMessagesPerRoom);
    }
    this.broadcastChatEvent(room, "chat_message", message, `${this.epoch}:chat:${message.seq}`);
  }

  private appendSystemMessage(room: RoomRecord, body: string, mediaPositionMs: number | null, mediaTitle?: string): void {
    const message: ChatMessage = {
      id: this.idFn(),
      seq: room.nextChatSeq++,
      kind: "system",
      sender: SYSTEM_SENDER,
      body,
      ...(mediaTitle ? { mediaTitle } : {}),
      mediaPositionMs,
      createdAtMs: this.wallNowFn(),
      reactions: {},
    };
    this.appendChatMessage(room, message);
  }

  private deleteChatMessageInternal(room: RoomRecord, messageId: string): boolean {
    const message = room.messages.find((item) => item.id === messageId && item.kind === "text");
    if (!message || message.deleted) return false;
    message.deleted = true;
    message.body = "";
    message.reactions = {};
    delete message.reactionSenders;
    this.broadcastChatEvent(room, "chat_deleted", { messageId } satisfies ChatDeletedEvent);
    return true;
  }

  private kickChatterInternal(room: RoomRecord, senderId: string): boolean {
    let found = false;
    room.bannedChatSenderIds.add(senderId);

    const companion = room.chatCompanions.get(senderId);
    if (companion) {
      found = true;
      this.closeChatCompanion(room, companion, "removed");
      room.chatCompanions.delete(senderId);
    }

    if (senderId.startsWith("plex:")) {
      const userId = senderId.slice("plex:".length);
      room.bannedUserIds.add(userId);
      for (const participant of [...room.participants.values()]) {
        if (participant.active && participant.userId === userId && participant.participantId !== room.hostParticipantId) {
          found = true;
          this.removeParticipant(room, participant, true, "removed");
          room.reason = "participant_removed";
        }
      }
    }

    if (found) {
      this.broadcastRoster(room);
      this.publish(room);
    }
    return found;
  }

  private resolveChatRoom(request: ChatJoinRequest, identity: ChatIdentity, now: number): RoomRecord | null {
    if ("code" in request) {
      const normalized = normalizeRoomCode(request.code);
      const roomId = this.shortCodes.get(normalized);
      const candidate = roomId ? this.rooms.get(roomId) : undefined;
      if (candidate?.invite && candidate.invite.shortCode === normalized && candidate.invite.expiresAtMs > now && candidate.phase !== "ended") {
        return candidate;
      }
      return null;
    }
    if ("invite" in request) {
      const hash = inviteHash(request.invite);
      const roomId = this.invites.get(hash);
      const candidate = roomId ? this.rooms.get(roomId) : undefined;
      if (candidate?.invite && candidate.invite.hash === hash && candidate.invite.expiresAtMs > now && candidate.phase !== "ended") {
        return candidate;
      }
      return null;
    }
    // Lookup by roomId is only permitted for authenticated Plex users who are authorized/active in the room.
    if (identity.kind !== "plex" || !identity.plexUserId) return null;
    const candidate = this.rooms.get(request.roomId);
    if (!candidate || candidate.phase === "ended") return null;
    const isMember = [...candidate.participants.values()].some((p) => p.active && p.userId === identity.plexUserId);
    if (isMember || candidate.openToServer || candidate.invitedUserIds.has(identity.plexUserId)) {
      return candidate;
    }
    return null;
  }

  private hasChatAccess(room: RoomRecord, identity: ChatIdentity): boolean {
    if (room.bannedChatSenderIds.has(identity.senderId)) return false;
    if (identity.plexUserId && room.bannedUserIds.has(identity.plexUserId)) return false;
    if (room.chatCompanions.has(identity.senderId)) return true;
    if (identity.kind === "plex" && identity.plexUserId) {
      return [...room.participants.values()].some((p) => p.active && p.userId === identity.plexUserId);
    }
    return false;
  }

  async joinChat(identity: ChatIdentity, request: ChatJoinRequest, clientKey = identity.senderId): Promise<CoordinatorResponse<ChatBootstrap | RoomErrorBody>> {
    if (!isWatchTogetherEnabled()) return failure("feature_disabled", "Watch Together is currently disabled.");
    const now = this.now();
    const room = this.resolveChatRoom(request, identity, now);
    if (!room) {
      if (this.rateLimited(`chat-join:${clientKey}`, 20, 60_000, now)) {
        return failure("rate_limited", "Too many room code attempts. Try again later.");
      }
      return failure("not_found", "This Watch Together session is unavailable or has ended.");
    }
    return this.withRoomLock(room, () => {
      if (room.phase === "ended") return failure("room_ended", "This Watch Together session has ended.");
      if (room.bannedChatSenderIds.has(identity.senderId) || (identity.plexUserId && room.bannedUserIds.has(identity.plexUserId))) {
        return failure("removed", "You were removed from this Watch Together session.");
      }

      const existing = room.chatCompanions.get(identity.senderId);
      const isPlaybackMember = identity.kind === "plex" && Boolean(identity.plexUserId && [...room.participants.values()].some((p) => p.active && p.userId === identity.plexUserId));

      if (!existing && !isPlaybackMember && room.chatCompanions.size >= ROOM_POLICY.maxChatCompanions) {
        return failure("capacity_exceeded", "This chat room is full.");
      }

      if (identity.kind === "guest" && !existing && !request.displayName) {
        return failure("invalid_request", "Choose a display name to join chat.");
      }

      const sender = this.resolveSender(room, identity, request.displayName, request.accentColor);
      if (request.displayName || request.accentColor) {
        room.chatProfiles.set(identity.senderId, {
          displayName: sender.displayName,
          accentColor: sender.accentColor,
        });
      }

      const companion: ChatCompanionRecord = existing ?? {
        senderId: identity.senderId,
        kind: identity.kind,
        ...(identity.plexUserId ? { plexUserId: identity.plexUserId } : {}),
        displayName: sender.displayName,
        avatarUrl: sender.avatarUrl,
        accentColor: sender.accentColor,
        joinedAtMs: this.wallNowFn(),
        subscriber: null,
      };
      companion.displayName = sender.displayName;
      companion.accentColor = sender.accentColor;
      if (sender.avatarUrl) companion.avatarUrl = sender.avatarUrl;
      room.chatCompanions.set(identity.senderId, companion);

      if (identity.plexUserId) room.participantUserIds.add(identity.plexUserId);
      room.participantLedger.set(identity.senderId, {
        senderId: identity.senderId,
        kind: identity.kind,
        ...(identity.plexUserId ? { plexUserId: identity.plexUserId } : {}),
        displayName: sender.displayName,
        avatarUrl: sender.avatarUrl,
      });

      if (!existing && !isPlaybackMember) {
        this.appendSystemMessage(
          room,
          `${sender.displayName} joined chat`,
          targetPositionMs(this.snapshot(room, this.now()), this.now())
        );
      }
      this.broadcastRoster(room);

      const nowPlaying = this.buildNowPlaying(room, this.now());
      const canWatchOnDevice = identity.kind === "plex" && Boolean(room.invite);
      const bootstrap: ChatBootstrap = {
        roomId: room.roomId,
        epoch: this.epoch,
        self: { ...sender, isHost: this.isHostIdentity(room, identity) },
        nowPlaying,
        messages: room.messages.filter((m) => !m.deleted),
        roster: this.buildChatRoster(room),
        canWatchOnDevice,
        joinPath: canWatchOnDevice && room.invite?.shortCode ? `/join/${room.invite.shortCode}` : null,
      };
      return success(bootstrap);
    });
  }

  getRoomChatBootstrap(principal: PlaybackPrincipal, roomId: string): CoordinatorResponse<ChatBootstrap | RoomErrorBody> {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "Room not found.");
    const participant = this.findParticipant(room, principal);
    if (!participant) return failure("not_found", "Room not found.");
    if (room.phase === "ended") return failure("room_ended", "This room has ended.", this.snapshot(room));
    const senderId = `plex:${principal.userId}`;
    const identity: ChatIdentity = {
      senderId,
      kind: "plex",
      plexUserId: principal.userId,
      displayName: participant.displayName,
      avatarUrl: principal.avatarUrl ?? room.participantLedger.get(senderId)?.avatarUrl ?? null,
      accentColor: defaultAccentColorFor(senderId),
      serverMachineId: principal.serverMachineId,
      isOwner: false,
    };
    const sender = this.resolveSender(room, identity);
    return success({
      roomId: room.roomId,
      epoch: this.epoch,
      self: { ...sender, isHost: room.hostParticipantId === participant.participantId },
      nowPlaying: this.buildNowPlaying(room),
      messages: room.messages.filter((m) => !m.deleted),
      roster: this.buildChatRoster(room),
      canWatchOnDevice: true,
      joinPath: room.invite?.shortCode ? `/join/${room.invite.shortCode}` : null,
    });
  }

  subscribeChat(identity: ChatIdentity, roomId: string, request: Request): CoordinatorResponse<ReadableStream<Uint8Array> | RoomErrorBody> {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "This Watch Together session is unavailable or has ended.");
    if (room.phase === "ended") return failure("room_ended", "This Watch Together session has ended.");
    if (!this.hasChatAccess(room, identity)) {
      return failure("forbidden", "Join this chat with the room code first.");
    }

    let companion = room.chatCompanions.get(identity.senderId);
    if (!companion) {
      const sender = this.resolveSender(room, identity);
      companion = {
        senderId: identity.senderId,
        kind: identity.kind,
        ...(identity.plexUserId ? { plexUserId: identity.plexUserId } : {}),
        displayName: sender.displayName,
        avatarUrl: sender.avatarUrl,
        accentColor: sender.accentColor,
        joinedAtMs: this.wallNowFn(),
        subscriber: null,
      };
      room.chatCompanions.set(identity.senderId, companion);
    }

    if (companion.subscriber) this.closeChatCompanion(room, companion, "replaced");
    const targetCompanion = companion;
    let subscriber!: ChatSubscriber;
    const stream = new ReadableStream<Uint8Array>({
      start: (controller) => {
        const now = this.now();
        subscriber = {
          controller,
          closed: false,
          nextHeartbeatAtMs: now + HEARTBEAT_DUE_MS,
          cleanup: () => {
            if (targetCompanion.subscriber === subscriber) targetCompanion.subscriber = null;
          },
        };
        targetCompanion.subscriber = subscriber;
        this.enqueueChatRaw(subscriber, "retry: 3000\n\n");
        this.enqueueChatRaw(subscriber, this.frame("now_playing", this.buildNowPlaying(room, now)));
        this.enqueueChatRaw(subscriber, this.frame("chat_roster", { roster: this.buildChatRoster(room) }));
      },
      cancel: () => {
        if (subscriber) subscriber.closed = true;
        subscriber?.cleanup();
      },
    });

    request.signal.addEventListener("abort", () => {
      this.closeChatStream(subscriber);
    }, { once: true });

    return success(stream);
  }

  async chatAction(identity: ChatIdentity, roomId: string, action: ChatActionRequest): Promise<CoordinatorResponse<unknown>> {
    const room = this.rooms.get(roomId);
    if (!room) return failure("not_found", "This Watch Together session is unavailable or has ended.");
    return this.withRoomLock(room, () => {
      if (room.phase === "ended") return failure("room_ended", "This Watch Together session has ended.");
      if (!this.hasChatAccess(room, identity)) {
        return failure("forbidden", "Join this chat before sending messages.");
      }
      const now = this.now();
      const sender = this.resolveSender(room, identity);
      const isHost = this.isHostIdentity(room, identity);

      switch (action.action) {
        case "send": {
          if (this.rateLimited(`chat-send:${room.roomId}:${identity.senderId}`, 12, 10_000, now)) {
            return failure("rate_limited", "You are sending messages too quickly.");
          }
          const mediaPositionMs = targetPositionMs(this.snapshot(room, now), now);
          const message: ChatMessage = {
            id: this.idFn(),
            seq: room.nextChatSeq++,
            kind: "text",
            sender,
            body: action.body,
            mediaTitle: this.currentTitle(room).title,
            mediaPositionMs,
            createdAtMs: this.wallNowFn(),
            reactions: {},
          };
          this.appendChatMessage(room, message);
          return success({ message }, 201);
        }
        case "react": {
          if (this.rateLimited(`chat-react:${room.roomId}:${identity.senderId}`, 25, 10_000, now)) {
            return failure("rate_limited", "Too many reactions. Slow down a bit.");
          }
          const message = room.messages.find((item) => item.id === action.messageId && !item.deleted);
          if (!message) return failure("not_found", "Chat message not found.");
          const existing = message.reactions[action.emoji] ?? [];
          const hasReacted = existing.includes(identity.senderId);
          const updated = hasReacted
            ? existing.filter((id) => id !== identity.senderId)
            : [...existing, identity.senderId];
          if (updated.length === 0) {
            delete message.reactions[action.emoji];
          } else {
            message.reactions[action.emoji] = updated;
          }
          const reactionSenders = { ...message.reactionSenders };
          if (!hasReacted) {
            const { displayName, avatarUrl, accentColor } = sender;
            reactionSenders[sender.senderId] = { displayName, avatarUrl, accentColor };
          } else if (!Object.values(message.reactions).some((ids) => ids.includes(sender.senderId))) {
            delete reactionSenders[sender.senderId];
          }
          message.reactionSenders = reactionSenders;
          const payload: ChatReactionUpdate = {
            messageId: message.id,
            reactions: { ...message.reactions },
            reactionSenders,
          };
          this.broadcastChatEvent(room, "chat_reaction", payload);
          return success(payload);
        }
        case "floating-reaction": {
          if (this.rateLimited(
            `chat-burst:${room.roomId}:${identity.senderId}`,
            ROOM_POLICY.maxFloatingReactionsPerSender,
            ROOM_POLICY.floatingReactionWindowMs,
            now,
          )) {
            return failure("rate_limited", "Too many reactions. Slow down a bit.");
          }
          const payload: FloatingReactionEvent = {
            id: this.idFn(),
            emoji: action.emoji,
            senderId: sender.senderId,
            senderName: sender.displayName,
            senderAvatarUrl: sender.avatarUrl,
            senderAccentColor: sender.accentColor,
            ...(action.originId ? { originId: action.originId } : {}),
            atMs: this.wallNowFn(),
          };
          this.broadcastChatEvent(room, "floating_reaction", payload);
          return success({ reaction: payload }, 201);
        }
        case "profile": {
          const nextName = action.displayName ?? sender.displayName;
          const nextColor = action.accentColor ?? sender.accentColor;
          room.chatProfiles.set(identity.senderId, {
            displayName: nextName,
            accentColor: nextColor,
          });
          const companion = room.chatCompanions.get(identity.senderId);
          if (companion) {
            companion.displayName = nextName;
            companion.accentColor = nextColor;
          }
          const ledger = room.participantLedger.get(identity.senderId);
          if (ledger) ledger.displayName = nextName;
          this.broadcastRoster(room);
          return success({
            self: {
              ...sender,
              displayName: nextName,
              accentColor: nextColor,
              isHost,
            },
          });
        }
        case "delete": {
          const message = room.messages.find((item) => item.id === action.messageId && item.kind === "text");
          if (!message || message.deleted) return failure("not_found", "Chat message not found.");
          if (!isHost && message.sender.senderId !== identity.senderId) {
            return failure("not_host", "Only the host or message author can delete this message.");
          }
          this.deleteChatMessageInternal(room, action.messageId);
          return success({ deleted: true, messageId: action.messageId });
        }
        case "kick": {
          if (!isHost) return failure("not_host", "Only the host can remove participants.");
          if (action.senderId === identity.senderId) {
            return failure("invalid_request", "The host cannot remove themselves.");
          }
          const kicked = this.kickChatterInternal(room, action.senderId);
          if (!kicked) return failure("not_found", "Participant not found.");
          return success({ kicked: true, senderId: action.senderId });
        }
      }
    });
  }

  diagnostics() {
    const now = this.now();
    const rooms = [...this.rooms.values()];
    return {
      rooms: rooms.length,
      participants: rooms.reduce((total, room) => total + room.participants.size, 0),
      connected: rooms.reduce((total, room) => total + [...room.participants.values()].filter((participant) => participant.connected).length, 0),
      subscribers: rooms.reduce((total, room) => total + [...room.participants.values()].filter((participant) => participant.subscriber && !participant.subscriber.closed).length, 0),
      dedupeEntries: this.mutationResults.size,
      roomDetails: rooms.map((room) => ({
        roomIdPrefix: room.roomId.slice(0, 8),
        phase: room.phase,
        revision: room.revision,
        presenceRevision: room.presenceRevision,
        participants: room.participants.size,
        connected: [...room.participants.values()].filter((participant) => participant.connected).length,
        driftEstimatesMs: this.sampledPlayback(room, now).map((sample) => sample.driftMs),
      })),
    };
  }
}

declare global {
  // Global singleton declaration requires `var` so repeated module evaluation shares one binding.
  // eslint-disable-next-line no-var
  var __watchtowerRoomCoordinator: RoomCoordinator | undefined;
}

export function getRoomCoordinator(): RoomCoordinator {
  globalThis.__watchtowerRoomCoordinator ??= new RoomCoordinator();
  return globalThis.__watchtowerRoomCoordinator;
}

/** Room-mode context for the watch loader; null when the caller is not an active member. */
export function getMemberPlaybackContext(roomId: string, principal: PlaybackPrincipal): MemberPlaybackContext | null {
  return getRoomCoordinator().memberPlaybackContext(roomId, principal);
}

/** Rollout switch: `WATCH_TOGETHER=disabled` rejects new rooms/joins. */
export function isWatchTogetherEnabled(): boolean {
  return process.env.WATCH_TOGETHER !== "disabled";
}

/** Called on logout: ends this browser device's memberships for the user. */
export function leaveDeviceMemberships(userId: string, deviceSessionId: string): void {
  getRoomCoordinator().leaveDeviceMemberships(userId, deviceSessionId);
}

// Native device revocation, sign-out and profile switches end that device's memberships too.
onDeviceIdentityEnded(({ userId, deviceSessionId }) => leaveDeviceMemberships(userId, deviceSessionId));
