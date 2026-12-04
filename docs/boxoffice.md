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

The bundled fixture is synthetic. Before choosing a live feed, verify the provider's usage rights and compare actual weekend dates, market definitions, grosses, and IDs against its published chart. Automatic adds and Boxarr cutover have separate acceptance checks.
