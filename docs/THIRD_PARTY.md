# 앱에 넣은 제3자 코드

| 이름 | 버전 | 라이선스 | 위치 | 용도 |
|---|---|---|---|---|
| Mozilla Readability.js | 0.6.0 (npm `@mozilla/readability`) | Apache-2.0 (Copyright (c) 2010 Arc90 Inc) | `app/src/main/assets/readability/Readability.js`, 라이선스 원문 `app/src/main/assets/readability/LICENSE.md` | 앱 안 브라우저에서 기사 본문 추출(sources/) |

- Readability.js는 원본 그대로 넣었다(수정 없음). Gloss 쪽 추출 코드는 `assets/readability/gloss-extract.js`(이 저장소, Apache-2.0).
- 매체 로고·파비콘은 앱에 넣지 않는다. 실행 시 각 매체 사이트에서 직접 받아 캐시한다(`sources/FaviconLoader`).
