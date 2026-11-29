package io.github.manig235.gloss.ai

/**
 * 흔한 영어 단어(기본형) 빈도 순위. 미리 분석에서 뺄 단어(`skipLemmas` = 상위 `skipTopN`)와 읽기 화면의 판단에 쓴다.
 *
 * 데이터: `resources/io/github/manig235/gloss/ai/common_words.txt`(빈도순 기본형 5000개, 한 줄에 하나).
 * 출처·라이선스는 docs/THIRD_PARTY.md, 만드는 방법은 scripts/build-word-list.py.
 *
 * 굴절형은 간단한 규칙(-s/-es/-ies, -ed/-ied, -ing, 자음 겹침, e 탈락, 불규칙 동사·명사·형용사, 비교급, -ly)으로 기본형 후보를 만들어 찾는다.
 * 목록 자체에 있는 단어(예: "evening", "united")는 그 순위를 그대로 쓴다.
 */
object WordFrequency {

    private val ranks: Map<String, Int> by lazy { load() }
    private val ordered: List<String> by lazy { ranks.entries.sortedBy { it.value }.map { it.key } }

    /** 목록 크기. */
    val size: Int get() = ranks.size

    /**
     * 빈도 순위(1 = 가장 흔함). 목록(상위 5000)에 없으면 null.
     * 굴절형은 기본형의 순위를 돌려준다(mitigated → mitigate의 순위, was → be).
     */
    fun rank(word: String): Int? {
        val w = normalize(word) ?: return null
        ranks[w]?.let { return it }
        return lemmaCandidates(w).asSequence().drop(1).mapNotNull { ranks[it] }.minOrNull()
    }

    /**
     * 기본형 추정. 목록에 있는 후보가 있으면 그것(가장 흔한 것), 없으면 규칙으로 추정한 형태.
     * 예: "mitigated" → "mitigate", "studies" → "study", "better" → "good", "ran" → "run".
     */
    fun lemmaGuess(word: String): String {
        val w = normalize(word) ?: return word.trim().lowercase()
        IRREGULAR[w]?.let { return it }
        if (w in ranks) return w
        val found = lemmaCandidates(w).drop(1).filter { it in ranks }.minByOrNull { ranks.getValue(it) }
        return found ?: ruleGuess(w)
    }

    /** 상위 [n]개 기본형(AnalysisQueue가 skipLemmas로 넘긴다). */
    fun topN(n: Int): Set<String> = ordered.take(n.coerceAtLeast(0)).toHashSet()

    /**
     * [word]가 [skip](기본형 집합)에 든 흔한 단어인가. 목록에 그대로 있는 단어는 자기 자신만 보고,
     * 없는 굴절형은 기본형 후보 중 하나라도 [skip]에 있으면 흔한 단어로 본다.
     */
    fun isCommon(word: String, skip: Set<String>): Boolean {
        if (skip.isEmpty()) return false
        val w = normalize(word) ?: return false
        if (w in skip) return true
        if (w in ranks) return false
        return lemmaCandidates(w).any { it in skip }
    }

