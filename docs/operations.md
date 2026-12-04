# Operations Collector

The production Watchtower server polls the configured Plex server every 15 seconds, including when nobody has the dashboard open. Run it through `just build` and `just start` or through the existing container entrypoint. The collector uses the configured Plex owner credentials to read the server session feed. Web and Android playback keep their existing authentication and response contracts.

The collector writes to `DATA_PATH/operations/activity.sqlite` and prunes observations older than 30 days on its hourly housekeeping pass. Structured access logs go to stdout and the newest 20,000 retained entries support search. Routine debug access entries are stdout-only. Logs use fixed event and route-category values and never record raw request paths, headers, Plex errors, or network addresses. The database contains private server-wide playback history and should have the same access controls as the rest of the data volume.

| Server-only read | Result |
| --- | --- |
| `readOperationsActivity(serverMachineId, fromMs, throughMs)` | Poll snapshots, observed plays, and collection gaps for the configured server |
| `readOperationsLogs({ limit, beforeId, level, search, correlationId })` | Structured events in descending ID order |

Dashboard loaders and exports must validate the existing server-owner permission before invoking these helpers. The collector does not depend on any dashboard route.

Poll snapshots use millisecond timestamps taken at the start of each Plex request. Playback position and duration are in milliseconds. Session bandwidth is the Plex-reported value in kbps, which can differ from measured interface traffic. A missing field is null. The reported Plex user ID may use a server-local identity and needs verification before it can be mapped to a Watchtower profile. Incomplete data and upstream errors are explicit coverage states. Playback time is derived from adjacent covered playing samples with advancing positions, and stays null until an interval can be observed. Brief reappearance of the same Plex session can reopen that play without adding time for the absence. A history query reports evidence inside its requested range, so the first and last observed timestamps are bounds and may omit a play's beginning or end.

Owned playback updates from Watchtower's web and native routes contribute matching source and log correlation IDs. They match by server, player identifier, rating key, and nearby timestamps. Plex polling supplies the plays so the same stream does not create one play per source. The collector can operate without optional Plex webhook delivery.

## Server Activity

Open `/app/activity` as the configured Plex server owner. Overview and Sessions support the last hour, 24 hours, or seven days. Open the coverage disclosure for recent missing intervals. The concurrency chart shows the largest observed stream count per interval. Only polls with a known bandwidth for every reported stream contribute to the observed bandwidth peak.

Use Logs to search retained events by text and level. Opening a correlated event applies its correlation ID as a filter. Refresh loads the latest retained data.

## Alerts and CSV Export

The Alerts tab lets the owner enable rules and set thresholds and cooldowns. Defaults are three consecutive Plex poll failures, three simultaneous transcodes, six concurrent streams, or three failed job attempts in 15 minutes. Each rule starts with a 15-minute cooldown. Incomplete or stale data shows as waiting for a signal. An unknown observation leaves any existing alert open. The collector records triggers and observed recoveries with the rule settings, and rule edits include the configured owner's account ID. Cooldowns and rule state survive a server restart. Audit rows and attempt outcomes expire after 30 days and are capped at 5,000 and 20,000 respectively. The dashboard shows the newest 100 audit entries.

Fulfillment producers can call `recordOperationsJobOutcome` after persisting a terminal outcome. Supply a stable ID per attempt so retries of the same report are deduplicated. The job rule waits for its first outcome before reporting a failure count. Alerts stay in Watchtower.

Use **Export CSV** in Sessions to download the selected range. The download includes its time window, collection gaps, and playback rows with their sources and latest matching correlation IDs. Dates are UTC, playback time is in milliseconds, and bandwidth is in kbps. An unknown value is labeled `unknown`. An observed playback row can span unobserved intervals, which are listed separately as gap rows. Only the configured Plex owner can download the file.
