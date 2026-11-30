package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardSource
import io.github.manig235.gloss.data.CardState
import io.github.manig235.gloss.data.WordInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VocabFileTest {
    private fun card(lemma: String, lastReview: Long?, id: Long = 0) = Card(
        id = id,
        info = WordInfo(surface = "${lemma}ed", lemma = lemma, isPhrase = false, meaningKo = "뜻 $lemma", pos = "v.", synonyms = listOf("a, b"), antonyms = emptyList()),
        sentence = "They ${lemma}ed it.", answerStart = 5, answerEnd = 5 + lemma.length + 2,
        articleId = 7, articleTitle = "Title, \"quoted\"", articleUrl = "https://x/a", createdAt = 1, due = 99, stability = 2.5, difficulty = 3.0,
        reps = 2, lapses = 1, state = CardState.REVIEW, lastReview = lastReview,
    )

    @Test fun roundTrip_keepsFieldsButNotArticleId() {
        val src = card("mitigate", 50).copy(source = CardSource("alice", 3, 4, "Alice · 4장", null))
        val back = VocabFile.decode(VocabFile.encode(listOf(src))).single()
        assertEquals(src.copy(articleId = null), back)
        assertNull(back.articleId)
    }

    @Test fun merge_addsNew_replacesOnlyWhenNewer() {
        val existing = mapOf("old" to card("old", 100, id = 3), "same" to card("same", 100, id = 4))
        val plan = VocabFile.merge(listOf(card("new", null), card("old", 200), card("same", 50), card("new", 1)), existing)
        assertEquals(listOf("new"), plan.add.map { it.info.lemma })
        assertEquals(listOf(3L), plan.replace.map { it.id })
        assertEquals(2, plan.skipped)
    }

    @Test(expected = IllegalArgumentException::class) fun decode_rejectsOtherJson() {
        VocabFile.decode("""{"cards":[]}""")
    }
}
