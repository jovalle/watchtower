#!/usr/bin/env bash
# Shared APK selection and verified installation for the device deploy scripts.
# Callers define fail(), set $repo, and run prepare_android_tools first so $aapt and adb exist.
# shellcheck disable=SC2154

# Sets $apk and $package for the requested mode: debug, release [<tag>], apk <path>, or beta <tag>.
select_apk() {
    local mode=$1 checksum='' expected debug_keystore
    shift
    case $mode in
        apk)
            apk=$1
            [[ $apk == /* ]] || apk="$PWD/$apk"
            ;;
        release|beta)
            command -v gh >/dev/null || fail 'Install the GitHub CLI to download a Watchtower release.'
            apk_download=$(mktemp -d "${TMPDIR:-/tmp}/watchtower-apk.XXXXXX")
            trap 'rm -rf -- "$apk_download"' EXIT
            gh release download --repo jovalle/watchtower --dir "$apk_download" \
                --pattern watchtower-tv.apk --pattern watchtower-tv.apk.sha256 -- "$@"
            apk="$apk_download/watchtower-tv.apk"
            checksum="$apk.sha256"
            [[ -f $checksum ]] || fail 'The release is missing its APK checksum.'
            ;;
        debug)
            debug_keystore=${WATCHTOWER_TV_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}
            [[ $debug_keystore == /* ]] || debug_keystore="$PWD/$debug_keystore"
            [[ -f $debug_keystore && -r $debug_keystore ]] || fail "Cannot read the debug keystore at $debug_keystore. Point WATCHTOWER_TV_DEBUG_KEYSTORE to your existing Android debug keystore."
            (cd "$repo/apps/android" && WATCHTOWER_TV_SERVER_URL="${WATCHTOWER_TV_SERVER_URL-https://watchtower.zip}" \
                ./gradlew :app:assembleDebug "-Pwatchtower.tv.debugKeystore=$debug_keystore" --console=plain)
            apk="$repo/apps/android/app/build/outputs/apk/debug/app-debug.apk"
            ;;
    esac

    [[ -f $apk && -r $apk ]] || fail "Cannot read APK: $apk"
    apk_digest=$(shasum -a 256 "$apk" | awk '{print $1}')
    if [[ -n $checksum ]]; then
        expected=$(awk 'NR == 1 {print tolower($1)}' "$checksum")
        [[ $apk_digest == "$expected" ]] || fail 'The release APK does not match its published checksum.'
    fi
    package=$("$aapt" dump packagename "$apk")
    case $package in
        io.github.jovalle.watchtower.tv|io.github.jovalle.watchtower.tv.debug|io.github.jovalle.watchtower.tv.beta) ;;
        *) fail "Unexpected APK package: $package" ;;
    esac
}

installed_sha256() {
    local serial=$1 installed
    installed=$(adb -s "$serial" shell pm path "$package" | tr -d '\r' | sed -n 's/^package:\(.*\/base\.apk\)$/\1/p') || return 1
    [[ -n $installed ]] || return 1
    adb -s "$serial" shell sha256sum "$installed" | awk '{print $1}'
}

# Installs $apk on <serial> unless the same build is already there. Returns 0 after a new install, 1 when unchanged.
install_apk() {
    local serial=$1 label=$2 target=$3 installed_digest result
    if installed_digest=$(installed_sha256 "$serial") && [[ $installed_digest == "$apk_digest" ]]; then
        printf 'Already installed and verified %s (%s)\n' "$package" "$apk_digest"
        return 1
    fi
    printf 'Installing %s on the %s (%s)\n' "$package" "$label" "$serial"
    if result=$(adb -s "$serial" install -r "$apk" 2>&1); then
        printf '%s\n' "$result"
    else
        printf '%s\n' "$result" >&2
        if [[ $result == *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]]; then
            if [[ $package == *.debug ]]; then
                fail "Use the original debug keystore to update this debug install and keep its data. Run just deploy $target release to use the separately signed release."
            fi
            fail 'Update with an APK signed with the same key to preserve the installed app data.'
        fi
        exit 1
    fi
    installed_digest=$(installed_sha256 "$serial") || fail "Could not verify the installed APK for $package."
    [[ $installed_digest == "$apk_digest" ]] || fail 'The installed APK does not match the selected file.'
    printf 'Verified %s (%s)\n' "$package" "$apk_digest"
}

# Opens $package through its launcher activity in <category>.
launch_apk() {
    local serial=$1 category=$2 launcher result
    launcher=$(adb -s "$serial" shell cmd package resolve-activity --brief \
        -a android.intent.action.MAIN -c "$category" -p "$package" | tr -d '\r' | tail -n 1)
    [[ $launcher == "$package/"?* ]] || fail "The APK was installed, but Android did not report a launcher activity for $package."
    result=$(adb -s "$serial" shell am start -W -a android.intent.action.MAIN -c "$category" -n "$launcher")
    printf '%s\n' "$result"
    grep -q '^Status: ok' <<< "$result" || fail 'The APK was installed, but Android did not confirm that it opened.'
}
