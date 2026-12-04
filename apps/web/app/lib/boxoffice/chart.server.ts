import { createHash } from "node:crypto";
import { mkdirSync } from "node:fs";
import { open } from "node:fs/promises";
import { isAbsolute, join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { env } from "~/lib/env.server";

const DAY_MS = 86_400_000;
const REFRESH_MS = 60_000;
const MAX_FILE_BYTES = 1024 * 1024;

export interface ChartEntry {
  rank: number;
  title: string;
  year?: number;
  imdbId?: string;
  tmdbId?: number;
  grossMinor: number;
}

export interface BoxOfficeChart {
  market: string;
  currency: string;
  source: string;
  start: string;
  end: string;
  publishedAt: string;
  entries: ChartEntry[];
}

export interface ChartHistory {
  charts: BoxOfficeChart[];
  refreshFailed: boolean;
}

function record(input: unknown): Record<string, unknown> {
  if (input === null || typeof input !== "object" || Array.isArray(input)) throw new Error("Expected a chart object.");
  return input as Record<string, unknown>;
}

function date(input: unknown): string {
  if (typeof input !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(input)) throw new Error("Expected a chart date.");
  const value = new Date(input);
  if (!Number.isFinite(value.getTime()) || value.toISOString().slice(0, 10) !== input) throw new Error("Invalid chart date.");
  return input;
}

function field(input: unknown, label: string, size: number): string {
  if (typeof input !== "string" || input.trim().length === 0 || input.length > size || /\p{Cc}/u.test(input)) {
    throw new Error(`Invalid ${label}.`);
  }
  return input.trim();
}

function entry(input: unknown): ChartEntry {
  const raw = record(input);
  const title = field(raw.title, "title", 200);
  const { rank, year, imdbId, tmdbId, grossMinor } = raw;
  if (typeof rank !== "number" || !Number.isSafeInteger(rank) || rank < 1 || rank > 100) throw new Error("Invalid chart rank.");
  if (typeof grossMinor !== "number" || !Number.isSafeInteger(grossMinor) || grossMinor < 0) throw new Error("Invalid weekend gross.");
  if (year !== undefined && (typeof year !== "number" || !Number.isSafeInteger(year) || year < 1888 || year > 2200)) throw new Error("Invalid release year.");
  if (imdbId !== undefined && (typeof imdbId !== "string" || !/^tt\d{5,12}$/.test(imdbId))) throw new Error("Invalid IMDb ID.");
  if (tmdbId !== undefined && (typeof tmdbId !== "number" || !Number.isSafeInteger(tmdbId) || tmdbId < 1)) throw new Error("Invalid TMDB ID.");
  return { title, rank, grossMinor, year, imdbId, tmdbId };
}

export function parseCharts(input: unknown): BoxOfficeChart[] {
  const raw = record(input);
  if (raw.version !== 1 || !Array.isArray(raw.charts) || !raw.charts.length || raw.charts.length > 104) throw new Error("Invalid chart document.");
  const charts = raw.charts.map((input) => {
    const data = record(input);
    const start = date(data.start);
    const end = date(data.end);
    const windowDays = (Date.parse(end) - Date.parse(start)) / DAY_MS;
    const market = field(data.market, "market", 2), currency = field(data.currency, "currency", 3);
    const source = field(data.source, "source", 100);
    const published = field(data.publishedAt, "publication timestamp", 40);
    const publishedAt = Date.parse(published);
    if (windowDays < 2 || windowDays > 4 || !/^\d{4}-\d{2}-\d{2}T.*(?:Z|[+-]\d{2}:\d{2})$/.test(published)
      || !Number.isFinite(publishedAt) || publishedAt < Date.parse(end)) throw new Error("Invalid chart date range or publication timestamp.");
    if (!/^[A-Z]{2}$/.test(market) || !Intl.supportedValuesOf("currency").includes(currency)) throw new Error("Invalid chart market or currency.");
    if (!Array.isArray(data.entries) || data.entries.length === 0 || data.entries.length > 100) throw new Error("Invalid chart entries.");
    const entries = data.entries.map(entry).sort((a, b) => a.rank - b.rank);
    if (new Set(entries.map(({ rank }) => rank)).size !== entries.length) throw new Error("Duplicate chart rank.");
    return { market, currency, source, start, end, publishedAt: new Date(publishedAt).toISOString(), entries };
  });
  if (new Set(charts.map(({ market, start }) => `${market}:${start}`)).size !== charts.length) throw new Error("Duplicate chart week.");
  return charts;
}

export function boxOfficeEnabled(): boolean {
  return Boolean(process.env.WATCHTOWER_BOX_OFFICE_FILE && isAbsolute(process.env.WATCHTOWER_BOX_OFFICE_FILE));
}

function archive() {
  const dir = join(env.DATA_PATH, "discovery");
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  const db = new DatabaseSync(join(dir, "boxoffice.sqlite"), { timeout: 1000 });
  try {
    db.exec(`
      CREATE TABLE IF NOT EXISTS charts (
        feed TEXT NOT NULL, market TEXT NOT NULL, start TEXT NOT NULL, publishedAt TEXT NOT NULL,
        chart TEXT NOT NULL, PRIMARY KEY (feed, market, start)
      ) STRICT;
      CREATE TABLE IF NOT EXISTS checks (
        feed TEXT PRIMARY KEY, checkedAt INTEGER NOT NULL, failed INTEGER NOT NULL
      ) STRICT;
    `);
    return db;
  } catch (error) {
    db.close();
    throw error;
  }
}

async function readFeed(path: string) {
  const file = await open(path, "r");
  try {
    if (!(await file.stat()).isFile()) throw new Error("Invalid chart file.");
    const chunks: Buffer[] = [];
    let size = 0;
    for await (const chunk of file.createReadStream({ autoClose: false })) {
      size += chunk.length;
      if (size > MAX_FILE_BYTES) throw new Error("Chart file is too large.");
      chunks.push(chunk);
    }
    return parseCharts(JSON.parse(Buffer.concat(chunks).toString("utf8")));
  } finally { await file.close(); }
}

const refreshing = new Map<string, Promise<ChartHistory>>();

export async function chartHistory(now = Date.now()): Promise<ChartHistory> {
  const path = process.env.WATCHTOWER_BOX_OFFICE_FILE;
  if (!path || !isAbsolute(path)) return { charts: [], refreshFailed: false };
  const feed = createHash("sha256").update(path).digest("hex");
  const key = `${env.DATA_PATH}:${feed}`;
  const pending = refreshing.get(key);
  if (pending) return pending;
  const update = (async () => {
    const db = archive();
    try {
      const check = db.prepare("SELECT checkedAt, failed FROM checks WHERE feed = ?");
      const previous = check.get(feed);
      if (!previous || now - Number(previous.checkedAt) >= REFRESH_MS) {
        let charts: BoxOfficeChart[] | null;
        try { charts = await readFeed(path); }
        catch { charts = null; }
        db.exec("BEGIN IMMEDIATE");
        try {
          const latest = check.get(feed);
          if (!latest || Number(latest.checkedAt) <= now) {
            if (charts) {
              const save = db.prepare(`
                INSERT INTO charts (feed, market, start, publishedAt, chart) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (feed, market, start) DO UPDATE SET publishedAt = excluded.publishedAt, chart = excluded.chart
                WHERE excluded.publishedAt >= charts.publishedAt
              `);
              for (const chart of charts) save.run(feed, chart.market, chart.start, chart.publishedAt, JSON.stringify(chart));
              db.prepare(`
                DELETE FROM charts WHERE rowid IN (
                  SELECT rowid FROM (
                    SELECT rowid, ROW_NUMBER() OVER (PARTITION BY market ORDER BY start DESC) AS week
                    FROM charts WHERE feed = ?
                  ) WHERE week > 52
                )
              `).run(feed);
            }
            db.prepare(`
              INSERT INTO checks (feed, checkedAt, failed) VALUES (?, ?, ?)
              ON CONFLICT (feed) DO UPDATE SET checkedAt = excluded.checkedAt, failed = excluded.failed
            `).run(feed, now, Number(!charts));
          }
          db.exec("COMMIT");
        } catch (error) {
          db.exec("ROLLBACK");
          throw error;
        }
      }
      return {
        charts: db.prepare("SELECT chart FROM charts WHERE feed = ? ORDER BY start DESC, market ASC").all(feed)
          .map((row) => JSON.parse(String(row.chart)) as BoxOfficeChart),
        refreshFailed: check.get(feed)?.failed === 1,
      };
    } finally { db.close(); }
  })().finally(() => refreshing.delete(key));
  refreshing.set(key, update);
  return update;
}

function sameEntry(left: ChartEntry, right: ChartEntry): boolean {
  if (left.imdbId && right.imdbId) return left.imdbId === right.imdbId && (!left.tmdbId || !right.tmdbId || left.tmdbId === right.tmdbId);
  if (left.tmdbId && right.tmdbId) return left.tmdbId === right.tmdbId;
  return Boolean(left.year && left.year === right.year && left.title.toLowerCase() === right.title.toLowerCase());
}

export function chartWeek(charts: BoxOfficeChart[], market: string | null, week: string | null) {
  const markets = [...new Set(charts.map((chart) => chart.market))].sort();
  const selectedMarket = market && markets.includes(market) ? market : charts[0]?.market ?? null;
  const dates = charts.filter((chart) => chart.market === selectedMarket).sort((a, b) => b.start.localeCompare(a.start));
  const chart = dates.find((date) => date.start === week) ?? dates[0] ?? null;
  const previousStart = chart ? new Date(Date.parse(chart.start) - 7 * DAY_MS).toISOString().slice(0, 10) : null;
  const previous = dates.find((date) => date.start === previousStart && date.currency === chart?.currency);
  const entries = (chart?.entries ?? []).map((entry) => {
    const candidate = previous?.entries.find((old) => sameEntry(old, entry));
    return { ...entry, movement: candidate ? candidate.rank - entry.rank : previous ? "new" as const : null };
  });
  return { chart, entries, markets, weeks: dates.map(({ start, end }) => ({ start, end })) };
}

export function isChartLate(chart: Pick<BoxOfficeChart, "end">, now = Date.now()): boolean {
  return now - Date.parse(chart.end) > 9 * DAY_MS;
}

export async function currentBoxOfficeChart(market: string, currency: string, now = Date.now()): Promise<BoxOfficeChart | null> {
  const path = process.env.WATCHTOWER_BOX_OFFICE_FILE;
  if (!path || !isAbsolute(path)) return null;
  try {
    const charts = await readFeed(path);
    const current = charts.filter((chart) => chart.market === market).sort((a, b) => b.start.localeCompare(a.start))[0];
    if (!current || current.currency !== currency || isChartLate(current, now) || Date.parse(current.publishedAt) > now) return null;
    const history = await chartHistory(now);
    const newer = history.charts.some((chart) => chart.market === market && Date.parse(chart.publishedAt) <= now &&
      (chart.start > current.start || (chart.start === current.start && chart.publishedAt > current.publishedAt)));
    return newer ? null : current;
  } catch {
    return null;
  }
}
