#!/usr/bin/env python3
"""BSB(Berean Standard Bible) USFM → 앱 자산(assets/bible/).

원본: https://bereanbible.com/bsb_usfm.zip (2023-04-30부터 퍼블릭 도메인). scripts/fetch-bsb.sh가 받아 풀고 이 스크립트를 부른다.

사용: python3 -I scripts/bsb_convert.py <USFM 디렉터리> <출력 디렉터리(app/src/main/assets/bible)>

출력(모두 UTF-8, 압축 안 함 — APK가 자산을 deflate로 묶으므로 크기는 같고, .gz 이름이 바뀌는 aapt 문제도 없다):
  books.json        권 목록·출처 문구.
  text/GEN.jsonl    권마다 한 파일, **한 줄 = 한 장**(1장이 첫 줄). 앱은 줄을 세며 건너뛰어 그 장 한 줄만 JSON으로 읽는다.
  notes/GEN.jsonl   같은 모양의 각주 파일(한 줄 = 한 장의 각주 배열). 앱은 books/bible/BibleNotes.kt에서 읽는다.

장 한 줄 = 블록 배열. 블록 종류:
  {"h": "The Creation", "l": 1}        소제목. l: 0=\\ms(시편 BOOK I 등), 1=\\s1, 2=\\s2, 3=\\qa(시편 119편 ALEPH)
  {"k": "p", "t": "...", "v": [[0, 1], [63, 2]], "c": 7, "in": [1, 2]}
     k  문단 종류: p(보통 \\p \\m \\lf), q(시: \\q1 \\q2 \\qr 줄 묶음), li(목록 \\li1 \\li2 줄 묶음),
        d(시편 표제 \\d, 기울임), pc(가운데 정렬 \\pc, 비문 등)
     t  본문. 시·목록은 줄 사이에 "\\n".
     v  [글자 위치, 절 번호] — 이 위치에서 새 절이 시작(작은 위첨자 자리). 없으면 생략.
     c  문단이 앞 절의 이어짐으로 시작하면 그 절 번호(위치 0의 절). 문단이 절 표시로 시작하면 생략.
     in q/li만: 줄마다 들여쓰기 1, 2 (3 = 오른쪽 정렬, \\qr "declares the LORD." 같은 줄).
  글자 위치는 Kotlin String 인덱스(UTF-16) 기준. BSB 본문은 모두 BMP 글자라 파이썬 len과 같다(검사함).

각주 한 개: {"b": 블록 번호, "o": 블록 텍스트 안 글자 위치(각주 표시가 붙는 자리), "v": 절 번호 또는 null,
            "fr": "1:3", "t": "Cited in 2 Corinthians 4:6", "s": [["ft","Cited in "],["ref","2 Corinthians 4:6","2CO 4:6"]]}
  s 조각 종류: ft(설명), fqa(대체 번역 — 기울임), ref(다른 구절, 3번째 값이 USFM 참조), fv(각주 안 절 번호).

본문에서 뺀 것: 각주 \\f…\\f*, 교차 참조 \\x…\\x*, 병행 구절 줄 \\r, 머리말(\\id \\h \\toc \\mt).
글자 단위 표시(\\add \\wj \\nd \\w … 등)는 표시만 떼고 글자는 남긴다(\\w 단어|속성\\w* → 단어).
"""
import json, os, re, sys

