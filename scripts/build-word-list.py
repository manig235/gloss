#!/usr/bin/env python3
"""흔한 영어 단어(기본형) 상위 N개 목록을 만든다 → app/src/main/resources/.../common_words.txt

원본(MIT): IlyaSemenov/wikipedia-word-frequency, results/enwiki-2023-04-13.txt (소문자 단어 빈도).
걸러내기: 시스템 사전 /usr/share/dict/american-english(SCOWL, 허용적 라이선스)에 소문자로 있는 단어만 남긴다
(고유명사 Moscow·Jim 같은 것, 약어 com·uk 같은 것을 뺀다). 사전은 거르는 데만 쓰고 배포하지 않는다.
기본형 합치기: 굴절형(-s, -es, -ies, -ed, -ing, 불규칙 동사·명사)은 기본형이 목록에 있으면 그 빈도에 더한다.
규칙은 ai/WordFrequency.kt의 inflection 후보와 같다(비교급 -er/-est는 합치지 않는다).

사용: python3 -I scripts/build-word-list.py <enwiki-top.txt> [N=5000] > common_words.txt
  enwiki-top.txt는 원본 파일 앞부분(빈도순 8만 줄이면 충분):
  curl -s https://raw.githubusercontent.com/IlyaSemenov/wikipedia-word-frequency/master/results/enwiki-2023-04-13.txt | head -80000
"""
import sys

IRREGULAR = """
be:am,is,are,was,were,been,being
have:has,had,having
do:does,did,done,doing
go:goes,went,gone
say:says,said
get:got,gotten
make:made
know:knew,known
think:thought
take:took,taken
see:saw,seen
come:came
give:gave,given
find:found
tell:told
become:became
leave:left
feel:felt
bring:brought
begin:began,begun
keep:kept
hold:held
write:wrote,written
stand:stood
hear:heard
mean:meant
meet:met
run:ran
pay:paid
sit:sat
speak:spoke,spoken
lie:lay,lain
lead:led
grow:grew,grown
lose:lost
fall:fell,fallen
send:sent
build:built
understand:understood
draw:drew,drawn
break:broke,broken
spend:spent
rise:rose,risen
drive:drove,driven
buy:bought
wear:wore,worn
choose:chose,chosen
seek:sought
throw:threw,thrown
catch:caught
deal:dealt
win:won
forget:forgot,forgotten
sell:sold
fight:fought
teach:taught
eat:ate,eaten
fly:flew,flown
sing:sang,sung
swim:swam,swum
ride:rode,ridden
shake:shook,shaken
steal:stole,stolen
strike:struck,stricken
hide:hid,hidden
bite:bit,bitten
feed:fed
flee:fled
freeze:froze,frozen
hang:hung
light:lit
shoot:shot
sink:sank,sunk
slide:slid
spin:spun
stick:stuck
sting:stung
swing:swung
tear:tore,torn
wake:woke,woken
weave:wove,woven
withdraw:withdrew,withdrawn
undertake:undertook,undertaken
overcome:overcame
forbid:forbade,forbidden
arise:arose,arisen
bear:bore,borne
bind:bound
bleed:bled
blow:blew,blown
dig:dug
dream:dreamt
drink:drank,drunk
forgive:forgave,forgiven
grind:ground
lend:lent
mislead:misled
shine:shone
sleep:slept
sweep:swept
uphold:upheld
weep:wept
wind:wound
man:men
woman:women
child:children
foot:feet
tooth:teeth
mouse:mice
goose:geese
good:better,best
bad:worse,worst
far:further,farther,furthest,farthest
"""

IRR = {}
for line in IRREGULAR.strip().splitlines():
    base, forms = line.split(":")
    for f in forms.split(","):
        IRR.setdefault(f, base)

# 굴절형처럼 생겼지만 그 자체가 기본형인 단어(WordFrequency.kt NO_LEMMA와 같게 유지).
NO_LEMMA = set("""
news always perhaps towards afterwards whereas thus series species means economics physics politics mathematics
seed feed need speed bleed breed greed shed
evening morning wedding ceiling during nothing something anything everything king ring spring string thing
sing bring wing swing sibling darling pudding lightning offspring viking
""".split())


def candidates(w):
    """굴절형 w의 기본형 후보(가까운 것부터). 비교급은 넣지 않는다."""
    out = []
    if w in IRR:
        out.append(IRR[w])
    if w in NO_LEMMA:
        return out
    n = len(w)
    if w.endswith("ies") and n > 4:
        out.append(w[:-3] + "y")
    if w.endswith("s") and not w.endswith(("ss", "us", "is")) and n > 3:
        out.append(w[:-1])
    if w.endswith("es") and n > 3:
        out.append(w[:-2])
    if w.endswith("ied") and n > 4:
        out.append(w[:-3] + "y")
    if w.endswith("ed") and n > 3:
        out += [w[:-1], w[:-2]]
        if w[-3] == w[-4]:
            out.append(w[:-3])
    if w.endswith("ing") and n > 5:
        if w.endswith("ying"):
            out.append(w[:-4] + "ie")
        out += [w[:-3], w[:-3] + "e"]
        if w[-4] == w[-5]:
            out.append(w[:-4])
    seen, res = set(), []
    for c in out:
        if c != w and c not in seen and len(c) >= 2:
            seen.add(c)
            res.append(c)
    return res


def main():
    src = sys.argv[1]
    limit = int(sys.argv[2]) if len(sys.argv) > 2 else 5000
    lower, upper = set(), set()
    with open("/usr/share/dict/american-english", encoding="utf-8") as f:
        for line in f:
            word = line.strip()
            if not word.isascii() or "'" in word:
                continue
            (lower if word.islower() else upper).add(word.lower())
    counts = {}
    order = []
    with open(src, encoding="utf-8") as f:
        for line in f:
            parts = line.split()
            if len(parts) != 2 or not parts[0].isalpha() or not parts[0].isascii():
                continue
            w, c = parts[0], int(parts[1])
            if w not in counts:
                counts[w] = c
                order.append(w)
    keep = {w for w in order if w in lower or w in IRR}
    # 한 글자 단어는 a, i만.
    keep = {w for w in keep if len(w) > 1 or w in ("a", "i")}
    lemma_count = {}
    for w in order:
        if w not in keep:
            continue
        base = w
        for cand in candidates(w):
            # 기본형이 목록에 있고 굴절형보다 아주 드물지 않을 때만 합친다(united→unite, after→aft 같은 오합 방지).
            if cand in keep and (w in IRR or counts.get(cand, 0) * 20 >= counts[w]):
                base = cand
                break
        base = IRR.get(base, base)
        lemma_count[base] = lemma_count.get(base, 0) + counts[w]
    ranked = sorted(lemma_count.items(), key=lambda kv: -kv[1])[:limit]
    print("# Gloss common English lemmas, most frequent first (one per line).")
    print("# Source: IlyaSemenov/wikipedia-word-frequency enwiki-2023-04-13 (MIT). See docs/THIRD_PARTY.md.")
    for w, _ in ranked:
        print(w)


if __name__ == "__main__":
    main()
