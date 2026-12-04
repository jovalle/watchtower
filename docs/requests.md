# Native Requests

Watchtower can accept movie and series requests, review them, and notify requesters as their status changes. The existing Seerr integration is the default request backend.

To try the native queue on a test deployment, set `WATCHTOWER_REQUEST_BACKEND=native` and restart Watchtower. Configure `TMDB_API_KEY` through the deployment's existing secret workflow. Native requests use the active Plex profile to check library availability. The Requests page shows each profile its own submissions. The Plex server owner can open **Request Queue** from that page to approve, decline, or cancel requests and inspect status history. Retry is available for failed jobs when the fulfillment worker records a failure.

Approving a request creates queued work for each missing season or movie. Overlapping requests share queued work by TMDB title, season, and standard or 4K variant while retaining each requester's decision. Full-series requests include the regular seasons TMDB lists at submission. Viewers can select specials individually when TMDB lists them. The current queue uses one destination per variant. Operator-approved import, destination and quality profiles, future-season monitoring, and the independent fulfillment worker are subsequent steps.

Use the [quality profile preview](quality.md) to review tiers, score rules, and source compatibility before fulfillment setup.

The native queue and review history live in `DATA_PATH/requests/queue.sqlite`. Switching the variable back to `seerr` reconnects the web and Android request workflows to the configured Seerr instance. Each backend retains its own history and pending work. Preserve the SQLite file and record any outstanding requests before changing backends. Seerr discovery and issue reporting still use their existing integration when configured.
