package io.github.manig235.gloss.books.bible

import io.github.manig235.gloss.books.NewParagraph
import org.json.JSONArray

/** 각주 안 조각. [kind]: ft(설명) fqa(대체 번역, 기울임) ref(다른 구절, [ref]=USFM 참조 "2CO 4:6") fv(각주 안 절 번호). */
data class NoteSeg(val kind: String, val text: String, val ref: String? = null)

/**
 * 각주 하나(assets/bible/notes/<ID>.jsonl). [block]은 장 안 블록 번호(= 문단 extra의 "b"),
 * [offset]은 그 블록 글자 위치 — 각주 표시는 offset-1 글자 바로 뒤에 붙는다. [fr]은 "1:3".
 */
data class BibleNote(val block: Int, val offset: Int, val verse: Int?, val fr: String, val text: String, val segs: List<NoteSeg>)

/** 각주가 가리키는 구절. [chapter]는 1부터, [verse]는 모르면 null. */
data class BibleRef(val book: String, val chapter: Int, val verse: Int?)

/** 각주 읽기(순수 함수는 단위 테스트에서 자산 파일로 바로 부른다). */
object BibleNotes {
    /** (권, 장) → 각주. 장 하나는 많아야 수십 개라 작다. */
    private val cache = object : LinkedHashMap<String, List<BibleNote>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<BibleNote>>?) = size > 64
    }

    /** 각주 파일 한 줄(장 하나) → 각주들. 글자 순서대로(블록, 위치). */
    fun parseChapter(line: String): List<BibleNote> {
        val arr = JSONArray(line)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val s = o.optJSONArray("s")
            val segs = if (s == null) listOf(NoteSeg("ft", o.optString("t"))) else (0 until s.length()).map { j ->
                val a = s.getJSONArray(j)
                NoteSeg(a.getString(0), a.optString(1), if (a.length() > 2) a.getString(2) else null)
            }
            BibleNote(
                block = o.getInt("b"), offset = o.getInt("o"),
                verse = if (o.isNull("v")) null else o.optInt("v"),
                fr = o.optString("fr"), text = o.optString("t"), segs = segs,
            )
        }.sortedWith(compareBy({ it.block }, { it.offset }))
    }

    /** 자산에서 [chapter]장(1부터) 각주. 각주가 없는 장은 빈 목록. */
    fun load(bookId: String, chapter: Int): List<BibleNote> {
        val key = "$bookId:$chapter"
        synchronized(cache) { cache[key] }?.let { return it }
        val notes = runCatching {
            Bible.open("bible/notes/$bookId.jsonl").bufferedReader().use { r ->
                BibleText.chapterLine(r, chapter)?.let(::parseChapter)
            }
        }.getOrNull().orEmpty()
        synchronized(cache) { cache[key] = notes }
        return notes
    }

    /**
     * USFM 참조 → 구절. "2CO 4:6", "ACT 2:17-21"(첫 절), 장이 하나뿐인 권은 "JUD 18"처럼 절만 온다.
     * [chapters]는 권 코드 → 장 수(모르면 null).
     */
    fun parseRef(usfm: String, chapters: (String) -> Int?): BibleRef? {
        val m = REF.matchEntire(usfm.trim()) ?: return null
        val book = m.groupValues[1]
        val n = m.groupValues[2].toInt()
        val verse = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
        val count = chapters(book) ?: return null
        return when {
            verse != null -> BibleRef(book, n, verse).takeIf { n in 1..count }
            count == 1 -> BibleRef(book, 1, n)
            else -> BibleRef(book, n, null).takeIf { n in 1..count }
        }
    }

    /**
     * 장 문단들에서 [verse]절이 시작하는 문단 번호(= 블록 번호). 그 절이 문단 맨 앞이고 바로 위가 소제목이면 소제목부터 보이게
     * 소제목 번호. 못 찾으면 null(장 맨 위).
     */
    fun paragraphForVerse(paragraphs: List<NewParagraph>, verse: Int): Int? {
        val blocks = paragraphs.map { BibleBlock.parse(it.extra) }
        val i = blocks.indexOfFirst { b -> b?.verses?.any { it.verse == verse } == true }
        if (i < 0) return null
        val atStart = blocks[i]!!.verses.first { it.verse == verse }.offset == 0
        return if (atStart && i > 0 && blocks[i - 1]?.kind == BibleBlock.HEADING) i - 1 else i
    }

    private val REF = Regex("""([1-3A-Z]{3}) (\d+)(?::(\d+))?(?:[-–,].*)?""")
}
