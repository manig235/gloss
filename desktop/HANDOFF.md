# Gloss PC 인계 (1단계: 기초, 2026-11-30)

설계 결정은 `docs/spec.md`의 "PC 앱 (Windows·Mac, 2026-11-30 결정)". 빌드·점검 명령은 `desktop/README.md`.
이 문서는 다음 담당(기사·책·Mac)이 어디에 붙이면 되는지를 적는다. 결정을 바꾸지 말고 빈 자리를 채운다.

## 지금 되는 것(확인 방법)

| 기능 | 상태 | 확인 |
|---|---|---|
| 공유 코드 컴파일 | 안드로이드 `app/`의 모델·FSRS·채점·분석 프롬프트/JSON·저장소·읽기 세션·사전·단어장 CSV/파일을 그대로 JVM에서 | `./gradlew -p desktop test`(공유 단위 테스트 포함 106개) |
| 안드로이드 유지 | 공유 코드에서 android.* 를 떼어 냄(아래 "공유 경계") | `./gradlew testDebugUnitTest assembleDebug` 통과 |
| 저장 | sqlite-jdbc, 같은 스키마·DB v3(`PRAGMA user_version`), 옛 DB 마이그레이션 | `StorageTest` |
| ChatGPT 로그인 | 브라우저 PKCE(127.0.0.1:1455) → 안 되면 기기 코드. 토큰: Windows DPAPI, macOS 키체인, Linux 메모리 | `AuthFlowTest`(시작 주소·취소). **실계정 로그인은 안 해 봄** |
| Codex | 공식 rust-v0.170.0을 `runtime/<os>-<arch>/`에서 그대로 실행, 안드로이드와 같은 config(도구 끔), Windows·macOS 실행 파일 SHA-256 고정 | `RealCodexTest`(Linux musl로 app-server 시작·account/read). **실제 분석 호출은 로그인 없이 못 해 봄** |
| 분석기 | 로그인+Codex면 `CodexAnalyzer`(안드로이드와 같은 계약·프롬프트), 아니면 오프라인(FakeAnalyzer, 샘플 기사는 SampleAnalyzer). 로그인하면 가짜 결과를 지우고 다시 분석 | `BridgeFlowTest` |
| 읽기 | 안드로이드와 같은 `ReaderSession`: 단어 누르기 팝업, 끌어서 숙어, 문장 끝 점/빈 곳 → 문장 해설, 단어장에 추가/빼기, 단어장 단어 밑줄, 다시 만남 | `BridgeFlowTest`, `npm run smoke` 화면 |
| 단어장 | 목록·검색·빼기, CSV(UTF-8 BOM), 단어장 파일 내보내기/가져오기(`vocab/VocabFile.kt`, 더 최근 복습 상태가 이김) | `VocabFileTest`, `BridgeFlowTest` |
| 복습 | 단어마다 입력칸(`ui/src/wordSlots.ts` = `review/WordSlots.kt`), 힌트·모르겠어요·오타·빠른 정답, FSRS, 20분 안 다시 | `wordSlots.test.mjs`, `BridgeFlowTest`, smoke |
| 설정 | 로그인/로그아웃, 모델(자동 + 계정 모델 목록), 읽을 매체·공통 주제·매체별 주제 | smoke 화면 |
| 기사(2단계) | 첫 실행 매체(파비콘 실행 시 받기)·주제, 오늘의 기사(공식 RSS, 안드로이드 `TodayRepository` 그대로), 링크 붙여넣기, 매체 홈 둘러보기, 앱 안 브라우저(매체별 영구 partition, 숨김 추출 → 유료 벽이면 창+로그인) | `ArticlesFlowTest`(`GLOSS_LIVE=1`이면 실제 BBC RSS·오늘의 기사·파비콘), `articles.test.cjs`, smoke(가짜 기사 사이트로 추출·구독 벽·쿠키 유지; `GLOSS_SMOKE_LIVE=1`이면 실제 Guardian/BBC 기사·BBC 홈 둘러보기) |
| 업데이트 확인 | GitHub releases에서 `windows-v*`/`mac-v*` 태그의 정확한 자산만(안드로이드 Latest 안 씀), 홈 배너 → 브라우저로 받기 | `shell.test.cjs` |
| Windows ZIP | Electron+아이콘/버전 정보, Temurin JRE 17, Codex, lib, 라이선스, SHA256SUMS | `package_windows.py` + `verify_package.py`, ZIP의 UI·lib로 smoke(Linux JVM) |