# (USFM 코드, 영어 이름, 개역개정 한국어 이름, 구약/신약)
BOOKS = [
    ("GEN", "Genesis", "창세기"), ("EXO", "Exodus", "출애굽기"), ("LEV", "Leviticus", "레위기"),
    ("NUM", "Numbers", "민수기"), ("DEU", "Deuteronomy", "신명기"), ("JOS", "Joshua", "여호수아"),
    ("JDG", "Judges", "사사기"), ("RUT", "Ruth", "룻기"), ("1SA", "1 Samuel", "사무엘상"),
    ("2SA", "2 Samuel", "사무엘하"), ("1KI", "1 Kings", "열왕기상"), ("2KI", "2 Kings", "열왕기하"),
    ("1CH", "1 Chronicles", "역대상"), ("2CH", "2 Chronicles", "역대하"), ("EZR", "Ezra", "에스라"),
    ("NEH", "Nehemiah", "느헤미야"), ("EST", "Esther", "에스더"), ("JOB", "Job", "욥기"),
    ("PSA", "Psalms", "시편"), ("PRO", "Proverbs", "잠언"), ("ECC", "Ecclesiastes", "전도서"),
    ("SNG", "Song of Solomon", "아가"), ("ISA", "Isaiah", "이사야"), ("JER", "Jeremiah", "예레미야"),
    ("LAM", "Lamentations", "예레미야애가"), ("EZK", "Ezekiel", "에스겔"), ("DAN", "Daniel", "다니엘"),
    ("HOS", "Hosea", "호세아"), ("JOL", "Joel", "요엘"), ("AMO", "Amos", "아모스"),
    ("OBA", "Obadiah", "오바댜"), ("JON", "Jonah", "요나"), ("MIC", "Micah", "미가"),
    ("NAM", "Nahum", "나훔"), ("HAB", "Habakkuk", "하박국"), ("ZEP", "Zephaniah", "스바냐"),
    ("HAG", "Haggai", "학개"), ("ZEC", "Zechariah", "스가랴"), ("MAL", "Malachi", "말라기"),
    ("MAT", "Matthew", "마태복음"), ("MRK", "Mark", "마가복음"), ("LUK", "Luke", "누가복음"),
    ("JHN", "John", "요한복음"), ("ACT", "Acts", "사도행전"), ("ROM", "Romans", "로마서"),
    ("1CO", "1 Corinthians", "고린도전서"), ("2CO", "2 Corinthians", "고린도후서"),
    ("GAL", "Galatians", "갈라디아서"), ("EPH", "Ephesians", "에베소서"), ("PHP", "Philippians", "빌립보서"),
    ("COL", "Colossians", "골로새서"), ("1TH", "1 Thessalonians", "데살로니가전서"),
    ("2TH", "2 Thessalonians", "데살로니가후서"), ("1TI", "1 Timothy", "디모데전서"),
    ("2TI", "2 Timothy", "디모데후서"), ("TIT", "Titus", "디도서"), ("PHM", "Philemon", "빌레몬서"),
    ("HEB", "Hebrews", "히브리서"), ("JAS", "James", "야고보서"), ("1PE", "1 Peter", "베드로전서"),
    ("2PE", "2 Peter", "베드로후서"), ("1JN", "1 John", "요한일서"), ("2JN", "2 John", "요한이서"),
    ("3JN", "3 John", "요한삼서"), ("JUD", "Jude", "유다서"), ("REV", "Revelation", "요한계시록"),
]
# 인용할 때 권 이름이 다른 경우("Psalm 23:1")
CITE = {"PSA": "Psalm"}

ATTRIBUTION = ("The Holy Bible, Berean Standard Bible, BSB is produced in cooperation with Bible Hub, "
               "Discovery Bible, OpenBible.com, and the Berean Bible Translation Committee. "
               "This text of God's Word has been dedicated to the public domain.")

PARA = {"p": "p", "m": "p", "lf": "p", "pc": "pc", "d": "d"}
LINE = {"q1": ("q", 1), "q2": ("q", 2), "qr": ("q", 3), "li1": ("li", 1), "li2": ("li", 2)}
HEAD = {"ms": 0, "ms1": 0, "s1": 1, "s2": 2, "qa": 3}
SKIP_LINE = {"id", "h", "toc1", "toc2", "toc3", "mt1", "mt", "r", "ide", "rem"}

TOKEN = re.compile(r"\\(\+?[a-z]+[0-9]*\*?)|([^\\]+)")


class Block:
    """만드는 중인 문단/소제목 하나."""

    def __init__(self, kind, cur_verse, level=None):
        self.kind = kind          # p q li d pc / "h"
        self.level = level
        self.text = ""
        self.verses = []          # [위치, 절]
        self.cont = cur_verse     # 위치 0의 절(이어지는 절)
        self.indents = []

    def add(self, s):
        # 공백을 하나로 접으며 붙인다(글자 위치가 처음부터 최종값이 되도록).
        s = re.sub(r"\s+", " ", s)
        if not s:
            return
        if (not self.text or self.text.endswith(("\n", " "))) and s.startswith(" "):
            s = s[1:]
        self.text += s

    def rstrip(self):
        self.text = self.text.rstrip(" ")

    def to_json(self):
        self.rstrip()
        if self.kind == "h":
            return {"h": self.text, "l": self.level}
        o = {"k": self.kind, "t": self.text}
        if self.verses:
            o["v"] = self.verses
        if self.cont is not None and not (self.verses and self.verses[0][0] == 0):
            o["c"] = self.cont
        if self.kind in ("q", "li"):
            o["in"] = self.indents
        return o


