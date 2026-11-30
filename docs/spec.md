# Gloss — 설계 (v0.1)

grill-me 세션(2026-11-29)에서 확정한 내용. 바꿀 때는 이 문서도 같이 고친다.

## 한 줄
영문 기사를 읽다가 모르는 단어를 누르면 문맥 뜻이 뜨고 단어장에 쌓인다. 쌓인 단어는 망각곡선에 맞춰 그 기사 문장으로 복습한다.

## 구조
- Android(Kotlin, Jetpack Compose). 디자인은 **Montage**(Wanted 디자인 시스템, https://montage.wanted.co.kr/docs/components) 컴포넌트·토큰만 쓴다.
- **AI는 폰 안에서 공식 Codex CLI를 사용자 본인의 ChatGPT 계정으로 실행**한다. 실행 코드는 `~/etl-android`(영민이)에서 복사해 온다.
- **서버 없음.** 데이터는 전부 폰(SQLite). 오픈소스(Apache-2.0)·무료·기기 안 실행을 유지한다("Sign in with ChatGPT" 오픈소스 경로 조건).
- Codex는 도구가 필요 없다: 셸·웹 검색·커넥터 끄고 읽기 전용 샌드박스. "문단 → JSON" 용도.
- 모델: 기본 "자동" = 계정이 쓸 수 있는 모델 중 가장 빠른 것 + 낮은 추론 강도. 문장 해설만 한 단계 높은 강도. 설정에서 변경 가능.

## 기사
- 첫 실행: 매체 아이콘 격자에서 체크(파비콘을 실행 시 받아오고 이름은 글자로; 공식 로고 번들 금지). 유료(구독 필요 표시: NYT, WSJ, Economist, WaPo …) + 무료(Guardian, BBC, AP, NPR …).
- NYT 선택 시 "서울대생은 학교 메일로 무료 (nytimes.com/passes)" 안내.
- 공통 주제(세계·경제·기술·과학·오피니언·문화)를 한 번 고르고, 설정에서 매체별로 덮어쓸 수 있다.
- 오늘의 기사: 각 매체 공식 RSS → 대표 1편 + 후보 3~4편. 이미 읽은 기사 제외.
- Chrome 등에서 "공유 → Gloss"로 다른 기사 URL도 받는다.
- 앱 안 브라우저(WebView)는 **로그인과 본문 가져오기에만** 쓴다. 본문을 뽑아(Readability) Gloss 자체 읽기 화면으로 보여주고, 뽑은 본문은 폰에 저장(오프라인 재열람).
- 유료 매체 로그인은 그 매체 기사를 처음 열 때 앱 안 브라우저에서. 서버·백그라운드 크롤링 없음.

## 읽기
- 문단 단위 순차 분석(위에서부터). 흔한 단어 상위 2000개(`skipTopN`)를 뺀 단어·숙어를 미리 해설. 누른 기록(taps)은 쌓아 두기만(자동 조정은 나중).
- 짧게 누르기 → 단어 팝업(문맥 뜻·품사·발음·유의어·반의어·예문). 자동 저장하지 않고 팝업의 **"단어장에 추가"** 버튼으로 저장(저장된 단어는 "단어장에서 빼기"). 단어장 단어를 다른 글에서 다시 누르면 다시 만남은 그대로 자동 기록.
- 미리 분석 안 된 단어는 즉석 조회(Codex, 5~10초, 로딩 표시).
- 길게 눌러 끌기 → 숙어 선택 → 숙어 단위 저장.
- 팝업 아래 "문장 해설": 짧은 해석(미리 분석)은 바로, 구조 해설은 팝업을 열 때 만들기 시작해 저장.
- 단어장 단어는 새 기사에서 옅은 밑줄. 다시 누르면 "다시 봤는데 기억 안 남"(Rating.AGAIN, kind=reencounter)으로 복습 앞당김. 안 누르면 기록 없음.

## 복습
- 원래 기사 문장 빈칸 + 문맥 뜻 + 글자 수. **직접 입력.** 단어마다 입력칸 하나(띄어쓰기 안 침, 맞힌 칸은 다음 칸으로, 빈 칸 지우기는 앞 칸으로).
- 힌트 버튼 = 첫 글자 공개 → 맞히면 HARD.
- 정답 = 문장에 나온 형태 그대로. 대소문자 무시. 한 글자 오타(편집 거리 1)는 정답 처리 + HARD.
- 판정: 오답 AGAIN / 힌트·오타 HARD / 정답 GOOD / 빠른 정답(예: 글자 수 기반 기준보다 빠름) EASY. 다음 날짜는 FSRS(-6 기본 파라미터).

## 책 (v0.2, grill-me 2026-11-30)
- 같은 앱 안. 홈 상단 [기사 | 책] 전환(Montage Segmented). 책 탭 = 이어 읽기 카드 → 소설 서재 → 성경.
- 코드는 `books/`(공통·소설), 성경은 `books/bible/`에 모은다(나중에 별도 앱으로 뗄 수 있게).
- **소설**: Standard Ebooks(CC0, 미국 PD)에서 사용자가 누를 때 **앱 코드가** EPUB 한 권을 받는다(Codex·AI 에이전트가 대신 받지 않음 — robots.txt가 막음). 카탈로그는 앱에 하드코딩(OPDS는 후원자 전용). 받으면 바로 파싱해 DB에 넣고 EPUB은 지운다. 책 상세에 "삭제"(본문·분석만 삭제, 카드는 예문을 따로 들고 있어 남음). 대형 책도 받을 때 전부 넣고 진행률 표시, 끝난 편부터 읽기 가능.
- EPUB 주소는 `https://standardebooks.org/ebooks/{경로}/downloads/{경로의 /를 _로}.epub?source=download`. 쿼리 없이 열면 Standard Ebooks가 "받기 시작" 안내 페이지(XHTML)를 주고 그 페이지가 이 주소로 다시 보낸다(구현 중 확인, 2026-11-30).
- 서재 43권(처음 18권 + 2026-11-30에 25권 더함; 목록은 `BookCatalog.launch`가 기준) — 쉬움 18: Pooh 2권, Doctor Dolittle 2권, Alice·Through the Looking-Glass, Oz 2권, Peter and Wendy, The Secret Garden, A Little Princess, The Railway Children, 크리스티 4권(Styles, The Secret Adversary, Poirot Investigates, Roger Ackroyd), 헤밍웨이 2권(A Farewell to Arms, The Sun Also Rises) / 중간 20: A Christmas Carol, 셜록 홈즈 4권, The Great Gatsby, Fitzgerald·Hemingway·O. Henry·Chekhov(Garnett) 단편집, The Invisible Man, The Time Machine, Dubliners, Around the World in Eighty Days, Treasure Island, The Thirty-Nine Steps, Anne of Green Gables, Little Women, Tom Sawyer, Right Ho, Jeeves / 어려움 5: Dr Jekyll and Mr Hyde, Pride and Prejudice, Jane Eyre, Frankenstein, Dracula. 그 밖 후보는 예비 목록(코드에만, 한 줄 옮기면 노출). 책을 더할 때는 Standard Ebooks 사이트를 긁지 않고 공개 GitHub 저장소(`standardebooks/<경로의 /를 _로>`)로 있는지 보고, `GLOSS_TEST_BOOKS=…`로 `RealBookDownloadTest`를 돌려 앱 코드로 받아지는지 확인한다.
- **성경**: BSB(Berean Standard Bible, 2023-04-30 PD). 원본은 `bsb_usfm.zip` 하나(본문·각주 같은 판). 빌드 전 스크립트로 USFM → 앱 자산 변환, 처음엔 각주(`\f…\f*`) 제거·본문만. 문단은 BSB 원래 `\p`, 소제목 `\s1`은 굵게, 절 번호는 작은 위첨자. 권 이름은 영어+한국어(Genesis 창세기), 구약/신약 격자 → 장 격자. 장은 **처음 열 때** 자산에서 그 장만 읽어 DB에 만든다. 권장 출처 문구 전문은 성경 첫 화면 아래, 읽기 화면 머리에는 짧게 한 줄("Berean Standard Bible (BSB) · public domain"). 절 번호는 본문 글자에 끼워 넣지 않고 자리(자간·첫 줄 들여쓰기)만 내어 그린다(단어 위치가 그대로라 누르기·분석이 안 깨짐). 각주(`notes/`)도 같은 방식으로 작은 글자(a, b…, 장마다 차례)만 그리고, 누르면 시트("Genesis 1:3 각주", 대체 번역은 기울임, 다른 구절은 눌러서 그 장·절 문단으로). 설정 "성경 각주 표시"(기본 켬).
- **구조**: 책 → (편: 단편집의 한 편, EPUB 목차에서) → 장(사용자에게 보이는 단위, 목차·이어 읽기 기준) → **조각**(보이지 않는 처리 단위, 약 1,500단어; 저장·로딩·분석·읽은 위치). 화면에서는 끊김 없이 이어진다.
- **DB**: 본문은 책 전용 테이블(`books`, `book_chapters`, `book_paragraphs` 등) — 기사 테이블과 분리. 분석 결과 테이블(`sentences`, `annotations`, `taps`)은 기사와 같이 쓰고 문서 종류 칸을 더한다. 분석 큐·읽기 화면은 "문서 키(종류+id)"를 받는다.
- **읽기 모드**: 장 단위(기본) / 한번에 읽기(장들을 이어 붙임; 성경은 한 권 전체). 읽기 화면 메뉴에서 전환, 책마다 마지막 모드 기억. 읽던 위치(장+문단)는 두 모드 공통. 위치는 스크롤이 멈추고 **그 읽기 화면에서 자리가 실제로 바뀌었을 때만** 저장한다(뒤로 가기 스택에 남았던 읽기 화면이 다시 보이며 옛 자리로 새 위치를 덮어쓰지 않게).
- **읽음**: 장의 마지막 문단이 (스크롤이 멈춘) 화면에 보이면 그 장을 읽음으로 기록(`book_chapters.read_at`, DB v3). 본문이 들어 있다는 `ready`와 따로 — 한번에 읽기로 미리 채워졌거나 빨리 지나친 장은 읽음이 아니다. 성경 장 격자·소설 목차에 표시.
- **받기 실패·중단**: 앱이 꺼져 중단된 받기는 "실패(중단됨)"로 남고, 서재 줄의 "다시 받기" 한 번으로 처음부터 다시 받는다(이어 받기는 안 함 — 큰 책도 받기+넣기 1~2분).
- **분석**: 기사는 지금처럼 전체를 백그라운드로. 책은 화면에 보이는 문단 + 뒤 2개만 큐에 넣고, 빨리 지나친 문단은 건너뛴다(다시 보이면 그때). 결과는 DB에 남아 재열람 시 바로.
- **단편집 목차**: 편 목록 + 검색, 편 누르면 바로 읽기(편=장 하나면 장 단계 숨김).
- **카드 출처**: 카드에 출처 종류·위치를 저장. 표시는 "Alice · 3장" / "Genesis 1:3", 누르면 앱 안에서 그 위치를 연다. CSV URL 칸은 소설=Standard Ebooks 책 페이지, 성경=빈칸.

## PC 앱 (Windows·Mac, 2026-11-30 결정)
- 영민이 Windows(`~/etl-android/desktop`)와 같은 구조: 화면은 Electron + React + 공식 Montage 웹(`@montage-ui/core`), 뒤는 Kotlin/JVM(안드로이드의 플랫폼 독립 코드 공유), 둘 사이는 stdio JSON. 코드는 이 저장소 `desktop/`.
- AI는 PC에서 공식 Codex(rust-v0.170.0)를 사용자 본인 ChatGPT 계정으로 실행. API 키·운영 서버 없음(브라우저용 웹 사이트는 Codex를 못 돌려서 안 함 → 아이폰은 이번 범위 밖).
- OS: Windows x64 + Mac. Mac은 Developer ID 서명·공증(같은 Apple 개발자 계정, "Developer ID Application" 인증서 새로 발급), 빌드는 GitHub Actions의 Mac 머신.
- 범위: 안드로이드와 같은 전부 — 기사(매체·RSS·URL 열기), 책(소설·성경), 단어 팝업·AI 분석, 단어장, 복습. 기사 로그인·본문 추출은 Electron 앱 안 브라우저 창 + Readability(안드로이드 WebView와 같은 방식).
- 데이터는 기기마다 따로(SQLite, 사용자 데이터 폴더). 단어장만 파일 내보내기/가져오기. 자동 동기화는 나중에.
- 알림·트레이 없음: 창을 닫으면 앱도 꺼진다. 복습 개수는 홈에 표시.
- 배포: GitHub Release(`windows-v*`/`mac-v*` 태그, 안드로이드 Latest는 건드리지 않음), 앱이 새 버전 확인.

## 광고 (2026-12-01)
- 안드로이드만, 홈·단어장 아래 고정 배너(Google AdMob). 읽기·복습·책 읽기 화면에는 두지 않는다.
- **기본 꺼짐**(빌드 스위치 `gloss.ads`): 끈 빌드에는 광고 SDK·광고 ID 권한이 없다. 켜기 전 조건(ChatGPT 로그인 오픈소스 조건 확인, 스토어 등록, 개인정보처리방침)과 켜는 법은 `docs/ads.md`.
- PC 앱에는 넣지 않는다.

## 그 밖
- 하루 한 번 알림(시간 사용자 설정, 기본 7:30): "오늘의 기사 + 복습 N개". AI 없이 WorkManager.
- CSV 내보내기(단어, 뜻, 품사, 발음, 유의어, 반의어, 문장, 기사 제목, URL, 저장일; UTF-8 BOM으로 엑셀 호환) + Android 공유 창으로 텍스트 공유(카카오톡 등).
- 앱 자동 업데이트 확인(영민이 방식, GitHub Release).

## 첫 실행 순서
환영 → 매체 체크 → 주제 → 알림 시간 → ChatGPT 로그인 → 오늘의 기사

## 나중에
서울대 도서관(PressReader부터), 공유 이미지 카드, iOS, 미리 분석 기준 자동 조정.

## 하지 않기로 한 것
집 PC/미니 PC 서버, 도서관 대량 크롤링, Claude 구독 연동, 원래 웹페이지 위에 단어 누르기 얹기.
