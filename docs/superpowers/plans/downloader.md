# Watchtower Downloader Implementation Plan

**Goal.** Let someone install and update Watchtower on a TV with one Downloader code and the Android installer prompt. Give phones the same APK through a direct link.

**Design.** Downloader loads `https://watchtower.zip/android.apk`. The existing Watchtower web deployment sends a temporary redirect to the newest complete stable APK on GitHub. The signing job already supplies the APK and its checksum. Once both are uploaded, the same code advances automatically.

**Stack.** Remix, Bun, Vitest, GitHub Releases, and the existing Infisical-backed Android signing workflow.

**Spec and evidence.** [Android distribution research](../../android/distribution.md).

## Constraints

- Distribute the official `io.github.jovalle.watchtower.tv` APK with its existing production signer and increasing `versionCode`. The same APK supports Android TV, Google TV, and Android phones on API 28 and above.
- The route is public and independent of Watchtower login, Plex setup, and pairing. GitHub serves the APK bytes. The Watchtower deployment uses the public API without a token.
- A complete release is public and stable, has a `vMAJOR.MINOR.PATCH` tag, and contains non-empty `watchtower-tv.apk` and `watchtower-tv.apk.sha256` assets with state `uploaded`. Select by numeric version. CI verifies the signer and generates the checksum. Rollout checks compare both against the download.
- Downloader handles download and hands off to Android's package installer. Installing and updating both require user confirmation. The existing release workflow already performs publication, and Fire TV is a separate support decision after model testing.

## Approaches Considered

| Approach | What it means for Watchtower |
| --- | --- |
| **Existing web deployment and GitHub release metadata** | Chosen. The URL stays under `watchtower.zip`, the resolver can serve the last complete release while the new one is being signed, and the existing release jobs can run independently. |
| Point the code at GitHub's generic latest-asset URL | Works today. The next shared release can be public before its APK arrives, leading to broken downloads. Publishing only after both assets are attached would make shared release publication depend on Android signing. |
| Update a separate redirect service from CI | Also supports a stable code. It adds a deployment and a credential to advance the redirect after upload. |

## 1. Expose the Latest Complete Android Release

