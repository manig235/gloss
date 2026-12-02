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
| 빠른 뜻 | 브라우저 확장 등이 `gloss://text`로 보낸 단어·짧은 구(4단어까지, 공유 `reader/QuickText`)는 확인 창 없이 뜻 창(공유 `QuickMeaningSession`): 사전 뜻·원형·형태·발음 바로 → AI 예문·유의어, 사전에 없으면 AI 뜻. 단어장은 눌러야(빼기 = 아는 단어), 기능어는 뜻만, 글 문서 없음. 분석기는 실제 Codex만(로그인 전이면 창에서 로그인 → 다시 시도) | `BridgeFlowTest`, `shell.test.cjs`, smoke |
| 기사(2단계) | 첫 실행 매체(파비콘 실행 시 받기)·주제, 오늘의 기사(공식 RSS, 안드로이드 `TodayRepository` 그대로), 링크 붙여넣기, 매체 홈 둘러보기, 앱 안 브라우저(매체별 영구 partition, 숨김 추출 → 유료 벽이면 창+로그인) | `ArticlesFlowTest`(`GLOSS_LIVE=1`이면 실제 BBC RSS·오늘의 기사·파비콘), `articles.test.cjs`, smoke(가짜 기사 사이트로 추출·구독 벽·쿠키 유지; `GLOSS_SMOKE_LIVE=1`이면 실제 Guardian/BBC 기사·BBC 홈 둘러보기) |
| 업데이트 확인 | GitHub releases에서 `windows-v*`/`mac-v*` 태그의 정확한 자산만(안드로이드 Latest 안 씀), 홈 배너 → 브라우저로 받기 | `shell.test.cjs` |
| Windows ZIP | Electron+아이콘/버전 정보, Temurin JRE 17, Codex, lib, 라이선스, SHA256SUMS | `package_windows.py` + `verify_package.py`, ZIP의 UI·lib로 smoke(Linux JVM) |
| Windows 설치 프로그램 | ZIP 내용물을 설치하는 NSIS exe(사용자별 설치·바로가기·제거 등록·덮어 설치) | `package_installer.py`(만든 뒤 7z로 풀어 ZIP과 비교). **Windows 실행은 안 해 봄** |

**못 해 본 것**: Windows·Mac 실기기 실행(Gloss.exe), 실제 ChatGPT 로그인·분석 품질, DPAPI·키체인 실측, 한글 IME 실측, 고배율·다크 모드 화면.

## 구조

```
desktop/
  build.gradle.kts      공유 파일 목록(shared·sharedTests), stageLib(개발·패키징 공통 lib 폴더)
  src/main/kotlin/io/github/manig235/gloss/desktop/
    BridgeMain.kt       stdio 진입점(줄 크기 제한, 잠금, 종료 시 Codex 정리)
    Controller.kt       요청 처리(action → 함수). 새 기능은 여기 dispatch에 한 줄
    ReaderHub.kt        열린 읽기 화면 = ReaderSession(단일 스레드 "gloss-main"), reader.ui / reader.popup 알림
    QuickHub.kt         뜻 창 = QuickMeaningSession 하나(같은 단일 스레드), quick.state 알림
    DesktopReview.kt    복습 한 판(ReviewSession과 같은 규칙)
    DesktopAuth.kt      로그인 상태 기계(CodexAuth의 PC판)
    DesktopCodex.kt     Codex 찾기·해시 확인·실행 환경(CodexHost 구현)
    Analyzers.kt        로그인 여부로 Codex/오프라인 고르기, 가짜 결과 지우기
    JdbcGlossDb.kt / FilePrefs.kt / Secrets.kt / Paths.kt
  scripts/  fetch_codex.py · package_windows.py · verify_package.py · package_installer.py · brand_windows.mjs · env.sh
  ui/electron/  main.cjs(창·IPC·파일 대화상자·업데이트) · backend.cjs(Java/lib/데이터 폴더 찾기) · validation.cjs · updates.cjs · preload.cjs
  ui/src/   App(메뉴·라우팅·받은 글 확인 창) · Home · Reader + WordPanel · QuickMeaning(뜻 창) · Vocab · Review(+wordSlots.ts) · Settings · Onboarding · Account · api.ts(타입)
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
- 뜻 창: **셸 전용** `quick.open {text}` → `{opened, key}` — 셸이 받은 `gloss://text`를 먼저 여기에 묻고, 짧은 글이면 확인 창 없이 뜻 창,
  아니면(opened=false) 지금처럼 확인 창(그때 열려 있던 뜻 창은 닫는다). 화면 → `quick.askAi`·`quick.retry`·`quick.add`·`quick.remove`·`quick.close`
  `{key}`(지금 창 key만, 그 사이 새 글로 바뀌었으면 백엔드가 무시). 알림 `quick.state {ui}`(`QuickMeaningUi.toJson`, 닫히면 null)는 셸이
  셸 상태 `quick`으로 들고 화면에 넘긴다(링크로 앱이 켜져 화면이 늦게 떠도 보이게). 뜻 창 분석기는 `SwitchingAnalyzer.codex`(실제 Codex)만 —
  로그인 전 가짜 뜻이 보이거나 저장되지 않게. 로그인하면 `QuickHub.onLoggedIn`이 다시 시도한다. 테스트는 `Controller.quickAnalyzer`를 바꿔 끼운다.
