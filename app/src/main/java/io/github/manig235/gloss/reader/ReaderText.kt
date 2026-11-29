package io.github.manig235.gloss.reader

import io.github.manig235.gloss.data.Annotation

/**
 * 읽기 화면의 순수 텍스트 로직(안드로이드 의존 없음 → 단위 테스트 대상).
 * 모든 위치는 문단 text 안의 UTF-16 인덱스, end는 포함하지 않는다.
 */

/** 문단 안의 단어 하나. 눌러서 뜻을 볼 수 있는 단위. */
data class Token(val start: Int, val end: Int, val text: String)

/** 문단 안의 [start, end) 범위. */
data class Span(val start: Int, val end: Int) {
    val length: Int get() = end - start
    operator fun contains(offset: Int) = offset in start until end
    fun overlaps(o: Span) = start < o.end && o.start < end
}

object ReaderText {

    // 글자·숫자 덩어리. 안쪽 아포스트로피/하이픈은 한 단어로 본다(don't, long-term).
    private val WORD = Regex("[\\p{L}\\p{N}]+(?:['’\\-][\\p{L}\\p{N}]+)*")
    private val POSSESSIVE = Regex("['’][sS]$")

    /** 문단을 단어로 나눈다. 숫자만 있는 덩어리는 빼고, 소유격 's는 단어에서 떼어 낸다. */
    fun tokenize(text: String): List<Token> {
        val out = ArrayList<Token>()
        for (m in WORD.findAll(text)) {
            var s = m.range.first
            var e = m.range.last + 1
            val raw = m.value
            if (raw.none { it.isLetter() }) continue
            POSSESSIVE.find(raw)?.let { if (raw.length > 2) e -= 2 }
            // 하이픈으로 시작/끝나는 경우는 정규식상 없지만 방어적으로 다듬는다.
            while (s < e && !text[s].isLetterOrDigit()) s++
            while (e > s && !text[e - 1].isLetterOrDigit()) e--
            if (e > s) out += Token(s, e, text.substring(s, e))
        }
        return out
    }

    /** 오프셋을 포함하는 단어. 이진 탐색. */
    fun tokenAt(tokens: List<Token>, offset: Int): Token? {
        var lo = 0
        var hi = tokens.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val t = tokens[mid]
            when {
                offset < t.start -> hi = mid - 1
                offset >= t.end -> lo = mid + 1
                else -> return t
            }
        }
        return null
    }

    // 문장 끝으로 보지 않는 흔한 약어(소문자, 마침표 제외).
    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "mt", "gen", "gov", "sen", "rep", "lt", "col", "capt", "sgt",
        "vs", "etc", "inc", "ltd", "co", "corp", "no", "fig", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep",
        "sept", "oct", "nov", "dec", "u.s", "u.k", "e.g", "i.e", "a.m", "p.m",
    )
    private val CLOSERS = "\"'”’)]»"

    /**
     * 분석 결과(저장된 문장 경계)가 없을 때 쓰는 간단한 문장 나누기.
     * [.!?] 뒤(닫는 따옴표·괄호 포함)에 공백이 오고 다음 글자가 대문자/따옴표/숫자면 끊는다.
     * 반환 범위는 앞뒤 공백을 뺀 문장 본문이다.
     */
    fun splitSentences(text: String): List<Span> {
        val out = ArrayList<Span>()
        var start = 0
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            if (c == '.' || c == '!' || c == '?') {
                var j = i + 1
                while (j < n && (text[j] == '.' || text[j] == '!' || text[j] == '?')) j++
                while (j < n && text[j] in CLOSERS) j++
                val endOfPunct = j
                var k = j
                while (k < n && text[k].isWhitespace()) k++
                val atEnd = k >= n
                val boundary = atEnd || (k > endOfPunct && (text[k].isUpperCase() || text[k].isDigit() || text[k] in "\"“‘'(["))
                if (boundary && !(c == '.' && isAbbreviation(text, i))) {
                    trimmed(text, start, endOfPunct)?.let { out += it }
                    start = k
                    i = k
                    continue
                }
                i = j
                continue
            }
            i++
        }
        if (start < n) trimmed(text, start, n)?.let { out += it }
        return out
    }

    private fun isAbbreviation(text: String, dot: Int): Boolean {
        var s = dot
        while (s > 0 && (text[s - 1].isLetter() || text[s - 1] == '.')) s--
        val word = text.substring(s, dot).lowercase()
        if (word.isEmpty()) return false
        if (word.length == 1 && word[0].isLetter()) return true // 이니셜 (J. Smith)
        return word in ABBREVIATIONS
    }

    /** [start, end)에서 앞뒤 공백을 뺀 범위. 비면 null. */
    fun trimmed(text: String, start: Int, end: Int): Span? {
        var s = start.coerceIn(0, text.length)
        var e = end.coerceIn(s, text.length)
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && text[e - 1].isWhitespace()) e--
        return if (e > s) Span(s, e) else null
    }

    /**
     * 단어장 카드용 문장과 정답 위치를 계산한다.
     * 문장은 앞뒤 공백을 뺀다. 선택이 문장 경계를 넘으면(숙어 드래그) 문장을 선택까지 넓힌다.
     * @return (문장, 문장 안 정답 시작, 끝) — sentence.substring(start, end)는 선택한 부분 문자열과 같다.
     */
    fun cardSpan(paragraph: String, sentenceStart: Int, sentenceEnd: Int, selStart: Int, selEnd: Int): Triple<String, Int, Int> {
        val s0 = minOf(sentenceStart, selStart)
        val e0 = maxOf(sentenceEnd, selEnd)
        val t = trimmed(paragraph, s0, e0) ?: Span(selStart, selEnd)
        val s = minOf(t.start, selStart)
        val e = maxOf(t.end, selEnd)
        return Triple(paragraph.substring(s, e), selStart - s, selEnd - s)
    }

    /** 단어를 덮는 해설 중 가장 짧은 것(단어 해설이 숙어 해설보다 우선). */
    fun coveringAnnotation(annotations: List<Annotation>, start: Int, end: Int): Annotation? =
        annotations.filter { it.start <= start && it.end >= end }.minByOrNull { it.end - it.start }

    /** 드래그한 숙어와 범위가 정확히 같은 해설(앞뒤 공백·구두점 차이는 무시). */
    fun exactAnnotation(annotations: List<Annotation>, start: Int, end: Int): Annotation? =
        annotations.firstOrNull { it.start == start && it.end == end }

    /**
     * 활용형 → 기본형 후보(-s/-es/-ies/-ed/-ied/-ing, 자음 겹침, e 탈락).
     * 정확한 형태소 분석이 아니라 "단어장에 있는 기본형과 맞는가"를 보는 용도라 후보를 넉넉히 만든다.
     */
    fun lemmaCandidates(word: String): List<String> {
        val w = normalize(word)
        val out = LinkedHashSet<String>()
        out += w
        val n = w.length
        if (n > 4 && w.endsWith("ies")) out += w.dropLast(3) + "y"
        if (n > 4 && w.endsWith("ied")) out += w.dropLast(3) + "y"
        if (n > 3 && w.endsWith("es")) { out += w.dropLast(2); out += w.dropLast(1) }
        if (n > 3 && w.endsWith("s") && !w.endsWith("ss")) out += w.dropLast(1)
        if (n > 4 && w.endsWith("ed")) {
            val base = w.dropLast(2)
            out += base; out += base + "e"
            if (isDoubled(base)) out += base.dropLast(1)
        }
        if (n > 4 && w.endsWith("ing")) {
            val base = w.dropLast(3)
            out += base; out += base + "e"
            if (isDoubled(base)) out += base.dropLast(1)
            if (base.endsWith("y")) out += base.dropLast(1) + "ie" // lying → lie
        }
        return out.toList()
    }

    private fun isDoubled(s: String) =
        s.length >= 3 && s[s.length - 1] == s[s.length - 2] && s.last() !in "aeiouwxy"

    fun normalize(word: String): String = word.lowercase().replace('’', '\'')
}

