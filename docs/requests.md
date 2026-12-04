# Native Requests

Watchtower can accept movie and series requests, review them, and notify requesters as their status changes. The existing Seerr integration is the default request backend.

To try the native queue on a test deployment, set `WATCHTOWER_REQUEST_BACKEND=native` and restart Watchtower. Configure `TMDB_API_KEY` through the deployment's existing secret workflow. Native requests use the active Plex profile to check library availability. The Requests page shows each profile its own submissions. The Plex server owner can open **Request Queue** from that page to approve, decline, or cancel requests and inspect status history. Retry is available for failed jobs when the fulfillment worker records a failure.

Approving a request creates queued work for each missing season or movie. Overlapping requests share queued work by TMDB title, season, and standard or 4K variant while retaining each requester's decision. Full-series requests include the regular seasons TMDB lists at submission. Viewers can select specials individually when TMDB lists them. The current queue uses one destination per variant. Owner-approved imports use explicitly mapped library roots. Automatic destination and quality selection, future-season monitoring, and independent acquisition are subsequent steps.

Use the [quality profile preview](quality.md) to review tiers, score rules, and source compatibility before fulfillment setup.

The native queue and review history live in `DATA_PATH/requests/queue.sqlite`. Switching the variable back to `seerr` reconnects the web and Android request workflows to the configured Seerr instance. Each backend retains its own history and pending work. Preserve the SQLite file and record any outstanding requests before changing backends. Seerr discovery and issue reporting still use their existing integration when configured.


## Owner-Approved Import

Use a test Plex library and mount completed staging media and the target library at separate paths visible to Watchtower. Mount the library read-write for Watchtower and the staging folder read-only when the deployment allows it. Complete any download writes before approving an import. Plex can use different mount paths for the same folders.

Set `WATCHTOWER_IMPORT_STAGING` to the staging root as seen by Watchtower. Set `WATCHTOWER_IMPORT_ROOTS` to a JSON array mapping each destination name and type to a Plex library section and the two views of its filesystem path:

```json
[
  {
    "id": "movies",
    "type": "movie",
    "sectionKey": "1",
    "path": "/watchtower/library/movies",
    "plexPath": "/plex/library/movies"
  }
]
```

Use `type: "tv"` for a Plex series library. Watchtower checks the section and root against Plex before publication. In **Request Queue**, approve a request, open **Import Media**, and choose its library destination. Enter the staging-relative filename and, for series, the TMDB episode number in the requested season. The filename must be an MKV, WebM, or MP4 with a matching container header.

Watchtower preserves the input and prefers a hardlink. Across filesystems it copies into a temporary file on the library volume before publishing. Use a library filesystem that supports creating a hardlink within its own mount for atomic publication without overwriting. If processing stops, use **Resume Import** to continue the persisted plan. A different file at the intended path must be handled by the operator before resuming.

When Plex finishes scanning the library, choose **Verify in Plex**. Watchtower checks the target library, exact TMDB identity, episode as applicable, Plex file path, and quality variant before recording verification. A series request becomes available after every requested season is verified, including each expected episode in that season. Standard imports require an identifiable non-4K version, and a 4K import requires an identifiable 4K version. Plex’s library naming guides describe the TMDB folder hints and season/episode naming used here. [Movie naming](https://support.plex.tv/articles/naming-and-organizing-your-movie-media-files/), [Series naming](https://support.plex.tv/articles/naming-and-organizing-your-tv-show-files/)
