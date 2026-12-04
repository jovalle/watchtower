import { rename } from "node:fs/promises";
import { dirname, join } from "node:path";
import { NativeError } from "~/lib/native/http.server";
import { diskFingerprint, matchingFile, publishFile, syncDirectory, within } from "./files.server";

type Fingerprint = { size: number; digest: string };

export interface UpgradePaths {
  id: number;
  root: string;
  target: string;
  source: string;
  previous: Fingerprint;
  replacement: Fingerprint;
}

function backupPaths(plan: UpgradePaths) {
  const directory = dirname(plan.target);
  if (!within(plan.root, plan.target) || plan.root === plan.target || plan.replacement.size === plan.previous.size) {
    throw new NativeError(409, "conflict", "The replacement must have a distinct size and a verified path inside the library.");
  }
  return {
    directory,
    backup: join(directory, `.watchtower-upgrade-${plan.id}.bak`),
    prepared: join(directory, `.watchtower-upgrade-${plan.id}.new`),
  };
}

export async function installedVersion(plan: UpgradePaths): Promise<"previous" | "replacement"> {
  const installed = await diskFingerprint(plan.target);
  if (installed?.size === plan.previous.size && installed.digest === plan.previous.digest) return "previous";
  if (installed?.size === plan.replacement.size && installed.digest === plan.replacement.digest) return "replacement";
  throw new NativeError(409, "conflict", "The library file changed outside this upgrade. Resolve the unexpected version before continuing.");
}

export async function installUpgrade(plan: UpgradePaths, assertLease: () => void) {
  const { directory, backup, prepared } = backupPaths(plan);
  if (await installedVersion(plan) === "replacement") {
    if (!await matchingFile(backup, plan.previous)) throw new NativeError(409, "conflict", "The upgrade rollback copy is missing.");
    return;
  }
  await publishFile(plan.target, backup, plan.root, plan.previous, assertLease);
  await publishFile(plan.source, prepared, plan.root, plan.replacement, assertLease);
  if (await installedVersion(plan) === "replacement") return;
  assertLease();
  await rename(prepared, plan.target);
  await syncDirectory(directory);
}

export async function restoreUpgrade(plan: UpgradePaths, assertLease: () => void) {
  const { directory, backup } = backupPaths(plan);
  if (await installedVersion(plan) === "previous") return;
  const prepared = join(directory, `.watchtower-upgrade-${plan.id}.restore`);
  await publishFile(backup, prepared, plan.root, plan.previous, assertLease);
  if (await installedVersion(plan) === "previous") return;
  assertLease();
  await rename(prepared, plan.target);
  await syncDirectory(directory);
}
