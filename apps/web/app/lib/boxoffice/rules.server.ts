import { open } from "node:fs/promises";
import { isAbsolute } from "node:path";
import { getServerConfig, type ServerConfig } from "~/lib/config/server-config.server";
import { seerrPosterUrl } from "~/lib/integrations/artwork";
import { NativeError } from "~/lib/native/http.server";
import { PlexClient } from "~/lib/plex/client.server";
import { plexExternalIds } from "~/lib/plex/identity";
import type { PlexMetadata } from "~/lib/plex/types";
import { object } from "~/lib/quality/profile";
import { loadWorker } from "~/lib/requests/fulfillment.server";
import { importDestinations, verifyMovieImportDestination } from "~/lib/requests/import.server";
import { nativeRequestsEnabled } from "~/lib/requests/service.server";
import { boxOfficeRequestBlocks, submitBoxOfficeMovie, type FulfillmentPolicy, type RequestActor } from "~/lib/requests/store.server";
import { createTMDBClient } from "~/lib/tmdb/client.server";
import { currentBoxOfficeChart, type BoxOfficeChart, type ChartEntry } from "./chart.server";
import { matchesChartTitle, resolveChartMovie, type MatchCatalog } from "./discovery.server";

export interface BoxOfficeRule {
  enabled: boolean;
  serverMachineId: string;
  market: string;
  currency: string;
  maxRank: number;
  minimumGrossMinor: number;
  is4k: boolean;
  rootId: string;
  profileId: string;
  profileRevision: number;
  profileLocalRevision?: number;
}

type RequestMovie = { tmdbId: number; title: string; posterUrl: string | null };
type DecisionStatus = "eligible" | "rank" | "gross" | "unverified" | "in_library" | "plex_unverified" | "duplicate" | "already_requested" | "already_added";
type Decision = ChartEntry & ({ status: "eligible"; movie: RequestMovie } | { status: Exclude<DecisionStatus, "eligible"> });
type Report = {
  rule: Omit<BoxOfficeRule, "serverMachineId"> | null;
  chart: Omit<BoxOfficeChart, "entries"> | null;
  rows: Decision[];
  message: string | null;
};

const maximumBytes = 16_384;
const intervalMs = 30 * 60_000;
const environmentKey = "WATCHTOWER_BOX_OFFICE_RULE_FILE";
const fields = ["version", "enabled", "serverMachineId", "market", "currency", "maxRank", "minimumGrossMinor", "is4k",
  "rootId", "profileId", "profileRevision", "profileLocalRevision"];

export function boxOfficeRulesConfigured() {
  const path = process.env[environmentKey];
  return nativeRequestsEnabled() && Boolean(path && isAbsolute(path));
}

function integer(value: unknown, min: number, max = Number.MAX_SAFE_INTEGER): value is number {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= min && value <= max;
}

function identifier(value: unknown): value is string {
  return typeof value === "string" && /^[a-z0-9][a-z0-9_-]{0,63}$/i.test(value);
}

export function readBoxOfficeRule(input: unknown): BoxOfficeRule {
  const data = object(input);
  if (!data || data.version !== 1 || Object.keys(data).some((key) => !fields.includes(key))) throw new Error("Invalid box office rule file.");
  const { enabled = false, serverMachineId, market, currency, maxRank, minimumGrossMinor, is4k, rootId, profileId, profileRevision, profileLocalRevision } = data;
  if (typeof enabled !== "boolean" || typeof is4k !== "boolean" || !identifier(serverMachineId)
    || typeof market !== "string" || !/^[A-Z]{2}$/.test(market)
    || typeof currency !== "string" || !Intl.supportedValuesOf("currency").includes(currency)
    || !integer(maxRank, 1, 100) || !integer(minimumGrossMinor, 0) || !identifier(rootId)
    || typeof profileId !== "string" || !profileId.trim() || profileId.length > 200
    || !integer(profileRevision, 1) || (profileLocalRevision !== undefined && !integer(profileLocalRevision, 1))) {
    throw new Error("Invalid box office rule fields.");
  }
  return { enabled, serverMachineId, market, currency, maxRank, minimumGrossMinor, is4k, rootId, profileId: profileId.trim(), profileRevision, profileLocalRevision };
}

