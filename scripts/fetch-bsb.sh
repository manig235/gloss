#!/usr/bin/env bash
# BSB(Berean Standard Bible, 퍼블릭 도메인) USFM을 받아 앱 자산 app/src/main/assets/bible/ 을 다시 만든다.
# 만든 자산은 저장소에 커밋한다(빌드에 네트워크가 필요 없게). 받은 zip은 .cache/bsb/ 에 두고 커밋하지 않는다.
#
#   scripts/fetch-bsb.sh            # 캐시에 zip이 있으면 그것을 쓴다
#   scripts/fetch-bsb.sh --refresh  # 새로 받는다
#   BSB_SHA256=<값> scripts/fetch-bsb.sh   # 받은 zip의 sha256을 고정해 확인(원본은 가끔 고쳐 올라온다)
set -euo pipefail

URL="https://bereanbible.com/bsb_usfm.zip"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CACHE="$ROOT/.cache/bsb"
ZIP="$CACHE/bsb_usfm.zip"
OUT="$ROOT/app/src/main/assets/bible"

for tool in curl unzip python3 sha256sum; do
  command -v "$tool" >/dev/null || { echo "필요한 도구가 없습니다: $tool" >&2; exit 1; }
done

mkdir -p "$CACHE"
if [[ "${1:-}" == "--refresh" || ! -s "$ZIP" ]]; then
  echo "받는 중: $URL"
  curl -fsSL --retry 3 -o "$ZIP.part" "$URL"
  mv "$ZIP.part" "$ZIP"
fi

SUM="$(sha256sum "$ZIP" | cut -d' ' -f1)"
echo "sha256: $SUM"
if [[ -n "${BSB_SHA256:-}" && "$SUM" != "$BSB_SHA256" ]]; then
  echo "sha256이 BSB_SHA256과 다릅니다" >&2; exit 1
fi

# zip 확인: 깨지지 않았고, 하위 경로 없이 .usfm 66개만 들어 있어야 한다.
unzip -tq "$ZIP" >/dev/null
NAMES="$(unzip -Z1 "$ZIP")"
if grep -qv '^[0-9A-Z]\{3\}\.usfm$' <<<"$NAMES"; then
  echo "zip 안에 예상 밖 파일이 있습니다:" >&2; grep -v '^[0-9A-Z]\{3\}\.usfm$' <<<"$NAMES" >&2; exit 1
fi
[[ "$(wc -l <<<"$NAMES")" -eq 66 ]] || { echo "USFM 파일이 66개가 아닙니다" >&2; exit 1; }

# 받은 파일은 믿지 않는다: 새 빈 디렉터리에 풀고, 파이썬은 -I로(스크립트는 저장소 쪽에 있다).
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
unzip -q "$ZIP" -d "$WORK/usfm"

rm -rf "$OUT"
python3 -I "$ROOT/scripts/bsb_convert.py" "$WORK/usfm" "$OUT"
du -sh "$OUT" "$OUT/text" "$OUT/notes"
