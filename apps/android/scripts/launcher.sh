#!/usr/bin/env bash

resolve_home_launcher() {
    local adb_bin=$1 serial=$2 resolved package
    resolved=$("$adb_bin" -s "$serial" shell cmd package resolve-activity --brief \
        -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null \
        | tr -d '\r' | tail -n 1) || return 1
    [[ $resolved == */?* ]] || return 1
    package=${resolved%%/*}
    [[ -n $package && $package != android ]] || return 1
    printf '%s\n' "$package"
}

refresh_launcher_cache() {
    local adb_bin=$1 serial=$2 launcher_pkg sdk prev_a11y prev_a11y_enabled
    launcher_pkg=$(resolve_home_launcher "$adb_bin" "$serial") || {
        printf 'Skipping TV launcher cache refresh: could not determine default home launcher.\n' >&2
        return 0
    }
    sdk=$("$adb_bin" -s "$serial" shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r') || sdk=''
    printf 'Refreshing TV launcher cache (%s)\n' "$launcher_pkg"

    if [[ $sdk =~ ^[0-9]+$ ]] && (( sdk >= 34 )); then
        "$adb_bin" -s "$serial" shell pm clear --cache-only "$launcher_pkg" >/dev/null 2>&1 || \
            printf 'Warning: could not clear launcher cache for %s.\n' "$launcher_pkg" >&2
    else
        # Android < 14 lacks per-package `pm clear --cache-only` (plain `pm clear` wipes user data).
        # Remove the launcher's external cache and trim internal app caches without touching app data.
        "$adb_bin" -s "$serial" shell rm -rf "/sdcard/Android/data/$launcher_pkg/cache" >/dev/null 2>&1 || true
        "$adb_bin" -s "$serial" shell pm trim-caches 999G internal >/dev/null 2>&1 || \
            printf 'Warning: could not trim internal app caches for %s.\n' "$launcher_pkg" >&2
    fi

    prev_a11y=$("$adb_bin" -s "$serial" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r') || prev_a11y=''
    prev_a11y_enabled=$("$adb_bin" -s "$serial" shell settings get secure accessibility_enabled 2>/dev/null | tr -d '\r') || prev_a11y_enabled=''

    "$adb_bin" -s "$serial" shell am force-stop "$launcher_pkg" >/dev/null 2>&1 || \
        printf 'Warning: could not restart TV launcher (%s).\n' "$launcher_pkg" >&2

    if [[ $prev_a11y =~ ^[A-Za-z0-9._/:$-]+$ && $prev_a11y != null && $prev_a11y == *"$launcher_pkg/"* ]]; then
        "$adb_bin" -s "$serial" shell settings put secure enabled_accessibility_services "$prev_a11y" >/dev/null 2>&1 || true
        if [[ $prev_a11y_enabled == 1 ]]; then
            "$adb_bin" -s "$serial" shell settings put secure accessibility_enabled 1 >/dev/null 2>&1 || true
        fi
    fi
}
