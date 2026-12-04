import { expect, it } from "vitest";
import { compareEvidence } from "../../scripts/operations/rehearse.mjs";

const evidence = {
  version: 1,
  fromMs: 0,
  throughMs: 100_000,
  polls: [
    { observedAtMs: 15_000, coverage: "observed", activeStreams: 0, transcodes: 0, bandwidthKbps: 0 },
    { observedAtMs: 30_000, coverage: "observed", activeStreams: 1, transcodes: 0, bandwidthKbps: null },
    { observedAtMs: 45_000, coverage: "unavailable", activeStreams: null, transcodes: null, bandwidthKbps: null },
  ],
  playback: [{
    ratingKey: "42", plexUserId: 2, firstObservedAtMs: 20_000, lastObservedAtMs: 40_000,
    mode: "direct_play", playedMs: 15_000,
  }],
  gaps: [{ fromMs: 40_000, throughMs: 50_000 }, { fromMs: 50_000, throughMs: 60_000 }],
  alerts: [{ ruleId: "plex_health", kind: "triggered", atMs: 55_000 }],
};
const reference = {
  source: "synthetic test",
  fromMs: 0,
  throughMs: 100_000,
  samples: [{ atMs: 15_100, activeStreams: 0 }, { atMs: 29_900, activeStreams: 1, transcodes: 0 }],
  playback: [{ atMs: 32_000, ratingKey: "42", plexUserId: 2, mode: "direct_play", minPlayedMs: 10_000, maxPlayedMs: 20_000 }],
  gaps: [{ fromMs: 42_000, throughMs: 59_000 }],
  alerts: [{ ruleId: "plex_health", kind: "triggered", fromMs: 40_000, throughMs: 80_000, count: 1 }],
};

it("matches observed concurrency, unique playback, explicit gaps, and alert counts", () => {
  const result = compareEvidence(evidence, reference);
  expect(result.status).toBe("matched");
  expect(result.checks).toHaveLength(5);
});

it("reports a count difference without interpreting collector failure as idle", () => {
  const result = compareEvidence(evidence, {
    ...reference,
    samples: [{ atMs: 30_000, activeStreams: 3 }, { atMs: 45_000, activeStreams: 0 }],
  });
  expect(result.status).toBe("different");
  expect(result.checks.filter((item) => item.kind === "sample").map((item) => item.status)).toEqual(["different", "unavailable"]);
});

it("retains known zeros and fails closed on ambiguous or missing evidence", () => {
  const missing = compareEvidence({ ...evidence, playback: [evidence.playback[0], evidence.playback[0]] },
    { ...reference, alerts: [] });
  expect(missing.status).toBe("incomplete");
  expect(missing.missing).toEqual(["alerts"]);
  expect(missing.checks).toContainEqual(expect.objectContaining({ kind: "playback", status: "unavailable" }));
  expect(() => compareEvidence(evidence, { ...reference, throughMs: 100_001 })).toThrow("windows must match");
});
