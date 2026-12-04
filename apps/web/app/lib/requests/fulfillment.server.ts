import { createHash } from "node:crypto";
import { open } from "node:fs/promises";
import { extname, isAbsolute, join } from "node:path";
import { getServerConfig } from "~/lib/config/server-config.server";
import { NativeError } from "~/lib/native/http.server";
import { recordOperationsFulfillmentUnavailable, recordOperationsJobOutcome } from "~/lib/operations/runtime.server";
import { PlexClient } from "~/lib/plex/client.server";
import { effectiveQualityProfile, evaluateQuality, object, readQualityProfile, type QualityCandidate } from "~/lib/quality/profile";
import { directory, fingerprint, matchingFile, publishFile, sourceSegments, within } from "./files.server";
import { inspectFulfillmentScope, resumeImport, startImport, validateUpgradeScope, verifyUpgradeVersion, type ImportPlex } from "./import.server";
import { monitorNextSeries } from "./monitor.server";
import { createHttpsAcquirer } from "./network.server";
import { installUpgrade, installedVersion, restoreUpgrade } from "./upgrade.server";
import { nativeRequestsEnabled } from "./service.server";
import {
  advanceFulfillmentUpgrade, assertFulfillment, bindFulfillmentInput, bindFulfillmentPolicy, claimFulfillment, confirmVerifiedJob, finishFulfillment, fulfillmentInputs, importJobs, markFulfillmentReported, pendingFulfillmentOutcomes, renewFulfillment,
  fulfillmentUpgrades, planFulfillmentUpgrade,
  type FulfillmentBinding, type FulfillmentClaim, type FulfillmentPolicy, type FulfillmentScope, type FulfillmentUpgrade, type ImportJob, type RequestActor,
} from "./store.server";

export interface ReleaseTarget extends FulfillmentScope {
  tmdbId: number;
  season: number;
  episode: number;
}

export type FulfillmentCandidate = FulfillmentBinding["candidate"];

export interface FulfillmentAdapters {
  candidates(target: ReleaseTarget): Promise<FulfillmentCandidate[]>;
  acquire(binding: FulfillmentBinding, assertLease: () => void): Promise<void>;
}

type Notify = typeof recordOperationsJobOutcome;
interface FulfillmentRun {
  actor: RequestActor;
  plex: ImportPlex;
  adapters: FulfillmentAdapters;
  scopes: FulfillmentPolicy[];
  notify?: Notify;
  now?: () => number;
  stopped?: () => boolean;
}

const LEASE_MS = 2 * 60_000;
const RESCAN_MS = 60_000;
const MAX_FAILURES = 5;

function jobTarget(job: ImportJob, episode: number): ReleaseTarget {
  return { type: job.type, tmdbId: job.tmdbId, season: job.season, is4k: job.is4k, episode };
}

function candidateBinding(job: ImportJob, scope: FulfillmentPolicy, episode: number, candidates: FulfillmentCandidate[], current?: QualityCandidate): FulfillmentBinding | null {
  const selection = evaluateQuality(scope.profile, candidates, current);
  const candidate = candidates.find(({ id }) => id === selection.selectedId);
  if (!candidate) return null;
  const name = createHash("sha256").update(JSON.stringify([job.id, episode, candidate.id])).digest("hex");
  const stagedSource = `fulfillment/${name}${extname(candidate.path).toLowerCase()}`;
  sourceSegments(stagedSource);
  return {
    candidate, episode, stagedSource, rootId: scope.rootId,
    profile: selection.profile,
    decision: selection.decisions.find(({ id }) => id === candidate.id),
  };
}

const UPGRADE_CHECK_MS = 6 * 60 * 60_000;
const UPGRADE_VERIFY_MS = 30 * 60_000;
type UpgradeResult = "idle" | "waiting" | "succeeded" | "failed";