    /** 단어를 비교용으로 다듬는다: 소문자, 굽은 따옴표 → ', 소유격·축약 제거. 글자가 없으면 null. */
    internal fun normalize(word: String): String? {
        var w = word.trim().lowercase().replace('’', '\'').replace('‘', '\'')
        w = w.trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }.trim('\'', '-')
        if (w.isEmpty() || w.none { it.isLetter() }) return null
        CONTRACTIONS[w]?.let { return it }
        val apostrophe = w.indexOf('\'')
        if (apostrophe > 0) {
            val head = w.substring(0, apostrophe)
            val tail = w.substring(apostrophe + 1)
            w = if (tail == "t" && head.endsWith("n")) head.dropLast(1) else head // didn't → did, it's → it
        }
        return w.takeIf { it.isNotEmpty() }
    }

    /** 기본형 후보(자기 자신 먼저, 가까운 것부터). 순수 함수. */
    internal fun lemmaCandidates(w: String): List<String> {
        val out = ArrayList<String>()
        out += w
        IRREGULAR[w]?.let { out += it }
        if (w !in NO_LEMMA) {
            val n = w.length
            if (w.endsWith("ies") && n > 4) out += w.dropLast(3) + "y"
            if (w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") && n > 3) out += w.dropLast(1)
            if (w.endsWith("es") && n > 3) out += w.dropLast(2)
            if (w.endsWith("ied") && n > 4) out += w.dropLast(3) + "y"
            if (w.endsWith("ed") && n > 3) {
                out += w.dropLast(1)
                out += w.dropLast(2)
                if (n > 4 && w[n - 3] == w[n - 4]) out += w.dropLast(3)
            }
            if (w.endsWith("ing") && n > 5) {
                if (w.endsWith("ying")) out += w.dropLast(4) + "ie"
                out += w.dropLast(3)
                out += w.dropLast(3) + "e"
                if (w[n - 4] == w[n - 5]) out += w.dropLast(4)
            }
            // 비교급·최상급·부사(목록 기본형과 맞출 때만 쓰는 약한 후보)
            if (w.endsWith("ier") && n > 4) out += w.dropLast(3) + "y"
            if (w.endsWith("iest") && n > 5) out += w.dropLast(4) + "y"
            if (w.endsWith("er") && n > 4) {
                out += w.dropLast(2); out += w.dropLast(1)
                if (w[n - 3] == w[n - 4]) out += w.dropLast(3)
            }
            if (w.endsWith("est") && n > 5) {
                out += w.dropLast(3); out += w.dropLast(2)
                if (w[n - 4] == w[n - 5]) out += w.dropLast(4)
            }
            if (w.endsWith("ily") && n > 4) out += w.dropLast(3) + "y"
            if (w.endsWith("ally") && n > 6) out += w.dropLast(4)
            if (w.endsWith("ly") && n > 4) out += w.dropLast(2)
        }
        return out.filter { it.length >= 2 || it == "a" || it == "i" }.distinct()
    }

    /** 목록에 없는 단어의 규칙 추정(e 복원·자음 겹침). */
    internal fun ruleGuess(w: String): String {
        IRREGULAR[w]?.let { return it }
        if (w in NO_LEMMA) return w
        val n = w.length
        fun restore(stem: String): String {
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2] && stem.last() !in "lsfz" && stem.last() !in VOWELS) {
                return stem.dropLast(1)
            }
            return if (ADD_E.any { stem.endsWith(it) }) stem + "e" else stem
        }
        return when {
            w.endsWith("ies") && n > 4 -> w.dropLast(3) + "y"
            w.endsWith("ied") && n > 4 -> w.dropLast(3) + "y"
            w.endsWith("sses") || w.endsWith("xes") || w.endsWith("zes") || w.endsWith("ches") || w.endsWith("shes") -> w.dropLast(2)
            w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") && n > 3 -> w.dropLast(1)
            w.endsWith("eed") -> w
            w.endsWith("ed") && n > 4 -> restore(w.dropLast(2))
            w.endsWith("ing") && n > 5 -> restore(w.dropLast(3))
            else -> w
        }
    }

    private const val VOWELS = "aeiou"

    /** 이 끝으로 끝나는 어간은 -ed/-ing 앞에서 e가 빠진 것으로 본다(mitigat → mitigate, chang → change). */
    private val ADD_E = listOf(
        "at", "iz", "ys", "v", "c", "dg", "ng", "ur", "ud", "uc", "os", "as", "ir", "ar", "bl", "tl", "pl", "dl", "gl",
        "kl", "fl", "zl", "ok", "ib", "id", "um", "in", "ot", "ut", "ul", "ag", "ap", "ak", "ik", "ac", "rs", "rg",
    )

    /** 굴절형처럼 생겼지만 그 자체가 기본형인 단어(scripts/build-word-list.py NO_LEMMA와 같게 유지). */
    private val NO_LEMMA = """
        news always perhaps towards afterwards whereas thus series species means economics physics politics mathematics
        seed feed need speed bleed breed greed shed
        evening morning wedding ceiling during nothing something anything everything king ring spring string thing
        sing bring wing swing sibling darling pudding lightning offspring viking
    """.trim().split(Regex("\\s+")).toHashSet()

    private val CONTRACTIONS = mapOf(
        "won't" to "will", "can't" to "can", "shan't" to "shall", "ain't" to "be", "i'm" to "i",
    )

    /** 불규칙 굴절형 → 기본형(scripts/build-word-list.py와 같은 목록). */
    internal val IRREGULAR: Map<String, String> = """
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
    """.trim().lines().flatMap { line ->
        val (base, forms) = line.trim().split(':')
        forms.split(',').map { it to base }
    }.distinctBy { it.first }.toMap()

    private fun load(): Map<String, Int> {
        val stream = WordFrequency::class.java.getResourceAsStream("common_words.txt")
            ?: return emptyMap()
        return stream.bufferedReader(Charsets.UTF_8).useLines { parse(it) }
    }

    /** 목록 파일(주석 `#` 제외, 한 줄에 하나) → 순위 맵. */
    internal fun parse(lines: Sequence<String>): Map<String, Int> {
        val map = HashMap<String, Int>(8192)
        var rank = 0
        for (raw in lines) {
            val w = raw.trim()
            if (w.isEmpty() || w.startsWith("#")) continue
            rank++
            map.putIfAbsent(w, rank)
        }
        return map
    }
}
