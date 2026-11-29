#!/usr/bin/env bash
# GitHub Release를 만들고 APK와 .sha256을 올린다(gh CLI 로그인 필요).
#   scripts/github-release.sh <버전> <본문.md>
# 파일은 ~/shared/gloss-v<버전>.apk(.sha256)를 쓴다(SHARED_DIR로 바꿀 수 있음).
# 앱의 업데이트 확인은 releases/latest의 `gloss-v<버전>.apk`만 고른다(update/UpdateLogic). 정식 릴리스로 만든다.
set -euo pipefail
REPO="manig235/gloss"
VERSION="${1:?사용법: $0 <버전> <본문.md>}"
NOTES="${2:?본문 파일이 필요해요}"
SHARED_DIR="${SHARED_DIR:-$HOME/shared}"
APK="${SHARED_DIR}/gloss-v${VERSION}.apk"
SUM="${APK}.sha256"
[[ "$VERSION" =~ ^[0-9]+(\.[0-9]+){1,3}$ ]] || { echo "버전 형식이 아니에요: $VERSION" >&2; exit 1; }
[[ -f "$APK" && -f "$SUM" ]] || { echo "파일이 없어요: $APK / $SUM" >&2; exit 1; }
(cd "$(dirname "$APK")" && sha256sum -c "$(basename "$SUM")" >/dev/null) || { echo "sha256이 맞지 않아요" >&2; exit 1; }
URL="https://github.com/${REPO}/releases/download/v${VERSION}/gloss-v${VERSION}.apk"
grep -qF "$URL" "$NOTES" || { echo "본문에 다운로드 링크가 없어요: $URL" >&2; exit 1; }
gh release create "v${VERSION}" "$APK" "$SUM" -R "$REPO" --target "$(git rev-parse HEAD)" --title "Gloss ${VERSION}" --notes-file "$NOTES" --latest
