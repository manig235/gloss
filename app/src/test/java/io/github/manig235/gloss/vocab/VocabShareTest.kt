package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.WordInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabShareTest {
    private val day = 86_400_000L
    private val now = 1_764_374_400_000L
    private val today0 = now - 9 * 3600_000L

    private fun card(lemma: String, meaning: String, created: Long, title: String?, url: String?, pos: String? = "n.") = Card(
        info = WordInfo(lemma, lemma, false, meaning, pos),
        sentence = "x $lemma y", answerStart = 2, answerEnd = 2 + lemma.length,
        articleId = null, articleTitle = title, articleUrl = url, createdAt = created,
    )

    @Test fun todayGroupedByArticle() {
        val cards = listOf(
            card("wary", "경계하는", now - 1000, "Markets wobble", "https://ex.com/a", "adj."),
            card("setback", "차질", now - 2000, "Plan delayed", "https://ex.com/b"),
            card("mitigate", "완화하다", now - 3000, "Markets wobble", "https://ex.com/a", "v."),
            card("old", "옛", today0 - day, "Old", "https://ex.com/o"),
        )
        val text = VocabShare.text(cards, now, today0)
        assertTrue(text, text.contains("모은 단어 3개"))
        assertTrue(text.contains("■ Markets wobble\n· wary (adj.) — 경계하는\n· mitigate (v.) — 완화하다\nhttps://ex.com/a"))
        assertTrue(text.contains("■ Plan delayed\n· setback (n.) — 차질\nhttps://ex.com/b"))
        assertTrue(!text.contains("old"))
    }

    @Test fun fallsBackToRecentWhenNothingToday() {
        val cards = (1..15).map { card("w$it", "뜻$it", today0 - it * day, null, null, null) }
        val text = VocabShare.text(cards, now, today0)
        assertTrue(text.startsWith("[Gloss] 최근 모은 단어 10개"))
        assertTrue(text.contains("· w1 — 뜻1"))
        assertTrue(!text.contains("w11"))
    }

    @Test fun emptyIsBlank() {
        assertEquals("", VocabShare.text(emptyList(), now, today0))
    }
}