def parse_book(path):
    """USFM 한 권 → (장 목록[블록 JSON 목록], 각주 목록[장마다])."""
    chapters, notes = [], []
    blocks, fnotes = None, None
    cur = None           # 지금 쓰는 Block
    verse = None
    pending = []         # 첫 \c 앞에 나온 블록(쓰지 않음)

    def close():
        nonlocal cur
        if cur is not None:
            if cur.text.strip() or cur.verses:
                (blocks if blocks is not None else pending).append(cur.to_json())
            cur = None

    def start(kind, level=None):
        nonlocal cur
        close()
        cur = Block(kind, verse, level)

    with open(path, encoding="utf-8") as f:
        lines = f.read().split("\n")

    for raw in lines:
        line = raw.strip()
        if not line:
            continue
        m = re.match(r"\\([a-z]+[0-9]*)\s?(.*)$", line)
        if not m:
            raise ValueError(f"{path}: 표시 없이 시작하는 줄: {line[:60]}")
        marker, rest = m.group(1), m.group(2)
        if marker in SKIP_LINE:
            continue
        if marker == "c":
            close()
            n = int(rest.split()[0])
            if n != len(chapters) + 1:
                raise ValueError(f"{path}: 장 번호가 건너뜀 {n}")
            blocks, fnotes = [], []
            chapters.append(blocks)
            notes.append(fnotes)
            verse = None
            continue
        if marker == "b":
            close()
            continue
        if marker in HEAD:
            lv = HEAD[marker]
            # 이어진 \qa 두 줄(א / ALEPH)은 한 소제목으로
            if cur is not None and cur.kind == "h" and cur.level == lv == 3:
                cur.add(" ")
            else:
                start("h", lv)
        elif marker == "d" and "\\" not in rest and cur is None and blocks and blocks[-1].get("l") == 0:
            # 시편 "BOOK I" 다음 줄 "Psalms 1–41" → "BOOK I (Psalms 1–41)"
            blocks[-1]["h"] += " (" + re.sub(r"\s+", " ", rest).strip() + ")"
            continue
        elif marker in PARA:
            start(PARA[marker])
        elif marker in LINE:
            kind, ind = LINE[marker]
            if cur is not None and cur.kind == kind:
                cur.rstrip()
                cur.text += "\n"
            else:
                start(kind)
            cur.indents.append(ind)
        else:
            raise ValueError(f"{path}: 모르는 줄 표시 \\{marker}")
        verse = inline(cur, rest, fnotes, blocks, verse)
        if cur.kind == "h" and cur.level != 3:
            close()
    close()
    return chapters, notes


