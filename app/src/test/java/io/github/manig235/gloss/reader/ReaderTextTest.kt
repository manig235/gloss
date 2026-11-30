package io.github.manig235.gloss.reader

import io.github.manig235.gloss.data.Annotation
import io.github.manig235.gloss.data.WordInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTextTest {

    private fun words(text: String) = ReaderText.tokenize(text).map { it.text }

    // ── 단어 나누기 ──────────────────────────────────────────

    @Test fun tokenizeBasicWithPunctuation() {
        assertEquals(listOf("The", "council", "voted", "on", "Tuesday"), words("The council voted, on Tuesday."))
    }

    @Test fun tokenizeKeepsHyphenAndContraction() {
        assertEquals(listOf("long-term", "plans", "don't", "work"), words("long-term plans don't work"))
        assertEquals(listOf("don’t"), words("don’t"))
    }

    @Test fun tokenizeDropsPossessiveAndNumbers() {
        val t = ReaderText.tokenize("The project’s price tag, \$420 million, Port Hallam's")
        assertEquals(listOf("The", "project", "price", "tag", "million", "Port", "Hallam"), t.map { it.text })
        // 위치가 원문과 맞는지
        val text = "The project’s price"
        ReaderText.tokenize(text).forEach { assertEquals(it.text, text.substring(it.start, it.end)) }
    }

    @Test fun tokenizeQuotesAndDashes() {
        assertEquals(listOf("Nobody", "asked", "us", "said", "Mara"), words("“Nobody asked us,” said Mara"))
        assertEquals(listOf("bold", "even", "unproven"), words("bold — even unproven"))
    }

    @Test fun tokenAtFindsContainingToken() {
        val text = "mitigate the damage"
        val tokens = ReaderText.tokenize(text)
        assertEquals("mitigate", ReaderText.tokenAt(tokens, 0)?.text)
        assertEquals("mitigate", ReaderText.tokenAt(tokens, 7)?.text)
        assertNull(ReaderText.tokenAt(tokens, 8)) // 공백
        assertEquals("damage", ReaderText.tokenAt(tokens, 18)?.text)
        assertNull(ReaderText.tokenAt(tokens, 19))
    }

    // ── 문장 나누기 ──────────────────────────────────────────

    @Test fun splitSentencesSimple() {
        val text = "Not all are sold. Fishermen worry. “Nobody asked us,” said Mara. “We are done.”"
        val s = ReaderText.splitSentences(text).map { text.substring(it.start, it.end) }
        assertEquals(listOf("Not all are sold.", "Fishermen worry.", "“Nobody asked us,” said Mara.", "“We are done.”"), s)
    }

    @Test fun splitSentencesSkipsAbbreviationsAndDecimals() {
        val text = "Mr. Smith paid \$4.2 million to the U.S. Treasury. Dr. Lee agreed."
        val s = ReaderText.splitSentences(text).map { text.substring(it.start, it.end) }
        assertEquals(listOf("Mr. Smith paid \$4.2 million to the U.S. Treasury.", "Dr. Lee agreed."), s)
    }

    @Test fun splitSentencesNoTerminalPunctuation() {
        val text = "  A headline without a period  "
        assertEquals(listOf(Span(2, 29)), ReaderText.splitSentences(text))
    }

    // ── 카드 문장·정답 위치 ─────────────────────────────────

    @Test fun cardSpanTrimsSentenceAndOffsetsAnswer() {
        val p = "First one. Engineers say it could mitigate damage. Last."
        // 분석기가 준 문장 범위는 뒤 공백을 포함할 수 있다.
        val sStart = p.indexOf("Engineers")
        val sEnd = p.indexOf("Last.")
        val w = p.indexOf("mitigate")
        val (sentence, a, b) = ReaderText.cardSpan(p, sStart, sEnd, w, w + "mitigate".length)
        assertEquals("Engineers say it could mitigate damage.", sentence)
        assertEquals("mitigate", sentence.substring(a, b))
    }

    @Test fun cardSpanExtendsAcrossSentenceBoundary() {
        val p = "He paused. Then left."
        val sStart = 0
        val sEnd = p.indexOf(" Then")
        val sel0 = p.indexOf("paused")
        val sel1 = p.indexOf("Then") + 4
        val (sentence, a, b) = ReaderText.cardSpan(p, sStart, sEnd, sel0, sel1)
        assertEquals("He paused. Then", sentence)
        assertEquals("paused. Then", sentence.substring(a, b))
    }

    @Test fun cardSpanPhrase() {
        val p = "“We are going to be the collateral damage of somebody else’s experiment.”"
        val s = ReaderText.splitSentences(p).single()
        val w = p.indexOf("collateral damage")
        val (sentence, a, b) = ReaderText.cardSpan(p, s.start, s.end, w, w + 17)
        assertEquals(p, sentence)
        assertEquals("collateral damage", sentence.substring(a, b))
    }

    // ── 해설 고르기 ──────────────────────────────────────────

    private fun ann(s: Int, e: Int, lemma: String) =
        Annotation(doc = io.github.manig235.gloss.data.DocKey.article(1), paragraphIndex = 0, start = s, end = e, info = WordInfo(surface = lemma, lemma = lemma, isPhrase = lemma.contains(' '), meaningKo = "뜻"))

    @Test fun coveringAnnotationPrefersShortest() {
        val phrase = ann(10, 27, "collateral damage")
        val word = ann(21, 27, "damage")
        assertEquals("damage", ReaderText.coveringAnnotation(listOf(phrase, word), 21, 27)?.info?.lemma)
        assertEquals("collateral damage", ReaderText.coveringAnnotation(listOf(phrase, word), 10, 20)?.info?.lemma)
        assertNull(ReaderText.coveringAnnotation(listOf(phrase), 0, 5))
        assertEquals("collateral damage", ReaderText.exactAnnotation(listOf(phrase, word), 10, 27)?.info?.lemma)
        assertNull(ReaderText.exactAnnotation(listOf(phrase), 10, 26))
    }

    // ── 활용형 맞춤(단어장 밑줄) ─────────────────────────────

    @Test fun inflectionMatches() {
        val m = DeckMatcher(setOf("vote", "storm", "erode", "stop", "relocate", "study", "lie", "watch", "Mitigate"))
        assertTrue(m.matchesWord("voted"))      // -d (vote+d)
        assertTrue(m.matchesWord("votes"))
        assertTrue(m.matchesWord("storms"))     // -s
        assertTrue(m.matchesWord("Storm"))      // 대소문자
        assertTrue(m.matchesWord("eroded"))     // -ed → e
        assertTrue(m.matchesWord("eroding"))    // -ing → e
        assertTrue(m.matchesWord("stopped"))    // 자음 겹침
        assertTrue(m.matchesWord("stopping"))
        assertTrue(m.matchesWord("relocating"))
        assertTrue(m.matchesWord("studies"))    // -ies → y
        assertTrue(m.matchesWord("studied"))    // -ied → y
        assertTrue(m.matchesWord("lying"))      // -ying → ie
        assertTrue(m.matchesWord("watches"))    // -es
        assertTrue(m.matchesWord("mitigates"))  // 단어장 lemma 대소문자 무시
        assertFalse(m.matchesWord("stormy"))
        assertFalse(m.matchesWord("voter"))
        assertFalse(m.matchesWord("st"))
    }

    @Test fun lemmaCandidatesIncludeOriginal() {
        assertTrue("running" in ReaderText.lemmaCandidates("running"))
        assertTrue("run" in ReaderText.lemmaCandidates("running"))
        assertTrue("controll" in ReaderText.lemmaCandidates("controlled"))
        assertTrue("control" in ReaderText.lemmaCandidates("controlled"))
    }

    @Test fun deckSpansCombineAnnotationTokenAndPhrase() {
        val text = "Critics call it wishful thinking, and the old wall eroded while voters voted."
        val tokens = ReaderText.tokenize(text)
        val i = text.indexOf("eroded")
        // 해설 lemma(erode)로 맞는 경우 + 토큰 활용형(voted) + 단어장 숙어(wishful thinking)
        val anns = listOf(ann(i, i + 6, "erode"))
        val m = DeckMatcher(setOf("erode", "vote", "wishful thinking"))
        val spans = m.deckSpans(tokens, anns).map { text.substring(it.start, it.end) }
        assertEquals(listOf("wishful thinking", "eroded", "voted"), spans)
    }

    @Test fun deckSpansEmptyDeck() {
        assertTrue(DeckMatcher(emptySet()).deckSpans(ReaderText.tokenize("any words"), emptyList()).isEmpty())
    }

    @Test fun mergeOverlappingSpans() {
        assertEquals(listOf(Span(0, 10), Span(12, 15)), DeckMatcher.merge(listOf(Span(5, 10), Span(0, 6), Span(12, 15))))
    }
}