**못 해 본 것**: Windows·Mac 실기기 실행(Gloss.exe), 실제 ChatGPT 로그인·분석 품질, DPAPI·키체인 실측, 한글 IME 실측, 고배율·다크 모드 화면.

## 구조

```
desktop/
  build.gradle.kts      공유 파일 목록(shared·sharedTests), stageLib(개발·패키징 공통 lib 폴더)
  src/main/kotlin/io/github/manig235/gloss/desktop/
    BridgeMain.kt       stdio 진입점(줄 크기 제한, 잠금, 종료 시 Codex 정리)
    Controller.kt       요청 처리(action → 함수). 새 기능은 여기 dispatch에 한 줄
    ReaderHub.kt        열린 읽기 화면 = ReaderSession(단일 스레드 "gloss-main"), reader.ui / reader.popup 알림
    DesktopReview.kt    복습 한 판(ReviewSession과 같은 규칙)
    DesktopAuth.kt      로그인 상태 기계(CodexAuth의 PC판)
    DesktopCodex.kt     Codex 찾기·해시 확인·실행 환경(CodexHost 구현)
    Analyzers.kt        로그인 여부로 Codex/오프라인 고르기, 가짜 결과 지우기
    JdbcGlossDb.kt / FilePrefs.kt / Secrets.kt / Paths.kt
  scripts/  fetch_codex.py · package_windows.py · verify_package.py · brand_windows.mjs · env.sh
  ui/electron/  main.cjs(창·IPC·파일 대화상자·업데이트) · backend.cjs(Java/lib/데이터 폴더 찾기) · validation.cjs · updates.cjs · preload.cjs
  ui/src/   App(메뉴·라우팅) · Home · Reader + WordPanel · Vocab · Review(+wordSlots.ts) · Settings · Onboarding · Account · api.ts(타입)
```

### 공유 경계(안드로이드 쪽 규칙)

- `desktop/build.gradle.kts`의 `shared`에 든 파일에는 `android.*`/`androidx.*`를 넣지 않는다. 필요하면 안드로이드 전용 파일로 뗀다.
  이번에 뗀 것: `GraphAndroid.kt`(Context, init), `codex/CodexAndroid.kt`(AndroidCodexHost, Keystore 로그인), `dict/DictionaryAndroid.kt`,
  `settings/AndroidPrefs.kt`, `reader/ReaderViewModel.kt`(ReaderSession을 감싸기만). `@Immutable` 대신 `app/compose-stability.conf`.
- DB는 `data/SqlDb.kt`의 `SqlDb`/`GlossDatabase`만 쓴다(안드로이드 `GlossDb`, PC `JdbcGlossDb`). 스키마는 계속 `GlossSchema` 한 곳.
- 설정은 `Prefs`(안드로이드 SharedPreferences, PC settings.json). 키는 `GlossSettings`에만.
- Codex 실행은 `CodexHost`(바이너리·환경·서비스), 나머지(`CodexRuntime`·`CodexAnalyzer`·프롬프트)는 공유.

### 요청 목록(UI → 셸 → JVM)

렌더러가 보낼 수 있는 것은 `ui/electron/validation.cjs`의 `ACTIONS`(값 모양도 검사). 셸만 보내는 것은 `SHELL_ONLY`.

