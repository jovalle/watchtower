# Popcornmeter Ratings

Set `WATCHTOWER_POPCORNMETER_FILE` to the absolute path of a JSON file readable by the web server. For containers, mount the file read-only and use its in-container path.

Populate the feed from Rotten Tomatoes or a provider authorized to license the data to you. Use an exact IMDb or TMDB ID checked against the linked title, its published Popcornmeter percentage, and the UTC time when the score was observed. Confirm the [Rotten Tomatoes licensing and attribution terms](https://www.rottentomatoes.com/help_desk/licensing) before enabling the feed.

```json
{
  "version": 1,
  "source": "rottentomatoes",
  "scores": [
    {
      "type": "season",
      "tmdbId": 12345,
      "season": 2,
      "score": 80,
      "url": "https://www.rottentomatoes.com/tv/example_show/s02",
      "observedAt": "2026-12-04T15:30:00Z"
    }
  ]
}
```

Use `movie`, `show`, or `season`. For a season, supply the parent show ID and the exact season number. Supply `tmdbId`, `imdbId`, or both. The link must be the matching official movie, show, or season URL. Each title scope accepts one score from 0 to 100. Refresh the file within seven days of observation and publish it atomically. The server reads files up to 1 MiB and omits missing, stale, ambiguous, or malformed records.
