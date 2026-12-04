import { isDeepStrictEqual } from "node:util";
import {
  effectiveQualityProfile, object, QualityProfileError, readQualityProfile,
  type FormatRule, type QualityProfile,
} from "./profile";

export interface ProfileFinding {
  code: "invalid" | "unsupported" | "conflict";
  path: string;
  message: string;
}

export interface ProfileChange {
  path: string;
  before: unknown;
  after: unknown;
  localOverride: boolean;
}

export function exportQualityProfile(profile: QualityProfile): string {
  return `${JSON.stringify(readQualityProfile(profile), null, 2)}\n`;
}

function summarize(input: unknown, findings: ProfileFinding[]) {
  try {
    const verified = readQualityProfile(input);
    return { profile: findings.length ? null : verified, findings };
  } catch (error) {
    if (!(error instanceof QualityProfileError)) throw error;
    return { profile: null, findings: [...findings, { code: "invalid" as const, path: error.path, message: error.message }] };
  }
}

export function previewSharedProfile(current: QualityProfile, incoming: QualityProfile): {
  profile: QualityProfile | null;
  findings: ProfileFinding[];
  changes: ProfileChange[];
} {
  const { overrides, ...shared } = incoming;
  const findings: ProfileFinding[] = [];
  if (shared.id !== current.id) findings.push({ code: "conflict", path: "id", message: "The incoming profile has a different ID." });
  if (shared.revision <= current.revision) findings.push({ code: "conflict", path: "revision", message: "The shared revision must be newer." });
  if (overrides) findings.push({ code: "conflict", path: "overrides", message: "A shared update must contain base settings only." });
  const merged = { ...shared, ...(current.overrides ? { overrides: current.overrides } : {}) };
  const result = summarize(merged, findings);
  if (!result.profile) return { ...result, changes: [] };

  const previous = effectiveQualityProfile(current);
  const next = effectiveQualityProfile(result.profile);
  const formatById = (profile: Pick<QualityProfile, "formats">, id: string) => profile.formats.find((rule) => rule.id === id) ?? null;
  const formatIds = new Set([...current.formats, ...shared.formats, ...previous.formats].map(({ id }) => id));
  const changes: ProfileChange[] = [];
  const compare = (path: string, before: unknown, after: unknown, sharedChanged = false, localOverride = false) => {
    if (sharedChanged || !isDeepStrictEqual(before, after)) changes.push({ path, before, after, localOverride });
  };
  compare("name", current.name, shared.name);
  compare("tiers", previous.tiers, next.tiers, !isDeepStrictEqual(current.tiers, shared.tiers), Boolean(current.overrides?.tiers));
  compare("minimumScore", previous.minimumScore, next.minimumScore, current.minimumScore !== shared.minimumScore, current.overrides?.minimumScore !== undefined);
  for (const key of Object.keys(previous.upgrade) as Array<keyof QualityProfile["upgrade"]>) {
    compare(`upgrade.${key}`, previous.upgrade[key], next.upgrade[key], current.upgrade[key] !== shared.upgrade[key], current.overrides?.upgrade?.[key] !== undefined);
  }
  for (const id of [...formatIds].sort()) {
    compare(`formats.${id}`, formatById(previous, id), formatById(next, id), !isDeepStrictEqual(formatById(current, id), formatById(shared, id)),
      Object.hasOwn(current.overrides?.formats ?? {}, id));
  }
  if (!isDeepStrictEqual(previous.formats.map(({ id }) => id), next.formats.map(({ id }) => id))) {
    compare("formatOrder", previous.formats.map(({ id }) => id), next.formats.map(({ id }) => id));
  }
  return { ...result, changes };
}

export interface ArrIdentity {
  id: string;
  revision: number;
  languages?: Array<{ id: number; name: string }>;
}

function list(value: unknown): unknown[] {
  return Array.isArray(value) ? value : [];
}
function finding(findings: ProfileFinding[], code: ProfileFinding["code"], path: string, message: string) {
  findings.push({ code, path, message });
}

function additionalFields(data: Record<string, unknown>, fields: readonly string[], path: string, findings: ProfileFinding[]) {
  for (const key of Object.keys(data)) {
    if (!fields.includes(key) && data[key] !== null && data[key] !== undefined) {
      finding(findings, "unsupported", path ? `${path}.${key}` : key, "Review this source setting before importing.");
    }
  }
}

