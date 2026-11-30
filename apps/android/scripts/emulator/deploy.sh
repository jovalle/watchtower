#!/usr/bin/env bash
set -euo pipefail

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

[[ $# == 0 ]] || fail 'Usage: just emulate'

repo=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../../../.." && pwd)
command -v python3 >/dev/null || fail 'Install Python 3 to run just emulate.'
# shellcheck source=apps/android/scripts/toolchain.sh
source "$repo/apps/android/scripts/toolchain.sh"
# shellcheck source=apps/android/scripts/launcher.sh
source "$repo/apps/android/scripts/launcher.sh"
prepare_android_tools debug "$repo"

avd=${WATCHTOWER_TV_AVD:-watchtower-agent-36}
emulator="$ANDROID_HOME/emulator/emulator"
adb="$ANDROID_HOME/platform-tools/adb"
[[ -x $emulator ]] || fail "Install Android Emulator in the SDK at $ANDROID_HOME."
avds=$("$emulator" -list-avds)
grep -Fxq -- "$avd" <<< "$avds" || fail "Google TV AVD '$avd' is missing. Create it or set WATCHTOWER_TV_AVD to an installed Google TV AVD."

avd_directory() {
    local directory path
    for directory in "${ANDROID_AVD_HOME:-}" "${ANDROID_EMULATOR_HOME:-${ANDROID_USER_HOME:-$HOME/.android}}/avd" \
        "${ANDROID_USER_HOME:-$HOME/.android}/avd" "$HOME/.android/avd"; do
        [[ -n $directory && -r $directory/$avd.ini ]] || continue
        path=$(sed -n 's/^path=//p' "$directory/$avd.ini")
        [[ -n $path && -f $path/config.ini ]] || path="$directory/$avd.avd"
        [[ -f $path/config.ini ]] || return 1
        printf '%s\n' "$path"
        return
    done
    return 1
}

profile=$(avd_directory) || fail "Could not find config.ini for Google TV AVD '$avd'."
keyboard_changed=false
if ! grep -Eq '^hw\.keyboard[[:space:]]*=[[:space:]]*(yes|true)[[:space:]]*$' "$profile/config.ini"; then
    printf 'Enabling hardware keyboard input for %s\n' "$avd"
    updated=$(mktemp "$profile/config.XXXXXX")
    if ! awk '
        /^hw\.keyboard[[:space:]]*=/ { print "hw.keyboard=yes"; found = 1; next }
        { print }
        END { if (!found) print "hw.keyboard=yes" }
    ' "$profile/config.ini" >"$updated" || ! mv -f -- "$updated" "$profile/config.ini"; then
        rm -f -- "$updated"
        fail "Could not enable keyboard input in $profile/config.ini."
    fi
    keyboard_changed=true
fi

find_emulator() {
    local devices serial name
    devices=$("$adb" devices) || return
    while read -r serial _; do
        [[ $serial =~ ^emulator-[0-9]+$ ]] || continue
        name=$("$adb" -s "$serial" emu avd name 2>/dev/null | tr -d '\r') || continue
        if [[ ${name%%$'\n'*} == "$avd" ]]; then
            printf '%s\n' "$serial"
            return
        fi
    done <<< "$devices"
}

serial=$(find_emulator)
if [[ -n $serial && -r $profile/hardware-qemu.ini ]] &&
    grep -Eq '^hw\.keyboard[[:space:]]*=[[:space:]]*(no|false)[[:space:]]*$' "$profile/hardware-qemu.ini"; then
    printf 'Restarting %s to apply the hardware keyboard setting\n' "$avd"
    "$adb" -s "$serial" emu kill
    deadline=$((SECONDS + 30))
    while [[ -n $(find_emulator) ]]; do
        (( SECONDS < deadline )) || fail "Emulator '$avd' did not shut down within 30 seconds."
        sleep 1
    done
    serial=''
    keyboard_changed=true
fi

if [[ -z $serial ]]; then
    mkdir -p "$repo/tmp/emulator"
    log=$(mktemp "$repo/tmp/emulator/boot.XXXXXX")
    printf 'Starting %s. Emulator log: %s\n' "$avd" "$log"
    set -- -avd "$avd"
    if $keyboard_changed; then set -- "$@" -no-snapshot-load; fi
    nohup "$emulator" "$@" >"$log" 2>&1 </dev/null &
    emulator_pid=$!
fi

deadline=$((SECONDS + 180))
while :; do
    if [[ -n $serial ]] && [[ $("$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then
        break
    fi
    if [[ -z $serial && -n ${emulator_pid:-} ]] && ! kill -0 "$emulator_pid" 2>/dev/null; then
        fail "Emulator '$avd' exited during startup. See $log."
    fi
    (( SECONDS < deadline )) || fail "Emulator '$avd' did not finish booting within 180 seconds.${log:+ See $log.}"
    sleep 2
    serial=$(find_emulator)
done

focused_window() {
    "$adb" -s "$serial" shell 'dumpsys window | grep mCurrentFocus='
}

dismiss_device_lock_prompt() {
    local window target x y
    window=$(focused_window) || return 1
    [[ $window == *' com.google.android.apps.tv.launcherx/'* ]] || return 1
    # Expand the dump path in Android's shell.
    # shellcheck disable=SC2016
    target=$("$adb" -s "$serial" shell '
        dump=$(mktemp /data/local/tmp/watchtower.XXXXXX) || exit 1
        trap "rm -f -- \"$dump\"" EXIT
        uiautomator dump "$dump" >/dev/null && cat "$dump"
    ' | python3 "$repo/apps/android/scripts/emulator/prompt.py") || return 1
    [[ -n $target && $(focused_window) == "$window" ]] || return 1
    read -r x y <<< "$target"
    printf 'Choosing Not now on the Google TV Device Lock setup\n'
    "$adb" -s "$serial" shell input tap "$x" "$y"
}

activity=io.github.jovalle.watchtower.tv.debug/io.github.jovalle.watchtower.tv.MainActivity
launch_watchtower() {
    "$adb" -s "$serial" shell am start -n "$activity"
}

wait_for_watchtower() {
    local deadline=$((SECONDS + 30))
    while (( SECONDS < deadline )); do
        if [[ $(focused_window) == *" $activity}"* ]]; then
            return 0
        fi
        sleep 1
    done
    return 1
}

printf 'Building Watchtower for %s (%s)\n' "$avd" "$serial"
(cd "$repo/apps/android" && WATCHTOWER_TV_SERVER_URL="${WATCHTOWER_TV_SERVER_URL-https://watchtower.zip}" \
    ./gradlew :app:assembleDebug --console=plain)
"$adb" -s "$serial" install -r "$repo/apps/android/app/build/outputs/apk/debug/app-debug.apk"
refresh_launcher_cache "$adb" "$serial"
dismiss_device_lock_prompt || true
launch_watchtower || fail 'Watchtower was installed, but Android did not confirm that it opened.'
if ! wait_for_watchtower &&
    ! { dismiss_device_lock_prompt && launch_watchtower && wait_for_watchtower; }; then
    fail "Watchtower was installed but did not get focus. Current window: $(focused_window)"
fi
