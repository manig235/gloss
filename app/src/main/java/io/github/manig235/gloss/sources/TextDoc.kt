package io.github.manig235.gloss.sources

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Article
import java.security.MessageDigest

/**
 * "글 문서": 다른 앱·웹에서 사용자가 고른 글을 기사처럼 저장해 읽기 화면으로 연다
 * (안드로이드 선택 메뉴 "Gloss로 분석"·주소 없는 공유, PC gloss://text).
 *
 * - 기사 표(articles)를 그대로 쓴다. 주소 자리에는 글 내용으로 만든 내부 주소([URL_PREFIX] + 해시)를 넣는다 —
 *   마이그레이션 없이, 같은 글을 다시 보내면 같은 문서가 열린다. 이 주소는 밖으로 열지 않는다(원문 보기·카드 URL에 쓰지 않음).
 * - 받은 글은 제어문자를 빼고 [MAX_CHARS]자까지만 받는다.
 * - 짧은 글([AUTO_ADD_MIN_WORDS]단어 미만)은 어려운 단어 자동 추가를 하지 않는다 — 단어 하나·짧은 문장을 보러 온 것.
 */
object TextDoc {
    const val SOURCE_ID = "text"
    const val URL_PREFIX = "gloss-text:"
    /** 홈 목록·읽기 화면 머리에 보일 출처 이름. */
    const val DISPLAY_NAME = "보낸 글"
    const val MAX_CHARS = 20_000
    const val AUTO_ADD_MIN_WORDS = 150
    /** 이보다 짧으면(단어 몇 개) 읽기 화면에 "문장째 보내면…" 안내를 보인다. */
    const val SHORT_WORDS = 8

    fun isTextDoc(url: String?): Boolean = url != null && url.startsWith(URL_PREFIX)

    /** 정리: 줄바꿈 통일, 탭은 공백, 그 밖의 제어문자는 뺀다, [MAX_CHARS]자까지. 글자가 하나도 없으면 null. */
    fun clean(raw: String?): String? {
        if (raw == null) return null
        val sb = StringBuilder(minOf(raw.length, MAX_CHARS))
        var i = 0
        while (i < raw.length && sb.length < MAX_CHARS) {
            val ch = raw[i]
            when {
                ch == '\r' -> { sb.append('\n'); if (i + 1 < raw.length && raw[i + 1] == '\n') i++ }
                ch == '\n' || ch == '\u2028' || ch == '\u2029' -> sb.append('\n')
                ch == '\t' -> sb.append(' ')
                ch.isISOControl() || ch == '\uFEFF' -> {}
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString().trim().takeIf { s -> s.any { it.isLetter() } }
    }

    /**
     * 문단 나누기. 빈 줄이 있으면 빈 줄 기준(문단 안 줄바꿈은 공백). 없으면 줄마다 문단이되, 메일·PDF처럼 줄마다 끊긴 글은
     * 잇는다: 앞 줄이 문장 끝(. ! ? : 따옴표)이 아니고, 다음 줄이 소문자로 시작하거나 앞 줄이 긴 줄([WRAPPED_LINE]자 이상)일 때.
     * 짧은 제목 줄은 그대로 한 문단. 공백은 하나로, 빈 문단은 뺀다.
     */
    fun paragraphs(text: String): List<String> {
        val squash = { s: String -> s.replace(WHITESPACE, " ").trim() }
        if (BLANK_LINE.containsMatchIn(text)) return text.split(BLANK_LINE).map(squash).filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var lastLine = ""
        for (line in text.split('\n').map(squash).filter { it.isNotEmpty() }) {
            val prev = out.lastOrNull()
            val wrapped = prev != null && prev.last() !in SENTENCE_END &&
                (line.first().isLowerCase() || lastLine.length >= WRAPPED_LINE)
            if (wrapped) out[out.size - 1] = "$prev $line" else out += line
            lastLine = line
        }
        return out
    }

    /** 이 길이를 넘는 줄이 문장 끝 없이 끝나면 줄바꿈으로 끊긴 문단으로 본다. */
    private const val WRAPPED_LINE = 50

    fun wordCount(paragraphs: List<String>): Int =
        paragraphs.sumOf { p -> p.split(' ').count { w -> w.any { it.isLetter() } } }

    /** 제목: 첫 문단의 첫 문장(길면 앞 60자 + …). */
    fun title(paragraphs: List<String>): String {
        val first = paragraphs.firstOrNull().orEmpty()
        val sentence = FIRST_SENTENCE.find(first)?.value?.trim() ?: first
        return if (sentence.length <= 60) sentence else sentence.take(60).trimEnd() + "…"
    }

    /** 글 내용으로 만든 내부 주소(같은 글 → 같은 주소). */
    fun urlFor(paragraphs: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(paragraphs.joinToString("\n").toByteArray(Charsets.UTF_8))
        return URL_PREFIX + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    /** 받은 글을 저장하고 문서 id를 돌려준다(같은 글이면 기존 문서). 쓸 글이 없으면 null. IO 스레드에서 부른다. */
    fun save(raw: String?): Long? {
        val text = clean(raw) ?: return null
        val paras = paragraphs(text).ifEmpty { return null }
        return Graph.articles.insert(
            Article(url = urlFor(paras), sourceId = SOURCE_ID, title = title(paras), byline = null, publishedAt = null),
            paras,
        )
    }

    private val BLANK_LINE = Regex("\n[ \u00A0]*\n")
    private val WHITESPACE = Regex("\\s+")
    private val FIRST_SENTENCE = Regex("^.+?[.!?](?=\\s|$)")
    private val SENTENCE_END = setOf('.', '!', '?', ':', '"', '”', '’', '\'', ')', ']')
}
