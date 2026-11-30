package io.github.manig235.gloss.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookTextTest {
    private fun para(words: Int) = List(words) { "w$it" }.joinToString(" ")

    @Test fun segment_cutsAtParagraphBoundariesNearTarget() {
        val paras = List(40) { para(100) } // 4,000단어
        val segs = BookText.segment(paras)
        // 1,500단어마다: 0..14, 15..29, 남은 1,000단어는 400 이상이라 따로.
        assertEquals(listOf(0..14, 15..29, 30..39), segs)
        assertEquals((0..39).toList(), segs.flatMap { it.toList() })
    }

    @Test fun segment_mergesShortTail() {
        val paras = List(17) { para(100) } // 1,700단어: 꼬리 200단어는 앞에 붙인다
        assertEquals(listOf(0..16), BookText.segment(paras))
    }

    @Test fun segment_longSingleParagraphStaysWhole() {
        val segs = BookText.segment(listOf(para(5000), para(10)))
        assertEquals(listOf(0..1), segs)
        assertTrue(BookText.segment(emptyList()).isEmpty())
    }

    @Test fun clean_normalizesSpaces_keepsLineBreaks() {
        assertEquals("Mr. Smith—yes\nnext line", BookText.clean("  Mr. Smith⁠—⁠yes \n   next   line "))
        assertEquals("‘’", BookText.clean("‘ ’"))
        assertEquals(3, BookText.wordCount(" a  b\nc "))
    }
}