**Files.** Create `apps/web/app/lib/android.server.ts`, `apps/web/app/routes/android[.]apk.ts`, and `apps/web/test/routes/android.test.ts`. Review the producer in [the release workflow](../../../.github/workflows/release.yml#L133).

- [ ] Add Vitest cases for `resolveAndroidRelease(): Promise<string | null>` and the route loader. Stub `fetch` and time. Exercise the following cases.

  | Case | Expected outcome |
  | --- | --- |
  | `v2.0.0` has a missing, empty, or still-uploading asset and `v1.9.0` is complete | The redirect targets `v1.9.0`. Once both assets arrive and the cache refreshes, it targets `v2.0.0`. |
  | Draft, prerelease, malformed tag, and out-of-order stable releases | Filter unsupported releases. `v2.10.0` wins over `v2.9.0`, regardless of response order. |
  | Upstream metadata includes an unexpected download URL | The redirect is assembled from the selected tag and the fixed Watchtower repository and asset name. |
  | Requests arrive together or within the refresh window | One GitHub request is shared for the refresh and the same tag is returned to each caller. |
  | GitHub times out or returns an error | Serve the most recently confirmed release for up to one hour from its last successful lookup. With no usable cached result, return `503` with `Retry-After: 60`. Limit retries to one per minute. |
  | GitHub responds successfully with no complete release | Clear any previous result and return `503` with `Retry-After: 60`. |

- [ ] Run `bun run test test/routes/android.test.ts` from `apps/web` and confirm the cases fail with the production files absent.
- [ ] Implement the resolver against `GET https://api.github.com/repos/jovalle/watchtower/releases?per_page=100` with a five-second upstream timeout and a five-minute result cache per process. Select the highest complete stable version among the recent releases. Coalesce concurrent refreshes. Construct the tagged URL using the fixed `github.com/jovalle/watchtower/releases/download/` path. GitHub limits unauthenticated requests to 60 per hour per originating IP. [GitHub Releases API](https://docs.github.com/en/rest/releases/releases#list-releases) · [GitHub API rate limits](https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api)
- [ ] Add the Remix resource route. `GET /android.apk` returns `302` with the tagged APK in `Location` or `503` with `Retry-After: 60` when unavailable. Both responses use `Cache-Control: no-store`. Verify that `HEAD` returns the matching status and headers with an empty body. [Remix resource routes](https://v2.remix.run/docs/guides/resource-routes/)
- [ ] From `apps/web`, run `bun run test test/routes/android.test.ts`, `bun run typecheck`, and `bun run build`. Start the built server and use an unauthenticated `curl` against the exact route to verify that the production Remix entry point sends the redirect without a configured Watchtower account.

## 2. Verify the Public URL and Publish the Code

**Files.** Update `README.md` and `apps/android/README.md` after the device checks. Keep the code and device steps together in the Android guide. Link to the guide from the root README.

- [ ] Deploy the web change through the existing Watchtower deployment. Fetch the public URL twice from outside the deployment network. The first hop must be `302` to the expected stable GitHub tag with `Cache-Control: no-store`. Verify Cloudflare honors this and clear the cached 404 for the exact path if it persists. The complete redirect chain must return `200` and the APK without cookies, sign-in, or an interstitial. [Cloudflare cache behavior](https://developers.cloudflare.com/cache/concepts/default-cache-behavior/)
- [ ] Download the APK via `https://watchtower.zip/android.apk` and the checksum from the **same tagged release**. Compare the downloaded APK's SHA-256 to the first field of the checksum asset. Verify the production signing certificate with `apksigner verify --print-certs` and inspect the package ID, version, and Leanback launcher with `aapt2 dump badging`. The expected certificate is `23fbc60de55dd8acfe8423a2c163282ef80f7fcd51ebd02a11c52fac75082c4d`.
- [ ] On physical Android TV and Google TV hardware, open Downloader by AFTVnews and first enter the raw project URL. Confirm the download, permission prompt for Downloader if required, package installer, launcher entry, and TV interface. Pair with a compatible server and play one title. On an Android phone, smoke-test the browser link and launch the phone interface.
- [ ] Once the raw link works, submit `https://watchtower.zip/android.apk` once to the AFTVnews shortener. Enter the assigned numeric code on a physical TV and verify that it reaches the same APK and opens the package installer. [AFTVnews shortener](https://go.aftvnews.com/) · [Code destination rules](https://go.aftvnews.com/p/faq/)
- [ ] Verify an in-place update. Start with a paired device on an earlier production-signed stable release, download the newer version with the same code, and install it over the earlier version. Confirm `versionCode` increased and that pairing and settings persist. Use two published stable releases. If only one is available, record first-install results and keep the update check pending for the next stable release. [Android app update rules](https://developer.android.com/google/play/app-updates)
- [ ] Publish the tested code and direct link in the guides. Describe the install-from-Downloader permission prompt, the Android **Install** prompt, and how to rerun the code for an update. Include the GitHub release page for tagged downloads and checksums. Use Watchtower's title case conventions for headings and labels.

## Release Operations

- Check the public route on the next stable release. While the new release lacks either asset, it should stay on the previous complete version. Once both files are uploaded, allow one refresh interval for it to advance. The code stays the same.
- If an upload fails, recover only the missing asset on the release tag. When the APK already exists, validate the published file's signer and version before generating its missing checksum from those exact bytes. When the checksum already exists, use an APK that matches it or ship a new version. Avoid replacing a production APK under the same version. An older APK cannot update a device already on a higher `versionCode`.
- Check Watchtower's Android developer verification status and, if needed, register the existing package and signer ahead of Google's expected 2027 expansion. Use Android Developer Console for distribution outside Play. [Google's scope and timeline](https://developer.android.com/developer-verification) · [Registration guide](https://developer.android.com/developer-verification/guides/android-developer-console)
- Verify any future Fire TV support on an identified Android-based Fire OS model. Check Downloader availability, installer permissions, launch, remote navigation, pairing, playback, and same-signer update. Vega OS would require a separate port. [Amazon Fire TV device list](https://developer.amazon.com/docs/device-specs/identify-fire-tv-devices)