- 단어장: `vocab.list`, `vocab.delete {cardId}`, `vocab.csv`·`vocab.export`·`vocab.import`(셸 전용, 셸이 파일 대화상자).
  뜻 창에서 넣은 카드는 문서가 없다(출처·주소 없음, 문장 = 보낸 단어) → 단어장 화면은 문장 줄 대신 "보낸 형태"·"보낸 단어"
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

### 책(Standard Ebooks 받기, 성경) — 2단계에서 붙임

- 되는 것: 홈 [책] 탭(이어 읽기 → 소설 서재 43권 → 성경), 소설 받기(앱 코드가 `?source=download` EPUB 한 권 → kxml2로 파싱 → DB, EPUB 삭제,
  진행률·실패/중단 시 다시 받기·삭제), 상세·목차(단편집 편 목록+검색), 성경 권/장 격자(읽은 장), 책 읽기(장 단위/한번에 읽기, 책마다 기억,
  읽던 위치는 실제로 바뀔 때만, 마지막 문단이 보이면 읽음, 보이는 문단+뒤 2개만 분석), 성경 절 번호·소제목·시 들여쓰기·각주(대체 번역 기울임,
  다른 구절로 이동)·설정 "성경 각주 표시", 카드 출처 "Pooh · 2장"/"Genesis 1:1"과 단어장 "책에서 보기".
- 공유: `BookSources`(Compose 꾸밈은 안드로이드 `BookDecorations.kt`), `BookLibrary.install`(임시 폴더·XmlPullParser·로그 — 안드로이드
  `BooksAndroid.kt`, PC `DesktopBooks.start`), `Bible.init { 이름 → InputStream }`(PC는 클래스패스의 assets/bible).
- PC: `DesktopBooks.kt`(books.*·bible.* 요청, "books" 알림), `ReaderHub`가 BookUi·문단 extra·`reader.scroll`을 싣는다.
  UI는 `Books.tsx`(서재·상세·성경 격자), `BookReader.tsx`+`Reader.tsx`(책 읽기), `bookText.ts`(절·각주·시 줄 계산, 목차).
- 점검: `BooksFlowTest`, `GLOSS_TEST_NETWORK=1`이면 `RealBookDownloadTest`(실제 Winnie-the-Pooh), smoke는 기본으로 실제 받기까지
  (`GLOSS_SMOKE_OFFLINE=1`이면 건너뜀). O. Henry(413편·88만 단어)도 받아 목차 검색·읽기를 화면으로 확인.
