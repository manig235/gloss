#!/usr/bin/env bash
# 폰 한 대를 여러 작업이 같이 쓸 때: 화면 조작은 반드시 이 잠금 안에서 한다.
#   scripts/device.sh install <suffix>          # 빌드된 debug APK 설치
#   scripts/device.sh shot <out.png>            # 화면 캡처
#   scripts/device.sh run '<bash commands>'     # 여러 adb 명령을 잠금 안에서 한 번에(실행→탭→캡처)
set -euo pipefail
LOCK=/home/manig/english_study/.device.lock
source "$(dirname "$0")/env.sh"
cmd="$1"; shift
case "$cmd" in
  install) flock -w 900 "$LOCK" adb install -r -t app/build/outputs/apk/debug/app-debug.apk ;;
  shot)    flock -w 900 "$LOCK" bash -c "adb exec-out screencap -p > '$1'" ;;
  run)     flock -w 900 "$LOCK" bash -c "$1" ;;
  *) echo "usage: $0 install|shot|run" >&2; exit 2 ;;
esac