def inline(cur, s, fnotes, blocks, verse):
    """한 줄 안의 글자·표시를 cur에 붙인다. 바뀐 현재 절 번호를 돌려준다."""
    toks = TOKEN.findall(s)
    i = 0
    fn = None          # 만드는 중인 각주
    fnkind = "ft"
    in_x = False
    in_fv = False
    ref_buf = None     # \ref 안 글자
    after_marker = False   # 바로 앞 토큰이 여는 표시였나
    while i < len(toks):
        mk, txt = toks[i]
        i += 1
        prev_marker, after_marker = after_marker, bool(mk) and not mk.endswith("*")
        if mk:
            base = mk.lstrip("+")
            if base == "v":
                # 다음 글자 토큰 앞부분이 절 번호
                _, t = toks[i]
                i += 1
                num, _, after = t.strip().partition(" ")
                verse = int(num)
                cur.rstrip()
                if cur.text and not cur.text.endswith("\n"):
                    cur.text += " "
                cur.verses.append([len(cur.text), verse])
                cur.add(after)
                continue
            if base == "f":
                # "\f + " — 호출자 기호는 버린다
                _, t = toks[i]
                i += 1
                fn = {"b": len(blocks), "o": len(cur.text.rstrip(" ")), "v": verse, "fr": "", "s": []}
                fnkind = "ft"
                continue
            if base == "f*":
                fn["s"] = merge(fn["s"])
                fn["t"] = re.sub(r"\s+", " ", "".join(p[1] + " " if p[0] == "fv" else p[1] for p in fn["s"])).strip()
                if fn["o"] > len(cur.text):
                    fn["o"] = len(cur.text)
                fnotes.append({k: fn[k] for k in ("b", "o", "v", "fr", "t", "s")})
                fn = None
                continue
            if base == "x":
                in_x = True
                continue
            if base == "x*":
                in_x = False
                continue
            if fn is not None:
                if base == "fr":
                    fnkind = "fr"
                elif base in ("ft", "fqa", "fq", "fk", "fl", "fw"):
                    fnkind = "fqa" if base in ("fqa", "fq") else "ft"
                elif base == "fv":
                    in_fv = True
                elif base == "fv*":
                    in_fv = False
                elif base == "ref":
                    ref_buf = ""
                elif base == "ref*":
                    label, _, target = ref_buf.partition("|")
                    fn["s"].append(["ref", label.strip(), target.strip()])
                    ref_buf = None
                # 그 밖 글자 표시(\add 등)는 떼고 글자만
                continue
            # 본문 글자 단위 표시는 떼고 글자만 남긴다
            continue
        # 글자
        if in_x:
            continue
        if fn is not None:
            if ref_buf is not None:
                ref_buf += txt
            elif fnkind == "fr":
                fn["fr"] = txt.strip()
            elif in_fv:
                fn["s"].append(["fv", txt.strip()])
            else:
                # 표시 바로 뒤 공백 하나는 표시의 일부(USFM 규칙)
                if prev_marker and txt.startswith(" "):
                    txt = txt[1:]
                fn["s"].append([fnkind, re.sub(r"\s+", " ", txt)])
            continue
        # \w 단어|lemma="…"\w* → 단어
        if "|" in txt:
            txt = txt.split("|", 1)[0]
        cur.add(txt)
    if fn is not None:
        raise ValueError("각주가 줄 안에서 닫히지 않음: " + s[:80])
    return verse


def merge(parts):
    """같은 종류 조각을 합치고, fv 앞뒤에 공백을 맞춘다."""
    out = []
    for p in parts:
        if p[0] == "fv":
            out.append(["fv", p[1]])
            continue
        if out and out[-1][0] == p[0] and p[0] != "ref":
            out[-1][1] += p[1]
        else:
            out.append(list(p))
    # 앞뒤 공백 정리: 첫 조각 앞, 마지막 조각 뒤
    if out and out[0][0] != "ref":
        out[0][1] = out[0][1].lstrip()
    if out and out[-1][0] != "ref":
        out[-1][1] = out[-1][1].rstrip()
    return [p for p in out if p[0] == "ref" or p[1]]


