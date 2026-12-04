const fields = ["language", "codec", "hdr"] as const;
type FormatField = typeof fields[number];

export interface FormatRule {
  id: string;
  name: string;
  score: number;
  conditions: Array<{ field: FormatField; values: string[]; negate?: boolean }>;
}

export interface UpgradePolicy {
  allowed: boolean;
  qualityCutoff: string;
  scoreCutoff: number;
  minimumGain: number;
}

export interface QualityProfile {
  version: 1;
  id: string;
  revision: number;
  name: string;
  tiers: string[][];
  minimumScore: number;
  upgrade: UpgradePolicy;
  formats: FormatRule[];
  overrides?: {
    revision: number;
    tiers?: string[][];
    minimumScore?: number;
    upgrade?: Partial<UpgradePolicy>;
    formats?: Record<string, FormatRule | null>;
  };
}

export type QualityCandidate = { id: string; quality: string } & Partial<Record<FormatField, string[]>>;

export class QualityProfileError extends Error {
  constructor(readonly path: string, message: string) {
    super(message);
  }
}

export function object(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === "object" && !Array.isArray(value) ? value as Record<string, unknown> : null;
}

function schema(value: unknown, path: string, keys: readonly string[]): Record<string, unknown> {
  const record = object(value);
  if (!record) throw new QualityProfileError(path, "Expected an object.");
  for (const key of Object.keys(record)) {
    if (!keys.includes(key)) throw new QualityProfileError(path ? `${path}.${key}` : key, "Unknown field.");
  }
  return record;
}

function text(value: unknown, path: string): string {
  if (typeof value !== "string" || !value.trim() || value.length > 200) {
    throw new QualityProfileError(path, "Expected non-empty text up to 200 characters.");
  }
  return value.trim();
}

function integer(value: unknown, path: string, min = -1_000_000, max = 1_000_000): number {
  if (typeof value !== "number" || !Number.isSafeInteger(value) || value < min || value > max) {
    throw new QualityProfileError(path, `Expected an integer between ${min} and ${max}.`);
  }
  return value;
}

function boolean(value: unknown, path: string): boolean {
  if (typeof value !== "boolean") throw new QualityProfileError(path, "Expected true or false.");
  return value;
}

function array(value: unknown, path: string, min = 1, max = 200): unknown[] {
  if (!Array.isArray(value) || value.length < min || value.length > max) {
    throw new QualityProfileError(path, `Expected between ${min} and ${max} items.`);
  }
  return value;
}

function normalized(value: string): string {
  return value.trim().toLowerCase();
}

function tiers(value: unknown, path: string): string[][] {
  const groups = array(value, path).map((group, i) => {
    const groupPath = `${path}[${i}]`;
    return array(group, groupPath).map((quality, j) => normalized(text(quality, `${groupPath}[${j}]`)));
  });
  const flattened = groups.flat();
  if (new Set(flattened).size !== flattened.length) throw new QualityProfileError(path, "A quality can appear in only one tier.");
  return groups;
}

const upgradeKeys = ["allowed", "qualityCutoff", "scoreCutoff", "minimumGain"];
function upgradePolicy(value: unknown, path: string, partial: true): Partial<UpgradePolicy>;
function upgradePolicy(value: unknown, path: string, partial?: false): UpgradePolicy;
function upgradePolicy(value: unknown, path: string, partial = false) {
  const data = schema(value, path, upgradeKeys);
  return {
    ...(!partial || "allowed" in data ? { allowed: boolean(data.allowed, `${path}.allowed`) } : {}),
    ...(!partial || "qualityCutoff" in data ? { qualityCutoff: normalized(text(data.qualityCutoff, `${path}.qualityCutoff`)) } : {}),
    ...(!partial || "scoreCutoff" in data ? { scoreCutoff: integer(data.scoreCutoff, `${path}.scoreCutoff`) } : {}),
    ...(!partial || "minimumGain" in data ? { minimumGain: integer(data.minimumGain, `${path}.minimumGain`, 1) } : {}),
  };
}

