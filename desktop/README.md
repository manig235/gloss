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
                                          # →샘플 기사→팝업→추가→숙어→단어장→복습→보낸 단어(gloss://text, 뜻 창→추가·빼기)·보낸 글(확인 창)
                                          # →책→설정. 화면은 desktop/build/smoke/*.png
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

### Windows 설치 프로그램(.exe)

위에서 만든 ZIP의 내용물을 그대로 설치하는 NSIS 설치 파일. 이 Linux에서 만든다(wine 불필요, `7z` 필요).

```bash
python3 desktop/scripts/package_installer.py      # → desktop/dist/gloss-windows-x64-setup-v<버전>.exe (+ .sha256), 10~15분(LZMA solid)
python3 desktop/scripts/package_installer.py --verify desktop/dist/gloss-windows-x64-setup-v<버전>.exe   # 검사만 다시
```

- 도구: NSIS 3.0.4.1(electron-builder-binaries 묶음의 Linux·Mac용 `makensis`)을 SHA-256 고정으로 받아 임시 폴더에 풀어 쓴다.
  만든 NSIS 스크립트는 `desktop/build/installer/gloss.nsi`에 남는다(원본은 `package_installer.py`의 `script()`).
- 설치: 사용자별(관리자 권한 없음), 기본 `%LOCALAPPDATA%\Programs\Gloss`, 시작 메뉴 바로가기 + (처음 설치 때만) 바탕화면 바로가기,
  "앱 및 기능" 제거 등록(`HKCU\…\Uninstall\Gloss`). 화면 문구는 한국어. 조용한 설치는 `setup.exe /S [/D=폴더]`.
- 업데이트: 새 설치 파일을 실행하면 등록된 폴더에 덮어 설치한다(옛 프로그램 폴더 `jre`·`lib`·`resources` 등을 먼저 지움). Gloss가 실행 중이면 닫으라고 안내한다.
- 제거: 설치한 이름만 지운다. 사용자 데이터 `%LOCALAPPDATA%\Gloss`(단어장·설정·로그인)는 남긴다.
- 만든 뒤 스크립트가 exe를 7z로 풀어 파일 목록·크기·SHA-256이 ZIP과 같은지 검사한다. **Windows에서 실제 설치·제거는 못 해 봤다.**
- 코드 서명이 없어 처음 실행할 때 SmartScreen이 막는다("추가 정보 → 실행").
- 내용물(압축 전)이 1.8GB를 넘으면 멈춘다(NSIS 설치 파일은 2GB 제한).

## Mac 앱(dmg)

arm64(Apple Silicon)와 x64(Intel)를 따로 만든다: `desktop/dist/gloss-mac-<arch>-v<버전>.dmg`. 서명·공증·dmg는 Mac에서만 되고,
보통은 GitHub Actions(`.github/workflows/desktop-release.yml`)가 한다. 인증서 발급·비밀값·릴리스 순서는 `docs/release.md`의 "PC 앱".

```bash
./gradlew -p desktop test stageLib && npm --prefix desktop/ui ci && npm --prefix desktop/ui run build
# 어느 OS에서나: 앱 번들 조립과 구조 검사, 서명 순서 보기
python3 desktop/scripts/package_mac.py --arch arm64 --stage-only      # → desktop/build/mac-arm64/Gloss.app
python3 desktop/scripts/verify_mac_package.py --arch arm64 desktop/build/mac-arm64/Gloss.app
python3 desktop/scripts/package_mac.py --arch arm64 --plan            # codesign 명령을 찍기만
python3 -m unittest discover -s desktop/scripts -p 'test_*.py'
# Mac에서: 서명(인증서 없으면 ad-hoc)·공증·dmg와 실행 검사
MAC_SIGN_IDENTITY="Developer ID Application: … (팀ID)" APPLE_API_KEY_PATH=… APPLE_API_KEY_ID=… APPLE_API_ISSUER=… \
  python3 desktop/scripts/package_mac.py --arch arm64
python3 desktop/scripts/verify_mac_package.py --arch arm64 --signed --team 팀ID --run desktop/dist/gloss-mac-arm64-v<버전>.dmg
```

- 번들: `Gloss.app/Contents/Resources/{app, lib, jre/Contents/Home, runtime/mac-<arch>, gloss.icns}`(`backend.cjs`가 `process.resourcesPath`에서 찾는다).
- 서명: 안쪽부터(jar 안 JNA·sqlite 네이티브 → JRE → Electron 프레임워크·Helper → 앱), hardened runtime + 타임스탬프,
  권한은 `scripts/mac/*.entitlements`(Electron: JIT, JVM: JIT + 라이브러리 검증 끔). Codex는 OpenAI 서명 그대로(`--resign-codex`로 바꿀 수 있음).
- 로그인 토큰은 로그인 키체인(서비스 "Gloss", `MacKeychain.kt`).

### 서명 안 한(ad-hoc) dmg 열기

Developer ID 인증서 없이 만든 dmg는 공증이 없어 처음 열 때 Gatekeeper가 막는다("Apple은 'Gloss'에 악성 코드가 없음을 확인할 수 없습니다").

1. dmg를 열고 Gloss를 응용 프로그램(Applications)으로 끌어 놓는다.
2. Gloss를 한 번 실행해 경고를 닫는다.
3. 시스템 설정 → 개인정보 보호 및 보안 → 아래쪽 "'Gloss'이(가) 차단되었습니다" 옆 **그래도 열기** → 암호 입력.
   (macOS 14 이하는 Finder에서 Control-클릭 → 열기로도 된다.)
4. 그래도 안 되면 터미널: `xattr -dr com.apple.quarantine /Applications/Gloss.app`

ad-hoc 앱은 업데이트할 때마다 키체인 접근을 다시 물을 수 있다("항상 허용"). Developer ID로 서명한 배포본은 이 과정이 없다.
