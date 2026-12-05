# Watchtower for Android

Watchtower for Android is one native Kotlin APK for Android TV, Google TV, and Android phones. The TV interface uses Jetpack Compose for TV, the phone interface uses Compose Material, and playback uses AndroidX Media3. It is not a WebView wrapper. The app talks to the Watchtower native JSON API under `/api/v1`; the Watchtower server remains responsible for Plex access, authorization, media decisions, and protected resources.

`MainActivity` checks for the leanback feature at startup. TVs get the Luma TV interface; phones get the touch interface with casting and offline downloads. Both share pairing, the API client, playback, and Watch Together. TVs pair as `platform: "android-tv"` and phones as `platform: "android"`.

## Install Watchtower

On Android TV or Google TV, open [Downloader by AFTVnews](https://play.google.com/store/apps/details?id=com.esaba.downloader) and enter code **9145800** or `https://watchtower.zip/android.apk`. If Android prompts you, choose **Settings** and allow Downloader to install apps. Return to the installer and choose **Install**. Open **Watchtower** and pair it with your server.

On first launch, **Sign In with Plex** shows a pairing QR code for `watchtower.zip`. Scan it with your phone and approve the TV. To connect to a self-hosted server, choose **Use Another Watchtower** and enter its HTTPS address.

On a phone, [download the APK](https://watchtower.zip/android.apk) in your browser and open the downloaded file to install it.

To update, reuse the same code or URL and install the new version over the existing app. For version-specific downloads and checksums, see [GitHub Releases](https://github.com/jovalle/watchtower/releases).

## Requirements

- macOS, Linux, or Windows with an Android SDK installation.
- JDK 21 for local builds. GitHub Actions uses JDK 25. The Android module uses Java 17 source and target compatibility.
- Android SDK platform 37.1 and build-tools `36.0.0`.
- Android settings use compile SDK 37.1, target SDK 36, and minimum SDK 28.
- Gradle wrapper `9.8.0`.
- Android Gradle Plugin `9.4.1`.
- Kotlin `2.4.20`.

The version catalog also pins Compose BOM `2026.11.01`, Compose for TV `1.1.0`, Media3 `1.11.1`, OkHttp `5.5.0`, Kotlin coroutines `1.11.0`, Kotlin serialization `1.11.0`, Coil `3.6.3`, and ZXing `3.5.4`. Use the repository wrapper from `apps/android/`; do not substitute a system Gradle installation.

Set `JAVA_HOME` and `ANDROID_HOME` before invoking the wrapper. For example:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME="$HOME/Library/Android/sdk"
```

Adjust those paths for the local installation. The wrapper distribution checksum is pinned in `apps/android/gradle/wrapper/gradle-wrapper.properties`.

## Project layout

The application module is `apps/android/app`. Kotlin sources are under `app/src/main/java/io/github/jovalle/watchtower/tv/`:

- `api/` contains JSON DTOs, the `/api/v1` client, HTTP clients, server-address validation, and API errors.
- `auth/` contains the Android Keystore credential store and session, pairing, expiry, sign-out, and identity-change handling.
- `pairing/` contains LAN server discovery over NSD.
- `luma/` contains the TV application shell, navigation rail, cards, theme, and screens (home, library, details, discover, lists, search, services, settings, pairing, player, and Watch Together).
- `touch/` contains the phone interface: catalog, discovery, player, rooms, settings, downloads, casting controls, and picture-in-picture.
- `catalog/`, `services/`, and `settings/` contain shared state for catalog, ratings, people, recent searches, requests and issues, and local playback preferences.
- `playback/` contains Media3 player ownership, media-source construction, capability detection, track mapping, progress reporting, policies, and the token-authenticated LAN control server.
- `rooms/` contains the Watch Together protocol, session, clock sync, authority, API, and chat.
- `cast/` contains the Cast sender and the local relay that serves one playback session to a receiver.
- `offline/` contains HLS downloads, bookmarks, and the download foreground service.
- `platform/` contains validated deep links and room invites, system voice search, and Watch Next integration.
- `navigation/` contains player route integration.
- `AppGraph.kt`, `WatchtowerApp.kt`, and `MainActivity.kt` assemble the application and lifecycle.

Resources include the Leanback launcher banner and icon, strings, the release network-security policy, and backup/data-extraction rules. JVM tests are under `app/src/test`; instrumentation and Compose tests are under `app/src/androidTest`.

## Build and test

Run commands from `apps/android/`. The recorded TV branch gate was:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug :app:connectedDebugAndroidTest
```

`connectedDebugAndroidTest` requires a running compatible emulator or device. A unit-test, lint, and APK build without a connected device is:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug
```

The CI build also assembles the instrumentation APK, release APK, and release bundle:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease :app:bundleRelease --console=plain
```

When release signing variables are absent, the release APK and AAB from these tasks are unsigned. The release build is minified and resource-shrunk, so a successful build is not evidence of a signed distribution artifact.

### Physical Watch Together Tests

From the repository root, list the devices with `adb devices -l` and pass both serials explicitly. Use `--check` to verify reachability, device type, and the installed build on each device without opening Watchtower.

~~~sh
just test physical --check --tv "$tv_serial" --phone "$phone_serial"
~~~

To run the suite, use idle devices signed in as the host and guest. Choose a test title both profiles can play, then supply its Plex rating key and server machine identifier. The defaults expect **Team Thor**, **jayroglyph**, **Guest**, the TV debug app, and the phone release app. The command's help lists overrides.

~~~sh
just test physical --tv "$tv_serial" --phone "$phone_serial" \
  --rating-key "$rating_key" --server-id "$server_id"
~~~

The suite checks the live chat drawer, guest departure and rejoin, one-press start, host-only playback controls, and room options after returning from playback. It uses a private test room and closes it afterward. A missing, offline, unauthorized, or unreachable device makes the run fail before either app opens.

## Run against a local Watchtower server

The debug build sets a debug-only `ALLOW_CLEARTEXT` flag, the address validator accepts `http://`, and the debug source set overrides `res/xml/network_security_config.xml` (`app/src/debug/res/xml/`) to permit cleartext, so a debug build can reach a LAN or emulator development server such as `http://10.0.2.2:9031`. Release builds use `app/src/main/res/xml/network_security_config.xml`: HTTPS only, system certificate authorities only, no user-added CAs and no cleartext.

From `apps/web/`, the local harness can provide an isolated server and fake PMS:

```sh
bun scripts/tv-e2e/generate-media.ts
bun scripts/tv-e2e/fake-pms.ts 32499
bun scripts/tv-e2e/seed.ts > ./tmp/tv-e2e/token.txt
just build
NODE_ENV=production DATA_PATH=./tmp/tv-e2e/data PORT=9031 SECURE_COOKIES=false node --import ./scripts/tv-e2e/fixture-fetch.mjs --import tsx server.ts
```

For browser-approved fixture pairing, follow the [emulator harness steps](../web/scripts/tv-e2e/README.md#emulator-pairing-and-playback), which use ADB port forwarding and a synthetic browser identity.

To connect to your local server, choose **Use Another Watchtower**, enter the server address, and choose **Continue**. On a standard Android emulator, use `http://10.0.2.2:9031` in the debug app. The address must be a reachable origin without a path, query, or fragment. Release builds require a certificate trusted by the TV.

To have a build check your server automatically on first launch, set `WATCHTOWER_TV_SERVER_URL` or the Gradle property `watchtower.tv.serverUrl` to its Watchtower origin at build time. `just deploy shield debug` defaults to `https://watchtower.zip`. Set `WATCHTOWER_TV_SERVER_URL` to a different origin or an empty value to override that default.

TV and phone setup probe compatible DNS-SD advertisements on the local network. A configured build-time URL and manual entry are also available. Release apps discover HTTPS endpoints trusted by Android. Debug apps can also discover HTTP endpoints such as `http://watchtower.local`. To test discovery, publish a DNS-SD service of type `_watchtower._tcp` on the TV's local network. Set the `url` TXT record to the Watchtower HTTPS origin reachable from both the TV and the phone. Publish from the LAN host when Watchtower runs in a bridged container. For example, on macOS with Bonjour or Linux with Avahi:

```sh
dns-sd -R "Living Room Watchtower" _watchtower._tcp local 443 url=https://watchtower.example.com
avahi-publish-service "Living Room Watchtower" _watchtower._tcp 443 url=https://watchtower.example.com
```

Run the command for your platform. The service is advertised while the command is running. For a local debug server, you can omit the TXT record and advertise the LAN HTTP port. Plex Relay carries Plex Media Server traffic. A remote TV still needs a reachable Watchtower HTTPS origin.

The app validates `/api/v1/instance` before pairing. It checks the API version, the server's minimum client version when present, setup state, and whether pairing is enabled. Pairing then works as follows:

1. The TV creates a device-authorization request and displays an eight-character code, a verification URL, and a QR code.
2. The user opens the verification URL in a browser, signs in through the normal Watchtower/Plex flow, confirms the named TV, and approves the request.
3. The TV polls at the server-provided interval, backs off after `429`, and handles approval, denial, expiry, and network retry states.
4. On approval, the TV stores the opaque Watchtower device session encrypted with AES-GCM using an Android Keystore key in `noBackupFilesDir`. It restores a remembered session on restart and clears it on sign-out, revocation, expiry, server change, or credential/key failure.

The pairing code is not a credential. The QR value is the verification URL; the polling secret is kept by the TV and is not put in the QR code. Profile switching, when enabled by the server, sends the PIN to the server for upstream verification rather than checking it locally.

## Local TV E2E harness

The scripts under [`apps/web/scripts/tv-e2e`](../web/scripts/tv-e2e/) use isolated synthetic data under `apps/web/tmp/tv-e2e`. The release scripts are under [`scripts/release`](scripts/release/). Use the supplied fake PMS and synthetic credentials, and keep the harness data separate from real server data.

- `generate-media.ts` creates testsrc2 H.264/AAC MP4 media, two 30-second MP4 parts, a subtitled MKV with SRT, and HLS files.
- `fake-pms.ts` serves the synthetic catalog and media on port `32499`, including Range responses, HLS, subtitle, library, collection, playlist, search, and mutation fixtures.
- `seed.ts` creates the isolated Watchtower data and emits a harness bearer token. Keep its `DATA_PATH` separate from any real server data.
- `smoke.ts` exercises instance, identity, home, libraries, details, seasons, search, collections, playlists, direct Range playback, multipart resume, subtitle sidecar, HLS resources, timeline, watched, rating, stop, and the fake-PMS call audit.
- `scripts/release/package-artifacts.sh` produces the debug APK, unsigned release APK and AAB, R8 mapping, checksums, and a clearly labeled QA copy signed with the local Android debug key.
- `scripts/release/signing-compat.sh` checks same-key upgrade, downgrade, different-key update, and unsigned-install behavior on one emulator.
- `scripts/release/audit-16kb.sh <apk>` checks APK zip alignment and ELF `LOAD` segment alignment for packaged native libraries.
- `scripts/release/release-smoke.sh <apk>` installs and launches a QA APK on each connected emulator and checks for an app process and fatal crash entries.

## Versioning

Local builds default to `versionCode = 1` and use the release version from the root `package.json` as `versionName`. Debug builds append `-debug`. Override the base version with Gradle properties or environment variables:

```sh
./gradlew :app:assembleRelease -Pwatchtower.tv.versionCode=2 -Pwatchtower.tv.versionName=0.2.0
WATCHTOWER_TV_VERSION_CODE=2 WATCHTOWER_TV_VERSION_NAME=0.2.0 ./gradlew :app:assembleRelease
```

Gradle properties take precedence over their environment-variable counterparts. The version code must be a positive integer no greater than `2100000000`. The application ID is `io.github.jovalle.watchtower.tv`; debug uses the suffix `io.github.jovalle.watchtower.tv.debug` and `-debug` in the version name.

## Release signing variables

Release signing is configured only from the environment:

```text
WATCHTOWER_TV_KEYSTORE
WATCHTOWER_TV_KEYSTORE_PASSWORD
WATCHTOWER_TV_KEY_ALIAS
WATCHTOWER_TV_KEY_PASSWORD
```

When `WATCHTOWER_TV_KEYSTORE` is absent, the build does not create the `release` signing configuration and the release APK/AAB are unsigned. When it is present, the build reads the other three variables and assigns the resulting release configuration to the minified release build. Do not commit these values, the keystore, or production credentials. The local packaging script's `release-QA-DEBUG-KEY-SIGNED.apk` is signed with the Android debug key and is for emulator smoke checks only.

## Sideloading and upgrades

### Google TV emulator

From the repository root, run `just emulate`. The command boots or reuses
`watchtower-agent-36`, waits for Android, builds and installs the debug APK from
the current checkout, then opens Watchtower. It chooses **Not now** if the
English Google TV Device Lock setup prompt appears. It enables the AVD's hardware
keyboard, restarting the selected emulator once if needed. Click the emulator
display, then use the arrow keys and Enter. Install Python 3 and Android Emulator
in the SDK, and create a Google TV AVD first if needed. Set `WATCHTOWER_TV_AVD` to
use a different installed Google TV AVD. The debug build defaults to discovering
`https://watchtower.zip`. Set `WATCHTOWER_TV_SERVER_URL` to use a different origin.

### Update from the TV

In the release app, go to **Settings → About → Check for Updates**. Watchtower checks the latest stable GitHub release for a newer signed TV APK. Select **Install Update** when offered. On first use, allow Watchtower to install unknown apps in Android settings, then return and select the update again. Watchtower verifies the download and opens Android’s installer. Confirm the in-place update with the remote.

The installed release must already include the updater. Older builds need one installation of a signed release that includes it.

### NVIDIA Shield

With the Shield authorized in ADB, run these commands from the repository root.

| Command | Build to install |
| --- | --- |
| `just deploy shield` | A fresh debug APK from the current checkout (`dev` and `debug` are aliases) |
| `just deploy shield release` | The latest published, signed Watchtower APK |
| `just deploy shield release <tag>` | A particular GitHub release with `watchtower-tv.apk` and `watchtower-tv.apk.sha256` assets. `beta <tag>` also works for prereleases. |
| `just deploy shield apk "path/to/build.apk"` | An existing APK, including a downloaded beta or CI artifact |

The recipe reuses installed tools when available. On macOS and Linux x86-64 it downloads missing JDK 21 and Android SDK components into `tmp/android/tools`. The Android SDK may prompt for license acceptance on the first run. Published builds use the GitHub CLI and verify the APK against its published checksum. Deploying a published build does not run Gradle or require access to the signing key.

The recipe selects the connected NVIDIA Shield, counting a Shield listed by both IP address and mDNS name once, and verifies the APK by SHA-256. If the exact APK is already installed, it skips the reinstall. After an install or update, it clears the active TV launcher's cache (without touching launcher settings/data) and restarts the launcher so updated app card banners and labels appear immediately. Set `WATCHTOWER_SHIELD_SERIAL` to an ADB serial to select a specific Shield. An address with a port also lets the recipe reconnect.

Add `--launch` immediately after `shield` to open the selected app. The debug app installs alongside the release. `just deploy shield debug` explicitly signs with `$HOME/.android/debug.keystore`. Set `WATCHTOWER_TV_DEBUG_KEYSTORE` to reuse a different keystore with the standard Android debug alias and passwords. Use the same keystore across checkouts and machines that deploy to the same Shield. Keep a protected backup outside the repository.

### Sony and SHIELD Remote Shortcuts

Use [the remote Ansible playbook](ansible/remote.yaml) to configure the Sony BRAVIA and NVIDIA SHIELD together. It installs the production Watchtower and Sony Startup APKs in place, enables Watchtower's accessibility service on the SHIELD, installs the Sony capture and volume helper, and verifies that the Sony companion can start it. It then removes tvQuickActions for the active Android user. The playbook preserves other accessibility services and the existing Sony startup pairing.

Run provisioning from an authorized controller with Ansible Core 2.16 or later, ADB, JDK 21, and Android SDK API 36 with Build Tools 36.0.0. Have Plex installed on the SHIELD, keep the Sony awake with its `SONY TV VRC 001` remote paired, and use a SHIELD address reachable from the Sony on TCP port `35141`. Select the two already-authorized ADB transports and the SHIELD LAN address using `SONY_ADB_SERIAL`, `SHIELD_ADB_SERIAL`, and `SHIELD_LAN_ADDRESS`.

The playbook defaults to local signed release build paths. To use published artifacts, take `watchtower-tv.apk` and `watchtower-remote-startup.apk` from the release matching the checkout and set their local paths with `remote_shield_apk` and `remote_sony_apk`. The playbook checks the APK package names, signatures, and installed file hashes.

```bash
just configure remote --syntax-check
just configure remote --check
just configure remote
```

On first setup, the playbook prompts for the port and six-digit code from the Sony's **Developer Options → Wireless Debugging → Pair Device with Pairing Code** dialog. Leave the dialog open while entering the values in the hidden terminal prompt. Later runs reuse that local pairing. Once provisioning succeeds, disconnect the controller and forget its debugging authorization on the devices if desired. Keep the separate Watchtower pairing on the Sony.

After reboot, Android restores the SHIELD accessibility service and the Sony companion starts capture over its authenticated connection to the Sony's own ADB daemon. The devices use a direct, mutually authenticated connection. The Sony and NVIDIA Netflix buttons open Watchtower on the SHIELD, and Sony BRAVIA CORE opens Plex there. A Sony shortcut also selects the SHIELD HDMI input when needed. The volume fix delivers a single step for a tap and repeated steps while the Sony volume button is held.

For manual diagnostics from an authorized controller, use the helper commands below.

```bash
python3 apps/android/remote/manage.py start "$SONY_ADB_SERIAL" "$SHIELD_ADB_SERIAL"
python3 apps/android/remote/manage.py status "$SONY_ADB_SERIAL" "$SHIELD_ADB_SERIAL"
python3 apps/android/remote/manage.py stop "$SONY_ADB_SERIAL" "$SHIELD_ADB_SERIAL"
just test remote
```

To roll back the Sony mappings, select **Disable Automatic Startup** in the companion and stop the helpers. Stopping the Sony worker releases its exclusive input capture. To roll back the NVIDIA mapping, turn off **Remote Shortcuts** in Android Accessibility settings.

Android requires the original signing key to update an existing debug app in place. Replacing a debug install without its original key requires uninstalling it first, which clears that debug install's pairing and settings. The release app stores its pairing separately.

### Android Phones

Turn on USB debugging, or pair Wireless debugging once with `adb pair`, then run `just deploy phone` from the repository root. It accepts the same `dev`, `release [<tag>]`, `beta <tag>`, and `apk <path>` choices and `--launch` flag as the Shield recipe, and installs the same APK.

The recipe waits up to two minutes for a phone. While it waits it reports a phone that needs its USB debugging prompt approved or that has gone offline, and it reconnects phones paired for Wireless debugging. It skips TVs and emulators and stops if more than one phone is ready. Set `WATCHTOWER_PHONE_SERIAL` to choose a device (an address with a port is reconnected while waiting) and `WATCHTOWER_PHONE_WAIT` to change the wait in seconds. Phones need Android 9 (API 28) or newer.

### Other Android Devices

Install an APK, not an AAB, with `adb`:

```sh
adb devices
adb -s "$ANDROID_SERIAL" install -r <apk>
```

The debug APK has the `.debug` application ID and can coexist with the release application ID. A release APK must be signed before it can be installed. For an update, keep the application ID and signing certificate the same and increase `versionCode`. `scripts/release/signing-compat.sh` checks these rules on an emulator. On API 36 it observed:

- a fresh version 1 install with key A: `Success`;
- version 2 over version 1 with the same key A: `Success`;
- version 1 over version 2 with key A: `INSTALL_FAILED_VERSION_DOWNGRADE`;
- version 2 with key B over the installed key A: `INSTALL_FAILED_UPDATE_INCOMPATIBLE`;
- an unsigned version 2 over the installed signed package: install failure.

An uninstall can remove the installed app and its local data, but it is not a certificate migration. Plan cross-channel signing before distributing the same application ID through sideload and Google Play.
