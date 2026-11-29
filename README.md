# Gloss

영문 기사를 읽다가 모르는 단어를 누르면 **그 문장에서의 뜻**이 뜨고, 단어장에 자동으로 쌓이는 Android 앱.
쌓인 단어는 망각곡선(FSRS)에 맞춰 **처음 만난 기사 문장의 빈칸**으로 복습한다.

- **서버 없음.** AI는 폰 안에서 공식 [Codex CLI](https://github.com/openai/codex)를 **사용자 본인의 ChatGPT 계정**으로 실행한다. 기사·단어장·복습 기록은 모두 폰에만 저장된다.
- **기사는 직접 연 것만.** 유료 매체(NYT 등)는 앱 안 브라우저에서 본인 구독 계정으로 로그인해 읽는다. 앱이 대신 수집하거나 다른 사람에게 다시 배포하지 않는다.
- 오픈소스(Apache-2.0), 무료.

## 기능 (v0.1)

- 첫 실행: 읽는 매체 고르기 → 관심 주제 → 알림 시각 → ChatGPT 로그인
- 오늘의 기사: 고른 매체의 공식 RSS에서 매일 대표 1편 + 후보 몇 편. Chrome 등에서 "공유 → Gloss"로 다른 기사도 연다.
- 읽기: 문단 단위로 미리 분석. 단어를 누르면 문맥 뜻·품사·발음·유의어·반의어·예문, 아래에 문장 해설. 길게 눌러 끌면 숙어 단위 저장. 단어장 단어는 새 기사에서 밑줄로 다시 만난다.
- 복습: 기사 문장 빈칸에 직접 입력(힌트·한 글자 오타 허용), FSRS-6 일정.
- 단어장: 검색·정렬, CSV 내보내기(엑셀 호환), 카카오톡 등으로 공유. 하루 한 번 알림.

설계 전체는 [`docs/spec.md`](docs/spec.md).

## 빌드

필요한 것: JDK 17, Android SDK(platform 36, build-tools 35), arm64 Android 기기(minSdk 26).

```sh
bash scripts/fetch-codex.sh          # 고정 버전 Codex 바이너리·CA 번들 받기(sha256 검증, 커밋하지 않음)
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 라이선스

[Apache-2.0](LICENSE). 함께 쓰는 외부 자료와 라이선스는 [`docs/THIRD_PARTY.md`](docs/THIRD_PARTY.md).

Gloss는 OpenAI, 각 언론사와 관계가 없는 개인 프로젝트다.
