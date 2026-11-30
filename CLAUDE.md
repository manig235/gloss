# Gloss

영문 기사로 단어 공부하는 Android 앱. 설계는 `docs/spec.md`(먼저 읽기). 사용자와는 한국어로 대화한다.

## 빌드
```
source scripts/env.sh                 # JDK 17, Android SDK, Gradle (etl-android와 공유)
./gradlew testDebugUnitTest assembleDebug
```
- Codex 바이너리(`app/src/main/jniLibs/arm64-v8a/*.so`)와 `assets/cacert.pem`·`codex-version.txt`는 커밋하지 않는다. `scripts/fetch-codex.sh`로 받는다(rust-v0.170.0 고정, etl-android와 같은 버전).
- 기기: Galaxy(arm64). `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## 구조 (패키지 = 담당 영역)
- `data/` SQLite(`GlossDb`) + `ArticleStore`, `VocabStore`, 모델(`Models.kt`). 스키마 바꾸면 DB_VERSION + 마이그레이션.
- `settings/GlossSettings` 모든 설정 키. 비밀값은 두지 않는다.
- `ai/` `Analyzer` 계약, `FakeAnalyzer`(화면 개발용), Codex 구현과 분석 큐.
- `codex/` etl-android에서 옮긴 Codex 실행·로그인·프록시.
- `sources/` 매체 목록, RSS, 앱 안 브라우저 본문 추출, 공유 받기.
- `reader/` 읽기 화면. `review/` FSRS·퀴즈·알림. `vocab/` 단어장·CSV.
- `onboarding/`, `home/`, `settings/` 화면.
- `Graph`(서비스 로케이터), `AppInit`(기능별 초기화 한 줄씩), `Routes`, `MainActivity`(NavHost).

## PC 앱 (`desktop/`, Windows·Mac)
- Electron + React + 공식 Montage 웹(`@montage-ui/core`) 화면, Kotlin/JVM 백엔드가 `app/`의 플랫폼 독립 코드를 그대로 컴파일(목록: `desktop/build.gradle.kts`의 `shared`). 둘 사이는 stdio JSON.
- 빌드·점검: `desktop/README.md`, 다음 담당 자리: `desktop/HANDOFF.md`. `source desktop/scripts/env.sh && ./gradlew -p desktop test`.
- `shared`에 든 파일에는 android.*를 넣지 않는다(안드로이드 전용은 `*Android.kt` 등 따로). DB는 `SqlDb`/`GlossDatabase`, 설정은 `Prefs`, Codex 실행은 `CodexHost`.

## 규칙
- UI는 Montage(`com.wanted.android.wanted.design.*`, `DesignSystemTheme.colors/typography`) 컴포넌트·토큰만. Material 컴포넌트를 직접 쓰는 건 Montage에 없는 경우만.
- JSON은 org.json. 주석은 한국어.
- 화면 시그니처(`MainActivity`가 부르는 Composable)는 바꾸지 않는다. 바꿔야 하면 MainActivity도 같이.
- 광고는 빌드 스위치(`gloss.ads`, 기본 꺼짐). 광고 코드는 `app/src/ads`·`app/src/noads`의 `ads/Ads.kt` 둘에만 두고 두 파일의 공개 모양을 같게 유지한다(`docs/ads.md`).
- 서버를 만들지 않는다. 기사 본문은 사용자가 앱 안 브라우저에서 직접 연 것만.
