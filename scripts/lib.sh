#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
LOCAL_PROPERTIES="$PROJECT_ROOT/local.properties"

find_java_home() {
    local candidates=()

    if [[ -n "${JAVA_HOME:-}" ]]; then
        candidates+=("$JAVA_HOME")
    fi

    candidates+=(
        "/Applications/Android Studio.app/Contents/jbr/Contents/Home"
        "/Applications/Android Studio Preview.app/Contents/jbr/Contents/Home"
    )

    local gradle_jdk
    for gradle_jdk in "$HOME"/.gradle/jdks/*/jdk-*/Contents/Home; do
        [[ -d "$gradle_jdk" ]] && candidates+=("$gradle_jdk")
    done

    if command -v /usr/libexec/java_home >/dev/null 2>&1; then
        local system_jdk
        if system_jdk="$(/usr/libexec/java_home 2>/dev/null)"; then
            candidates+=("$system_jdk")
        fi
    fi

    if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]]; then
        printf '%s\n' "$JAVA_HOME"
        return 0
    fi

    local candidate
    for candidate in "${candidates[@]}"; do
        if [[ -x "$candidate/bin/java" ]]; then
            local major
            major="$("$candidate/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -1)"
            if [[ -n "$major" && "$major" -ge 17 ]]; then
                printf '%s\n' "$candidate"
                return 0
            fi
        fi
    done

    return 1
}

read_local_property() {
    local key="$1"
    if [[ ! -f "$LOCAL_PROPERTIES" ]]; then
        return 1
    fi

    local value
    value="$(sed -n "s/^${key}=//p" "$LOCAL_PROPERTIES" | tail -1)"
    [[ -n "$value" ]] || return 1
    printf '%s\n' "$value"
}

has_remax_credentials() {
    [[ -n "${REMAX_SDK_TOKEN:-}" ]] && return 0
    read_local_property "REMAX_SDK_TOKEN" >/dev/null 2>&1
}

find_android_sdk() {
    local sdk_dir=""

    if sdk_dir="$(read_local_property "sdk.dir")"; then
        printf '%s\n' "$sdk_dir"
        return 0
    fi

    if [[ -n "${ANDROID_HOME:-}" && -d "$ANDROID_HOME" ]]; then
        printf '%s\n' "$ANDROID_HOME"
        return 0
    fi

    if [[ -n "${ANDROID_SDK_ROOT:-}" && -d "$ANDROID_SDK_ROOT" ]]; then
        printf '%s\n' "$ANDROID_SDK_ROOT"
        return 0
    fi

    local candidate
    for candidate in \
        "$HOME/Library/Android/sdk" \
        "$HOME/Android/Sdk" \
        "$HOME/AppData/Local/Android/Sdk"; do
        if [[ -d "$candidate" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done

    return 1
}

