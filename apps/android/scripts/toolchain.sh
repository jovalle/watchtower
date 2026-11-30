#!/usr/bin/env bash

android_platform=37.0
android_build_tools=36.0.0

is_jdk_21() {
    [[ -n $1 && -x $1/bin/javac ]] && "$1/bin/javac" -version 2>&1 | grep -Eq '^javac 21(\.|$)'
}

download_verified() {
    local url=$1 expected=$2 file=$3 actual
    curl --fail --silent --show-error --location --retry 2 --connect-timeout 15 --max-time 600 "$url" -o "$file"
    actual=$(shasum -a 256 "$file" | awk '{print $1}')
    [[ $actual == "$expected" ]] || fail "SHA-256 verification failed for $url"
}

install_android_tools() (
    local tools=$1 need_sdk=$2 mode=$3 sdk="$1/sdk" stage=''
    local sdk_archive sdk_hash host arch java_platform java_archive java_hash
    mkdir -p "$tools"
    mkdir "$tools/lock" || fail 'Another Android tool installation holds the cache lock.'
    trap 'if [[ -n $stage ]]; then rm -rf -- "$stage"; fi; rmdir "$tools/lock"' EXIT
    stage=$(mktemp -d "$tools/.install.XXXXXX")

    host=$(uname -s)
    arch=$(uname -m)
    case "$host:$arch" in
        Darwin:arm64) java_platform=aarch64-macos; sdk_archive=mac_arm64; sdk_hash=835b62a26162b229b441d1f6d4680383815a270809eb33522c0d480fa5002c4e ;;
        Darwin:x86_64) java_platform=x64-macos; sdk_archive=mac_x86_64; sdk_hash=c5a6378ab5cf7e0d5701921405115befff13e9ff7417fb588389338f8bd050f3 ;;
        Linux:x86_64) java_platform=x64-linux; sdk_archive=linux; sdk_hash=4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583 ;;
        *) fail "Automatic Android tool setup is unavailable on $host $arch. Set JAVA_HOME and ANDROID_HOME to an installed toolchain." ;;
    esac

    if [[ $JAVA_HOME == "$tools/jdk" ]] && ! is_jdk_21 "$JAVA_HOME"; then
        printf 'Downloading JDK 21 for Android deployment\n' >&2
        java_archive="amazon-corretto-21-$java_platform-jdk.tar.gz"
        java_hash=$(curl --fail --silent --show-error --location --retry 2 --connect-timeout 15 --max-time 60 \
            "https://corretto.aws/downloads/latest_sha256/$java_archive" | awk 'NR == 1 {print tolower($1)}')
        download_verified "https://corretto.aws/downloads/latest/$java_archive" "$java_hash" "$stage/jdk.tar.gz"
        mkdir "$stage/jdk"
        tar -xzf "$stage/jdk.tar.gz" -C "$stage/jdk" --strip-components=1
        if [[ $host == Darwin ]]; then
            mv "$stage/jdk/Contents/Home" "$stage/java"
        else
            mv "$stage/jdk" "$stage/java"
        fi
        is_jdk_21 "$stage/java" || fail 'The downloaded JDK did not provide Java 21.'
        if [[ -e $JAVA_HOME ]]; then mv "$JAVA_HOME" "$stage/oldjdk"; fi
        mv "$stage/java" "$JAVA_HOME"
    fi

    if [[ $need_sdk == true ]]; then
        local manager="$sdk/cmdline-tools/15859902/bin/sdkmanager"
        if [[ ! -x $manager ]]; then
            printf 'Downloading Android command-line tools for Android deployment\n' >&2
            download_verified "https://dl.google.com/android/repository/commandlinetools-${sdk_archive}-15859902_latest.zip" "$sdk_hash" "$stage/android.zip"
            unzip -q "$stage/android.zip" -d "$stage/android"
            mkdir -p "$sdk/cmdline-tools"
            mv "$stage/android/cmdline-tools" "$sdk/cmdline-tools/15859902"
        fi

        set --
        [[ -x $sdk/platform-tools/adb ]] || set -- "$@" platform-tools
        [[ -x $sdk/build-tools/$android_build_tools/aapt2 ]] || set -- "$@" "build-tools;$android_build_tools"
        if [[ $mode == debug && ! -f $sdk/platforms/android-$android_platform/android.jar && ! -f $sdk/platforms/android-37/android.jar ]]; then
            set -- "$@" "platforms;android-$android_platform"
        fi
        if (( $# > 0 )); then
            printf 'Installing Android SDK packages for Android deployment\n' >&2
            "$manager" --sdk_root="$sdk" --install "$@"
        fi
    fi
)

prepare_android_tools() {
    local mode=$1 tools="$2/tmp/android/tools" sdk='' candidate need_sdk=false path_adb
    # Reuse a cache created before the tools moved out of the Shield scripts.
    if [[ ! -e $tools && -d $2/tmp/shield/tools ]]; then
        mkdir -p "$2/tmp/android"
        mv "$2/tmp/shield/tools" "$tools"
    fi
    aapt=$(command -v aapt2 || true)
    path_adb=$(command -v adb || true)
    if [[ $mode != debug && -n $aapt && -n $path_adb ]]; then return; fi

    for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk" "$HOME/Android/Sdk" "$tools/sdk"; do
        [[ -n $candidate ]] || continue
        if [[ $mode == debug ]]; then
            [[ -x $candidate/build-tools/$android_build_tools/aapt2 && -x $candidate/platform-tools/adb ]] || continue
            [[ -f $candidate/platforms/android-$android_platform/android.jar || -f $candidate/platforms/android-37/android.jar ]] || continue
        else
            [[ -n $aapt || -x $candidate/build-tools/$android_build_tools/aapt2 ]] || continue
            [[ -n $path_adb || -x $candidate/platform-tools/adb ]] || continue
        fi
        sdk=$candidate
        break
    done
    if [[ -z $sdk ]]; then
        need_sdk=true
        sdk="$tools/sdk"
    fi

    if [[ $mode == debug || $need_sdk == true ]]; then
        local java_home=''
        for candidate in "${JAVA_HOME:-}" "$tools/jdk" \
            "$(/usr/libexec/java_home -v 21 2>/dev/null || true)" \
            "$(java -XshowSettings:properties -version 2>&1 | awk -F ' = ' '/^[[:space:]]+java.home = / {print $2}' || true)" \
            /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home /usr/local/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home; do
            if is_jdk_21 "$candidate"; then java_home=$candidate; break; fi
        done
        export JAVA_HOME="${java_home:-$tools/jdk}"
        if [[ -z $java_home || $need_sdk == true ]]; then
            install_android_tools "$tools" "$need_sdk" "$mode"
        fi
    fi

    if [[ $mode == debug || -z $aapt ]]; then aapt="$sdk/build-tools/$android_build_tools/aapt2"; fi
    [[ -x $aapt ]] || fail 'Android SDK setup did not provide aapt2. Check the SDK installation output and retry.'
    if [[ -z $path_adb ]]; then export PATH="$sdk/platform-tools:$PATH"; fi
    command -v adb >/dev/null || fail 'Android SDK setup did not provide adb. Check the SDK installation output and retry.'
    if [[ $mode == debug ]]; then
        [[ -f $sdk/platforms/android-$android_platform/android.jar || -f $sdk/platforms/android-37/android.jar ]] ||
            fail 'Android SDK setup did not provide API 37. Check the SDK installation output and retry.'
        export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
    fi
}
