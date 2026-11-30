#!/usr/bin/env bash
set -euo pipefail

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

usage() {
    printf 'Usage: just deploy phone [--launch] [dev | release [<tag>] | apk <path> | beta <tag>]\n'
}

if [[ ${1:-} == --help ]]; then
    usage
    cat <<'EOF'

Waits for an Android phone with USB or wireless debugging, then installs and verifies the APK.
TVs and emulators are skipped unless WATCHTOWER_PHONE_SERIAL selects one.

  WATCHTOWER_PHONE_SERIAL  ADB serial or host:port to use (reconnects while waiting)
  WATCHTOWER_PHONE_WAIT    Seconds to wait for the phone (default 120, 0 checks once)
EOF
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

wait_seconds=${WATCHTOWER_PHONE_WAIT:-120}
[[ $wait_seconds =~ ^[0-9]+$ ]] || fail 'WATCHTOWER_PHONE_WAIT must be a whole number of seconds.'
requested=${WATCHTOWER_PHONE_SERIAL:-}

repo=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../../../.." && pwd)
# shellcheck source=apps/android/scripts/toolchain.sh
source "$repo/apps/android/scripts/toolchain.sh"
# shellcheck source=apps/android/scripts/apk.sh
source "$repo/apps/android/scripts/apk.sh"
prepare_android_tools "$mode" "$repo"

prop() {
    adb -s "$1" shell getprop "$2" 2>/dev/null | tr -d '\r'
}

is_phone() {
    local leanback
    leanback=$(adb -s "$1" shell pm has-feature android.software.leanback 2>/dev/null | tr -d '\r') || return 1
    [[ $leanback == false ]]
}

attempted=' '
# Reconnects wireless debugging: the requested host:port, or phones already paired and advertised over mDNS.
reconnect() {
    local address
    if [[ $requested == *:* ]]; then
        adb connect "$requested" >/dev/null 2>&1 || true
    elif [[ -z $requested ]]; then
        while IFS= read -r address; do
            [[ -n $address && $attempted != *" $address "* ]] || continue
            attempted+="$address "
            adb connect "$address" >/dev/null 2>&1 || true
        done < <(adb mdns services 2>/dev/null | awk -F'\t' '$2 ~ /_adb-tls-connect/ {print $3}')
    fi
}

# Prints the phone's serial, or a status line prefixed with "!" when none is ready yet.
find_phone() {
    local serial state rest hardware seen=' '
    local -a ready=() notes=()
    while read -r serial state rest; do
        [[ -n $serial && $serial != List ]] || continue
        if [[ -n $requested && $serial != "$requested" ]]; then continue; fi
        case $state in
            device) ;;
            unauthorized) notes+=("Unlock $serial and allow USB debugging when Android asks."); continue ;;
            offline) notes+=("$serial is offline. Reconnect the cable or toggle Wireless debugging."); continue ;;
            *) notes+=("$serial reports $state."); continue ;;
        esac
        if [[ -z $requested ]]; then
            [[ $serial != emulator-* ]] || continue
            is_phone "$serial" || continue
        fi
        # One phone can appear twice, by IP address and by mDNS name.
        hardware=$(prop "$serial" ro.serialno)
        if [[ -n $hardware ]]; then
            [[ $seen != *" $hardware "* ]] || continue
            seen+="$hardware "
        fi
        ready+=("$serial")
    done < <(adb devices -l 2>/dev/null)

    if (( ${#ready[@]} > 1 )); then
        fail "Multiple phones are connected (${ready[*]}). Set WATCHTOWER_PHONE_SERIAL to the one to use."
    fi
    if (( ${#ready[@]} == 1 )); then
        printf '%s\n' "${ready[0]}"
    elif (( ${#notes[@]} > 0 )); then
        printf '!%s\n' "${notes[0]}"
    elif [[ -n $requested ]]; then
        printf '!Waiting for %s. Check that debugging is on and the device is reachable.\n' "$requested"
    else
        printf '!Waiting for a phone. Connect it by USB with USB debugging on, or pair Wireless debugging with adb pair.\n'
    fi
}

adb start-server >/dev/null 2>&1 || fail 'Could not start the ADB server.'
deadline=$(( SECONDS + wait_seconds ))
status=''
while :; do
    reconnect
    found=$(find_phone) || exit 1
    if [[ $found != !* ]]; then
        serial=$found
        break
    fi
    if [[ ${found#!} != "$status" ]]; then
        status=${found#!}
        printf '%s\n' "$status" >&2
    fi
    if (( SECONDS >= deadline )); then
        fail "No phone was ready after ${wait_seconds}s. Set WATCHTOWER_PHONE_WAIT to wait longer."
    fi
    sleep 2
done

model=$(prop "$serial" ro.product.model)
sdk=$(prop "$serial" ro.build.version.sdk)
[[ $sdk =~ ^[0-9]+$ ]] || fail "Could not read the Android version of $serial."
(( sdk >= 28 )) || fail "${model:-$serial} runs Android API $sdk. Watchtower needs API 28 or newer."
printf 'Using %s (%s, API %s)\n' "${model:-phone}" "$serial" "$sdk"

select_apk "$mode" "$@"
[[ $(adb -s "$serial" get-state 2>/dev/null || true) == device ]] ||
    fail "$serial disconnected while the APK was prepared. Reconnect it and run the command again."
install_apk "$serial" phone phone || true

if $launch; then
    launch_apk "$serial" android.intent.category.LAUNCHER
fi
