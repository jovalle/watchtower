# Native Requests

Watchtower can accept movie and series requests, review them, and notify requesters as their status changes. The existing Seerr integration is the default request backend.

To try the native queue on a test deployment, set `WATCHTOWER_REQUEST_BACKEND=native` and restart Watchtower. Configure `TMDB_API_KEY` through the deployment's existing secret workflow. Native requests use the active Plex profile to check library availability. The Requests page shows each profile its own submissions. The Plex server owner can open **Request Queue** from that page to approve, decline, or cancel requests and inspect status history. Retry is available for failed jobs when the fulfillment worker records a failure.

Approving a request creates queued work for each missing season or movie. Overlapping requests share queued work by TMDB title, season, and standard or 4K variant while retaining each requester's decision. Full-series requests include the regular seasons TMDB lists at submission. Viewers can select specials individually when TMDB lists them. Owner-approved imports use explicitly mapped library roots. The optional fulfillment worker uses a configured destination and quality profile for each variant, and can monitor newly announced seasons for approved full-series requests.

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

## Independent Fulfillment

The production server can run an opt-in worker for approved native movie and series requests. Configure the import roots first, then set `WATCHTOWER_FULFILLMENT_CONFIG` to an absolute path visible to the server. The worker claims only the movie or series quality variants listed in this configuration. Each scope names a destination and embeds a validated Watchtower quality profile.

```json
{
  "manifest": "/watchtower/acquisition/catalog.json",
  "inbox": "/watchtower/acquisition/inbox",
  "scopes": [
    {
      "type": "movie",
      "is4k": false,
      "rootId": "movies",
      "profile": {
        "version": 1,
        "id": "standard",
        "revision": 1,
        "name": "Standard",
        "tiers": [["web-720p"], ["web-1080p"]],
        "minimumScore": 0,
        "upgrade": { "allowed": false, "qualityCutoff": "web-1080p", "scoreCutoff": 0, "minimumGain": 1 },
        "formats": []
      }
    }
  ]
}
```

Publish completed media into the inbox and update the catalog atomically. Each release has a unique ID within its movie or episode scope, an inbox-relative media path, and a normalized quality matching the profile. Series rows use `type: "tv"` with the TMDB `season` and `episode` numbers. Optional `language`, `codec`, and `hdr` arrays supply facts for custom-format scoring. The inbox, staging folder, and Plex destination must be distinct mounted directories. Keep completed files stable during acquisition and import.

```json
{
  "releases": [
    {
      "id": "example-release",
      "type": "movie",
      "tmdbId": 42,
      "is4k": false,
      "path": "completed/example.mkv",
      "quality": "web-1080p",
      "codec": ["hevc"],
      "language": ["english"]
    }
  ]
}
```

The worker leases each job, retains its first destination and quality profile revision, and records the selected release, staged path, scoring decision, and base and local profile revisions before copying. An expired lease can be picked up after a restart. A selected release retains the same staged path and planned library destination across retries. Titles with no acceptable release stay queued, and episodes become eligible as their TMDB air dates arrive. After the Plex scanner indexes the file, the worker checks it through the manual import verifier. Plex work uses the configured owner access for the selected target library.

The catalog can acquire from a local inbox or an authorized HTTPS endpoint. Indexer clients can implement the same interfaces. The worker fills missing movies and episodes, including future episodes listed by TMDB while a season is open. Completed full-series requests can monitor newly announced seasons when the owner enables their TV scope. Scopes can also opt into in-place upgrades for their Watchtower-managed imports. Before enabling it outside a test environment, verify library and staging mappings with a movie and a multi-episode season, then rehearse writer cutover and rollback for the configured scope.


### HTTPS Acquisition

To download catalog releases from a server you control or are authorized to use, replace the worker configuration's `inbox` field with a `network` object:

```json
{
  "baseUrl": "https://media.example/approved/",
  "bearerTokenEnv": "WATCHTOWER_ACQUISITION_BEARER",
  "maximumBytes": 107374182400,
  "timeoutMinutes": 60
}
```

The bearer variable is optional. Inject its value through the deployment's Infisical workflow. Keep the credential out of the catalog and configuration JSON. The size and timeout values shown are defaults. Each release must include `size` in bytes and `sha256` for the complete original file. The release `path` is relative to the configured base. The endpoint must serve a complete HTTPS response and preserve the original media bytes. Requests reject redirects and compressed responses.

Watchtower streams into staging and checks the byte count, SHA-256, and container signature before making the completed file available to the importer. Retries reuse a previously staged file with the same fingerprint. Before enabling network acquisition in a test deployment, verify endpoint permissions, credentials, certificate trust, and storage capacity, then run a movie and a season through Plex scanning and confirmation.


### Ongoing Series Monitoring

Set `"monitor": true` on a TV fulfillment scope to keep checking its approved full-series requests after they become available. Watchtower checks each enrolled request about every six hours. A regular season with confirmed episode data joins the existing approval and uses the configured TV quality variant. Specials and requests for individually selected seasons keep their original scope.

New full-series requests record which seasons TMDB knew at submission. For requests created before this version, the first successful check establishes the baseline. Later checks add newly confirmed seasons. Set `"monitor": false` or remove the setting to stop discovering additional seasons in that scope. The existing request queue continues to show previously approved work.


### In-Place Upgrades

Enable `"upgrades": true` on a fulfillment scope whose pinned quality profile permits upgrades. Watchtower compares new candidates with its recorded installed quality and format score. Automatic replacement applies to files that the worker previously imported and Plex verified. The old and new containers must use the same extension and have distinct byte counts so Plex can confirm it scanned the replacement. The worker checks completed jobs with this setting about every six hours.

Before replacing a file, Watchtower verifies its recorded digest and makes a same-volume rollback hardlink. It publishes the replacement atomically at the original path, then waits for Plex to report that exact path, version variant, and new size. The acquisition and staging originals stay in place. If verification takes longer than 30 minutes, Watchtower restores its prior version. To cancel a pending upgrade, keep the worker and scope configured and set `"upgrades": false`; the next worker check restores the previous file. A target edited by another writer is left in place for owner reconciliation.

For a test deployment, verify Plex detects a same-path replacement with a new byte count. Test a successful scan and a timed-out scan. Ensure the acquisition and library mounts support the documented publication method, and keep other writers paused for the test scope. The hidden `.watchtower-upgrade-*.bak` files retain prior versions for operator rollback; retain them according to the deployment's storage policy.
