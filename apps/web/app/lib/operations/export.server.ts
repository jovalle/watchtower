import type { ActivityHistory } from "./session.server";

const columns = [
  "record_type", "sources", "coverage", "from_utc", "through_utc", "ended_utc",
  "title", "viewer", "client", "platform", "mode", "played_ms", "bandwidth_kbps", "correlation_id",
];

type Cell = string | number | null;

function line(values: Cell[]): string {
  return values.map((cell) => {
    const text = String(cell ?? "");
    const safe = /^[\t\r\n]|^\s*[=+\-@]/u.test(text) ? `'${text}` : text;
    return `"${safe.replaceAll('"', '""')}"`;
  }).join(",") + "\r\n";
}

function time(ms: number): string {
  return new Date(ms).toISOString();
}

function* exportRows(history: ActivityHistory, fromMs: number, throughMs: number): Generator<string> {
  yield line(columns);
  yield line([
    "window", "plex_poll", history.gaps.length ? "gaps" : "observed", time(fromMs), time(throughMs),
    ...Array<Cell>(9).fill(null),
  ]);
  for (const { fromMs: start, throughMs: finish } of history.gaps) {
    yield line(["coverage_gap", "plex_poll", "unobserved", time(start), time(finish), ...Array<Cell>(9).fill(null)]);
  }
  for (const play of history.sessions) {
    const item = play.sample;
    yield line([
      "playback", play.sources.join("|"), "observed",
      time(play.firstObservedAtMs), time(play.lastObservedAtMs), play.endedAtMs === null ? "unknown" : time(play.endedAtMs),
      item.title ?? "unknown", item.userName ?? "unknown", item.client ?? "unknown", item.platform ?? "unknown",
      item.mode ?? "unknown", play.playedMs ?? "unknown", item.bandwidthKbps ?? "unknown", play.correlationIds.at(-1) ?? null,
    ]);
  }
}

export function activityCsv(history: ActivityHistory, fromMs: number, throughMs: number): ReadableStream<Uint8Array> {
  const rows = exportRows(history, fromMs, throughMs);
  const encoder = new TextEncoder();
  return new ReadableStream({
    pull(controller) {
      const chunks: string[] = [];
      for (let index = 0; index < 64; index++) {
        const next = rows.next();
        if (next.done) {
          if (chunks.length) controller.enqueue(encoder.encode(chunks.join("")));
          controller.close();
          return;
        }
        chunks.push(next.value);
      }
      controller.enqueue(encoder.encode(chunks.join("")));
    },
    cancel() { rows.return(undefined); },
  });
}
