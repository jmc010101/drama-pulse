#!/usr/bin/env bash

set -euo pipefail

source "$(cd "$(dirname "$0")" && pwd)/lib.sh"

if ! java_home="$(find_java_home)"; then
    printf '未找到 JDK 17+。请安装 Android Studio 或 JDK 17+。\n' >&2
    exit 1
fi

if ! sdk_dir="$(find_android_sdk)"; then
    printf '未找到 Android SDK。请在 local.properties 中设置 sdk.dir。\n' >&2
    exit 1
fi

if ! has_remax_credentials; then
    printf '缺少 REMAX_SDK_TOKEN。\n' >&2
    printf '请把 REMAX_SDK_TOKEN=... 写入 %s，或设置为环境变量。\n' "$LOCAL_PROPERTIES" >&2
    printf '如果已有 ReMax SDK 源码，可改为运行：\n' >&2
    printf '  ./gradlew :app:assembleDevDebug -PremaxSdkLocalPath=/path/to/remax_sdk\n' >&2
    exit 1
fi

export JAVA_HOME="$java_home"
export PATH="$JAVA_HOME/bin:$sdk_dir/platform-tools:$PATH"

mode="${1:-run}"
if [[ "$mode" != "run" && "$mode" != "build" ]]; then
    printf 'Usage: %s [run|build]\n' "$0" >&2
    exit 2
fi

adb="$sdk_dir/platform-tools/adb"
if [[ "$mode" == "run" ]]; then
    # Select one target before building/installing; never install onto every connected device.
    devices=()
    while IFS= read -r device; do
        [[ -n "$device" ]] && devices+=("$device")
    done < <("$adb" devices | awk 'NR > 1 && $2 == "device" { print $1 }')
    if [[ -n "${ANDROID_SERIAL:-}" ]]; then
        target_serial="$ANDROID_SERIAL"
    elif [[ ${#devices[@]} -eq 1 ]]; then
        target_serial="${devices[0]}"
    elif [[ ${#devices[@]} -gt 1 ]]; then
        printf '检测到多个设备，请通过 ANDROID_SERIAL 指定目标：\n' >&2
        printf '  %s\n' "${devices[@]}" >&2
        exit 2
    else
        emulator="$sdk_dir/emulator/emulator"
        [[ -x "$emulator" ]] || { printf '请先在 Android Studio 创建并启动模拟器。\n' >&2; exit 2; }
        avds=()
        while IFS= read -r avd; do
            [[ -n "$avd" ]] && avds+=("$avd")
        done < <("$emulator" -list-avds)
        avd_name="${ANDROID_AVD_NAME:-}"
        if [[ -z "$avd_name" && ${#avds[@]} -eq 1 ]]; then
            avd_name="${avds[0]}"
        fi
        if [[ -z "$avd_name" ]]; then
            printf '请在 Device Manager 启动模拟器，或通过 ANDROID_AVD_NAME 指定 AVD。\n' >&2
            exit 2
        fi
        # Dedicated port makes target selection deterministic while other devices connect.
        target_serial="emulator-5580"
        printf '正在启动模拟器：%s\n' "$avd_name"
        nohup "$emulator" -avd "$avd_name" -port 5580 >"${TMPDIR:-/tmp}/reelperks-emulator.log" 2>&1 &
    fi
    printf '等待设备就绪：%s\n' "$target_serial"
    ready=false
    for ((attempt=0; attempt<120; attempt++)); do
        if [[ "$("$adb" -s "$target_serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]; then
            ready=true
            break
        fi
        sleep 1
    done
    if [[ "$ready" != true ]]; then
        printf '设备未就绪，请检查 Device Manager 和模拟器日志。\n' >&2
        exit 2
    fi
fi

cd "$PROJECT_ROOT"
./gradlew :app:assembleDevDebug

if [[ "$mode" == "build" ]]; then
    printf '\nAPK 位于 app/build/outputs/apk/dev/debug/\n'
    exit 0
fi

metadata="$PROJECT_ROOT/app/build/outputs/apk/dev/debug/output-metadata.json"
apk_name="$(sed -n 's/.*"outputFile": "\([^"]*\)".*/\1/p' "$metadata")"
apk_file="$PROJECT_ROOT/app/build/outputs/apk/dev/debug/$apk_name"
if [[ -z "$apk_name" || ! -f "$apk_file" ]]; then
    printf '无法从构建元数据确定 Debug APK，请检查 app/build/outputs/apk/dev/debug/。\n' >&2
    exit 3
fi
"$adb" -s "$target_serial" install -r -t "$apk_file"
package_name="$(sed -n 's/.*"applicationId": "\([^"]*\)".*/\1/p' "$metadata")"
launcher_component="$("$adb" -s "$target_serial" shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$package_name" | tr -d '\r' | tail -1)"
if [[ -z "$launcher_component" || "$launcher_component" == "No activity found" ]]; then
    printf '无法解析应用启动入口：%s\n' "$package_name" >&2
    exit 3
fi
"$adb" -s "$target_serial" shell am force-stop "$package_name"
"$adb" -s "$target_serial" shell am start -W -f 0x10008000 -n "$launcher_component"
