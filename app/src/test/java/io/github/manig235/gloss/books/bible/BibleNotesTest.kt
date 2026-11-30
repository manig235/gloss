package io.github.manig235.gloss.books.bible

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 실제 자산(notes/, text/)으로 각주 읽기·위치 맞추기·참조 풀기를 확인한다. */
class BibleNotesTest {
    private val root = File("src/main/assets/bible")
    private val index by lazy { BibleText.parseIndex(File(root, "books.json").readText()) }
    private val chapters: (String) -> Int? = { index.book(it)?.chapters }

    private fun notes(id: String, ch: Int) =
        File(root, "notes/$id.jsonl").bufferedReader().use { BibleText.chapterLine(it, ch) }?.let(BibleNotes::parseChapter).orEmpty()

    private fun chapter(id: String, ch: Int) =
        File(root, "text/$id.jsonl").bufferedReader().use { BibleText.chapterLine(it, ch) }!!.let(BibleText::parseChapter)

    @Test fun genesis1() {
        val n = notes("GEN", 1)
        val first = n.first()
        assertEquals(4, first.block)
        assertEquals(35, first.offset)
        assertEquals(3, first.verse)
        assertEquals("1:3", first.fr)
        assertEquals(listOf(NoteSeg("ft", "Cited in "), NoteSeg("ref", "2 Corinthians 4:6", "2CO 4:6")), first.segs)
        // 표시 위치: 블록 4(= 문단 4) 글자 35 바로 앞이 `light,”`의 끝.
        val para = chapter("GEN", 1)[first.block]
        assertEquals(first.block, BibleBlock.parse(para.extra)!!.block)
        assertTrue(para.text.substring(0, first.offset).endsWith("light,”"))
        // 대체 번역(fqa) 조각.
        assertTrue(n.any { note -> note.segs.any { it.kind == "fqa" && it.text.startsWith("a canopy") } })
    }

    /** 모든 권: 각주 블록이 본문 블록(소제목 아님)이고, 위치가 글자 안이며, 줄바꿈 바로 뒤가 아니다. */
    @Test fun allNotesFitText() {
        var count = 0
        for (b in index.books) {
            val texts = File(root, "text/${b.id}.jsonl").readLines()
            File(root, "notes/${b.id}.jsonl").readLines().forEachIndexed { ci, line ->
                if (line.isBlank()) return@forEachIndexed
                val paras = BibleText.parseChapter(texts[ci])
                for (n in BibleNotes.parseChapter(line)) {
                    val p = paras[n.block]
                    assertNull("${b.id} ${n.fr}", BibleBlock.parse(p.extra)!!.level)
                    assertTrue("${b.id} ${n.fr}", n.offset in 1..p.text.length)
                    assertTrue("${b.id} ${n.fr}", p.text[n.offset - 1] != '\n')
                    count++
                }
            }
        }
        assertTrue(count > 4000)
    }

    @Test fun parseRef() {
        assertEquals(BibleRef("2CO", 4, 6), BibleNotes.parseRef("2CO 4:6", chapters))
        assertEquals(BibleRef("ACT", 2, 17), BibleNotes.parseRef("ACT 2:17-21", chapters))
        assertEquals(BibleRef("JUD", 1, 18), BibleNotes.parseRef("JUD 18", chapters))
        assertEquals(BibleRef("PSA", 23, null), BibleNotes.parseRef("PSA 23", chapters))
        assertNull(BibleNotes.parseRef("XXX 1:1", chapters))
        assertNull(BibleNotes.parseRef("GEN 51:1", chapters))
    }

    @Test fun paragraphForVerse() {
        val gen1 = chapter("GEN", 1)
        // 1절은 소제목 "The Creation" 바로 아래 문단 맨 앞 → 소제목부터.
        assertEquals(0, BibleNotes.paragraphForVerse(gen1, 1))
        // 4절은 문단 4 중간.
        assertEquals(4, BibleNotes.paragraphForVerse(gen1, 4))
        assertNull(BibleNotes.paragraphForVerse(gen1, 99))
    }
}