function formatRule(value: unknown, path: string): FormatRule {
  const data = schema(value, path, ["id", "name", "score", "conditions"]);
  return {
    id: text(data.id, `${path}.id`),
    name: text(data.name, `${path}.name`),
    score: integer(data.score, `${path}.score`),
    conditions: array(data.conditions, `${path}.conditions`, 1, 20).map((value, index) => {
      const fieldPath = `${path}.conditions[${index}]`;
      const condition = schema(value, fieldPath, ["field", "values", "negate"]);
      const field = fields.find((field) => field === condition.field);
      if (!field) throw new QualityProfileError(`${fieldPath}.field`, "Use language, codec, or hdr.");
      return {
        field,
        values: array(condition.values, `${fieldPath}.values`, 1, 20)
          .map((value, i) => normalized(text(value, `${fieldPath}.values[${i}]`))),
        ...("negate" in condition ? { negate: boolean(condition.negate, `${fieldPath}.negate`) } : {}),
      };
    }),
  };
}

function readOverrides(value: unknown): NonNullable<QualityProfile["overrides"]> {
  const data = schema(value, "overrides", ["revision", "tiers", "minimumScore", "upgrade", "formats"]);
  const entries = "formats" in data ? object(data.formats) : {};
  if (!entries || Object.keys(entries).length > 200) {
    throw new QualityProfileError("overrides.formats", "Expected up to 200 format overrides.");
  }
  const overrides = Object.fromEntries(Object.entries(entries).map(([id, value]) => {
    const path = `overrides.formats.${id}`;
    const rule = value === null ? null : formatRule(value, path);
    if (rule && rule.id !== id) throw new QualityProfileError(path, "Format ID must match its override key.");
    return [id, rule];
  }));
  return {
    revision: integer(data.revision, "overrides.revision", 1, Number.MAX_SAFE_INTEGER),
    ...("tiers" in data ? { tiers: tiers(data.tiers, "overrides.tiers") } : {}),
    ...("minimumScore" in data ? { minimumScore: integer(data.minimumScore, "overrides.minimumScore") } : {}),
    ...("upgrade" in data ? { upgrade: upgradePolicy(data.upgrade, "overrides.upgrade", true) } : {}),
    ...("formats" in data ? { formats: overrides } : {}),
  };
}

export function readQualityProfile(input: unknown): QualityProfile {
  const data = schema(input, "", ["version", "id", "revision", "name", "tiers", "minimumScore", "upgrade", "formats", "overrides"]);
  if (data.version !== 1) throw new QualityProfileError("version", "Unsupported quality profile version.");
  const profile: QualityProfile = {
    version: 1,
    id: text(data.id, "id"),
    revision: integer(data.revision, "revision", 1, Number.MAX_SAFE_INTEGER),
    name: text(data.name, "name"),
    tiers: tiers(data.tiers, "tiers"),
    minimumScore: integer(data.minimumScore, "minimumScore"),
    upgrade: upgradePolicy(data.upgrade, "upgrade"),
    formats: array(data.formats, "formats", 0).map((rule, i) => formatRule(rule, `formats[${i}]`)),
    ...("overrides" in data ? { overrides: readOverrides(data.overrides) } : {}),
  };
  if (new Set(profile.formats.map(({ id }) => id)).size !== profile.formats.length) {
    throw new QualityProfileError("formats", "Format IDs must be unique.");
  }
  const effective = effectiveQualityProfile(profile);
  if (!profile.tiers.some((tier) => tier.includes(profile.upgrade.qualityCutoff))) {
    throw new QualityProfileError("upgrade.qualityCutoff", "The cutoff must be an allowed quality.");
  }
  if (!effective.tiers.some((tier) => tier.includes(effective.upgrade.qualityCutoff))) {
    throw new QualityProfileError("overrides.upgrade.qualityCutoff", "The cutoff must be an allowed quality after local overrides.");
  }
  return profile;
}