- 앱: `app.state`(알림 `state`로도 옴), `settings.set {settings:{model|homeTab|onboardingDone}}`, `models.list`
- 로그인: `auth.login {device}`, `auth.cancel`, `auth.logout`, `auth.reopen` — JVM이 `{"type":"openUrl"}`을 보내면 셸이 auth.openai.com만 연다
- 기사: `home`, `articles.list`, `articles.sample`, `sources.state`, `sources.set {selected?, topics?, override?:{sourceId, topics|null}}`,
  `sources.favicon {sourceId}`(data: 주소), `today {refresh?, cachedOnly?}`; **셸 전용** `articles.add`, `articles.resolve {url|sourceId}`,
  `articles.script`, `articles.extracted {json, here, target, auto}`. 렌더러 → 셸 control: `openArticle(붙여 넣은 글)`, `openSource(id)`,
  `browser(extract|login|back|reload|retry|show|external|close)`. 알림: `browser`(앱 안 브라우저 상태)
- 읽기: `reader.open {articleId}` → `{id}`; 이후 `readerId`와 함께 `reader.word {paragraph,start,end,phrase}`, `reader.sentence {paragraph,offset}`,
  `reader.marker {paragraph,start,end}`, `reader.add`, `reader.remove`, `reader.closePopup`, `reader.retryPopup`, `reader.retryExplain`,
  `reader.retryParagraph`, `reader.visible/settled {first,last}`, `reader.close`. 알림: `reader.ui`, `reader.popup`
- 단어장: `vocab.list`, `vocab.delete {cardId}`, `vocab.csv`·`vocab.export`·`vocab.import`(셸 전용, 셸이 파일 대화상자)
- 복습: `review.start`, `review.hint`, `review.submit {typed, giveUp}`, `review.next`, `review.state`

## 다음 담당이 붙일 곳

### 기사 — 2단계에서 붙임(어디를 보면 되는지)

- 공유: `RssFetcher`·`TodayRepository`·`ArticleExtraction`(정리·유료 벽 판정·`ExtractScript`)·`FaviconLinks`·`HomeLogic`이 `shared`에 있다.
  플랫폼 기능은 `sources/SourcesPlatform`(XmlPullParser·로그·폴더) 주입: 안드로이드 `SourcesAndroid.kt`(AppInit 한 줄), PC `DesktopArticles` 생성자.
  WebView 부분은 `WebExtractor.kt`(안드로이드 전용). Readability·gloss-extract.js는 `app/src/main/assets/readability/`를 PC도 클래스패스로 쓴다.
- 백엔드: `DesktopArticles.kt`(Controller dispatch 한 줄). 판정·저장 주소 규칙은 안드로이드 `ArticleLoadScreen`의 attempt/save와 같다.
- 셸: `ui/electron/browser.cjs` — BaseWindow = 도구 막대(`dist/browser.html`, `browser-preload.cjs`) + 사이트(`persist:source-<id>`, sandbox, preload 없음).
  처음엔 숨긴 채 열어 자동 추출(0.7·2.5초 뒤, 최대 20초), 안 되면 창을 보여 주고 PAYWALL/NOT_ARTICLE/SLOW 안내. 로그인 뒤 기사로 돌아오면 자동 재추출.
  SSO 팝업은 같은 세션의 작은 창으로 허용, 다운로드·권한·http(s) 밖 스킴은 막는다. UA에서 Electron·앱 표시를 뺀다.
- 화면: `Articles.tsx`(홈의 오늘의 기사·직접 골라 읽기·가져오는 중 안내), `SourcePicker.tsx`, `ArticleSettings.tsx`, `Onboarding.tsx`, `src/browser/`.
- **못 해 본 것**: 실제 유료 매체 계정 로그인(NYT 로그인 페이지·SSO 팝업), Windows·Mac에서 BaseWindow 모양, 매체 사이트의 쿠키 동의 창.

