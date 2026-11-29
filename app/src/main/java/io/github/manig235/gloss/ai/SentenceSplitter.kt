package io.github.manig235.gloss.ai

/**
 * 영어 문단을 문장으로 나눈다(결정적, AI 없음). 문장 위치는 LLM에 맡기지 않고 여기서 정한다.
 *
 * 규칙:
 * - `.`, `!`, `?`, `…`(연속 가능) 뒤에 닫는 따옴표·괄호가 붙을 수 있고, 그다음 공백 + 문장 시작(대문자·숫자·여는 따옴표)이 오면 끊는다.
 * - 다음 글자가 소문자면 끊지 않는다(`"Stop!" he said`, `Apple Inc. said`, `U.S. officials`).
 * - 공백 없이 이어지면 끊지 않는다(소수 3.5, `e.g.,`).
 * - 칭호 약어(Mr. Dr. Gen. …)와 한 글자 이니셜(John F. Kennedy) 뒤에서는 끊지 않는다.
 * - 점 찍은 약어(U.S. U.K.) 뒤에 대문자 단어가 와도, 그 단어가 흔한 문장 첫 단어(The, He, But …)가 아니면 끊지 않는다.
 *
 * 결과는 문단 text 안의 [start, end) 범위(앞뒤 공백 제외)이고 순서대로다.
 */
object SentenceSplitter {

    /** 뒤에 대문자가 와도 문장 끝으로 보지 않는 약어(소문자, 점 제외). */
    private val TITLES = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "mt", "ft", "gen", "gov", "sen", "rep", "rev", "hon",
        "lt", "col", "capt", "cpt", "sgt", "maj", "adm", "cmdr", "pres", "supt", "insp", "det", "fr",
        "vs", "v", "approx", "cf", "dept", "univ", "ave", "blvd", "messrs",
    )

    /** 뒤에 숫자가 올 때만 약어로 보는 것(No. 1, Fig. 3, Dec. 5). */
    private val NUMBER_ABBR = setOf(
        "no", "nos", "vol", "fig", "figs", "pp", "art", "op", "ch", "sec", "ca",
        "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sept", "sep", "oct", "nov", "dec",
    )

    /** 점 찍은 약어 뒤에서 새 문장을 시작한다고 볼 만한 흔한 첫 단어. */
    private val SENTENCE_STARTERS = setOf(
        "the", "a", "an", "he", "she", "it", "they", "we", "i", "you", "but", "and", "or", "so", "yet", "in", "on", "at",
        "this", "that", "these", "those", "there", "his", "her", "its", "their", "our", "my", "your", "if", "when",
        "while", "after", "before", "as", "for", "since", "although", "though", "however", "meanwhile", "still",
        "many", "some", "most", "one", "officials", "critics", "analysts", "experts",
    )

    private const val CLOSERS = "\"'”’)]»"
    private const val OPENERS = "\"'“‘([«"

    fun split(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = skipSpace(text, 0)
        var i = start
        val n = text.length
        while (i < n) {
            val c = text[i]
            if (c == '.' || c == '!' || c == '?' || c == '…') {
                var j = i
                while (j < n && (text[j] == '.' || text[j] == '!' || text[j] == '?' || text[j] == '…')) j++
                while (j < n && text[j] in CLOSERS) j++
                // j: 문장 끝 후보 바로 뒤
                if (j < n && text[j].isWhitespace() && isBoundary(text, i, j)) {
                    out += start until trimEnd(text, start, j)
                    start = skipSpace(text, j)
                    i = start
                    continue
                }
                i = j
                continue
            }
            i++
        }
        if (start < n) {
            val end = trimEnd(text, start, n)
            if (end > start) out += start until end
        }
        return out
    }

    /** [punct]는 첫 문장부호 위치, [after]는 닫는 따옴표까지 지난 위치(공백 앞). */
    private fun isBoundary(text: String, punct: Int, after: Int): Boolean {
        val next = skipSpace(text, after)
        if (next >= text.length) return false
        var k = next
        while (k < text.length && text[k] in OPENERS) k++
        if (k >= text.length) return false
        val first = text[k]
        if (first.isLowerCase()) return false
        if (!(first.isUpperCase() || first.isDigit() || k > next)) return false
        if (text[punct] != '.') return true
        // 점 하나로 끝난 경우: 앞 토큰이 약어인지 본다.
        val token = tokenBefore(text, punct)
        if (token.isEmpty()) return true
        val bare = token.trimStart(*OPENERS.toCharArray())
        if (bare.length == 1 && bare[0].isUpperCase()) return false // 이니셜
        val lower = bare.lowercase()
        if (lower in TITLES) return false
        if (lower in NUMBER_ABBR && first.isDigit()) return false
        if (DOTTED.matches(bare)) {
            val nextWord = text.substring(k).takeWhile { it.isLetter() }.lowercase()
            return nextWord in SENTENCE_STARTERS
        }
        return true
    }

    /** U.S, U.K, e.g, a.m 같은 점 찍은 약어(마지막 점 제외). */
    private val DOTTED = Regex("(?:[A-Za-z]\\.)+[A-Za-z]")

    private fun tokenBefore(text: String, punct: Int): String {
        var s = punct
        while (s > 0 && !text[s - 1].isWhitespace()) s--
        return text.substring(s, punct)
    }

    private fun skipSpace(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private fun trimEnd(text: String, start: Int, end: Int): Int {
        var e = end
        while (e > start && text[e - 1].isWhitespace()) e--
        return e
    }
}
