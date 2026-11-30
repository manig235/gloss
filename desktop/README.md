# Gloss PC (Windows·Mac)

안드로이드 Gloss와 같은 앱의 PC판. 구조는 영민이 Windows(`~/etl-android/desktop`)와 같다.

- 화면: Electron 45.5.0 + React 19 + 공식 Wanted Montage 웹(`@montage-ui/core` 4.4.0) — `ui/src`, 셸은 `ui/electron`
- 뒤: Kotlin/JVM 17 — `src/main/kotlin/io/github/manig235/gloss/desktop`. 안드로이드 `app/src/main/java`의 플랫폼 독립 코드를
  그대로 컴파일한다(목록은 `build.gradle.kts`의 `shared`).
- 둘 사이: 표준 입출력 한 줄 JSON(네트워크 포트 없음). 요청 `{"id","action",…}` → `{"type":"reply"}`, 알림 `{"type":"event"}`.
- AI: 이 PC에서 공식 Codex rust-v0.170.0을 사용자 본인 ChatGPT 계정으로. 로그인 전에는 오프라인 분석기(가짜·샘플).
- 데이터: SQLite(`gloss.db`, 안드로이드와 같은 스키마) + `settings.json`, 사용자 데이터 폴더
  `%LOCALAPPDATA%\Gloss` / `~/Library/Application Support/Gloss` / `$XDG_DATA_HOME/gloss`. 로그인 토큰은 DPAPI/키체인(Linux 개발은 메모리).

## 개발 실행(Linux·Windows·Mac 공통)

JDK 17, Node 22, Python 3.11이 필요하다. 이 PC는 `source desktop/scripts/env.sh`가 다 잡는다(Node는 `~/opt/node`).

```bash
source desktop/scripts/env.sh
python3 desktop/scripts/fetch_codex.py            # 이 PC용 Codex → desktop/runtime/<os>-<arch>/ (커밋 안 함, 없으면 미리보기 분석만)
npm --prefix desktop/ui ci                        # Electron 실행 파일이 안 받아졌으면: (cd desktop/ui && node node_modules/electron/install.js)
GLOSS_DATA_HOME=/tmp/gloss-dev npm --prefix desktop/ui run dev   # UI 빌드 + ./gradlew -p desktop stageLib + Electron
```

실제 데이터 폴더를 건드리지 않으려면 `GLOSS_DATA_HOME`을 꼭 따로 준다.

## 점검

```bash
./gradlew -p desktop test                 # JVM: 공유 단위 테스트 + 저장소·흐름·로그인 시작·실제 Codex app-server 시작
npm --prefix desktop/ui test              # 입력칸 규칙(WordSlots 포팅)·셸 경계·업데이트 고르기
npm --prefix desktop/ui run build && ./gradlew -p desktop stageLib && npm --prefix desktop/ui run smoke
                                          # 실제 Electron+JVM을 headless로: 첫 실행(매체·주제)→오늘의 기사→링크 붙여넣기·구독 벽(가짜 사이트)
                                          # →샘플 기사→팝업→추가→숙어→단어장→복습→설정. 화면은 desktop/build/smoke/*.png
GLOSS_LIVE=1 ./gradlew -p desktop test --tests '*ArticlesFlowTest*'   # 실제 공식 RSS·파비콘(네트워크)
GLOSS_SMOKE_LIVE=1 npm --prefix desktop/ui run smoke                   # 실제 기사 본문 가져오기·BBC 홈 둘러보기까지(네트워크)
```

## Windows 배포 ZIP(이 Linux에서도 만든다)

```bash
./gradlew -p desktop test stageLib && npm --prefix desktop/ui run build
python3 desktop/scripts/package_windows.py        # → desktop/dist/gloss-windows-x64-v<버전>.zip (+ .sha256)
python3 desktop/scripts/verify_package.py desktop/dist/gloss-windows-x64-v<버전>.zip
```

Electron·Temurin JRE·Codex는 SHA-256 고정으로 받는다(`desktop/build/download-cache`). 버전은 `ui/package.json`과 `build.gradle.kts`를 같이 올린다.