export function effectiveQualityProfile(profile: QualityProfile) {
  const { overrides } = profile;
  const formats = new Map(profile.formats.map((rule) => [rule.id, rule]));
  for (const [id, rule] of Object.entries(overrides?.formats ?? {})) {
    if (rule) formats.set(id, rule);
    else formats.delete(id);
  }
  return {
    tiers: overrides?.tiers ?? profile.tiers,
    minimumScore: overrides?.minimumScore ?? profile.minimumScore,
    upgrade: { ...profile.upgrade, ...overrides?.upgrade },
    formats: [...formats.values()],
  };
}

type DecisionReason = "eligible" | "quality_upgrade" | "format_upgrade" | "quality_not_allowed" | "below_minimum_score"
  | "upgrades_disabled" | "existing_quality_unknown" | "quality_downgrade" | "quality_cutoff_met" | "format_cutoff_met" | "insufficient_score_gain";

function decisionReason(
  tier: number, score: number, cutoff: number, policy: ReturnType<typeof effectiveQualityProfile>,
  current: { tier: number; score: number } | undefined,
): DecisionReason {
  if (tier < 0) return "quality_not_allowed";
  if (score < policy.minimumScore) return "below_minimum_score";
  if (!current) return "eligible";
  if (!policy.upgrade.allowed) return "upgrades_disabled";
  if (current.tier < 0) return "existing_quality_unknown";
  if (tier < current.tier) return "quality_downgrade";
  if (tier > current.tier) return current.tier < cutoff ? "quality_upgrade" : "quality_cutoff_met";
  if (current.score >= policy.upgrade.scoreCutoff) return "format_cutoff_met";
  return score - current.score >= policy.upgrade.minimumGain ? "format_upgrade" : "insufficient_score_gain";
}

export function evaluateQuality(profile: QualityProfile, candidates: QualityCandidate[], existing?: QualityCandidate) {
  const policy = effectiveQualityProfile(profile);
  const byQuality = new Map(policy.tiers.flatMap((group, rank) => group.map((quality) => [quality, rank] as const)));
  const cutoff = byQuality.get(policy.upgrade.qualityCutoff);
  if (cutoff === undefined) throw new QualityProfileError("upgrade.qualityCutoff", "The cutoff must be an allowed quality.");
  if (new Set(candidates.map(({ id }) => id)).size !== candidates.length) {
    throw new QualityProfileError("candidates", "Candidate IDs must be unique.");
  }
  const scoreCandidate = (candidate: QualityCandidate) => {
    const formats = policy.formats.map((rule) => {
      const conditions = rule.conditions.map(({ field, values, negate }) => {
        const facts = candidate[field]?.map(normalized).filter(Boolean);
        if (!facts?.length) return { field, values, negate: Boolean(negate), result: "unknown" as const };
        const found = values.some((value) => facts.includes(value));
        return { field, values, negate: Boolean(negate), result: found !== Boolean(negate) ? "matched" as const : "unmatched" as const };
      });
      const matched = conditions.every(({ result }) => result === "matched");
      return { id: rule.id, name: rule.name, matched, score: matched ? rule.score : 0, conditions };
    });
    const tier = byQuality.get(normalized(candidate.quality)) ?? -1;
    return { tier, score: formats.reduce((score, rule) => score + rule.score, 0), formats };
  };
  const current = existing ? scoreCandidate(existing) : undefined;
  const decisions = candidates.map((candidate) => {
    const { tier, score, formats } = scoreCandidate(candidate);
    const reason = decisionReason(tier, score, cutoff, policy, current);
    return { id: candidate.id, tier: tier < 0 ? null : tier, score, formats, reason, accepted: ["eligible", "quality_upgrade", "format_upgrade"].includes(reason) };
  }).sort((left, right) => (
    Number(right.accepted) - Number(left.accepted)
    || (right.tier ?? -1) - (left.tier ?? -1)
    || right.score - left.score
    || (left.id < right.id ? -1 : left.id > right.id ? 1 : 0)
  ));
  return {
    profile: { id: profile.id, revision: profile.revision, localRevision: profile.overrides?.revision ?? null },
    selectedId: decisions.find((decision) => decision.accepted)?.id ?? null,
    decisions,
  };
}
