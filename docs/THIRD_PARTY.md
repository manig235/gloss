# 제3자 자료와 라이선스

Gloss(Apache-2.0)에 함께 배포하거나 빌드에 쓰는 외부 자료.

## 흔한 영어 단어 목록 — `app/src/main/resources/io/github/manig235/gloss/ai/common_words.txt`

- 내용: 빈도순 영어 기본형(lemma) 5000개, 한 줄에 하나. `ai/WordFrequency`가 읽는다(미리 분석에서 뺄 흔한 단어 `skipTopN`).
- 원본: [IlyaSemenov/wikipedia-word-frequency](https://github.com/IlyaSemenov/wikipedia-word-frequency)
  `results/enwiki-2023-04-13.txt`(영어 위키백과 단어 빈도), **MIT License**, Copyright (c) 2015 Ilya Semenov.
  원본 앞 8만 줄만 썼다.
- 가공(`scripts/build-word-list.py`):
  - 시스템 사전 `/usr/share/dict/american-english`(Debian `wamerican`, SCOWL; 허용적 라이선스)에 소문자로 있는 단어만 남겼다
    (고유명사·약어 제거). 사전 자체는 거르는 데만 썼고 배포하지 않는다.
  - 굴절형(-s, -ed, -ing, 불규칙형)의 빈도를 기본형에 합쳤다. 불규칙형 표는 직접 작성했다.
- 한계: 위키백과 기준이라 album·species·county 같은 백과사전식 단어가 높고 회화 단어가 낮다. 뉴스 읽기용 v0.1 기준으로 충분하다고 보고 썼다.

MIT License 고지(원본 저장소):

```
MIT License

Copyright (c) 2015 Ilya Semenov

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## OpenAI Codex CLI (rust-v0.170.0)

- `libcodex.so`, `libcodex-modehost.so`(빌드 시 생성): 공식 릴리스 바이너리, **Apache-2.0**. 저장소에 커밋하지 않고 `scripts/fetch-codex.sh`로 받는다.
- `codex/` 패키지의 실행·프록시·로그인 코드는 같은 저자의 etl-android(영민이)에서 옮겼다.

## Mozilla Readability.js 0.6.0

- 위치: `app/src/main/assets/readability/Readability.js`(원본 그대로, 수정 없음), 라이선스 원문 `app/src/main/assets/readability/LICENSE.md`.
- **Apache-2.0**, Copyright (c) 2010 Arc90 Inc. npm `@mozilla/readability`.
- 용도: 앱 안 브라우저에서 기사 본문 추출(`sources/`). Gloss 쪽 추출 코드 `assets/readability/gloss-extract.js`는 이 저장소(Apache-2.0).

## Montage (Wanted 디자인 시스템) — `com.github.wanteddev:montage-android`

- **MIT License**, Wanted Lab. JitPack으로 받는 빌드 의존성(저장소에 포함하지 않음). 모든 화면의 컴포넌트·색·글꼴 토큰.

## AndroidX / Jetpack Compose / Kotlin coroutines / Material Components

- **Apache-2.0**. Gradle 의존성(저장소에 포함하지 않음).

## 매체 로고·파비콘

앱에 넣지 않는다. 실행 시 각 매체 사이트에서 직접 받아 폰에 캐시한다(`sources/FaviconLoader`).

## 영한사전·발음기호·굴절형 — `app/src/main/assets/dict/` (`en_ko.tsv.gz`, `ipa.tsv.gz`, `forms.tsv.gz`)

- 원본: 위키낱말사전(Wiktionary) — 한국어 위키낱말사전의 영어 표제어 뜻풀이, 영어 위키낱말사전의 한국어 번역.
  [kaikki.org](https://kaikki.org)의 wiktextract 추출본(Tatu Ylonen, "Wiktextract: Wiktionary as Machine-Readable Structured Data", LREC 2022)을 썼다.
- 라이선스: **CC BY-SA 4.0**(위키낱말사전 본문). 이 사전 파일은 앱 코드(Apache-2.0)와 별개로 CC BY-SA 4.0을 따른다.
  출처: https://ko.wiktionary.org , https://en.wiktionary.org — 각 항목의 기여자 목록은 해당 위키 문서 기록에 있다.
- 가공: `scripts/build-dict.py`(표제어마다 뜻 최대 4줄, 한국어 뜻풀이 우선, 없으면 영어판의 한국어 번역).
  발음기호(미국식 우선)와 굴절형→원형(복수형·과거형·과거분사 등)은 영어 위키낱말사전에서 추렸다(`--ipa-forms`).

## 성경 본문 — `app/src/main/assets/bible/` (Berean Standard Bible)
- 원본: https://bereanbible.com/bsb_usfm.zip (USFM, 66권, 본문·각주 같은 판). **퍼블릭 도메인**(2023-04-30부터, https://berean.bible/terms.htm).
- 앱에 표시할 권장 출처 문구(`books.json`의 `attribution`):
  "The Holy Bible, Berean Standard Bible, BSB is produced in cooperation with Bible Hub, Discovery Bible, OpenBible.com, and the Berean Bible Translation Committee. This text of God's Word has been dedicated to the public domain."
- 만들기: `scripts/fetch-bsb.sh`(zip을 `.cache/bsb/`에 받아 확인 → 빈 임시 디렉터리에 풀기 → `scripts/bsb_convert.py`로 변환·검사). 만든 자산은 커밋한다(빌드에 네트워크 불필요).
- 모양(자세한 설명은 `scripts/bsb_convert.py` 맨 위):
  - `books.json` 권 목록(`id` USFM 코드, `en`, `ko` 개역개정 이름, `t` OT/NT, `ch` 장 수, `vc` 장마다 마지막 절, 시편만 `cite: "Psalm"`)·출처 문구.
  - `text/<코드>.jsonl` 한 줄 = 한 장(1장이 첫 줄). 줄 = 블록 배열: 소제목 `{"h","l"}` / 문단 `{"k","t","v":[[위치,절]],"c","in"}`.
    시는 연(`\b`로 나뉜 묶음) 하나를 문단 하나로, 줄 사이 `\n`, 줄마다 들여쓰기 `in`.
  - `notes/<코드>.jsonl` 같은 줄 구조의 각주(블록 번호 `b` + 글자 위치 `o` + 절 `v`). 아직 앱에서 안 쓴다.
- 본문은 각주·교차 참조·병행 구절(`\r`)을 뺐고, `\add`(번역자가 보탠 말) 등은 표시 없이 글자만 남겼다.
- 절 31,086개: 표준 31,102개에서 BSB가 본문에 넣지 않은 16절(마 17:21, 행 8:37 등, 각주로만 있음)이 빠진 수.
