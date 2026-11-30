# 배너 광고 (Google AdMob) — 안드로이드만

기본은 **꺼짐**. 끈 빌드에는 광고 SDK와 광고 ID 권한(`AD_ID`)이 아예 들어가지 않는다(지금까지 배포한 앱과 같다).

## 구조
- 스위치: `gradle.properties`의 `gloss.ads`(또는 `-Pgloss.ads=true`).
  - 끔 → `app/src/noads/java/.../ads/Ads.kt`(아무것도 그리지 않음)
  - 켬 → `app/src/ads/java/.../ads/Ads.kt` + `play-services-ads`·`user-messaging-platform` 의존성
  - 두 파일은 공개 모양(`Ads.ENABLED`, `Ads.start`, `Ads.notices`, `AdBanner`, `AdPrivacyRow`)을 똑같이 유지한다.
- 자리: **홈·단어장 목록 아래 고정 배너**(적응형 앵커 배너). 읽기·복습·단어 상세·책 읽기 화면에는 두지 않는다. 광고를 받기 전이나 못 받으면 자리를 차지하지 않는다.
- 동의: 앱을 열 때 UMP로 동의 정보를 갱신하고, 유럽 등 동의가 필요한 지역이면 동의 창을 띄운 뒤 SDK를 시작한다. 그 지역이면 설정 → 앱 정보에 "광고 개인정보 설정" 줄이 생긴다.
- ID:
  - 개발용(debug) 빌드는 `gloss.ads=true`여도 **항상 Google 테스트 ID**(앱 `ca-app-pub-3940256099942544~3347511713`, 배너 `ca-app-pub-3940256099942544/9214589741`). 개발 중 실제 광고를 보거나 누르면 AdMob 계정이 정지될 수 있다.
  - 배포(release) 빌드는 `gloss.admob.appId`·`gloss.admob.bannerId`를 쓴다. 광고를 켰는데 비었거나 테스트 ID면 빌드가 멈춘다.
  - 두 ID는 비밀이 아니다(APK 안에 그대로 들어간다). `gradle.properties`에 적어 커밋해도 된다.

## 켜기 전에 확인할 것 (2026-12-01 조사)
1. **ChatGPT 로그인 조건.** OpenAI의 "ChatGPT 요금제로 쓰기"는 오픈소스 도구·로컬 개인 프로젝트용이고, "유료이거나 원격으로 호스팅하는 앱"은 대기 신청을 하라고 한다. 광고에 대한 언급은 없다 → 광고 수익이 상업 앱으로 분류될 수 있다. 켜기 전에 OpenAI에 문의(https://openai.com/form/sign-in-with-chatgpt-interest/)하거나 답을 받아 두는 것이 안전하다.
   (https://developers.openai.com/cookbook/articles/sign-in-with-chatgpt)
2. **스토어 등록.** AdMob은 Google Play·Galaxy Store 등 지원 스토어에 올라간 앱만 심사한다. GitHub에서 받는 APK만 있으면 "제한된 광고 게재"라 광고가 거의 나오지 않는다.
   (https://support.google.com/admob/answer/10564477, https://support.google.com/admob/answer/9989980)
3. **개인정보처리방침** 페이지(스토어·AdMob 등록에 필요). 적을 것: 앱은 서버가 없고 기사·단어장은 기기에만 저장, 광고 빌드는 Google AdMob이 광고 ID·기기 정보를 광고 목적으로 처리, 동의 철회는 설정 → 광고 개인정보 설정.
4. **app-ads.txt**: 스토어에 적은 개발자 웹사이트 루트에 AdMob이 주는 한 줄을 올린다(GitHub Pages로 가능).

## 켜는 순서
1. AdMob(https://admob.google.com)에서 앱 추가(Android, 스토어 등록 후 연결) → 앱 ID(`ca-app-pub-…~…`)
2. 광고 단위 추가: 배너 → 광고 단위 ID(`ca-app-pub-…/…`)
3. 유럽 사용자가 있으면 AdMob → 개인정보 보호 및 메시지 → GDPR 메시지를 만들어 게시(UMP가 이 메시지를 띄운다)
4. `gradle.properties`:
   ```
   gloss.ads=true
   gloss.admob.appId=ca-app-pub-…~…
   gloss.admob.bannerId=ca-app-pub-…/…
   ```
5. 개발용 빌드로 테스트 광고가 홈·단어장 아래에 뜨는지 확인 → 배포(docs/release.md). 배포 노트에 "광고가 들어갔어요"를 적는다.

## 끄기
`gloss.ads=false`로 되돌리고 다시 배포하면 SDK까지 빠진다.

## PC 앱
넣지 않는다. AdMob은 모바일 전용이다.
