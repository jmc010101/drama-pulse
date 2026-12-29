#!/usr/bin/env bash
cd "$(dirname "$0")" || exit 1
./scripts/run-dev.sh
result=$?
if [[ "$result" -ne 0 ]]; then
    printf '\n启动失败，请查看上方错误信息。按回车关闭。\n'
    read -r
fi
exit "$result"
