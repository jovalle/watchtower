import type { PlexActiveSession, PlexResult } from "../plex/types";
import { normalizePoll, POLL_INTERVAL_MS, type PollSnapshot } from "./session.server";
import type { OperationsStore } from "./store.server";

export const RETAIN_MS = 30 * 24 * 60 * 60 * 1000;
const HOUR_MS = 60 * 60 * 1000;

interface CollectorOptions {
  fetchSessions(): {
    serverId: string;
    fetch: () => Promise<PlexResult<PlexActiveSession[]>>;
  } | null;
  store(): OperationsStore | null;
  onCoverage?(coverage: PollSnapshot["coverage"], previous?: PollSnapshot["coverage"]): void;
  onStorageError?(): void;
}

export function startPlexCollector(options: CollectorOptions): () => void {
  let timer: NodeJS.Timeout | undefined;
  let stopped = false;
  let nextPruneMs = 0;
  let previous: PollSnapshot["coverage"] | undefined;
  let previousServerId: string | undefined;

  async function poll(): Promise<void> {
    const startedAtMs = Date.now();
    try {
      const server = options.fetchSessions();
      if (!server) return;
      const result = await server.fetch().catch(() => null);
      if (stopped) return;
      const snapshot = normalizePoll(server.serverId, startedAtMs, result?.success ? result.data : null);
      const store = options.store();
      if (store?.recordPoll(snapshot)) store.alerts.observePoll(server.serverId, snapshot);
      if (previousServerId !== server.serverId || snapshot.coverage !== previous) {
        options.onCoverage?.(snapshot.coverage, previousServerId === server.serverId ? previous : undefined);
      }
      previous = snapshot.coverage;
      previousServerId = server.serverId;
    } catch {
      options.onStorageError?.();
    } finally {
      if (!stopped) {
        try {
          if (startedAtMs >= nextPruneMs) {
            options.store()?.prune(startedAtMs - RETAIN_MS);
            nextPruneMs = startedAtMs + HOUR_MS;
          }
        } catch {
          options.onStorageError?.();
        }
        timer = setTimeout(poll, Math.max(0, POLL_INTERVAL_MS - (Date.now() - startedAtMs)));
        timer.unref?.();
      }
    }
  }

  void poll();
  return () => {
    stopped = true;
    clearTimeout(timer);
  };
}
