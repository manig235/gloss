package io.github.manig235.gloss.books.bible

import io.github.manig235.gloss.books.NewParagraph
import io.github.manig235.gloss.books.ParagraphKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader

/** 권 하나(books.json). [cite]는 인용할 때 이름("Psalm 23:1"), 없으면 [en]. */
data class BibleBook(
    val id: String,
    val en: String,
    val ko: String,
    val oldTestament: Boolean,
    val chapters: Int,
    val cite: String,
) {
    val slug: String get() = BibleText.SLUG_PREFIX + id
    /** 책 행 제목("Genesis 창세기"). */
    val title: String get() = "$en $ko"
    /** 장을 부르는 말: 시편은 "편", 나머지는 "장". */
    val chapterWord: String get() = if (id == "PSA") "편" else "장"
}

data class BibleIndex(val attribution: String, val books: List<BibleBook>) {
    private val byId = books.associateBy { it.id }
    fun book(id: String): BibleBook? = byId[id]
    fun bySlug(slug: String): BibleBook? = if (slug.startsWith(BibleText.SLUG_PREFIX)) byId[slug.removePrefix(BibleText.SLUG_PREFIX)] else null
}

/** 절 시작 표시: 문단 글자 위치 [offset]에서 [verse]절이 시작한다. */
data class VerseMark(val offset: Int, val verse: Int)

/**
 * 성경 문단의 덧붙임(book_paragraphs.extra JSON)을 읽은 값.
 * - [block]: 자산 장 한 줄 안 블록 번호(소제목 포함). 각주 파일(notes/)의 "b"와 같은 번호 — 각주를 붙일 때 이 값으로 찾는다.
 * - [kind]: p q li d pc, 소제목이면 "h". [level]: 소제목 단계(0=\ms, 1=\s1, 2=\s2, 3=\qa).
 * - [verses]: 절 시작 위치들. [cont]: 위치 0이 앞 절의 이어짐이면 그 절. [indents]: 시·목록 줄마다 들여쓰기(1, 2, 3=오른쪽).
 */
data class BibleBlock(
    val block: Int,
    val kind: String,
    val level: Int?,
    val verses: List<VerseMark>,
    val cont: Int?,
    val indents: List<Int>,
) {
    /** 글자 위치가 든 절: 위치 이하의 마지막 절 시작, 없으면 이어지는 절. */
    fun verseAt(offset: Int): Int? = verses.lastOrNull { it.offset <= offset }?.verse ?: cont

    fun toJson(): String = JSONObject().apply {
        put("b", block)
        put("k", kind)
        level?.let { put("l", it) }
        if (verses.isNotEmpty()) put("v", JSONArray().apply { verses.forEach { put(JSONArray().put(it.offset).put(it.verse)) } })
        cont?.let { put("c", it) }
        if (indents.isNotEmpty()) put("in", JSONArray(indents))
    }.toString()

    companion object {
        const val HEADING = "h"

        fun parse(extra: String?): BibleBlock? {
            if (extra.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(extra)
                BibleBlock(
                    block = o.optInt("b", -1),
                    kind = o.optString("k", "p"),
                    level = if (o.has("l")) o.getInt("l") else null,
                    verses = o.optJSONArray("v")?.let { a -> (0 until a.length()).map { val p = a.getJSONArray(it); VerseMark(p.getInt(0), p.getInt(1)) } }.orEmpty(),
                    cont = if (o.has("c")) o.getInt("c") else null,
                    indents = o.optJSONArray("in")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty(),
                )
            }.getOrNull()
        }
    }
}

/** 성경 자산 읽기(순수 함수 — 단위 테스트에서 자산 파일로 바로 부른다). */
object BibleText {
    const val SOURCE = "bsb"
    const val SLUG_PREFIX = "bsb/"
    /** 장 사이 ord 간격(장 번호 × 이 값이 그 장 첫 ord). 한 장 문단은 이보다 훨씬 적다. */
    const val ORD_STRIDE = 10_000

    fun parseIndex(json: String): BibleIndex {
        val o = JSONObject(json)
        val arr = o.getJSONArray("books")
        val books = (0 until arr.length()).map { i ->
            val b = arr.getJSONObject(i)
            BibleBook(
                id = b.getString("id"), en = b.getString("en"), ko = b.getString("ko"),
                oldTestament = b.optString("t") == "OT", chapters = b.getInt("ch"),
                cite = b.optString("cite").ifBlank { b.getString("en") },
            )
        }
        return BibleIndex(o.optString("attribution"), books)
    }

    /** 권 파일에서 [chapter]장(1부터) 한 줄. 앞 줄들은 읽어 넘기기만 한다. */
    fun chapterLine(reader: BufferedReader, chapter: Int): String? {
        if (chapter < 1) return null
        repeat(chapter - 1) { reader.readLine() ?: return null }
        return reader.readLine()?.takeIf { it.isNotBlank() }
    }

    /**
     * 장 한 줄(블록 배열) → 넣을 문단들. 블록 순서·개수를 그대로 지킨다(문단 번호 = 블록 번호, 각주 "b"와 맞는다).
     * 소제목은 [ParagraphKind.HEADING]. 절 위치·종류·들여쓰기는 extra JSON([BibleBlock]).
     */
    fun parseChapter(line: String): List<NewParagraph> {
        val arr = JSONArray(line)
        return (0 until arr.length()).map { i ->
            val b = arr.getJSONObject(i)
            if (b.has("h")) {
                NewParagraph(b.getString("h"), ParagraphKind.HEADING, BibleBlock(i, BibleBlock.HEADING, b.optInt("l", 1), emptyList(), null, emptyList()).toJson())
            } else {
                // 문단 JSON 모양이 [BibleBlock]과 같으므로 "b"만 더해 그대로 넣는다.
                val extra = JSONObject(b.toString()).apply { remove("t"); put("b", i) }
                NewParagraph(b.getString("t"), ParagraphKind.BODY, extra.toString())
            }
        }
    }

    /** 카드 출처 표시("Genesis 1:3", 절을 모르면 "Genesis 1"). */
    fun label(book: BibleBook, chapter: Int, verse: Int?): String = if (verse != null) "${book.cite} $chapter:$verse" else "${book.cite} $chapter"
}
