import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const toleranceMs = 15_000;
const categories = ["samples", "playback", "gaps", "alerts"];

function closestPoll(polls, atMs) {
  let best;
  let distance = toleranceMs + 1;
  for (const poll of polls) {
    const next = Math.abs(poll.observedAtMs - atMs);
    if (next < distance || (next === distance && poll.coverage !== "observed")) {
      best = poll;
      distance = next;
    }
  }
  return distance <= toleranceMs ? best : undefined;
}

function matchSample(polls, expected) {
  const poll = closestPoll(polls, expected.atMs);
  const actual = Object.fromEntries(["activeStreams", "transcodes", "bandwidthKbps"]
    .filter((key) => expected[key] !== undefined)
    .map((key) => [key, poll?.coverage === "observed" ? poll[key] ?? null : null]));
  let status = "matched";
  for (const [key, value] of Object.entries(actual)) {
    if (value !== null && value !== expected[key]) return { kind: "sample", expected, actual, status: "different" };
    if (value === null) status = "unavailable";
  }
  return { kind: "sample", expected, actual, status };
}

function matchPlayback(playback, expected) {
  const matches = playback.filter((play) => play.ratingKey === expected.ratingKey &&
    (expected.plexUserId === undefined || play.plexUserId === expected.plexUserId) &&
    (expected.deviceId === undefined || play.deviceId === expected.deviceId) &&
    expected.atMs >= play.firstObservedAtMs - toleranceMs && expected.atMs <= play.lastObservedAtMs + toleranceMs);
  if (matches.length !== 1) {
    return { kind: "playback", expected, actual: null, status: "unavailable", matchingPlays: matches.length };
  }
  const { playedMs, mode } = matches[0];
  const actual = { playedMs, mode };
  const timeRequested = expected.minPlayedMs !== undefined;
  const different = (timeRequested && playedMs !== null && (playedMs < expected.minPlayedMs || playedMs > expected.maxPlayedMs)) ||
    (expected.mode !== undefined && mode !== null && mode !== expected.mode);
  const unknown = (timeRequested && playedMs === null) || (expected.mode !== undefined && mode === null);
  return { kind: "playback", expected, actual, status: different ? "different" : unknown ? "unavailable" : "matched" };
}

function matchGap(gaps, expected) {
  let throughMs = expected.fromMs;
  for (const gap of gaps) {
    if (gap.fromMs > throughMs) break;
    throughMs = Math.max(throughMs, gap.throughMs);
    if (throughMs >= expected.throughMs) return { kind: "gap", expected, status: "matched" };
  }
  return { kind: "gap", expected, status: "different" };
}

function matchAlert(alerts, expected) {
  const actual = alerts.filter((alert) => alert.ruleId === expected.ruleId && alert.kind === expected.kind &&
    alert.atMs >= expected.fromMs && alert.atMs <= expected.throughMs).length;
  return { kind: "alert", expected, actual, status: actual === expected.count ? "matched" : "different" };
}

function validateReference(evidence, reference) {
  if (evidence?.version !== 1 || !reference?.source || !Number.isSafeInteger(evidence.fromMs) ||
      !Number.isSafeInteger(evidence.throughMs) || evidence.fromMs >= evidence.throughMs ||
      evidence.fromMs !== reference.fromMs || evidence.throughMs !== reference.throughMs) {
    throw new Error("Use evidence version 1 and a named reference. The comparison windows must match.");
  }
  if (!["polls", "playback", "gaps", "alerts"].every((name) => Array.isArray(evidence[name])) ||
      !categories.every((name) => Array.isArray(reference[name]))) {
    throw new Error("Supply arrays for all comparison categories.");
  }
  const inWindow = (point) => Number.isSafeInteger(point) && point >= evidence.fromMs && point <= evidence.throughMs;
  const interval = (row) => row && inWindow(row.fromMs) && inWindow(row.throughMs) && row.fromMs < row.throughMs;
  const count = (value) => Number.isSafeInteger(value) && value >= 0;
  if (!reference.samples.every((row) => row && inWindow(row.atMs) && count(row.activeStreams) &&
      ["transcodes", "bandwidthKbps"].every((key) => row[key] === undefined || count(row[key]))) ||
      !reference.playback.every((row) => row && inWindow(row.atMs) && typeof row.ratingKey === "string" && /^\d+$/.test(row.ratingKey) &&
        (row.minPlayedMs === undefined && row.maxPlayedMs === undefined ||
          count(row.minPlayedMs) && count(row.maxPlayedMs) && row.minPlayedMs <= row.maxPlayedMs)) ||
      !reference.gaps.every(interval) ||
      !reference.alerts.every((row) => interval(row) && typeof row.ruleId === "string" &&
        ["triggered", "recovered", "configured"].includes(row.kind) && count(row.count))) {
    throw new Error("The reference contains an invalid or out-of-window check.");
  }
}

export function compareEvidence(evidence, reference) {
  validateReference(evidence, reference);
  const checks = [
    ...reference.samples.map((sample) => matchSample(evidence.polls, sample)),
    ...reference.playback.map((play) => matchPlayback(evidence.playback, play)),
    ...reference.gaps.map((gap) => matchGap(evidence.gaps, gap)),
    ...reference.alerts.map((alert) => matchAlert(evidence.alerts, alert)),
  ];
  const missing = categories.filter((key) => reference[key].length === 0);
  const status = checks.some((check) => check.status === "different") ? "different"
    : missing.length || checks.some((check) => check.status === "unavailable") ? "incomplete" : "matched";
  return { status, source: reference.source, fromMs: evidence.fromMs, throughMs: evidence.throughMs, missing, checks };
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    const [evidencePath, referencePath] = process.argv.slice(2);
    if (!evidencePath || !referencePath) throw new Error("Usage: node apps/web/scripts/operations/rehearse.mjs <evidence.json> <reference.json>");
    const result = compareEvidence(JSON.parse(readFileSync(evidencePath, "utf8")), JSON.parse(readFileSync(referencePath, "utf8")));
    console.log(JSON.stringify(result, null, 2));
    process.exitCode = result.status === "matched" ? 0 : result.status === "different" ? 1 : 2;
  } catch (error) {
    console.error(error instanceof Error ? error.message : "Comparison failed.");
    process.exitCode = 2;
  }
}
