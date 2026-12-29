#!/usr/bin/env bash

set -euo pipefail

source "$(cd "$(dirname "$0")" && pwd)/lib.sh"

check_prod_signing=false
if [[ "${1:-}" == "--prod" ]]; then
    check_prod_signing=true
elif [[ $# -gt 0 ]]; then
    printf 'Usage: %s [--prod]\n' "$0" >&2
    exit 2
fi

failures=0

ok() {
    printf '[ok] %s\n' "$1"
}

warn() {
    printf '[!!] %s\n' "$1"
    failures=$((failures + 1))
}

if java_home="$(find_java_home)"; then
    java_version="$("$java_home/bin/java" -version 2>&1 | head -1)"
    ok "JDK: $java_home ($java_version)"
else
    warn "未找到 JDK 17+。请安装 Android Studio 或 JDK 17+。"
fi

if sdk_dir="$(find_android_sdk)"; then
    missing_sdk_parts=()
    [[ -f "$sdk_dir/platforms/android-36/android.jar" ]] || missing_sdk_parts+=("platforms;android-36")
    [[ -x "$sdk_dir/platform-tools/adb" ]] || missing_sdk_parts+=("platform-tools")
    [[ -d "$sdk_dir/build-tools/36.0.0" ]] || missing_sdk_parts+=("build-tools;36.0.0")

    if [[ ${#missing_sdk_parts[@]} -eq 0 ]]; then
        ok "Android SDK: $sdk_dir"
    else
        warn "Android SDK 不完整：$sdk_dir（缺少 ${missing_sdk_parts[*]}）"
    fi
else
    warn "未找到 Android SDK。请在 local.properties 设置 sdk.dir。"
fi

if has_remax_credentials; then
    ok "ReMax SDK 凭据已配置"
else
    warn "缺少 REMAX_SDK_TOKEN；请写入 local.properties 或设为环境变量。"
fi

if [[ -f "$PROJECT_ROOT/config/app.properties" ]]; then
    ok "渠道配置: config/app.properties"
else
    warn "缺少 config/app.properties"
fi

channels=(dev)
if [[ "$check_prod_signing" == true ]]; then
    channels+=(prod)
fi
for channel in "${channels[@]}"; do
    config_file="$PROJECT_ROOT/app/src/$channel/google-services.json"
    if [[ -f "$config_file" ]]; then
        ok "Firebase 配置: $channel"
    else
        warn "缺少 Firebase 配置: $config_file"
    fi
done

if [[ "$check_prod_signing" == true ]]; then
    if [[ -n "${java_home:-}" ]] && JAVA_HOME="$java_home" "$PROJECT_ROOT/gradlew" -p "$PROJECT_ROOT" :app:verifyProdSigning --console=plain; then
        ok "生产签名文件、密码和私钥验证通过"
    else
        warn "生产签名验证失败，请检查签名文件和配置。"
    fi
fi

if [[ $failures -gt 0 ]]; then
    printf '\n还有 %d 项需要处理。配置方法见 README.md。\n' "$failures"
    exit 1
fi

printf '\n环境已就绪。运行 ./scripts/run-dev.sh 开始构建。\n'

