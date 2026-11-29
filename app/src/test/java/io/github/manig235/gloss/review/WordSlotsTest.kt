package io.github.manig235.gloss.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordSlotsTest {

    private val idiom = listOf("look", "forward", "to")

    @Test fun splitOnlyOnWhitespace() {
        assertEquals(idiom, WordSlots.split(" look  forward to "))
        assertEquals(listOf("well-known"), WordSlots.split("well-known"))
        assertEquals(listOf("don’t", "mind"), WordSlots.split("don’t mind"))
        assertEquals(listOf("mitigated"), WordSlots.split("mitigated"))
    }

    @Test fun joinWithSingleSpacesSkippingEmpty() {
        assertEquals("look forward to", WordSlots.join(listOf("look", "forward", "to")))
        assertEquals("look to", WordSlots.join(listOf("look", "", " to ")))
        assertEquals("", WordSlots.join(listOf("", "")))
    }

    @Test fun joinedAnswerGradesAsBefore() {
        val typed = WordSlots.join(listOf("Look", "FORWARD", "to"))
        assertEquals(AnswerCheck.Outcome.CORRECT, AnswerCheck.compare(typed, "look forward to"))
    }

    @Test fun wordCheckIsLenientOnCaseQuotesDashesButNotTypos() {
        assertTrue(WordSlots.isWordCorrect("Don't", "don’t"))
        assertTrue(WordSlots.isWordCorrect("well-known", "well‑known"))
        assertFalse(WordSlots.isWordCorrect("forwrd", "forward"))
        assertFalse(WordSlots.isWordCorrect("", "to"))
    }

    @Test fun correctWordAdvances() {
        val e = WordSlots.edit(listOf("loo", "", ""), 0, "look", idiom)
        assertEquals(listOf("look", "", ""), e.slots)
        assertEquals(1, e.focus)
    }

    @Test fun partialOrLastWordStays() {
        assertEquals(0, WordSlots.edit(listOf("lo", "", ""), 0, "loo", idiom).focus)
        assertEquals(2, WordSlots.edit(listOf("look", "forward", "t"), 2, "to", idiom).focus)
    }

    @Test fun deletingIntoCorrectWordDoesNotAdvance() {
        assertEquals(0, WordSlots.edit(listOf("looks", "", ""), 0, "look", idiom).focus)
    }

    @Test fun typedSpaceIsDroppedAndMovesOn() {
        val e = WordSlots.edit(listOf("lok", "", ""), 0, "lok ", idiom)
        assertEquals(listOf("lok", "", ""), e.slots)
        assertEquals(1, e.focus)
    }

    @Test fun spaceOnEmptyBoxIsIgnored() {
        val e = WordSlots.edit(listOf("", "", ""), 0, " ", idiom)
        assertEquals(listOf("", "", ""), e.slots)
        assertEquals(0, e.focus)
    }

    @Test fun spaceInLastBoxIsDropped() {
        val e = WordSlots.edit(listOf("look", "forward", "to"), 2, "to ", idiom)
        assertEquals(listOf("look", "forward", "to"), e.slots)
        assertEquals(2, e.focus)
    }

    @Test fun pasteSpreadsAcrossBoxes() {
        val e = WordSlots.edit(listOf("", "", ""), 0, "look forward to", idiom)
        assertEquals(idiom, e.slots)
        assertEquals(2, e.focus)
        // 칸보다 단어가 많으면 마지막 칸에 붙인다(공백 없이)
        val more = WordSlots.edit(listOf("", ""), 0, "a b c", listOf("x", "y"))
        assertEquals(listOf("a", "bc"), more.slots)
    }

    @Test fun backspaceOnEmptyGoesBack() {
        assertEquals(1, WordSlots.backspaceTarget(listOf("look", "forward", ""), 2))
        assertEquals(2, WordSlots.backspaceTarget(listOf("look", "forward", "t"), 2))
        assertEquals(0, WordSlots.backspaceTarget(listOf(""), 0))
    }
}
