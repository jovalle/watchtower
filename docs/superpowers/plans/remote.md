# SHIELD Remote Shortcuts Implementation Plan

## Requirements

| Remote | Physical Button | App to Open on the SHIELD |
| --- | --- | --- |
| NVIDIA SHIELD Remote | Netflix | Watchtower |
| Sony BRAVIA remote | Netflix | Watchtower |
| Sony BRAVIA remote | BRAVIA CORE | Plex |

Each press should open or foreground the destination once, with the same behavior from the launcher, another app, and active playback while the SHIELD is awake. Suppress the original launch and its store fallback. Preserve tap, hold, and release behavior for volume through the TV and receiver. The owner can opt in and turn the remaps off through Android Accessibility settings. ADB compatibility mode also requires explicit debugging authorization.

## Design

The SHIELD-side design uses a Kotlin `AccessibilityService` in Watchtower’s existing Android TV APK for filterable SHIELD inputs. Watchtower already has a `LEANBACK_LAUNCHER` entry point and a `singleTask` `MainActivity`. Use that activity for Watchtower and the Android TV launcher intent for Plex. The Sony route requires interception on the TV and a trigger that reaches the SHIELD. Keep launch decisions independent of the Watchtower server, account, and Plex session. [Android key filtering](https://developer.android.com/reference/android/accessibilityservice/AccessibilityServiceInfo#FLAG_REQUEST_FILTER_KEY_EVENTS) · [Leanback launch intent](https://developer.android.com/reference/android/content/pm/PackageManager#getLeanbackLaunchIntentForPackage(java.lang.String)) · [Watchtower manifest](../../../apps/android/app/src/main/AndroidManifest.xml#L47)

Test event delivery and suppression separately at the device that receives the input. Sony documents basic HDMI-CEC controls, and tvQuickActions documents cases where identifying a raw key still leaves its original action running. [Sony BRAVIA Sync guide](https://www.sony.com/electronics/support/articles/00161073) · [tvQuickActions raw key guide](https://tvdevinfo.com/tvquickactions/howto/getevent/)

## Task 1 — Prove Both Buttons on the Actual Setup

- [x] **Connect both devices and confirm the launch targets.** The NVIDIA SHIELD runs Android 11, and the Sony BRAVIA 4K AE1 runs Android 14. Plex (`com.plexapp.android`) and the signed Watchtower app both resolve to Leanback activities on the SHIELD. The Sony had `tvQuickActions 3.8.0-free` installed with its accessibility service enabled. [Plex client listing](https://play.google.com/store/apps/details?id=com.plexapp.android)
- [x] **Capture and consume the NVIDIA shortcut.** The NVIDIA SHIELD Remote (vendor `0x0955`, product `0x7217`) delivered `KEYCODE_BUTTON_12` (`199`), Linux scan code `393`, and source `0x301`. With Netflix absent, a passed-through press opened its Google Play listing. With the disposable probe consuming both edges, the next physical press opened Watchtower and did not trigger Google Play in the observed launch window.
- [x] **Trace both Sony shortcuts while the SHIELD input is selected.** The Sony Bluetooth remote (`SONY TV VRC 001`, vendor `0x054c`, product `0x0eae`) emitted both keys on the Sony. The SHIELD probe registered neither as a filterable key event. The SHIELD observed the TV taking over as the HDMI active source. The Sony Play Protect verifier rejected installation of the disposable Sony probe, so independent source suppression on the Sony remains unverified.

### Decision After the Spike

| Sony Remote Button | Sony HID Usage / Linux Key | Observed Outcome |
| --- | --- | --- |
| Netflix | `0x000c0547` / `0x0247` | tvQuickActions foregrounded Plex on the Sony TV. A timed physical press corrected the earlier code attribution. |
| BRAVIA CORE | `0x000c04f0` / `0x01f0` | Sony firmware launched `com.sonypicturescore` on the Sony TV. |

| Observation | Decision |
| --- | --- |
| NVIDIA Netflix can be consumed and launch Watchtower on the SHIELD | Hardware gate passed for this binding. |
| Both Sony shortcuts reach the Sony TV | Capture them on the Sony and send the two fixed app actions to the SHIELD. The physical spike verified this using the paired ADB sessions through a temporary Mac relay. Retain tvQuickActions through the production cutover. |

### Sony-Side Follow-Up

- [x] **Verify exclusive capture on the Sony.** The authorized ADB shell helper acquired `EVIOCGRAB` on the Sony Bluetooth remote’s evdev node and released it automatically when the bounded session ended. This route uses the existing debugging authorization and required no APK installation. [Linux evdev grab behavior](https://www.freedesktop.org/software/libevdev/doc/1.13.1/group__init.html)
- [x] **Verify the cross-device launch path with test input.** The helper on the Sony sent the two fixed app actions. The Mac relayed them over the existing authorized SHIELD ADB connection. Watchtower and Plex came to the foreground on the SHIELD in that order, while the Sony kept its HDMI input activity in front. This control verifies routing and destinations.
- [x] **Verify physical BRAVIA CORE suppression and launch together.** The timed press matched `0x000c04f0` / `0x01f0`, opened Plex from the SHIELD Home screen, and left the Sony on its HDMI input without starting `com.sonypicturescore`.
- [x] **Verify physical Netflix suppression and launch together.** The first timed press produced `0x000c0547` / `0x0247` and the grab suppressed the Sony action. With the corrected binding, a second physical press opened Watchtower on the SHIELD while the Sony kept its HDMI input activity and started neither Plex nor Netflix. The remote owner confirmed the launch.

## ADB Fast Mode and Volume Fix

The developer-published tvQuickActions Pro 3.8.0 build 427 starts an Android `app_process` helper through ADB. The independent configuration detaches it from the app process. The helper keeps an input event path available for repeated use. In the `Independent + Volume Fix` path, the raw reader maps Linux volume codes `114` and `115` to Android volume keys `25` and `24`. The replay path takes press and release edges, schedules a hold after 500 ms with a 50 ms repeat interval, and cancels pending repeats at release. This is static evidence from `V3.Q.o`, `Server.main`, `P3.m0`, and `K1.o` in the developer APK, separate from the Free build on the Sony. [Developer APK and changelog](https://tvdevinfo.com/tvquickactions/changelog/#v380) · [ADB speed-up modes](https://tvdevinfo.com/tvquickactions/settings/adb/#adb-speed-up-modes)

An independent dry-run helper executed on both devices through authorized ADB. The same process handled both requests, generating a Volume Up tap and a Volume Down hold with repeats at 500, 550, 600, and 650 ms, followed by release. The physical Sony Volume Down hold also produced one raw down/up pair and repeated HDMI-CEC Volume Down commands with the existing configuration.

The Sony-side live-injection control replayed a Volume Down tap and hold through Android’s input service. The Denon reported `MV47` → `MV465` for the tap and `MV44` after the hold. A second control replayed Down then Up, and the Denon returned from `MV465` to `MV47` after the direction reversal.

The physical Volume Down test then passed with the Sony remote grabbed and replay enabled. The tap took the Denon from `MV40` to `MV395`, one 0.5 dB step. The hold produced repeated steps to `MV34`, and the recorded physical release stopped new replay events. The receiver was restored to `MV40`. A physical Volume Up hold and the TV-speaker path remain unverified.

- [ ] **Replicate the fast path after the device gate.** Reuse one explicitly authorized ADB helper for input work. Keep its command set limited to the specified launch actions and volume handling. Track connection and worker lifetime. Release any input capture on disconnect or shutdown and prevent duplicate workers after reconnect.
- [ ] **Integrate the volume fix with source interception.** Replay volume only where the capture path suppresses its native delivery. Preserve the original duration, deduplicate repeat scheduling, cancel on release or disconnect, and prevent replayed events from entering the raw capture path again. Verify Volume Up and Down tap, hold, release, and quick direction reversal with both the receiver and the TV speaker path. Compare the native HDMI-CEC volume steps before and after enabling the feature.

## Task 2 — Implement the SHIELD Service

Use `apps/android/app/src/main/AndroidManifest.xml`, new `res/xml/remote.xml` and `res/values/remote.xml` under the same source set, and new Kotlin files `remote/service.kt` and `remote/keys.kt` under `io.github.jovalle.watchtower.tv`. Preserve the existing Android API 28 minimum and SDK settings. The direct Android key bindings in this task apply to the shortcuts that the SHIELD actually receives.

- [ ] **Pin the press behavior in `KeysTest` in `src/test/java/io/github/jovalle/watchtower/tv/remote/tests.kt`.** Cover the verified NVIDIA key signature, identical Android key codes from other inputs where distinguishable, ordinary remote controls, initial down, held repeats, canceled and orphaned releases, two deliberate taps, and a missing destination. Assert one launch attempt per deliberate press and a consistent consume or pass-through decision through its release.
- [ ] **Add `RemoteShortcutService` with the verified NVIDIA binding.** Protect the system-bound service with `android.permission.BIND_ACCESSIBILITY_SERVICE` and declare `canRequestFilterKeyEvents` in its metadata. Request key filtering on the verified NVIDIA TV profile. Give the service no window-content or gesture capability. Match only the verified input. Track down/up pairing with the per-press device identity, clear state on teardown, and keep the key callback free of network work and release logging. [Android accessibility service lifecycle and key callbacks](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#onKeyEvent(android.view.KeyEvent))
- [ ] **Launch through the app’s ordinary TV entry points.** For Watchtower, use an explicit `ACTION_MAIN` intent for the installed build’s `MainActivity` with `FLAG_ACTIVITY_NEW_TASK`. For Plex, declare a targeted package visibility query and use `getLeanbackLaunchIntentForPackage("com.plexapp.android")` with `FLAG_ACTIVITY_NEW_TASK`. If Plex is absent, disabled or its launch request fails synchronously, pass the initial event and the rest of that press through. Check the real foreground activity in hardware tests, since submitting an activity request alone cannot establish that it opened. [Android package visibility](https://developer.android.com/training/package-visibility/declaring) · [Android background activity rules](https://developer.android.com/guide/components/activities/secure-bal)
- [ ] **Run the service checks.** From `apps/android`, run `./gradlew :app:testDebugUnitTest --tests '*KeysTest' :app:lintDebug :app:assembleDebug :app:processReleaseMainManifest`. Inspect the merged release manifest for the production service and targeted package query. Confirm it omits the debug probe.

## Task 3 — Add Setup and Rollback

Add a **Remote Shortcuts** row under **Advanced** in `apps/android/app/src/main/java/io/github/jovalle/watchtower/tv/luma/screens/SettingsScreen.kt`. Use the existing TV detection and the same supported-device check as the service.

- [ ] **Add status and the setup action.** Show mappings by remote, the status of the exact installed Watchtower service, and Plex availability. Use **Open Accessibility Settings** to open Android settings via `Settings.ACTION_ACCESSIBILITY_SETTINGS`. Refresh status when the user returns. Explain that Watchtower uses the service to intercept the listed buttons and open apps. Include a short prompt to turn off conflicting tvQuickActions mappings during cutover. Use title case for headings and buttons and sentence case for explanatory text.
- [ ] **Verify setup, visibility and recovery.** Extend `SettingsLayoutTest` for D-pad access to the row, destination labels and status refresh. Check that the phone UI omits the row. Document the direct path through Android Accessibility settings in `apps/android/README.md` so setup is available before signing into Watchtower. To roll back, disable the Watchtower shortcut service there and re-enable the prior tvQuickActions mappings or service. Enable the service for only one of the debug and release builds during a test.

## Task 4 — Verify and Cut Over

- [ ] **Run the Android checks.** From `apps/android`, run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleDebugAndroidTest`. Run `:app:connectedDebugAndroidTest` on a test device for the Settings coverage.
- [ ] **Deploy to the SHIELD and run the physical acceptance checks.** Use `just deploy shield debug` from the repo root. Test all three physical buttons from Home, another app and while a video is playing, with each destination cold and already open. Verify taps, long holds, quick successive taps and the original app suppression. Check Back, Home, D-pad, volume and playback controls. Repeat after sleep/wake, remote reconnection, reboot and an in-place APK update. Check the missing-Plex behavior and confirm the applicable mapping recovers after reinstalling Plex. Repeat the core smoke tests with the signed release that will be used on the SHIELD. [Existing SHIELD deployment workflow](../../../apps/android/README.md#nvidia-shield)
- [ ] **Verify both directions of the cutover.** Confirm all three mappings work with tvQuickActions’ conflicting key handling disabled and Watchtower handling enabled on the required devices. Verify rollback restores the previous mappings. Enable Watchtower handling again once both checks pass.

## Planning Status

The December 3, 2026 physical spike passed for the NVIDIA Netflix button, both Sony shortcuts, and live receiver volume replay. The production build is now installed and the two detached helpers communicate directly over mutual TLS using keys generated on their respective devices. An on-device trigger test opened Watchtower and Plex through the production listener, an unpaired client was rejected, and interrupting the SHIELD listener released the Sony input grab. Sony capture recovered when the listener restarted. With tvQuickActions removed, the production volume code changed the Denon on both taps and holds, stopped repeating after release, and handled a reversal. The receiver was restored to its starting level.

tvQuickActions Free was uninstalled from the Sony with its data retained for rollback. A fresh physical production pass verified all three mappings, Sony suppression, and the live Denon volume tap and hold. The receiver was restored to its original level. [Deployment and rollback](../../../apps/android/README.md#sony-and-shield-remote-shortcuts)

The SHIELD listener now runs inside Watchtower’s enabled accessibility service. Android restores the service following a reboot and user unlock. The Sony startup companion uses a one-time, user-authorized Wireless Debugging pairing to start the capture helper over loopback. It stores the pairing key encrypted on the Sony and runs one fixed startup command. Both devices rebooted with the Mac’s ADB server stopped. The Sony boot log recorded a local ADB start and the helper captured the physical remote. The Sony had returned to its internal input, leaving the SHIELD launches out of view. The Sony helper now selects the SHIELD by its HDMI-CEC device identity after an accepted shortcut. The remote owner confirmed both Sony mappings from the TV’s current input with the Mac ADB server off and the Mac’s ADB key revoked on both devices.

The SHIELD update uses Watchtower's existing release signing identity. A Google Play release containing the service would also need the Accessibility API declaration, prominent disclosure and affirmative consent. [Google Play AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491)
