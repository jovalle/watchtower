# Weekend Box Office

Set `WATCHTOWER_BOX_OFFICE_FILE` to the absolute path of a chart file readable by the web server. In a container, mount it read-only and use the in-container path. Configure TMDB through the deployment's existing integration to match titles and show artwork. The chart remains browseable when title matching or requests are unavailable.

Supply box office data you have permission to use. Each file can include multiple markets and weekends. Replace the file atomically after a successful update.

```json
{
  "version": 1,
  "charts": [
    {
      "market": "US",
      "currency": "USD",
      "source": "Example Operator Feed",
      "start": "2026-11-27",
      "end": "2026-11-29",
      "publishedAt": "2026-11-30T17:00:00Z",
      "entries": [
        {
          "rank": 1,
          "title": "Fixture Movie",
          "year": 2026,
          "imdbId": "tt0000017",
          "tmdbId": 17,
          "grossMinor": 2840000000
        }
      ]
    }
  ]
}
```

Each chart supplies a two-letter market, an ISO currency, an inclusive weekend date range, a publication timestamp with a time zone, and ranked entries. `WW` is available for worldwide charts. `grossMinor` is a nonnegative whole number in that currency's minor units. In the example, it represents 28.4 million US dollars. IMDb and TMDB IDs are optional. Matching a title without either ID requires a release year and a unique exact movie match.

When viewers visit Weekend Box Office, Watchtower checks the source at most once a minute. It keeps 52 dated weeks per market in the application data directory. Missing or invalid sources leave the last saved chart visible with an availability notice. Rank movement compares the prior week's chart for the same market and currency when it has been retained.

**Play** uses the viewer's Plex library access. **View Request** appears for their own active requests. **Quick Request** opens the shared request confirmation with quality and destination information, then submits through the configured Watchtower or Seerr backend. Titles with conflicting or unconfirmed IDs remain on the chart with their published rank and gross.

The bundled fixture is synthetic. Before choosing a live feed, verify the provider's usage rights and compare actual weekend dates, market definitions, grosses, and IDs against its published chart.

## Automatic Adds

Automatic adds are disabled by default. To stage a rule, set `WATCHTOWER_BOX_OFFICE_RULE_FILE` to an absolute path accessible to the web server alongside the chart file. Both can be mounted read-only. Configure the [native request queue and fulfillment worker](requests.md) first, including the Plex movie destination and matching movie quality profile.

```json
{
  "version": 1,
  "enabled": false,
  "serverMachineId": "your-plex-server-machine-id",
  "market": "US",
  "currency": "USD",
  "maxRank": 5,
  "minimumGrossMinor": 100000000,
  "is4k": true,
  "rootId": "movies-uhd",
  "profileId": "uhd",
  "profileRevision": 2
}
```

Use the Plex server's machine ID and the exact movie variant, destination ID, profile ID, and revision from the current fulfillment configuration. Include `profileLocalRevision` when the profile has local overrides. In this example, the rank cutoff is 5 and the minimum weekend gross is $1 million USD. Both cutoffs are inclusive.

Sign in as the Plex server owner and select **Preview Automatic Adds** on the Weekend Box Office page. The dry run shows quality, destination, and what would queue from the current chart. It creates no requests or jobs. After checking the preview, atomically replace the rule file with `enabled` set to `true`. The worker checks on startup and every 30 minutes. Replace the rule file with `enabled` set to `false` to stop new automatic submissions. Existing requests remain in the native queue.

Only the newest live chart for the configured market and currency is eligible. Missing, invalid, unpublished, or late charts do not trigger adds. Movies with uncertain matches, movies already in Plex at any quality, and movies with an existing request or fulfillment job are skipped. Watchtower remembers automatic adds per Plex server and movie across chart weeks and restarts. The queue shows the request as submitted by **Box Office Rule** and uses the selected profile and destination.

Before retiring Boxarr, verify a full chart changeover in a test deployment with Boxarr disabled. Compare the operator preview with the resulting native requests and confirm reruns create no duplicates.