async function configuredRule(): Promise<BoxOfficeRule | null> {
  const path = process.env[environmentKey];
  if (!path) return null;
  if (!isAbsolute(path)) throw new Error("Expected an absolute rule path.");
  const file = await open(path, "r");
  try {
    const stat = await file.stat();
    if (!stat.isFile() || stat.size > maximumBytes) throw new Error("Invalid box office rule file.");
    const buffer = Buffer.alloc(stat.size);
    for (let offset = 0; offset < buffer.length;) {
      const { bytesRead } = await file.read(buffer, offset, buffer.length - offset, offset);
      if (!bytesRead) throw new Error("The rule changed during the read.");
      offset += bytesRead;
    }
    return readBoxOfficeRule(JSON.parse(buffer.toString("utf8")));
  } finally {
    await file.close();
  }
}

function policyMatches(rule: BoxOfficeRule, policy: FulfillmentPolicy) {
  return policy.type === "movie" && policy.is4k === rule.is4k && policy.rootId === rule.rootId
    && policy.profile.id === rule.profileId && policy.profile.revision === rule.profileRevision
    && policy.profile.overrides?.revision === rule.profileLocalRevision;
}

async function configuredPolicy(rule: BoxOfficeRule): Promise<FulfillmentPolicy | null> {
  const config = process.env.WATCHTOWER_FULFILLMENT_CONFIG;
  const staging = process.env.WATCHTOWER_IMPORT_STAGING;
  if (!config || !isAbsolute(config) || !staging) return null;
  if (!importDestinations().some(({ id, type }) => id === rule.rootId && type === "movie")) return null;
  const { scopes } = await loadWorker(config, staging);
  return scopes.find((policy) => policyMatches(rule, policy)) ?? null;
}

type VerifiedMovie = NonNullable<Awaited<ReturnType<typeof resolveChartMovie>>>;
type LibraryMovie = { ids: ReturnType<typeof plexExternalIds>; metadata: PlexMetadata };

function libraryDecision(plex: LibraryMovie[], title: VerifiedMovie, row: ChartEntry) {
  const imdbId = row.imdbId ?? title.imdb_id;
  const releaseYear = Number(title.release_date?.slice(0, 4)) || row.year;
  let uncertain = false;
  for (const { ids, metadata: item } of plex) {
    const idMatch = ids.tmdb.has(title.id) || Boolean(imdbId && ids.imdb.has(imdbId));
    const conflict = [...ids.tmdb].some((id) => id !== title.id)
      || Boolean(imdbId && [...ids.imdb].some((id) => id !== imdbId));
    if (idMatch && !conflict) return "in_library";
    const movie = { title: item.title, original_title: item.originalTitle, release_date: String(item.year ?? "") };
    const year = item.year ? releaseYear : undefined;
    if (idMatch || matchesChartTitle(movie, { title: title.title ?? row.title, year })
      || matchesChartTitle(movie, { title: row.title, year })) uncertain = true;
  }
  return uncertain ? "plex_unverified" : null;
}

export async function planBoxOfficeRule(
  actor: RequestActor, rule: BoxOfficeRule, chart: BoxOfficeChart, tmdb: MatchCatalog, plex: PlexMetadata[],
): Promise<Decision[]> {
  if (!actor.isOwner) throw new NativeError(403, "forbidden", "Only the server owner can preview automatic box office adds.");
  if (actor.serverMachineId !== rule.serverMachineId || chart.market !== rule.market || chart.currency !== rule.currency) return [];
  const library = plex.filter(({ type }) => type === "movie").map((metadata) => ({ ids: plexExternalIds(metadata), metadata }));
  const rows: Decision[] = [];
  const seen = new Set<number>();
  for (let index = 0; index < chart.entries.length; index += 6) {
    const batch = await Promise.all(chart.entries.slice(index, index + 6).map(async (row): Promise<Decision> => {
      if (row.rank > rule.maxRank) return { ...row, status: "rank" };
      if (row.grossMinor < rule.minimumGrossMinor) return { ...row, status: "gross" };
      const title = await resolveChartMovie(tmdb, row).catch(() => null);
      if (!title) return { ...row, status: "unverified" };
      const inLibrary = libraryDecision(library, title, row);
      if (inLibrary) return { ...row, status: inLibrary };
      const movie = { tmdbId: title.id, title: title.title ?? row.title, posterUrl: seerrPosterUrl(title.poster_path) };
      return { ...row, status: "eligible", movie };
    }));
    rows.push(...batch);
  }
  const ids = rows.flatMap((row) => row.status === "eligible" ? [row.movie.tmdbId] : []);
  if (!ids.length) return rows;
  const blocked = boxOfficeRequestBlocks(actor, ids);
  return rows.map((row) => {
    if (row.status !== "eligible") return row;
    const id = row.movie.tmdbId;
    if (seen.has(id)) return { ...row, status: "duplicate" };
    seen.add(id);
    const reason = blocked.get(id);
    return reason ? { ...row, status: reason } : row;
  });
}

