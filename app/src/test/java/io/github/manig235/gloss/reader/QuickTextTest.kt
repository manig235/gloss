package io.github.manig235.gloss.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTextTest {

    @Test fun upToFourWordsIsShort() {
        assertEquals("mitigate", QuickText.clean("mitigate"))
        assertEquals("take into account", QuickText.clean("take into account"))
        assertEquals("in the wake of", QuickText.clean("in the wake of"))
        assertEquals(QuickText.MAX_WORDS, QuickText.wordCount("in the wake of"))
        // 다섯 단어부터는 읽기 화면.
        assertNull(QuickText.clean("in the wake of it"))
        assertFalse(QuickText.isShort("one two three four five"))
        // 기호만 있는 덩어리는 단어로 세지 않는다.
        assertEquals("rock & roll", QuickText.clean("rock & roll"))
        assertEquals(2, QuickText.wordCount("rock & roll"))
    }

    @Test fun quotesAndPunctuationAreTrimmed() {
        assertEquals("mitigate", QuickText.clean("\"mitigate,\""))
        assertEquals("serendipity", QuickText.clean("“serendipity.”"))
        assertEquals("take into account", QuickText.clean("(take  into account)"))
        assertEquals("rizz", QuickText.clean("  rizz!  "))
        // 안쪽 아포스트로피·하이픈은 그대로, 점으로 이은 약어는 끝 점을 둔다.
        assertEquals("don't", QuickText.clean("don't"))
        assertEquals("long-term", QuickText.clean("long-term,"))
        assertEquals("e.g.", QuickText.clean("e.g.,"))
        assertEquals("U.S.", QuickText.clean("(U.S.)"))
        // 특수 공백·보이지 않는 글자.
        assertEquals("take into", QuickText.clean("\u00A0take\u00A0into\u200B\uFEFF"))
    }

    @Test fun lineBreakMeansNotShort() {
        assertNull(QuickText.clean("take\ninto account"))
        assertNull(QuickText.clean("take\u2028into"))
        // 복사할 때 딸려 온 앞뒤 줄바꿈은 상관없다.
        assertEquals("mitigate", QuickText.clean("\nmitigate\r\n"))
    }

    @Test fun severalSentencesAreNotShort() {
        assertNull(QuickText.clean("Hi. Bye."))
        assertNull(QuickText.clean("Really? Yes"))
        // 약어의 점은 문장 끝이 아니다. 문장 하나(4단어까지)면 짧은 글.
        assertEquals("Mr. Smith", QuickText.clean("Mr. Smith"))
        assertEquals("It is raining", QuickText.clean("It is raining."))
    }

    @Test fun linksAndEmailsAreNotShort() {
        assertNull(QuickText.clean("https://www.nytimes.com/2026/12/01/world/x.html"))
        assertNull(QuickText.clean("www.example.com"))
        assertNull(QuickText.clean("nytimes.com"))
        assertNull(QuickText.clean("see nytimes.com/world"))
        assertNull(QuickText.clean("me@example.com"))
    }

    @Test fun needsLatinLetters() {
        assertNull(QuickText.clean(null))
        assertNull(QuickText.clean("   "))
        assertNull(QuickText.clean("안녕하세요"))
        assertNull(QuickText.clean("2026"))
        assertNull(QuickText.clean("!!!"))
        assertEquals("café", QuickText.clean("café"))
        assertTrue(QuickText.isShort("COVID-19"))
    }

    @Test fun tooLongIsNotShort() {
        assertNull(QuickText.clean("x".repeat(QuickText.MAX_CHARS + 1)))
        assertEquals(QuickText.MAX_CHARS, QuickText.clean("x".repeat(QuickText.MAX_CHARS))!!.length)
    }
}
