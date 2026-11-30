# 배포

1. `app/build.gradle.kts`의 versionCode·versionName을 올린다(버전 올림은 따로 커밋).
2. `./gradlew testDebugUnitTest assembleRelease` — 서명 키 `~/.android/gloss-release.jks`, 설정 `~/.android/gloss-release.properties`(저장소 밖, chmod 600).
   **키와 설정 파일은 반드시 따로 백업한다.** 잃어버리면 같은 앱으로 업데이트를 낼 수 없다.
3. `cp app/build/outputs/apk/release/app-release.apk ~/shared/gloss-v<버전>.apk && (cd ~/shared && sha256sum gloss-v<버전>.apk > gloss-v<버전>.apk.sha256)`
4. 본문(바뀐 점 + 다운로드 링크 `https://github.com/manig235/gloss/releases/download/v<버전>/gloss-v<버전>.apk`)을 쓰고
   `scripts/github-release.sh <버전> <본문.md>`.
   설치 안내에 "카카오톡 등 앱 안 브라우저 말고 Chrome·삼성 인터넷에서 받기"를 넣는다(앱 안 브라우저는 APK를 덜 받아 "There's a problem parsing the package"가 난다, 2026-11-30 확인).
5. 앱은 실행 시·하루 한 번 `releases/latest`를 확인해 새 버전을 알린다(알림 + 앱 안 팝업, 누르면 APK 직접 다운로드).
