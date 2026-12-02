package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardSource
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.dict.Dictionary
import io.github.manig235.gloss.reader.QuickMeaningSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 단어장 화면의 문장·형태 문구: 다른 앱에서 단어만 보내 넣은 카드(문서 없음)는 "기사 문장"을 보이지 않는다. */
class CardFormsTest {

    @Before fun setUp() {
        Dictionary.setForTest(mapOf("eroded" to listOf("erode" to "participle past")))
    }

    private fun info(surface: String, lemma: String) = WordInfo(surface = surface, lemma = lemma, isPhrase = false, meaningKo = "뜻")

    private val article = Card(
        info = info("eroded", "erode"), sentence = "The river has eroded the bank.", answerStart = 14, answerEnd = 20,
        articleId = 3, articleTitle = "Floods", articleUrl = "https://example.com/a",
    )

    @Test fun articleAndBookCardsKeepTheirSentence() {
        assertFalse(article.wordOnly)
        assertEquals("기사 문장", article.sentenceTitle())
        assertEquals("기사에서: eroded · 과거분사", article.formLine())
        assertEquals("기사에서는 'eroded' 형태로 나왔어요", article.formNote())
        val book = article.copy(articleId = null, source = CardSource(book = "a/b", chapter = 2, paragraph = 0, label = "Alice · 3장"))
        assertEquals("책 문장", book.sentenceTitle())
    }

    @Test fun wordOnlyCardHidesSentence() {
        // 뜻 창에서 넣은 카드: 문장 = 보낸 말, 출처 칸 없음.
        val quick = QuickMeaningSession.cardFor("eroded", info("eroded", "erode"))
        assertTrue(quick.wordOnly)
        assertNull(quick.sentenceTitle())
        assertEquals("보낸 형태: eroded · 과거형", quick.formLine())
        assertEquals("보낸 형태: eroded · 과거형", quick.formNote())
        // 한 단어짜리 글 문서 카드는 제목(출처)이 있어 보낸 단어만 있는 카드가 아니다(PC 단어장과 같은 기준).
        assertFalse(quick.copy(articleId = 5, articleTitle = "eroded").wordOnly)
        // 원형 그대로 보냈으면 형태 문구도 없다.
        val base = QuickMeaningSession.cardFor("mitigate", info("mitigate", "mitigate"))
        assertNull(base.formLine())
        assertNull(base.formNote())
    }
}
