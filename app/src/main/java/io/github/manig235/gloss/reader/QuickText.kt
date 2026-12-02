package io.github.manig235.gloss.reader

/**
 * 다른 앱에서 받은 글이 "짧은 글"(단어·짧은 구)인지 판정한다(플랫폼 독립, 순수 함수).
 * 짧은 글은 보던 앱 위 작은 뜻 창([QuickMeaningSession])으로, 그 밖(문장 이상·링크)은 지금처럼 읽기 화면(글 문서, sources/TextDoc)으로 연다.
 *
 * 규칙(상수는 모두 여기):
 * - [MAX_WORDS]단어까지. 줄바꿈이 있거나, 문장이 여러 개거나, 링크·메일 주소면 짧은 글이 아니다.
 * - 앞뒤 따옴표·괄호·문장부호는 떼어 낸다. 안쪽 아포스트로피·하이픈은 그대로(don't, long-term),
 *   점으로 이은 약어(e.g., U.S.)는 끝 점을 둔다. 앞뒤 공백·줄바꿈(복사할 때 딸려 온 것)은 판정 전에 뗀다.
 * - 라틴 문자가 하나는 있어야 한다(한국어·숫자만 있는 글은 아니다).
 * - 정리한 글이 [MAX_CHARS]자를 넘으면 아니다(붙여 넣은 긴 토큰 등).
 */
object QuickText {
    /** 짧은 글의 최대 단어 수. */
    const val MAX_WORDS = 4
    /** 짧은 글의 최대 글자 수(정리한 뒤). 가장 긴 영어 단어도 45자 남짓이라 4단어 구에 넉넉하다. */
    const val MAX_CHARS = 80

    /** 짧은 글이면 정리한 글(낱말 사이 공백 하나), 아니면 null. */
    fun clean(raw: String?): String? {
        if (raw == null) return null
        val text = normalize(raw).trim()
        if (text.isEmpty() || '\n' in text) return null
        if (looksLikeLink(text)) return null
        val core = stripEdges(text).replace(SPACES, " ")
        if (core.isEmpty() || core.length > MAX_CHARS || !hasLatin(core)) return null
        if (wordCount(core) > MAX_WORDS) return null
        if (ReaderText.splitSentences(core).size > 1) return null
        return core
    }

    fun isShort(raw: String?): Boolean = clean(raw) != null

    /** 단어 수: 공백으로 나눈 덩어리 중 글자·숫자가 든 것(& — 같은 기호만 있는 덩어리는 세지 않는다). */
    fun wordCount(text: String): Int = text.split(SPACES).count { w -> w.any { it.isLetterOrDigit() } }

    /** 줄바꿈 종류는 '\n' 하나로, 탭·특수 공백은 보통 공백으로, 보이지 않는 글자(폭 없는 공백·BOM·소프트 하이픈·제어문자)는 뺀다. */
    private fun normalize(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch in LINE_BREAKS -> sb.append('\n')
                ch.isWhitespace() -> sb.append(' ')
                ch.isISOControl() || ch.category == CharCategory.FORMAT -> {}
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** 앞뒤의 따옴표·괄호·문장부호를 글자·숫자가 나올 때까지 떼어 낸다. 마지막 낱말 안에 점이 있으면(e.g., U.S.) 끝 점은 둔다. */
    private fun stripEdges(s: String): String {
        var start = 0
        var end = s.length
        while (start < end && !s[start].isLetterOrDigit()) start++
        while (end > start && !s[end - 1].isLetterOrDigit()) end--
        if (end in (start + 1) until s.length && s[end] == '.') {
            val lastWord = s.substring(s.lastIndexOf(' ', end - 1) + 1, end)
            if ('.' in lastWord) end++
        }
        return s.substring(start, end)
    }

    private fun hasLatin(s: String): Boolean =
        s.any { it.isLetter() && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }

    /** 링크(http://… 등 주소, www., nytimes.com 같은 도메인)나 메일 주소가 들어 있나. */
    private fun looksLikeLink(text: String): Boolean =
        SCHEME.containsMatchIn(text) || WWW.containsMatchIn(text) || EMAIL.containsMatchIn(text) ||
            text.split(' ').any { DOMAIN.matches(stripEdges(it)) }

    /** 글 안의 줄바꿈 종류(LF, CR, VT, FF, NEL, 줄·문단 구분자). */
    private const val LINE_BREAKS = "\n\r\u000B\u000C\u0085\u2028\u2029"
    private val SPACES = Regex(" +")
    private val SCHEME = Regex("(?i)\\b[a-z][a-z0-9+.-]*://")
    private val WWW = Regex("(?i)(?<![\\p{L}\\p{N}])www\\.")
    private val EMAIL = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
    /** 주소 없이 쓴 도메인(마지막 칸이 글자 2자 이상: e.g.·U.S.·a.m.은 아니다). 뒤에 경로가 붙어도 된다. */
    private val DOMAIN = Regex("(?i)[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)*\\.[a-z]{2,24}(?:[/?#]\\S*)?")
}
