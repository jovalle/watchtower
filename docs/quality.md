# Quality Profiles

A Watchtower quality profile lists allowed quality groups from lowest to highest. Qualities in one group have equal rank. Custom formats add or subtract score when all their conditions match. Each condition tests known language, codec, or HDR facts against literal values. Missing facts leave a condition unmatched, including a condition with negation.

The evaluator first applies the minimum score, then ranks acceptable candidates by descending quality and score. Candidate ID breaks ties consistently. When evaluating an upgrade, a higher quality is eligible until the incumbent meets the quality cutoff. An equal-quality candidate must improve the score by at least the minimum gain while the incumbent remains below the score cutoff. The decision includes both profile revisions, the winning candidate, and each candidate’s score, format matches, and acceptance or rejection reason.

From the web project directory, run:

```sh
bun scripts/quality.ts preview test/fixtures/quality/profile.json
bun scripts/quality.ts export test/fixtures/quality/profile.json
bun scripts/quality.ts preview installed.json shared-update.json
```

The last command reports effective before and after values while retaining local overrides. Save a reviewed `profile` from the preview as JSON for later use, or pass a validated Watchtower profile to `export` to get the portable document. Shared updates require the same profile ID and a newer base revision. Use a separate local revision when editing overrides, and retain both revision numbers with any decision used for acquisition.

## Arr Migration Preview

Prepare a JSON bundle with `source: "arr"`, a chosen Watchtower profile `id` and `revision`, the exported Arr quality profile under `profile`, and the exported custom format definitions under `formats`. Supply Arr language names and IDs as `languages` when the profile scores concrete language conditions. A profile synchronized from Profilarr can be exported from its Sonarr or Radarr target in the same format.

```sh
bun scripts/quality.ts preview arr-bundle.json
```

The translator reads tier order, groups, cutoffs, and minimum score settings. It maps single affirmative language conditions with a concrete language ID. Conditions based on release-title regex, combined Arr conditions, profile-wide language restrictions, and per-quality size limits produce blocking findings. Review each finding and translate the behavior into explicit Watchtower rules where possible. The preview reads the supplied files and produces JSON.

Arr input references are the [Sonarr profile API resource](https://github.com/Sonarr/Sonarr/blob/develop/src/Sonarr.Api.V3/Profiles/Quality/QualityProfileResource.cs), [Radarr profile API resource](https://github.com/Radarr/Radarr/blob/develop/src/Radarr.Api.V3/Profiles/Quality/QualityProfileResource.cs), and [Profilarr synchronization documentation](https://github.com/Dictionarry-Hub/profilarr/blob/develop/docs/backend/sync.md).