async function reconcileUpgrade(
  run: FulfillmentRun, claim: FulfillmentClaim, job: ImportJob, upgrade: FulfillmentUpgrade,
  enabled: boolean, now: () => number, assertLease: () => void,
): Promise<UpgradeResult> {
  const { actor, plex } = run;
  const original = upgrade.previous;
  await validateUpgradeScope(job, original, plex);
  const paths = {
    id: upgrade.id, root: original.localRoot,
    source: join(original.stagingRoot, ...sourceSegments(upgrade.binding.stagedSource)),
    target: join(original.localRoot, ...sourceSegments(original.relativePath)),
    previous: original, replacement: upgrade.replacement,
  };
  const timedOut = now() - upgrade.startedAt >= UPGRADE_VERIFY_MS;
  if (!enabled || timedOut) {
    await restoreUpgrade(paths, assertLease);
    advanceFulfillmentUpgrade(actor, claim, now(), upgrade.id, "reverted");
    return timedOut && enabled ? "failed" : "idle";
  }

  if (upgrade.state === "published" && await installedVersion(paths) === "previous") {
    advanceFulfillmentUpgrade(actor, claim, now(), upgrade.id, "reverted");
    return "idle";
  }
  await installUpgrade(paths, assertLease);
  advanceFulfillmentUpgrade(actor, claim, now(), upgrade.id, "published");
  if (!await verifyUpgradeVersion(job, original, upgrade.replacement.size, plex)) return "waiting";
  assertLease();
  if (await installedVersion(paths) !== "replacement") return "waiting";
  return advanceFulfillmentUpgrade(actor, claim, now(), upgrade.id, "verified") ? "succeeded" : "waiting";
}

async function checkForUpgrades(
  run: FulfillmentRun, claim: FulfillmentClaim, policy: FulfillmentPolicy, enabled: boolean,
  now: () => number, assertLease: () => void,
): Promise<UpgradeResult> {
  if (claim.recoveredCompletion) return "succeeded";
  const { actor, plex, adapters } = run;
  const job = importJobs(actor, claim.requestId).find(({ id }) => id === claim.jobId);
  if (!job) return "idle";
  const upgrades = fulfillmentUpgrades(actor, claim, now());
  const active = upgrades.find(({ state }) => state === "planned" || state === "published");
  if (active) return reconcileUpgrade(run, claim, job, active, enabled, now, assertLease);
  if (!enabled || !effectiveQualityProfile(policy.profile).upgrade.allowed) return "idle";

  const inputs = fulfillmentInputs(actor, claim, now());
  for (const existing of job.files) {
    if (existing.state !== "verified") continue;
    const incumbent = inputs.find(({ episode, stagedSource }) => episode === existing.episode && stagedSource === existing.source);
    if (!incumbent) continue;
    await validateUpgradeScope(job, existing, plex);
    if (!await verifyUpgradeVersion(job, existing, existing.size, plex)) continue;
    const extension = extname(existing.relativePath).toLowerCase();
    const attempted = new Set(upgrades.filter(({ binding }) => binding.episode === existing.episode).map(({ binding }) => binding.candidate.id));
    const candidates = (await adapters.candidates(jobTarget(job, existing.episode))).filter((candidate) =>
      candidate.id !== incumbent.candidate.id && !attempted.has(candidate.id) && extname(candidate.path).toLowerCase() === extension);
    const binding = candidateBinding(job, policy, existing.episode, candidates, incumbent.candidate);
    if (!binding) continue;
    assertLease();
    await adapters.acquire(binding, assertLease);
    assertLease();
    const replacement = await fingerprint(join(existing.stagingRoot, ...sourceSegments(binding.stagedSource)));
    const upgrade = planFulfillmentUpgrade(actor, claim, now(), { previous: existing, binding, replacement });
    if (upgrade.state === "skipped") continue;
    return reconcileUpgrade(run, claim, job, upgrade, enabled, now, assertLease);
  }
  return "idle";
}

