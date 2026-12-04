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

## Private Viewing Stats

**My Stuff → Viewing Stats** shows up to seven days of observed Watchtower playback for the signed-in profile. Web measurements use the authenticated Plex viewer, a current server session, and the playback session that owns the stream. Android measurements use the authenticated, rechecked active profile of the enrolled device. A Plex Home managed profile keeps a separate record from its authorizing account. Plex client activity still appears in owner monitoring. Its server-local account IDs and history timestamps supply no personal duration.

Only consecutive reports from the same playback, between one and 20 seconds apart, contribute time. The result credits the smaller of elapsed time and plausible media advance, and discounts overlaps across devices. A verified stationary paused interval counts as zero. Failed or missing reports, large jumps, state transitions, and incomplete windows add no inferred time. A profile with no eligible interval shows **Unavailable**. The collector keeps scoped evidence for up to 30 days. The index uses a keyed profile identifier derived from the existing session secret, so the same secret preserves attribution across restart. Rotation starts a new attribution window. The owner dashboard, structured logs, and downloads omit the private index.

## Monitoring Rehearsal

Keep Plex and Tracearr enabled during the rehearsal. Use one named test library and record a one-hour UTC window on a test deployment. During that window, play a title in a native Plex client with the Watchtower dashboard closed, play another title through Watchtower, pause and resume playback, and record a stable interval with concurrent streams. Then rehearse a collector outage, recovery, restart, and an alert cooldown. Capture the independent observations and alert outcomes with their timestamps.

In **Server Activity → Sessions**, use the Viewer and Device filters and verify both against a known play. **Export CSV** applies these filters. **Export Rehearsal Evidence** downloads unfiltered evidence for the selected server and range. For an exact UTC window, append `format=evidence&from=...&through=...` to the owner-only `/api/operations/export` endpoint. Use ISO UTC timestamps with milliseconds and a window of up to seven days. The file includes observed stream and transcode counts, reported bandwidth, playback identity and source markers, polling gaps, and the entire retained alert audit for the selected window. Unknown fields are `null`.

Use the Plex session feed and playback-history endpoints for independent Plex checks. A Plex history row verifies the reported title/account and event timestamp within the comparison window. Its schema supplies no viewed duration. Use the Tracearr instance's documented `/api-docs` reference or its operator views to record matching evidence for the same window. Keep recorded display names, credentials, raw network addresses, and vendor backups out of the portable comparison file. Retain external historical backup files in their source tool until their contents and coverage can be reconciled. [Plex Media Server API](https://developer.plex.tv/pms/#tag/Status) · [Tracearr Documentation](https://docs.tracearr.com/)

Example reference from a synthetic rehearsal:

```json
{
  "source": "synthetic rehearsal",
  "fromMs": 1800000000000,
  "throughMs": 1800003600000,
  "samples": [
    { "atMs": 1800000015000, "activeStreams": 0 },
    { "atMs": 1800000030000, "activeStreams": 1, "transcodes": 0 }
  ],
  "playback": [
    { "atMs": 1800000030000, "ratingKey": "42", "mode": "direct_play" }
  ],
  "gaps": [{ "fromMs": 1800000045000, "throughMs": 1800000060000 }],
  "alerts": [
    { "ruleId": "plex_health", "kind": "triggered", "fromMs": 1800000045000, "throughMs": 1800000120000, "count": 1 }
  ]
}
```

```sh
node apps/web/scripts/operations/rehearse.mjs evidence.json reference.json
```

The files must use the same window bounds. Use observations made during steady playback. The comparison allows up to one poll interval (15 seconds) to match a sample. Supply `plexUserId` or an already-established opaque `deviceId` if two plays of the same rating key could overlap. Specify `minPlayedMs` and `maxPlayedMs` only when the reference measures playback on the same basis. Supply bandwidth only when both readings use the reported stream reservation in kbps. An alert check counts the chosen rule and outcome, including repeated events during a cooldown. The command exits 0 for matched checks in all four categories, 1 for a difference, and 2 for insufficient or invalid evidence.

Before switching workflows, retain the two source captures and the comparison report. Verify the export with an owner, a member, and a guest. Confirm history persists across restart and that unknown fields remain visible during the outage. Record the alert delivery routes the operator currently relies on. Watchtower records owner-visible alerts, so any external delivery still in use needs separate verification and configuration before retirement. Keep the previous tools and their data available for rollback. If a comparison fails or the new workflow misses an alert, resume that workflow in the previous tool while preserving both histories.
