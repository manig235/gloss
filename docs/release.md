# 배포

1. `app/build.gradle.kts`의 versionCode·versionName을 올린다(버전 올림은 따로 커밋).
2. `./gradlew testDebugUnitTest assembleRelease` — 서명 키 `~/.android/gloss-release.jks`, 설정 `~/.android/gloss-release.properties`(저장소 밖, chmod 600).
   **키와 설정 파일은 반드시 따로 백업한다.** 잃어버리면 같은 앱으로 업데이트를 낼 수 없다.
3. `cp app/build/outputs/apk/release/app-release.apk ~/shared/gloss-v<버전>.apk && (cd ~/shared && sha256sum gloss-v<버전>.apk > gloss-v<버전>.apk.sha256)`
4. 본문(바뀐 점 + 다운로드 링크 `https://github.com/manig235/gloss/releases/download/v<버전>/gloss-v<버전>.apk`)을 쓰고
   `scripts/github-release.sh <버전> <본문.md>`.
   설치 안내에 "카카오톡 등 앱 안 브라우저 말고 Chrome·삼성 인터넷에서 받기"를 넣는다(앱 안 브라우저는 APK를 덜 받아 "There's a problem parsing the package"가 난다, 2026-11-30 확인).
5. 앱은 실행 시·하루 한 번 `releases/latest`를 확인해 새 버전을 알린다(알림 + 앱 안 팝업, 누르면 APK 직접 다운로드).

## PC 앱(Windows·Mac)

GitHub Actions `.github/workflows/desktop-release.yml`가 만든다. 태그 `windows-v<버전>` → Windows 설치 파일(.exe)과 ZIP, `mac-v<버전>` → Mac dmg 두 개(arm64·x64).
릴리스는 `--latest=false`로 공개해 안드로이드 앱이 보는 `releases/latest`(`v<버전>`)를 건드리지 않는다(바뀌면 작업이 실패로 알린다).
PC 앱은 시작할 때·6시간마다 자기 OS 태그의 정확한 자산(`gloss-windows-x64-setup-v*.exe`·`gloss-windows-x64-v*.zip`, `gloss-mac-<arm64|x64>-v*.dmg`)만 보고 새 버전을 알린다.

### 내는 순서

1. 버전: `desktop/ui/package.json`(+ `package-lock.json` 맨 위 두 곳)과 `desktop/build.gradle.kts`의 `version`을 같이 올려 커밋한다.
2. 본문: `desktop/releases/<태그>.md`(예: `desktop/releases/mac-v0.2.0.md`)를 써서 커밋한다. 없으면 작업이 멈춘다.
   서명 안 한 Mac 빌드면 본문에 `desktop/README.md`의 "서명 안 한(ad-hoc) dmg 열기"를 넣는다.
3. 태그: `git tag mac-v0.2.0 && git push origin mac-v0.2.0`(Windows는 `windows-v0.2.0`). 같은 커밋에 둘 다 붙여도 된다.
4. Actions에서 "Desktop release"가 테스트 → 빌드·검사 → 릴리스(draft로 올린 뒤 공개)까지 한다. 이미 공개된 같은 태그 릴리스는 바꾸지 않는다.
- 태그 없이 Actions 화면의 "Run workflow"(windows/mac/both)로 돌리면 빌드·검사만 하고 아티팩트로 남긴다(서명 확인용).

### Mac 서명 준비(한 번)

Apple Developer Program 계정(spec: 이미 있는 같은 계정)의 **Account Holder**만 Developer ID 인증서를 만들 수 있다.

1. 인증서 요청(CSR)·키 만들기 — Mac 없이 이 PC에서:
   ```bash
   mkdir -p ~/.apple && cd ~/.apple && umask 077
   openssl req -new -newkey rsa:2048 -nodes -keyout gloss-devid.key -out gloss-devid.csr -subj "/emailAddress=<Apple ID 메일>/CN=Gloss Developer ID/C=KR"
   ```
   (Mac이 있으면 키체인 접근 → 인증서 지원 → "인증 기관에서 인증서 요청" → 디스크에 저장으로 대신할 수 있다.)
2. developer.apple.com → Certificates, IDs & Profiles → Certificates → **+** → **Developer ID Application** → (G2 Sub-CA) → CSR 올리기 → `developerID_application.cer` 받기.
3. p12로 묶기(GitHub 비밀값용, 암호를 정한다):
   ```bash
   openssl x509 -inform der -in developerID_application.cer -out gloss-devid.pem
   openssl pkcs12 -export -legacy -inkey gloss-devid.key -in gloss-devid.pem -name "Gloss Developer ID" -out gloss-devid.p12
   ```
   `-legacy`: macOS `security import`가 OpenSSL 3 기본 암호화를 못 읽는 경우가 있어 옛 방식으로 만든다.
   **`gloss-devid.key`·`.p12`·암호는 저장소 밖에 따로 백업한다**(잃어버리면 새 인증서를 받으면 되지만, 유출되면 developer.apple.com에서 바로 폐기).
4. 팀 ID: developer.apple.com → Membership details의 Team ID(10자리).
5. 공증 자격(둘 중 하나, API 키 권장):
   - App Store Connect → 사용자 및 액세스 → 통합 → App Store Connect API → 팀 키 **+**(액세스: Developer) → `AuthKey_<키ID>.p8`(한 번만 받을 수 있음), 키 ID, Issuer ID.
   - 또는 appleid.apple.com → 로그인 및 보안 → 앱 암호 생성(+ Apple ID 메일).
6. GitHub 비밀값(저장소 Settings → Secrets and variables → Actions, 또는 `gh`):
   ```bash
   gh secret set MAC_CERT_P12_BASE64 --body "$(base64 -w0 ~/.apple/gloss-devid.p12)"
   gh secret set MAC_CERT_PASSWORD                 # p12 암호(입력 창)
   gh secret set APPLE_TEAM_ID --body <팀ID>
   # 공증 A(API 키)
   gh secret set APPLE_API_KEY_P8_BASE64 --body "$(base64 -w0 ~/.apple/AuthKey_<키ID>.p8)"
   gh secret set APPLE_API_KEY_ID --body <키ID>
   gh secret set APPLE_API_ISSUER --body <Issuer ID>
   # 또는 공증 B(Apple ID)
   gh secret set APPLE_ID --body <Apple ID 메일>
   gh secret set APPLE_APP_PASSWORD                # 앱 암호(입력 창)
   ```
7. 인증서가 생기기 전에 Mac 빌드를 서명 없이 내려면 `gh variable set GLOSS_MAC_ALLOW_UNSIGNED --body true`(받은 사람은 Gatekeeper 우회가 필요).
   인증서를 넣은 뒤에는 이 변수를 지운다(`gh variable delete GLOSS_MAC_ALLOW_UNSIGNED`).

Windows는 코드 서명 없이 설치 파일(`package_installer.py`, 사용자별 설치)과 ZIP으로 낸다(SmartScreen "추가 정보 → 실행"). 서명 인증서가 생기면 같은 작업에 더한다.