def main(src, dst):
    os.makedirs(os.path.join(dst, "text"), exist_ok=True)
    os.makedirs(os.path.join(dst, "notes"), exist_ok=True)
    index = []
    total_ch = total_v = total_fn = 0
    for n, (code, en, ko) in enumerate(BOOKS):
        chapters, notes = parse_book(os.path.join(src, code + ".usfm"))
        with open(os.path.join(dst, "text", code + ".jsonl"), "w", encoding="utf-8", newline="\n") as f:
            for ch in chapters:
                f.write(json.dumps(ch, ensure_ascii=False, separators=(",", ":")) + "\n")
        with open(os.path.join(dst, "notes", code + ".jsonl"), "w", encoding="utf-8", newline="\n") as f:
            for ns in notes:
                f.write(json.dumps(ns, ensure_ascii=False, separators=(",", ":")) + "\n")
        vcount = [max((v for b in ch for _, v in b.get("v", [])), default=0) for ch in chapters]
        book = {"id": code, "en": en, "ko": ko, "t": "OT" if n < 39 else "NT", "ch": len(chapters), "vc": vcount}
        if code in CITE:
            book["cite"] = CITE[code]
        index.append(book)
        total_ch += len(chapters)
        total_v += sum(len(b.get("v", [])) for ch in chapters for b in ch)
        total_fn += sum(len(x) for x in notes)
    meta = {
        "version": 1,
        "name": "Berean Standard Bible",
        "abbr": "BSB",
        "attribution": ATTRIBUTION,
        "source": "https://bereanbible.com/bsb_usfm.zip",
        "books": index,
    }
    with open(os.path.join(dst, "books.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(meta, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    print(f"권 {len(index)}, 장 {total_ch}, 절 {total_v}, 각주 {total_fn}")
    check(dst)


def check(dst):
    """만든 자산을 다시 읽어 검사한다. 문제가 있으면 멈춘다."""
    meta = json.load(open(os.path.join(dst, "books.json"), encoding="utf-8"))
    books = meta["books"]
    errs = []
    n_ch = n_v = 0
    chapters = {}
    for b in books:
        lines = open(os.path.join(dst, "text", b["id"] + ".jsonl"), encoding="utf-8").read().splitlines()
        nlines = open(os.path.join(dst, "notes", b["id"] + ".jsonl"), encoding="utf-8").read().splitlines()
        if len(lines) != b["ch"] or len(nlines) != b["ch"]:
            errs.append(f"{b['id']}: 장 줄 수가 다름")
        for ci, (line, nline) in enumerate(zip(lines, nlines), 1):
            blocks = json.loads(line)
            chapters[(b["id"], ci)] = blocks
            n_ch += 1
            last = 0
            for bi, bl in enumerate(blocks):
                t = bl.get("h", bl.get("t"))
                where = f"{b['id']} {ci}장 블록 {bi}"
                if not t or "\\" in t or "|" in t or "  " in t or t != t.strip():
                    errs.append(f"{where}: 이상한 글자 {t[:60]!r}")
                if any(ord(ch) > 0xFFFF for ch in t):
                    errs.append(f"{where}: BMP 밖 글자(UTF-16 위치가 어긋남)")
                if "k" in bl:
                    if bl["k"] in ("q", "li") and len(bl["in"]) != t.count("\n") + 1:
                        errs.append(f"{where}: 줄 수와 들여쓰기 수가 다름")
                    for o, v in bl.get("v", []):
                        if not (0 <= o < len(t)) or v != last + 1 and v <= last:
                            errs.append(f"{where}: 절 위치/순서 이상 {o},{v}")
                        last = max(last, v)
                        n_v += 1
                    if "c" not in bl and not (bl.get("v") and bl["v"][0][0] == 0) and last:
                        errs.append(f"{where}: 위치 0의 절을 알 수 없음")
            for fn in json.loads(nline):
                if not (0 <= fn["b"] < len(blocks)):
                    errs.append(f"{b['id']} {ci}장 각주 블록 번호 이상")
                    continue
                bl = blocks[fn["b"]]
                if fn["o"] > len(bl.get("t", bl.get("h", ""))) or not fn["t"] or "\\" in fn["t"]:
                    errs.append(f"{b['id']} {ci}장 각주 이상 {fn}")
    if len(books) != 66:
        errs.append(f"권 수 {len(books)} != 66")
    if n_ch != 1189:
        errs.append(f"장 수 {n_ch} != 1189")
    if not 31080 <= n_v <= 31110:
        errs.append(f"절 수 {n_v}가 31,08x~31,10x 밖")

    def text(code, ch):
        return "\n".join(bl.get("h", bl.get("t")) for bl in chapters[(code, ch)])

    def has(code, ch, *parts):
        t = text(code, ch)
        for p in parts:
            if p not in t:
                errs.append(f"{code} {ch}: '{p}' 없음")

    # 눈으로 확인할 만한 곳 몇 군데
    has("GEN", 1, "The Creation", "In the beginning God created the heavens and the earth.",
        "And there was evening, and there was morning — the sixth day.")
    has("PSA", 23, "The LORD is my shepherd;\nI shall not want.", "forever.")
    has("PSA", 119, "א ALEPH", "ת TAW", "Your word is a lamp to my feet")
    has("JHN", 1, "In the beginning was the Word", "the Word was God.")
    has("REV", 22, "The grace of the Lord Jesus be with all the saints.", "Amen.")
    if max(v for _, v in chapters[("PSA", 119)][-1]["v"]) != 176:
        errs.append("시편 119편이 176절로 끝나지 않음")
    if errs:
        sys.exit("검사 실패:\n" + "\n".join(errs[:40]))
    print("검사 통과: 66권, 1,189장, 절 %d개, 창 1·시 23·시 119·요 1·계 22 확인" % n_v)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