/**
 * 단어장 lemma 집합으로 문단의 "단어장 단어"(옅은 밑줄) 범위를 찾는다.
 * - 해설이 붙은 범위: 해설 lemma가 단어장에 있으면 그 범위
 * - 그 밖의 단어: 소문자 + 활용형 후보가 단어장에 있으면 그 단어
 * - 단어장의 숙어(여러 단어): 연속한 단어가 숙어의 각 단어와 맞으면 그 구간
 */
class DeckMatcher(lemmas: Set<String>) {
    private val words: Set<String>
    private val phrases: List<List<String>>

    init {
        val w = HashSet<String>()
        val p = ArrayList<List<String>>()
        for (l in lemmas) {
            val norm = ReaderText.normalize(l.trim())
            if (norm.isEmpty()) continue
            val parts = norm.split(Regex("\\s+"))
            if (parts.size == 1) w += norm else p += parts
        }
        words = w
        phrases = p
    }

    val isEmpty: Boolean get() = words.isEmpty() && phrases.isEmpty()

    fun containsLemma(lemma: String): Boolean {
        val norm = ReaderText.normalize(lemma.trim())
        return norm in words || phrases.any { it.joinToString(" ") == norm }
    }

    fun matchesWord(word: String): Boolean = ReaderText.lemmaCandidates(word).any { it in words }

    private fun matchesPhraseWord(token: String, lemmaWord: String): Boolean =
        ReaderText.normalize(token) == lemmaWord || lemmaWord in ReaderText.lemmaCandidates(token)

    /** 겹치지 않게 정렬·병합한 밑줄 범위. */
    fun deckSpans(tokens: List<Token>, annotations: List<Annotation>): List<Span> {
        if (isEmpty) return emptyList()
        val spans = ArrayList<Span>()
        for (a in annotations) if (containsLemma(a.info.lemma)) spans += Span(a.start, a.end)
        for (t in tokens) if (matchesWord(t.text)) spans += Span(t.start, t.end)
        for (ph in phrases) {
            if (ph.size > tokens.size) continue
            for (i in 0..tokens.size - ph.size) {
                var ok = true
                for (k in ph.indices) if (!matchesPhraseWord(tokens[i + k].text, ph[k])) { ok = false; break }
                if (ok) spans += Span(tokens[i].start, tokens[i + ph.size - 1].end)
            }
        }
        return merge(spans)
    }

    companion object {
        fun merge(spans: List<Span>): List<Span> {
            if (spans.isEmpty()) return spans
            val sorted = spans.sortedBy { it.start }
            val out = ArrayList<Span>()
            var cur = sorted[0]
            for (i in 1 until sorted.size) {
                val s = sorted[i]
                cur = if (s.start <= cur.end) Span(cur.start, maxOf(cur.end, s.end)) else { out += cur; s }
            }
            out += cur
            return out
        }
    }
}