async function reconcile(
  run: FulfillmentRun, claim: FulfillmentClaim, scope: FulfillmentPolicy, currentTime: () => number, assertLease: () => void,
): Promise<boolean> {
  const { actor, plex, adapters } = run;
  const job = importJobs(actor, claim.requestId).find(({ id }) => id === claim.jobId);
  if (!job) return false;
  if (job.state === "available") return true;

  const inputs = fulfillmentInputs(actor, claim, currentTime());
  if (inputs.some(({ rootId }) => rootId !== scope.rootId)) {
    throw new NativeError(409, "conflict", "The fulfillment destination changed after a candidate was selected.");
  }
  const pendingFile = job.files.find(({ state }) => state !== "verified");
  if (pendingFile) {
    assertLease();
    const pending = await resumeImport(actor, claim.requestId, job.id, pendingFile.id, plex, claim);
    return pending.jobAvailable;
  }

  const today = new Date(currentTime()).toISOString().slice(0, 10);
  const visibility = await inspectFulfillmentScope(job, scope.rootId, plex, today);
  if (visibility.expected.every((episode) => visibility.visible.has(episode))) {
    assertLease();
    return confirmVerifiedJob(actor, claim);
  }

  const missing = visibility.released.filter((episode) => !visibility.visible.has(episode)
    && !job.files.some((file) => file.episode === episode));
  for (const episode of missing) {
    assertLease();
    let binding = inputs.find((item) => item.episode === episode);
    if (!binding) {
      const candidates = await adapters.candidates(jobTarget(job, episode));
      const selected = candidateBinding(job, scope, episode, candidates);
      if (!selected) continue;
      assertLease();
      binding = bindFulfillmentInput(actor, claim, currentTime(), selected);
    }
    await adapters.acquire(binding, assertLease);
    assertLease();
    const result = await startImport(actor, claim.requestId, job.id, {
      rootId: binding.rootId, source: binding.stagedSource, episode: job.type === "tv" ? episode : undefined,
    }, plex, claim);
    return result.jobAvailable;
  }
  return false;
}

function reportOutcomes(actor: RequestActor, notify: Notify, now: () => number) {
  for (const { id, result } of pendingFulfillmentOutcomes(actor)) {
    try {
      if (!notify({ serverMachineId: actor.serverMachineId, attemptId: `fulfillment:${id}`, result })) return;
      markFulfillmentReported(actor, id, now());
    } catch {
      return; // A later cycle replays the same event identity.
    }
  }
}

export async function fulfillNext(run: FulfillmentRun): Promise<boolean> {
  const now = run.now ?? Date.now;
  const { actor, scopes } = run;
  if (run.stopped?.()) return false;
  if (run.notify) reportOutcomes(actor, run.notify, now);
  const claim = claimFulfillment(actor, scopes, now(), LEASE_MS);
  if (!claim) return false;
  const scope = scopes.find((item) => item.type === claim.type && item.is4k === claim.is4k)!;
  const assertLease = () => {
    if (run.stopped?.()) throw new NativeError(409, "conflict", "The fulfillment worker stopped.");
    assertFulfillment(actor, claim, now());
  };
  const heartbeat = setInterval(() => {
    if (run.stopped?.()) return;
    try { renewFulfillment(actor, claim, now(), LEASE_MS); }
    catch { /* The next write rechecks ownership of the lease. */ }
  }, LEASE_MS / 3);
  heartbeat.unref?.();
  try {
    const policy = bindFulfillmentPolicy(actor, claim, now(), scope);
    if (claim.available) {
      const result = await checkForUpgrades(run, claim, policy, scope.upgrades === true, now, assertLease);
      if (run.stopped?.()) return true;
      finishFulfillment(actor, claim, result === "idle" ? "waiting" : result, now(), now() + (result === "waiting" ? RESCAN_MS : UPGRADE_CHECK_MS));
    } else {
      const available = await reconcile(run, claim, policy, now, assertLease);
      if (run.stopped?.()) return true;
      finishFulfillment(actor, claim, available ? "succeeded" : "waiting", now(), now() + (available && scope.upgrades ? UPGRADE_CHECK_MS : RESCAN_MS));
    }
  } catch {
    if (run.stopped?.()) return true;
    const exhausted = !claim.available && claim.failures + 1 >= MAX_FAILURES;
    const delay = RESCAN_MS * 2 ** Math.min(claim.failures, MAX_FAILURES - 1);
    finishFulfillment(actor, claim, exhausted ? "failed" : "retry", now(), now() + delay);
  } finally {
    clearInterval(heartbeat);
  }
  if (run.notify) reportOutcomes(actor, run.notify, now);
  return true;
}

