package io.github.manig235.gloss.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocKeyTest {
    @Test fun codesAreStable() {
        // DB doc_kind 칸 값이라 바뀌면 안 된다.
        assertEquals(0, DocKind.ARTICLE.code)
        assertEquals(1, DocKind.BOOK.code)
        assertEquals(DocKind.BOOK, DocKind.of(1))
    }

    @Test fun parseRoundTrip() {
        val k = DocKey.bookSegment(42)
        assertEquals("book:42", k.toString())
        assertEquals(k, DocKey.parse(k.toString()))
        assertEquals(DocKey.article(7), DocKey.parse("ARTICLE:7"))
        assertNull(DocKey.parse("book"))
        assertNull(DocKey.parse("bible:1"))
        assertNull(DocKey.parse("book:x"))
    }

    @Test fun articleAndBookWithSameIdDiffer() {
        val set = setOf(DocKey.article(1), DocKey.bookSegment(1))
        assertEquals(2, set.size)
    }
}
