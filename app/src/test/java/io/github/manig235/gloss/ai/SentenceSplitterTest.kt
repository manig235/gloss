package io.github.manig235.gloss.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class SentenceSplitterTest {

    private fun split(text: String) = SentenceSplitter.split(text).map { text.substring(it.first, it.last + 1) }

    @Test fun simpleSentences() {
        assertEquals(listOf("The war ended.", "Prices rose!", "Why now?"), split("The war ended. Prices rose! Why now?"))
    }

    @Test fun titlesAndInitialsDoNotSplit() {
        assertEquals(
            listOf("Mr. Smith met Dr. Jones in St. Louis.", "John F. Kennedy was there."),
            split("Mr. Smith met Dr. Jones in St. Louis. John F. Kennedy was there."),
        )
    }

    @Test fun dottedAcronyms() {
        assertEquals(listOf("U.S. officials said the U.K. agreed."), split("U.S. officials said the U.K. agreed."))
        assertEquals(listOf("The U.S. President Joe Biden spoke."), split("The U.S. President Joe Biden spoke."))
        assertEquals(listOf("He moved to the U.S.", "The move was quick."), split("He moved to the U.S. The move was quick."))
        assertEquals(listOf("It starts at 5 p.m.", "The doors open early."), split("It starts at 5 p.m. The doors open early."))
    }

    @Test fun decimalsAndNumbers() {
        assertEquals(listOf("Growth was 3.5 percent in No. 2 district.", "It fell 0.2%."), split("Growth was 3.5 percent in No. 2 district. It fell 0.2%."))
    }

    @Test fun quotes() {
        assertEquals(listOf("\"Stop!\" he said.", "She left."), split("\"Stop!\" he said. She left."))
        assertEquals(listOf("He said, \"We will win.\"", "Then he left."), split("He said, \"We will win.\" Then he left."))
        assertEquals(listOf("“It is over,” she said.", "“We lost.”"), split("“It is over,” she said. “We lost.”"))
        assertEquals(listOf("(This was new.)", "Few noticed."), split("(This was new.) Few noticed."))
    }

    @Test fun lowercaseAfterAbbreviationOrEllipsis() {
        assertEquals(listOf("Apple Inc. said it would wait... and see."), split("Apple Inc. said it would wait... and see."))
        assertEquals(listOf("He waited...", "Nothing came."), split("He waited... Nothing came."))
    }

    @Test fun offsetsSkipWhitespaceAndKeepTail() {
        val text = "  First one.   Second without end"
        val spans = SentenceSplitter.split(text)
        assertEquals(listOf(2 until 12, 15 until text.length), spans)
        assertEquals(emptyList<IntRange>(), SentenceSplitter.split("   "))
    }

    @Test fun noSpaceAfterPeriodDoesNotSplit() {
        assertEquals(listOf("Visit example.com today, e.g.,now."), split("Visit example.com today, e.g.,now."))
    }
}