- 남은 것: 받기 중 창을 닫으면 다음 실행에 "실패(중단됨)"(안드로이드와 같음), 카드 출처의 장 번호는 안드로이드처럼 책 안 순서라
  머리말이 있는 책은 "1장"이 머리말(예: Pooh의 I장 = "Pooh · 2장").

### Mac(서명·공증·GitHub Actions) — 2단계에서 함

- `scripts/package_mac.py --arch arm64|x64`: Electron darwin zip + `Contents/Resources/{app,lib,jre/Contents/Home,runtime/mac-<arch>,gloss.icns}`,
  안쪽부터 Developer ID 서명(jar 안 JNA·sqlite 네이티브, JRE, Electron 프레임워크·Helper; hardened runtime, `scripts/mac/*.entitlements`),
  notarytool 공증·staple, dmg(`gloss-mac-<arch>-v<버전>.dmg`). 인증서가 없으면 ad-hoc. Linux에서는 `--stage-only`(조립)·`--plan`(서명 명령 출력).
  검사는 `scripts/verify_mac_package.py`(macOS에서 `--signed --run`이면 codesign·spctl·staple·동봉 java로 백엔드 시작까지).
- Codex: 공식 Mac 실행 파일은 OpenAI Developer ID·hardened runtime·타임스탬프로 이미 서명돼 있어 다시 서명하지 않는다 → `PINNED` 그대로.
  `--resign-codex`면 공식 해시 확인 뒤 다시 서명하고 새 해시를 jar 자원 `codex-pins.json`에 넣는다(`DesktopRuntime.allowedHashes`).
- 키체인: `MacKeychain.kt`(Security.framework를 JNA로, 값이 프로세스 인자에 안 보임). 업데이트 확인은 Rosetta로 도는 x64 앱에 arm64 dmg를 권한다.
- 릴리스: `.github/workflows/desktop-release.yml`(`windows-v*`/`mac-v*` 태그, `--latest=false`). 비밀값·인증서·순서는 `docs/release.md`.
- **못 해 본 것(Mac 없음)**: 실제 codesign·공증·dmg·Gatekeeper, 서명된 JVM의 JIT·JNA 로드, 키체인 실측, Mac 화면, Actions 실제 실행.

## 알아 둘 것

- `GLOSS_DATA_HOME`(셸)/`-Dgloss.data`(JVM)로 데이터 폴더를 바꾼다. 점검은 항상 임시 폴더로.
- `GLOSS_CODEX`로 Codex 경로를 직접 줄 수 있다(개발). `GLOSS_DESKTOP_HOME`은 앱 폴더(jre·lib·runtime).
- 렌더러 → 셸 오류는 "Error invoking remote method…"로 감싸져 오니 `api.ts`의 `errorText`로 푼다.
- Linux에서 창 없이 Electron을 돌릴 때는 `--ozone-platform=headless --disable-gpu`(smoke가 그렇게 한다). 사용자의 실제 화면에 창을 띄우지 않는다.
- 설치 프로그램(.exe): `scripts/package_installer.py`가 검증된 ZIP을 NSIS 3.0.4.1(고정 해시로 받은 Linux용 makensis, electron-builder는 안 씀)로 묶는다
  → `dist/gloss-windows-x64-setup-v<버전>.exe`(`updates.cjs`가 ZIP과 함께 받는 이름). 사용자별 설치(`%LOCALAPPDATA%\Programs\Gloss`), 바로가기,
  제거 등록, 덮어 설치, 제거 때 사용자 데이터 유지. 만들 때 exe를 풀어 ZIP과 파일별 SHA-256을 비교한다. 자세한 것은 `desktop/README.md`.
  **못 해 본 것**: Windows에서 실제 설치·덮어 설치·제거, 실행 중 감지, 한국어 화면 모양, SmartScreen(서명 없음).
  남은 것: `.github/workflows/desktop-release.yml`은 아직 ZIP만 올린다(설치 파일을 릴리스에 넣으려면 작업에 한 단계 추가), 코드 서명.