async function readBoundedJson(path: string, maximum: number): Promise<unknown> {
  const file = await open(path, "r");
  try {
    if (!(await file.stat()).isFile()) throw new Error("Expected a JSON file.");
    const buffer = Buffer.alloc(maximum + 1);
    let size = 0;
    while (size < buffer.length) {
      const { bytesRead } = await file.read(buffer, size, buffer.length - size, size);
      if (bytesRead === 0) break;
      size += bytesRead;
    }
    if (size > maximum) throw new Error("Fulfillment JSON exceeds its configured limit.");
    return JSON.parse(buffer.toString("utf8", 0, size));
  } finally { await file.close(); }
}

function releaseCandidate(value: unknown): FulfillmentCandidate {
  const release = object(value);
  if (!release || typeof release.id !== "string" || !release.id || release.id.length > 200 || typeof release.quality !== "string"
    || !release.quality || release.quality.length > 200 || typeof release.path !== "string") throw new Error("Invalid catalog candidate.");
  sourceSegments(release.path);
  const validateFacts = (key: "codec" | "language" | "hdr") => {
    const values = release[key];
    if (values === undefined) return undefined;
    if (!Array.isArray(values) || values.length > 20 || !values.every((value) => typeof value === "string" && value.length <= 200)) {
      throw new Error("Invalid catalog metadata.");
    }
    return values as string[];
  };
  let transfer: FulfillmentCandidate["transfer"];
  if (release.size !== undefined || release.sha256 !== undefined) {
    if (typeof release.size !== "number" || !Number.isSafeInteger(release.size) || release.size < 8
      || typeof release.sha256 !== "string" || !/^[a-fA-F0-9]{64}$/.test(release.sha256)) throw new Error("Invalid release integrity metadata.");
    transfer = { size: release.size, digest: release.sha256.toLowerCase() };
  }
  return { id: release.id, path: release.path, quality: release.quality, codec: validateFacts("codec"), hdr: validateFacts("hdr"), language: validateFacts("language"), transfer };
}

function catalogCandidates(manifest: string): FulfillmentAdapters["candidates"] {
  return async (target) => {
    const catalog = object(await readBoundedJson(manifest, 4 * 1024 * 1024));
    if (!Array.isArray(catalog?.releases) || catalog.releases.length > 20_000) throw new Error("Invalid fulfillment catalog.");
    return catalog.releases.filter((value) => {
      const release = object(value);
      return release?.type === target.type && release.tmdbId === target.tmdbId && release.is4k === target.is4k
        && (target.type === "movie" || (release.season === target.season && release.episode === target.episode));
    }).map(releaseCandidate);
  };
}

export function createDirectoryAdapters(config: { manifest: string; inbox: string; staging: string }): FulfillmentAdapters {
  return {
    candidates: catalogCandidates(config.manifest),
    async acquire(binding, assertLease) {
      const [sourceRoot, stagingRoot] = await Promise.all([directory(config.inbox), directory(config.staging)]);
      if (within(sourceRoot, stagingRoot) || within(stagingRoot, sourceRoot)) {
        throw new NativeError(409, "conflict", "The acquisition and staging directories must be separate.");
      }
      const source = join(sourceRoot, ...sourceSegments(binding.candidate.path));
      const target = join(stagingRoot, ...sourceSegments(binding.stagedSource));
      assertLease();
      const expected = await fingerprint(source);
      if (binding.candidate.transfer && (binding.candidate.transfer.size !== expected.size || binding.candidate.transfer.digest !== expected.digest)) {
        throw new Error("The inbox file failed its catalog integrity check.");
      }
      if (!await matchingFile(target, expected)) await publishFile(source, target, stagingRoot, expected, assertLease);
    },
  };
}

