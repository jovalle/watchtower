#!/usr/bin/env bash
set -euo pipefail

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

usage() {
    printf 'Usage: just deploy shield [--launch] [dev | release [<tag>] | apk <path> | beta <tag>]\n'
}

if [[ ${1:-} == --help ]]; then
    usage
    exit 0
fi
launch=false
if [[ ${1:-} == --launch ]]; then
    launch=true
    shift
fi

mode=${1-dev}
if (( $# > 0 )); then shift; fi
case $mode in
    release) [[ $# == 0 || ( $# == 1 && -n $1 ) ]] || fail "$(usage)" ;;
    dev|debug) mode=debug; [[ $# == 0 ]] || fail "$(usage)" ;;
    apk|beta) [[ $# == 1 && -n $1 ]] || fail "$(usage)" ;;
    *) fail "$(usage)" ;;
esac

repo=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../../../.." && pwd)
# shellcheck source=apps/android/scripts/toolchain.sh
source "$repo/apps/android/scripts/toolchain.sh"
# shellcheck source=apps/android/scripts/launcher.sh
source "$repo/apps/android/scripts/launcher.sh"
# shellcheck source=apps/android/scripts/apk.sh
source "$repo/apps/android/scripts/apk.sh"
prepare_android_tools "$mode" "$repo"

serial=${WATCHTOWER_SHIELD_SERIAL:-}
if [[ -z $serial ]]; then
    devices=$(adb devices -l)
    seen=' '
    # One Shield can be listed twice, by IP address and by mDNS name.
    while read -r candidate; do
        hardware=$(adb -s "$candidate" shell getprop ro.serialno 2>/dev/null | tr -d '\r')
        if [[ -n $hardware ]]; then
            [[ $seen != *" $hardware "* ]] || continue
            seen+="$hardware "
        fi
        [[ -z $serial ]] || fail 'Multiple Shields found. Set WATCHTOWER_SHIELD_SERIAL to the intended ADB serial.'
        serial=$candidate
    done < <(awk '$2 == "device" && /[[:space:]]model:SHIELD_Android_TV([[:space:]]|$)/ {print $1}' <<< "$devices")
    [[ -n $serial ]] || fail 'No connected NVIDIA Shield. Connect it over ADB or set WATCHTOWER_SHIELD_SERIAL to its address and port.'
elif [[ $serial == *:* && $(adb -s "$serial" get-state 2>/dev/null || true) != device ]]; then
    adb connect "$serial"
fi

[[ $(adb -s "$serial" get-state 2>/dev/null || true) == device ]] || fail "ADB device $serial is unavailable. Check the connection and approve debugging on the Shield."
manufacturer=$(adb -s "$serial" shell getprop ro.product.manufacturer | tr -d '\r')
model=$(adb -s "$serial" shell getprop ro.product.model | tr -d '\r')
[[ $manufacturer == NVIDIA && $model == 'SHIELD Android TV' ]] || fail "ADB device $serial is not an NVIDIA Shield."

select_apk "$mode" "$@"
if install_apk "$serial" Shield shield; then
    refresh_launcher_cache adb "$serial"
fi

if $launch; then
    launch_apk "$serial" android.intent.category.LEANBACK_LAUNCHER
fi
