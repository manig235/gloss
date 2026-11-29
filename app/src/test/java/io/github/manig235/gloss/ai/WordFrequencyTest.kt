package io.github.manig235.gloss.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordFrequencyTest {

    @Test fun listLoadsAboutFiveThousandLemmas() {
        assertTrue(WordFrequency.size in 4900..5100)
        assertEquals(1, WordFrequency.rank("the"))
        assertEquals(5000, WordFrequency.topN(5000).size)
        assertTrue("be" in WordFrequency.topN(10))
    }

    @Test fun inflectionsMapToTheLemmaRank() {
        assertEquals(WordFrequency.rank("be"), WordFrequency.rank("was"))
        assertEquals(WordFrequency.rank("use"), WordFrequency.rank("used"))
        assertEquals(WordFrequency.rank("study"), WordFrequency.rank("studies"))
        assertEquals(WordFrequency.rank("run"), WordFrequency.rank("running"))
        assertEquals(WordFrequency.rank("play"), WordFrequency.rank("Played"))
        assertEquals(WordFrequency.rank("government"), WordFrequency.rank("government’s"))
        assertEquals(WordFrequency.rank("do"), WordFrequency.rank("didn't"))
        assertNotNull(WordFrequency.rank("larger"))
        assertNull(WordFrequency.rank("mitigate"))
        assertNull(WordFrequency.rank("123"))
    }

    @Test fun lemmaGuess() {
        assertEquals("mitigate", WordFrequency.lemmaGuess("mitigated"))
        assertEquals("mitigate", WordFrequency.lemmaGuess("mitigating"))
        assertEquals("mitigate", WordFrequency.lemmaGuess("mitigates"))
        assertEquals("escalate", WordFrequency.lemmaGuess("escalating"))
        assertEquals("study", WordFrequency.lemmaGuess("studies"))
        assertEquals("good", WordFrequency.lemmaGuess("better"))
        assertEquals("run", WordFrequency.lemmaGuess("ran"))
        assertEquals("commit", WordFrequency.lemmaGuess("committed"))
        assertEquals("box", WordFrequency.lemmaGuess("boxes"))
        assertEquals("news", WordFrequency.lemmaGuess("news"))
        assertEquals("evening", WordFrequency.lemmaGuess("evening"))
        assertEquals("use", WordFrequency.lemmaGuess("used"))
    }

    @Test fun isCommonRespectsListedWordsAndInflections() {
        val skip = WordFrequency.topN(2000)
        assertTrue(WordFrequency.isCommon("said", skip))
        assertTrue(WordFrequency.isCommon("Governments", skip))
        assertFalse(WordFrequency.isCommon("mitigated", skip))
        assertFalse(WordFrequency.isCommon("anything", emptySet()))
        // "seed"는 목록에 따로 있으므로 "see"가 흔해도 seed 자체 순위로 판단한다.
        val onlySee = setOf("see")
        assertFalse(WordFrequency.isCommon("seed", onlySee))
        assertTrue(WordFrequency.isCommon("seeing", onlySee))
    }

    @Test fun parseIgnoresCommentsAndDuplicates() {
        val m = WordFrequency.parse(sequenceOf("# c", "a", "", "b", "a"))
        assertEquals(mapOf("a" to 1, "b" to 2), m)
    }
}
