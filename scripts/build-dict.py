#!/usr/bin/env python3
"""폰 안 영한사전(assets/dict/en_ko.tsv.gz) 만들기.

원본(둘 다 위키낱말사전, CC BY-SA 4.0 — kaikki.org/wiktextract 추출본):
  1) 한국어 위키낱말사전의 영어 표제어(한국어 뜻풀이)  https://kaikki.org/kowiktionary/raw-wiktextract-data.jsonl.gz
  2) 영어 위키낱말사전의 한국어 번역                    https://kaikki.org/dictionary/English/kaikki.org-dictionary-English.jsonl
     (3.4GB라 받으면서 한국어 번역만 추린 JSONL을 입력으로 받는다: {"word","pos","tr":[{"sense","ko"}]})

사용: python3 -I scripts/build-dict.py <ko-wiktionary.jsonl.gz> <en_ko.jsonl> <출력 .tsv.gz>
출력: 한 줄에 `표제어\t품사\t뜻` (표제어마다 최대 4줄, 1)을 먼저).
"""
import gzip, json, re, sys

POS = {"noun": "n.", "verb": "v.", "adj": "adj.", "adv": "adv.", "prep": "prep.", "conj": "conj.",
       "pron": "pron.", "phrase": "phrase", "prep_phrase": "phrase", "intj": "int.", "det": "det.", "num": "num."}
WORD = re.compile(r"^[A-Za-z][A-Za-z '\-.]{0,40}$")


def clean(g: str) -> str:
    g = re.sub(r"\s+", " ", g).strip().rstrip(".").strip()
    return g if 0 < len(g) <= 70 and re.search(r"[가-힣]", g) else ""


def main(ko_path, en_path, out_path):
    entries: dict[str, list[tuple[str, str]]] = {}

    def add(word, pos, gloss):
        if not word or not WORD.match(word) or not gloss:
            return
        lst = entries.setdefault(word, [])
        if len(lst) < 4 and all(g != gloss for _, g in lst):
            lst.append((POS.get(pos or "", ""), gloss))

    with gzip.open(ko_path, "rt", encoding="utf-8") as f:
        for line in f:
            o = json.loads(line)
            if o.get("lang_code") != "en":
                continue
            for s in o.get("senses", [])[:3]:
                for g in s.get("glosses", [])[:1]:
                    add(o.get("word"), o.get("pos"), clean(g))
    ko_words = set(entries)

    with open(en_path, encoding="utf-8") as f:
        for line in f:
            try:
                o = json.loads(line)
            except ValueError:
                continue  # 아직 쓰는 중인 마지막 줄 등
            w = o.get("word")
            if w in ko_words:
                continue  # 한국어 위키낱말사전 뜻풀이가 있으면 그걸 쓴다
            by_sense: dict[str, list[str]] = {}
            for t in o.get("tr", []):
                ko = re.sub(r"\(.*?\)", "", t.get("ko") or "").strip()
                if not ko or not re.search(r"[가-힣]", ko):
                    continue
                by_sense.setdefault(t.get("sense") or "", [])
                if ko not in by_sense[t.get("sense") or ""]:
                    by_sense[t.get("sense") or ""].append(ko)
            for kos in list(by_sense.values())[:3]:
                add(w, o.get("pos"), clean(", ".join(kos[:3])))

    with gzip.open(out_path, "wt", encoding="utf-8", compresslevel=9) as out:
        for w in sorted(entries):
            for pos, g in entries[w]:
                out.write(f"{w}\t{pos}\t{g}\n")
    print(f"headwords {len(entries)} (ko-wiktionary {len(ko_words)})")





def build_ipa_forms(ipa_path, forms_path, out_dir):
    """발음기호(dict/ipa.tsv.gz: 단어\tIPA)와 굴절형(dict/forms.tsv.gz: 형태\t원형\t태그)을 만든다.

    입력은 영어 위키낱말사전 스트림에서 추린 TSV(단어\t품사\tIPA / 형태\t원형\t태그). 소문자 한 단어만 남긴다.
    """
    one = re.compile(r"^[a-z][a-z'\-]{0,29}$")
    ipa = {}
    with open(ipa_path, encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) < 3 or not one.match(p[0]) or p[0] in ipa:
                continue
            v = p[2].split(",")[0].strip()
            if v.startswith("/") and v.endswith("/") and len(v) <= 40:
                ipa[p[0]] = v
    with gzip.open(f"{out_dir}/ipa.tsv.gz", "wt", encoding="utf-8", compresslevel=9) as out:
        for w in sorted(ipa):
            out.write(f"{w}\t{ipa[w]}\n")
    seen = set()
    n = 0
    with open(forms_path, encoding="utf-8") as f, gzip.open(f"{out_dir}/forms.tsv.gz", "wt", encoding="utf-8", compresslevel=9) as out:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) < 3 or not one.match(p[0]) or not one.match(p[1].lower()) or p[0] == p[1].lower():
                continue
            if p[1].lower() not in ipa:  # 발음이 있는 실제 단어의 변형만(옛말·희귀어 제외, 앱 메모리 절약)
                continue
            key = (p[0], p[1].lower(), p[2])
            if key in seen:
                continue
            seen.add(key)
            out.write(f"{p[0]}\t{p[1].lower()}\t{p[2]}\n")
            n += 1
    print(f"ipa {len(ipa)} forms {n}")


if __name__ == "__main__":
    # build-dict.py <ko.jsonl.gz> <en_ko.jsonl> <out.tsv.gz>          → 영한 뜻
    # build-dict.py --ipa-forms <ipa.tsv> <forms.tsv> <out_dir>       → 발음기호·굴절형
    if sys.argv[1] == "--ipa-forms":
        build_ipa_forms(*sys.argv[2:5])
    else:
        main(*sys.argv[1:4])
