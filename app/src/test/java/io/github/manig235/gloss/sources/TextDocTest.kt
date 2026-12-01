package io.github.manig235.gloss.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextDocTest {

    @Test fun cleanDropsControlCharsAndCapsLength() {
        assertEquals("Hello\nworld", TextDoc.clean("\uFEFF Hello\r\nworld\u0007 "))
        assertEquals("a b", TextDoc.clean("a\tb"))
        assertNull(TextDoc.clean(null))
        assertNull(TextDoc.clean("  \n 123 !! "))  // 글자가 없다
        assertEquals(TextDoc.MAX_CHARS, TextDoc.clean("x".repeat(TextDoc.MAX_CHARS + 50))!!.length)
    }

    @Test fun paragraphsSplitOnBlankLinesOrLines() {
        // 빈 줄이 있으면 빈 줄 기준, 문단 안 줄바꿈은 공백.
        assertEquals(listOf("First line still first.", "Second one."), TextDoc.paragraphs("First line\nstill first.\n\n  \nSecond   one."))
        // 빈 줄이 없으면 줄마다 문단.
        assertEquals(listOf("One.", "Two!"), TextDoc.paragraphs("One.\nTwo!\n"))
        // 메일·PDF처럼 줄마다 끊긴 글: 문장 끝 없이 끝난 긴 줄, 또는 소문자로 시작하는 다음 줄은 잇는다.
        assertEquals(
            listOf("Officials in Port Hallam said on Tuesday that the council and Mayor Ellison would fund the barriers.", "Critics disagree."),
            TextDoc.paragraphs("Officials in Port Hallam said on Tuesday that the council and\nMayor Ellison would fund the barriers.\nCritics disagree."),
        )
        assertEquals(listOf("A short line that ends without punctuation continues here."), TextDoc.paragraphs("A short line that ends without\npunctuation continues here."))
        // 짧은 제목 줄은 따로.
        assertEquals(listOf("Breaking News", "The council voted."), TextDoc.paragraphs("Breaking News\nThe council voted."))
        assertEquals(listOf("serendipity"), TextDoc.paragraphs("serendipity"))
    }

    @Test fun titleWordsAndAddress() {
        val paras = listOf("Officials ruled out a ceasefire. Talks continue.", "More text here.")
        assertEquals("Officials ruled out a ceasefire.", TextDoc.title(paras))
        assertEquals("A".repeat(60) + "…", TextDoc.title(listOf("A".repeat(80))))
        assertEquals(10, TextDoc.wordCount(paras))
        val url = TextDoc.urlFor(paras)
        assertTrue(TextDoc.isTextDoc(url))
        assertEquals(url, TextDoc.urlFor(paras.toList()))          // 같은 글 → 같은 주소
        assertNotEquals(url, TextDoc.urlFor(listOf("Other text.")))
        assertFalse(TextDoc.isTextDoc("https://example.com/a"))
    }
}