### 책(Standard Ebooks 받기, 성경)

- 공유 코드: `books/BookStore·BookModels·BookText·BookCatalog·ReadingProgress`는 PC에 들어 있다(`StorageTest.books`).
  `BookReaderContent.kt`는 `BookSources.kt`의 Compose 의존(`@Composable` 장식)만 떼면 그대로 들어온다 → `shared`에 추가.
  `EpubParser`는 XmlPullParser 주입형: PC는 `net.sf.kxml:kxml2:2.3.0`(안드로이드 테스트와 같은 것)을 의존성에 더한다.
  `BookLibrary.kt`(받기)는 `Graph.app.cacheDir`·`android.util.Xml`만 떼면 된다. 성경 `Bible.kt`/`BibleNotes.kt`는 Context로 assets를 읽으니
  Dictionary처럼 "이름 → InputStream" 함수를 받게 바꾸고, PC는 클래스패스(`processResources`의 `exclude("bible/**")`를 푼다)에서 읽는다.
- 읽기 화면: `ReaderHub.open(content: ReaderContent)`에 `BookReaderContent`를 넘기면 단어 팝업·저장·분석(보이는 문단만, `reader.settled`)이 그대로 돈다.
  UI는 `Reader.tsx`를 재사용하고 장 이동·목차만 더한다(`reader.ui`의 JSON에 BookUi를 싣는 것은 `ReaderHub.encodeUi`에서).
- 홈 [책] 탭 자리: `ui/src/Home.tsx`(주석 있음). `settings.homeTab`은 이미 저장된다.

### Mac(서명·공증·GitHub Actions)

- OS 중립으로 해 둔 것: 데이터 폴더(`~/Library/Application Support/Gloss`), 키체인 저장(`Secrets.kt`, `security` 명령 — 값이 프로세스 인자로
  잠깐 보이므로 JNA Security.framework로 바꾸기를 권장), `backend.cjs`의 앱 폴더(`process.resourcesPath`)·JRE(`jre/Contents/Home/bin/java`도 찾음),
  `fetch_codex.py mac-arm64 mac-x64`(압축 SHA-256 고정), `DesktopRuntime.PINNED`의 macOS 실행 파일 해시, `updates.cjs`의
  `gloss-mac-<arch>-v<버전>.dmg` 이름(바꾸면 여기만).
- 할 일: `package_mac.py`(Electron darwin zip + `Contents/Resources/{app,lib,jre,runtime/mac-<arch>}`), Developer ID 서명(Codex 두 실행 파일과
  JRE 포함, hardened runtime; 다시 서명하면 `PINNED` 값을 새로 고친다), 공증·staple, dmg, `.github/workflows`(Mac 러너). 창을 닫으면 앱도 끈다(main.cjs).
- 릴리스: `windows-v*`/`mac-v*` 태그, 안드로이드 Latest를 건드리지 않게 `--latest=false`(영민이 windows-preview.yml 참고).

## 알아 둘 것

- `GLOSS_DATA_HOME`(셸)/`-Dgloss.data`(JVM)로 데이터 폴더를 바꾼다. 점검은 항상 임시 폴더로.
- `GLOSS_CODEX`로 Codex 경로를 직접 줄 수 있다(개발). `GLOSS_DESKTOP_HOME`은 앱 폴더(jre·lib·runtime).
- 렌더러 → 셸 오류는 "Error invoking remote method…"로 감싸져 오니 `api.ts`의 `errorText`로 푼다.
- Linux에서 창 없이 Electron을 돌릴 때는 `--ozone-platform=headless --disable-gpu`(smoke가 그렇게 한다). 사용자의 실제 화면에 창을 띄우지 않는다.
- 설치 프로그램(.exe, 영민이 `package_installer.py`·electron-builder 방식)은 아직 없다. `updates.cjs`는 `gloss-windows-x64-setup-v*.exe`도 받는다.