export function applyBoxOfficePlan(actor: RequestActor, rule: BoxOfficeRule, policy: FulfillmentPolicy, rows: Decision[]) {
  if (!rule.enabled || actor.serverMachineId !== rule.serverMachineId || !policyMatches(rule, policy)) return [];
  return rows.flatMap((row) => {
    if (row.status !== "eligible") return [];
    const id = submitBoxOfficeMovie(actor, row.movie, policy);
    return id === null ? [] : [id];
  });
}

async function runRule(config: ServerConfig, write: boolean, stopped: () => boolean = () => false): Promise<Report> {
  const report: Report = { rule: null, chart: null, rows: [], message: null };
  if (!nativeRequestsEnabled()) return { ...report, message: "Enable Watchtower’s native request backend to preview automatic adds." };
  const rule = await configuredRule().catch(() => undefined);
  if (rule === undefined) return { ...report, message: "The rule file is unavailable or invalid." };
  if (!rule) return { ...report, message: "No automatic-add rule is configured." };
  if (rule.serverMachineId !== config.machineIdentifier) return { ...report, message: "The rule is configured for another Plex server." };
  const { serverMachineId, ...publicRule } = rule;
  report.rule = publicRule;
  if (write && !rule.enabled) return report;

  const [chart, policy] = await Promise.all([currentBoxOfficeChart(rule.market, rule.currency), configuredPolicy(rule).catch(() => null)]);
  if (!chart) return { ...report, message: "A current chart for the configured market and currency is unavailable." };
  const { entries: _, ...summary } = chart;
  report.chart = summary;
  if (!policy) return { ...report, message: "The configured quality profile or movie destination does not match the native fulfillment policy." };
  const tmdb = createTMDBClient();
  if (!tmdb) return { ...report, message: "TMDB is required to verify chart movie identities." };
  const plex = new PlexClient({ serverUrl: config.serverUrl, token: config.token, clientId: process.env.PLEX_CLIENT_ID ?? "watchtower-001" });
  const [destinationVerified, titles] = await Promise.all([
    verifyMovieImportDestination(rule.rootId, plex).then(() => true, () => false),
    plex.getTitlesWithExternalGuids("movie"),
  ]);
  if (!destinationVerified) return { ...report, message: "Plex could not verify the configured movie destination and staging directories." };
  if (!titles.success) return { ...report, message: "Plex movie availability could not be checked." };
  const actor = { serverMachineId, isOwner: true, userId: String(config.adminUserId) };
  report.rows = await planBoxOfficeRule(actor, rule, chart, tmdb, titles.data);
  if (!write || !report.rows.some(({ status }) => status === "eligible") || stopped()) return report;

  const [latestRule, latestChart, latestPolicy] = await Promise.all([
    configuredRule().catch(() => null), currentBoxOfficeChart(rule.market, rule.currency), configuredPolicy(rule).catch(() => null),
  ]);
  if (!stopped() && nativeRequestsEnabled() && getServerConfig() === config
    && JSON.stringify(latestRule) === JSON.stringify(rule) && JSON.stringify(latestChart) === JSON.stringify(chart)
    && JSON.stringify(latestPolicy) === JSON.stringify(policy)) applyBoxOfficePlan(actor, rule, policy, report.rows);
  return report;
}

export async function previewBoxOfficeRule(config: ServerConfig): Promise<Report> {
  return runRule(config, false).catch(() => ({ rule: null, chart: null, rows: [], message: "Could not complete the dry run. Try again." }));
}

export function startBoxOfficeRules(): () => void {
  if (!boxOfficeRulesConfigured()) return () => {};
  let stopped = false;
  let timer: ReturnType<typeof setTimeout> | undefined;
  async function tick() {
    const config = getServerConfig();
    if (config && !stopped) await runRule(config, true, () => stopped).catch(() => {});
    if (!stopped) {
      timer = setTimeout(tick, intervalMs);
      timer.unref?.();
    }
  }
  timer = setTimeout(tick, 0);
  timer.unref?.();
  return () => { stopped = true; clearTimeout(timer); };
}