export async function loadWorker(path: string, staging: string) {
  const config = object(await readBoundedJson(path, 1024 * 1024));
  if (!config || typeof config.manifest !== "string" || !isAbsolute(config.manifest)
    || !Array.isArray(config.scopes) || config.scopes.length < 1 || config.scopes.length > 4 || !isAbsolute(staging)) {
    throw new Error("Invalid fulfillment configuration.");
  }
  const scopes: FulfillmentPolicy[] = config.scopes.map((value) => {
    const data = object(value);
    if (!data || (data.type !== "movie" && data.type !== "tv") || typeof data.is4k !== "boolean" || typeof data.rootId !== "string"
      || !/^[a-z0-9][a-z0-9_-]{0,63}$/i.test(data.rootId)
      || (data.monitor !== undefined && (data.type !== "tv" || typeof data.monitor !== "boolean"))
      || (data.upgrades !== undefined && typeof data.upgrades !== "boolean")) throw new Error("Invalid fulfillment scope.");
    return {
      type: data.type, is4k: data.is4k, rootId: data.rootId, profile: readQualityProfile(data.profile),
      monitor: data.monitor === true, upgrades: data.upgrades === true,
    };
  });
  if (new Set(scopes.map(({ type, is4k }) => `${type}:${is4k}`)).size !== scopes.length) {
    throw new Error("Configure at most one fulfillment scope per type and quality variant.");
  }
  if (config.network !== undefined) {
    const network = object(config.network);
    if (!network || typeof network.baseUrl !== "string"
      || (network.bearerTokenEnv !== undefined && typeof network.bearerTokenEnv !== "string")
      || (network.maximumBytes !== undefined && typeof network.maximumBytes !== "number")
      || (network.timeoutMinutes !== undefined && typeof network.timeoutMinutes !== "number")) {
      throw new Error("Invalid network acquisition configuration.");
    }
    return { scopes, adapters: {
      candidates: catalogCandidates(config.manifest),
      acquire: createHttpsAcquirer({ baseUrl: network.baseUrl, bearerTokenEnv: network.bearerTokenEnv,
        maximumBytes: network.maximumBytes, timeoutMinutes: network.timeoutMinutes, staging }),
    } };
  }
  if (typeof config.inbox !== "string" || !isAbsolute(config.inbox)) throw new Error("Configure an acquisition inbox or HTTPS base.");
  return { scopes, adapters: createDirectoryAdapters({ manifest: config.manifest, inbox: config.inbox, staging }) };
}

export function startFulfillment(): () => void {
  const configPath = process.env.WATCHTOWER_FULFILLMENT_CONFIG;
  const staging = process.env.WATCHTOWER_IMPORT_STAGING;
  if (!nativeRequestsEnabled() || !configPath || !staging) return () => {};
  let stopped = false;
  let timer: ReturnType<typeof setTimeout> | undefined;
  async function tick() {
    let delay = 15_000;
    try {
      const config = getServerConfig();
      if (config && !stopped) {
        const worker = await loadWorker(configPath!, staging!);
        const actor = { userId: String(config.adminUserId), isOwner: true, serverMachineId: config.machineIdentifier };
        const plex = new PlexClient({ serverUrl: config.serverUrl, token: config.token, clientId: process.env.PLEX_CLIENT_ID ?? "watchtower-001" });
        const monitored = await monitorNextSeries(actor, worker.scopes);
        const didWork = await fulfillNext({ ...worker, actor, plex, notify: recordOperationsJobOutcome,
          stopped: () => stopped || getServerConfig()?.machineIdentifier !== actor.serverMachineId });
        if (didWork || monitored) delay = 1_000;
      }
    } catch {
      recordOperationsFulfillmentUnavailable();
      delay = 60_000;
    }
    if (!stopped) schedule(delay);
  }
  function schedule(delay: number) {
    timer = setTimeout(() => { void tick(); }, delay);
    timer.unref?.();
  }
  schedule(0);
  return () => { stopped = true; clearTimeout(timer); };
}