function qualityGroup(item: unknown, path: string, ids: Map<number, string>, findings: ProfileFinding[], nested = false): string[] {
  const data = object(item);
  if (!data || (!nested && typeof data.allowed !== "boolean")) {
    finding(findings, "invalid", path, "Expected an Arr quality item and its allowed flag.");
    return [];
  }
  // Arr checks the group's allowed flag for every member.
  if (!nested && !data.allowed) return [];
  additionalFields(data, ["allowed", "id", "name", "quality", "items"], path, findings);

  const quality = object(data.quality);
  if (quality) {
    if (typeof quality.name !== "string" || !quality.name.trim() || !Number.isSafeInteger(quality.id) || list(data.items).length) {
      finding(findings, "invalid", path, "Expected a named Arr quality with an integer ID.");
      return [];
    }
    const key = quality.name.trim().toLowerCase().replace(/\s+/g, "-");
    if (ids.has(Number(quality.id))) finding(findings, "invalid", path, "Duplicate quality ID.");
    ids.set(Number(quality.id), key);
    return [key];
  }

  const members = list(data.items);
  if (nested || !members.length || !Number.isSafeInteger(data.id)) {
    finding(findings, "unsupported", path, "Only one level of named Arr quality groups is supported.");
    return [];
  }
  const group = members.flatMap((member, i) => qualityGroup(member, `${path}.items[${i}]`, ids, findings, true));
  if (group.length) {
    if (ids.has(Number(data.id))) finding(findings, "invalid", path, "Duplicate quality group ID.");
    ids.set(Number(data.id), group[0]);
  }
  return group;
}

function arrFormat(input: unknown, specInput: unknown, source: ArrIdentity, path: string, findings: ProfileFinding[]): FormatRule[] {
  const item = object(input);
  const format = object(specInput);
  if (!item || !Number.isSafeInteger(item.format) || Number(item.format) < 1 || !format || typeof format.name !== "string" || !Number.isSafeInteger(item.score)) {
    finding(findings, "invalid", path, "The scored custom format or its matching definition is missing or invalid.");
    return [];
  }
  if (format.includeCustomFormatWhenRenaming === true) {
    finding(findings, "unsupported", `${path}.includeCustomFormatWhenRenaming`, "Including custom format names in file names requires separate review.");
  }
  const specs = list(format.specifications);
  const spec = object(specs[0]);
  if (specs.length !== 1 || spec?.implementation !== "LanguageSpecification") {
    const names = specs.map((entry) => String(object(entry)?.implementation ?? "unknown")).join(", ");
    finding(findings, "unsupported", path, `Unsupported Arr format conditions: ${names || "none"}. Only single language conditions can be translated automatically.`);
    return [];
  }
  const fieldMap = Array.isArray(spec.fields)
    ? Object.fromEntries(spec.fields.flatMap((entry) => {
      const field = object(entry);
      return typeof field?.name === "string" ? [[field.name, field.value]] : [];
    }))
    : object(spec.fields);
  const language = source.languages?.find(({ id }) => id === fieldMap?.value);
  if (!language || language.id <= 0 || (fieldMap?.exceptLanguage !== undefined && fieldMap.exceptLanguage !== false)
    || Object.keys(fieldMap ?? {}).some((field) => field !== "value" && field !== "exceptLanguage")) {
    finding(findings, "unsupported", path, "The language condition requires a concrete Arr language and standard matching.");
    return [];
  }
  if (spec.negate !== undefined && spec.negate !== false) {
    finding(findings, "unsupported", path, "Arr negated language checks match missing language metadata. Review this rule before importing.");
    return [];
  }
  return [{
    id: `arr-format-${item.format}`,
    name: format.name,
    score: Number(item.score),
    conditions: [{ field: "language", values: [language.name] }],
  }];
}

/** Translates exported Arr profile/format API responses without contacting or changing an instance. */
export function previewArrProfile(input: unknown, customFormats: unknown, identity: ArrIdentity) {
  const data = object(input);
  if (!data) return { profile: null, findings: [{ code: "invalid" as const, path: "", message: "Expected an Arr quality profile object." }] };
  const findings: ProfileFinding[] = [];
  additionalFields(data, ["id", "name", "upgradeAllowed", "cutoff", "items", "minFormatScore", "cutoffFormatScore", "minUpgradeFormatScore", "formatItems", "language"], "", findings);
  const language = object(data.language);
  if (data.language != null && language?.id !== -1) {
    finding(findings, "unsupported", "language", "Translate profile-wide language restrictions before importing.");
  }

  const ids = new Map<number, string>();
  const tiers = list(data.items).map((item, i) => qualityGroup(item, `items[${i}]`, ids, findings)).filter((group) => group.length);
  const cutoff = typeof data.cutoff === "number" ? ids.get(data.cutoff) : undefined;
  if (data.upgradeAllowed !== false && !cutoff) finding(findings, "invalid", "cutoff", "The cutoff does not match an allowed quality or group.");
  if (!Array.isArray(data.formatItems)) finding(findings, "invalid", "formatItems", "Expected the Arr format score list.");
  const definitions = list(customFormats);
  const formats = list(data.formatItems).flatMap((input, i) => {
    const item = object(input);
    if (item?.score === 0) return [];
    const matches = definitions.filter((definition) => object(definition)?.id === item?.format);
    return arrFormat(item, matches.length === 1 ? matches[0] : null, identity, `formatItems[${i}]`, findings);
  });
  return summarize({
    version: 1,
    id: identity.id,
    revision: identity.revision,
    name: data.name,
    tiers,
    minimumScore: data.minFormatScore,
    upgrade: {
      allowed: data.upgradeAllowed,
      qualityCutoff: cutoff ?? tiers[0]?.[0],
      scoreCutoff: data.cutoffFormatScore,
      minimumGain: data.minUpgradeFormatScore ?? 1,
    },
    formats,
  }, findings);
}
