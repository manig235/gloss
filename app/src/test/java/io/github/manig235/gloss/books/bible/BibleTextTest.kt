package io.github.manig235.gloss.books.bible

import io.github.manig235.gloss.books.BookText
import io.github.manig235.gloss.books.ParagraphKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 실제 자산(app/src/main/assets/bible/)으로 장 읽기·절 찾기·카드 표시를 확인한다. */
class BibleTextTest {
    private val root = File("src/main/assets/bible")

    private fun chapter(id: String, ch: Int) =
        File(root, "text/$id.jsonl").bufferedReader().use { BibleText.chapterLine(it, ch) }!!.let(BibleText::parseChapter)

    private val index by lazy { BibleText.parseIndex(File(root, "books.json").readText()) }

    @Test fun index() {
        assertEquals(66, index.books.size)
        assertEquals(39, index.books.count { it.oldTestament })
        val psa = index.book("PSA")!!
        assertEquals("Psalm", psa.cite)
        assertEquals(150, psa.chapters)
        assertEquals("Genesis", index.book("GEN")!!.cite)
        assertEquals(psa, index.bySlug("bsb/PSA"))
        assertNull(index.bySlug("a-a-milne/winnie-the-pooh"))
        assertTrue(index.attribution.startsWith("The Holy Bible, Berean Standard Bible"))
    }

    @Test fun genesis1() {
        val paras = chapter("GEN", 1)
        assertEquals(ParagraphKind.HEADING, paras[0].kind)
        assertEquals("The Creation", paras[0].text)
        assertEquals("In the beginning God created the heavens and the earth.", paras[1].text)
        // 블록 번호 = 문단 번호(각주 "b"와 맞아야 한다).
        paras.forEachIndexed { i, p -> assertEquals(i, BibleBlock.parse(p.extra)!!.block) }
        val b1 = BibleBlock.parse(paras[1].extra)!!
        assertEquals("p", b1.kind)
        assertEquals(1, b1.verseAt(0))
        // 마지막 절 31이 장 안 어딘가에 있다.
        assertTrue(paras.any { p -> BibleBlock.parse(p.extra)!!.verses.any { it.verse == 31 } })
        assertEquals(1, BookText.segment(paras.map { it.text }).size)
    }

    @Test fun psalm23() {
        val paras = chapter("PSA", 23)
        assertEquals(ParagraphKind.HEADING, paras[0].kind)
        val d = BibleBlock.parse(paras[1].extra)!!
        assertEquals("d", d.kind)
        assertEquals("A Psalm of David.", paras[1].text)
        val q = BibleBlock.parse(paras[2].extra)!!
        assertEquals("q", q.kind)
        assertEquals(paras[2].text.count { it == '\n' } + 1, q.indents.size)
        assertTrue(paras[2].text.startsWith("The LORD is my shepherd;\nI shall not want."))
        // 위치 0은 1절의 이어짐, "He makes me"부터 2절.
        val two = paras[2].text.indexOf("He makes me")
        assertEquals(1, q.verseAt(0))
        assertEquals(1, q.verseAt(two - 1))
        assertEquals(2, q.verseAt(two))
        assertEquals(4, q.verseAt(paras[2].text.indexOf("valley")))
    }

    @Test fun psalm119Segments() {
        val paras = chapter("PSA", 119)
        // ALEPH 같은 \qa 소제목(단계 3)이 22개.
        assertEquals(22, paras.count { BibleBlock.parse(it.extra)!!.level == 3 })
        val words = paras.sumOf { BookText.wordCount(it.text) }
        assertTrue(words > 2000)
        val segs = BookText.segment(paras.map { it.text })
        assertTrue("조각 ${segs.size}", segs.size >= 2)
        // 조각이 문단을 빠짐없이 순서대로 덮는다.
        assertEquals(0, segs.first().first)
        assertEquals(paras.lastIndex, segs.last().last)
        segs.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
        assertTrue(paras.any { p -> BibleBlock.parse(p.extra)!!.verses.any { it.verse == 176 } })
    }

    @Test fun lastChapterAndOutOfRange() {
        File(root, "text/REV.jsonl").bufferedReader().use { assertTrue(BibleText.chapterLine(it, 22) != null) }
        File(root, "text/REV.jsonl").bufferedReader().use { assertNull(BibleText.chapterLine(it, 23)) }
        File(root, "text/JHN.jsonl").bufferedReader().use { BibleText.chapterLine(it, 1)!! }.let(BibleText::parseChapter).let { ps ->
            assertTrue(ps.any { it.text.startsWith("In the beginning was the Word") })
        }
    }

    @Test fun verseAt() {
        val b = BibleBlock(3, "p", null, listOf(VerseMark(0, 3), VerseMark(57, 4), VerseMark(140, 5)), null, emptyList())
        assertEquals(3, b.verseAt(0))
        assertEquals(3, b.verseAt(56))
        assertEquals(4, b.verseAt(57))
        assertEquals(5, b.verseAt(500))
        val cont = BibleBlock(4, "p", null, listOf(VerseMark(30, 9)), 8, emptyList())
        assertEquals(8, cont.verseAt(5))
        assertEquals(9, cont.verseAt(30))
        assertNull(BibleBlock(0, BibleBlock.HEADING, 1, emptyList(), null, emptyList()).verseAt(2))
        // JSON 왕복.
        assertEquals(cont, BibleBlock.parse(cont.toJson()))
    }

    @Test fun cardLabel() {
        assertEquals("Genesis 1:3", BibleText.label(index.book("GEN")!!, 1, 3))
        assertEquals("Psalm 23:1", BibleText.label(index.book("PSA")!!, 23, 1))
        assertEquals("John 1", BibleText.label(index.book("JHN")!!, 1, null))
        assertEquals("편", index.book("PSA")!!.chapterWord)
    }
}
