package io.github.manig235.gloss.reader

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.ai.AnalyzerException
import io.github.manig235.gloss.ai.ParagraphAnalysis
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.TestDb
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.data.installTestGraph
import io.github.manig235.gloss.dict.DictSense
import io.github.manig235.gloss.dict.Dictionary
import io.github.manig235.gloss.review.AnswerCheck
import io.github.manig235.gloss.review.ReviewRepo
import io.github.manig235.gloss.review.WordSlots
import io.github.manig235.gloss.vocab.formLabel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

/** 뜻 창 상태 머신: 사전·AI 단계(보낸 글/복사한 글), 로그인 필요·실패, 단어장 추가·빼기, 문서 없는 카드의 복습. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickMeaningSessionTest {

    /** 부른 것을 기록하는 분석기. [gate]·[detailsGate]가 있으면 뜻 찾기·예문이 그걸 기다린다. */
    private class RecordingAnalyzer : Analyzer {
        val calls = mutableListOf<String>()
        var loggedIn = true
        /** 한 번만 던질 실패. */
        var failOnce: Exception? = null
        var gate: CompletableDeferred<Unit>? = null
        var detailsGate: CompletableDeferred<Unit>? = null

        override suspend fun quickLookup(selection: String, sentence: String): WordInfo {
            calls += "quick:$selection"
            gate?.await()
            check()
            return WordInfo(surface = selection, lemma = selection.lowercase(), isPhrase = selection.contains(' '), meaningKo = "AI 뜻", pos = "n.")
        }

        override suspend fun details(info: WordInfo, sentence: String): WordInfo {
            calls += "details:${info.lemma}"
            detailsGate?.await()
            check()
            return info.copy(ipa = "/ai/", synonyms = listOf("ease"), exampleEn = "Example ${info.lemma}.", exampleKo = "예문")
        }

        private fun check() {
            if (!loggedIn) throw AnalyzerException("ChatGPT 로그인이 필요해요").apply { needsLogin = true }
            failOnce?.let { failOnce = null; throw it }
        }

        override suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis = error("쓰지 않음")
        override suspend fun lookup(selection: String, sentence: String): WordInfo = error("쓰지 않음")
        override suspend fun explainSentence(sentence: String, paragraph: String): String = error("쓰지 않음")
    }

    private lateinit var db: TestDb
    private val ai = RecordingAnalyzer()

    @Before fun setUp() {
        db = installTestGraph()
        Dictionary.setForTest(
            forms = mapOf("eroded" to listOf("erode" to "participle past")),
            ipa = mapOf("mitigate" to "/m/", "erode" to "/e/"),
            senses = mapOf(
                "mitigate" to listOf(DictSense("v.", "완화하다, 누그러뜨리다")),
                "erode" to listOf(DictSense("v.", "좀먹다, 부식하다"), DictSense("v.", "(지리) 침식하다")),
                "the" to listOf(DictSense("art.", "그")),
            ),
        )
    }

    @After fun tearDown() = db.close()

    /** 테스트 디스패처 위 세션(advanceUntilIdle로 돈다). 새 Job이라 끝날 때 남은 대기(묻는 중 등)를 runTest가 기다리지 않는다. */
    private fun TestScope.session() =
        QuickMeaningSession(CoroutineScope(coroutineContext + Job()), Graph.vocab, { ai }, io = EmptyCoroutineContext)

    // ── AI 단계 ───────────────────────────────────────────────

    @Test fun sentWordInDictionary_callsDetailsOnly() = runTest {
        val s = session()
        assertTrue(s.open("mitigate", QuickSource.SENT))
        // 열자마자: 보낸 글만(사전을 읽는 중).
        assertEquals("mitigate", s.ui.value!!.text)
        advanceUntilIdle()
        assertEquals(listOf("details:mitigate"), ai.calls)
        val ui = s.ui.value!!
        assertTrue(ui.inDictionary)
        assertEquals("mitigate", ui.headword)
        assertEquals(QuickAi.DONE, ui.ai)
        assertEquals(listOf("완화하다, 누그러뜨리다"), ui.senses.map { it.ko })
        assertEquals("완화하다, 누그러뜨리다", ui.info!!.meaningKo)
        assertEquals("Example mitigate.", ui.info!!.exampleEn)
        assertEquals("/ai/", ui.ipa)
        assertEquals(SaveStatus.NotSaved, ui.save)
        assertTrue(ui.canAdd)
        assertFalse(ui.canRemove)
    }

    @Test fun sentWordNotInDictionary_callsQuickLookupThenDetails() = runTest {
        val s = session()
        s.open("Rizz", QuickSource.SENT)
        advanceUntilIdle()
        assertEquals(listOf("quick:Rizz", "details:rizz"), ai.calls)
        val ui = s.ui.value!!
        assertFalse(ui.inDictionary)
        assertEquals("AI 뜻", ui.info!!.meaningKo)
        assertEquals("rizz", ui.headword)
        assertEquals(QuickAi.DONE, ui.ai)
        assertTrue(ui.canAdd)
    }

    @Test fun copiedWordInDictionary_showsAndCallsDetails() = runTest {
        val s = session()
        s.open("mitigate", QuickSource.COPIED)
        advanceUntilIdle()
        assertEquals(listOf("details:mitigate"), ai.calls)
        assertEquals(QuickAi.DONE, s.ui.value!!.ai)
    }

    @Test fun copiedTextNotInDictionary_waitsUntilUserAsks() = runTest {
        val s = session()
        s.open("Xk9mP2q", QuickSource.COPIED)
        advanceUntilIdle()
        // 비밀번호일 수도 있으니 묻기 전에는 AI로 보내지 않는다.
        assertTrue(ai.calls.isEmpty())
        val asking = s.ui.value!!
        assertEquals(QuickAi.ASK, asking.ai)
        assertEquals("Xk9mP2q", asking.headword)
        assertFalse(asking.canAdd)
        s.add()
        s.retry()
        advanceUntilIdle()
        assertTrue(ai.calls.isEmpty())

        s.askAi()
        advanceUntilIdle()
        assertEquals(listOf("quick:Xk9mP2q", "details:xk9mp2q"), ai.calls)
        assertEquals(QuickAi.DONE, s.ui.value!!.ai)
    }

    @Test fun longTextIsNotOpened() = runTest {
        val s = session()
        assertFalse(s.open("one two three four five", QuickSource.SENT))
        assertFalse(s.open("https://example.com/a", QuickSource.SENT))
        assertFalse(s.open("Hi.\nBye.", QuickSource.COPIED))
        advanceUntilIdle()
        assertNull(s.ui.value)
        assertTrue(ai.calls.isEmpty())
    }

    @Test fun needsLogin_thenRetryAfterLogin() = runTest {
        ai.loggedIn = false
        val s = session()
        // 사전에 없는 말: 뜻이 없어 추가도 못 한다.
        s.open("rizz", QuickSource.SENT)
        advanceUntilIdle()
        val noMeaning = s.ui.value!!
        assertEquals(QuickAi.NEEDS_LOGIN, noMeaning.ai)
        assertTrue(noMeaning.needsLogin)
        assertEquals(QuickMeaningSession.LOGIN_MESSAGE, noMeaning.error)
        assertNull(noMeaning.info)
        assertFalse(noMeaning.canAdd)

        // 사전에 있는 단어: 사전 뜻은 그대로 보이고 그 뜻으로 추가할 수 있다.
        s.open("mitigate", QuickSource.SENT)
        advanceUntilIdle()
        val dictOnly = s.ui.value!!
        assertEquals(QuickAi.NEEDS_LOGIN, dictOnly.ai)
        assertEquals("완화하다, 누그러뜨리다", dictOnly.info!!.meaningKo)
        assertEquals("/m/", dictOnly.ipa)
        assertTrue(dictOnly.canAdd)
        // 로그인 전에 넣은 카드에도 사전 발음기호가 남는다.
        s.add()
        advanceUntilIdle()
        assertEquals("/m/", Graph.vocab.byLemma("mitigate")!!.info.ipa)
        assertNull(Graph.vocab.byLemma("mitigate")!!.info.exampleEn)

        ai.loggedIn = true
        s.retry()
        advanceUntilIdle()
        assertEquals(QuickAi.DONE, s.ui.value!!.ai)
        assertEquals("Example mitigate.", s.ui.value!!.info!!.exampleEn)
        // 로그인 뒤 받은 예문은 발음만 있던 그 카드에도 채운다.
        assertEquals("Example mitigate.", Graph.vocab.byLemma("mitigate")!!.info.exampleEn)
    }

    @Test fun failure_thenRetry() = runTest {
        ai.failOnce = AnalyzerException("AI 응답이 늦어요. 다시 시도해 주세요.")
        val s = session()
        s.open("rizz", QuickSource.SENT)
        advanceUntilIdle()
        val failed = s.ui.value!!
        assertEquals(QuickAi.FAILED, failed.ai)
        assertEquals("AI 응답이 늦어요. 다시 시도해 주세요.", failed.error)
        assertFalse(failed.needsLogin)
        s.retry()
        advanceUntilIdle()
        assertEquals(listOf("quick:rizz", "quick:rizz", "details:rizz"), ai.calls)
        assertEquals(QuickAi.DONE, s.ui.value!!.ai)
        assertNull(s.ui.value!!.error)
    }

    // ── 단어장 ───────────────────────────────────────────────

    @Test fun add_makesCardWithoutDocument() = runTest {
        val s = session()
        s.open("“mitigate,”", QuickSource.SENT)
        advanceUntilIdle()
        s.add()
        advanceUntilIdle()
        assertEquals(SaveStatus.Created, s.ui.value!!.save)
        assertTrue(s.ui.value!!.canRemove)
        val card = Graph.vocab.byLemma("mitigate")!!
        // 읽기 화면 팝업과 같은 기준: 보낸 글이 문장이자 정답(보낸 형태 그대로).
        assertEquals("mitigate", card.sentence)
        assertEquals("mitigate", card.answer)
        assertEquals("mitigate", card.info.surface)
        assertEquals("완화하다, 누그러뜨리다", card.info.meaningKo)
        assertEquals("v.", card.info.pos)
        assertEquals("Example mitigate.", card.info.exampleEn)
        assertFalse(card.auto)
        // 기사·글 문서를 만들지 않는다(홈 "보낸 글"에 쌓이지 않음).
        assertNull(card.articleId)
        assertNull(card.articleTitle)
        assertNull(card.articleUrl)
        assertNull(card.source)
        assertTrue(Graph.articles.recent(10).isEmpty())
    }

    @Test fun addBeforeDetails_cardGetsDetailsWhenTheyArrive() = runTest {
        val details = CompletableDeferred<Unit>()
        ai.detailsGate = details
        val s = session()
        // 사전에 있는 단어는 뜻이 바로 있다: 예문을 기다리지 않고 넣고, 예문은 오는 대로 카드에 채운다.
        s.open("mitigate", QuickSource.SENT)
        advanceUntilIdle()
        assertEquals(QuickAi.DETAILS, s.ui.value!!.ai)
        assertTrue(s.ui.value!!.detailsLoading)
        // 사전 발음기호는 있지만 AI 세부(유의어·예문)는 아직 — PC 화면은 hasDetails로 스켈레톤을 보인다.
        assertEquals("/m/", s.ui.value!!.info!!.ipa)
        assertFalse(s.ui.value!!.toJson().getJSONObject("info").getBoolean("hasDetails"))
        s.add()
        advanceUntilIdle()
        assertEquals(SaveStatus.Created, s.ui.value!!.save)
        assertNull(Graph.vocab.byLemma("mitigate")!!.info.exampleEn)

        details.complete(Unit)
        advanceUntilIdle()
        assertEquals(QuickAi.DONE, s.ui.value!!.ai)
        assertEquals("Example mitigate.", Graph.vocab.byLemma("mitigate")!!.info.exampleEn)
    }

    @Test fun addWhileMeaningLoading_savesWhenMeaningArrives() = runTest {
        val gate = CompletableDeferred<Unit>()
        ai.gate = gate
        val s = session()
        s.open("rizz", QuickSource.SENT)
        advanceUntilIdle()
        assertEquals(QuickAi.MEANING, s.ui.value!!.ai)
        assertTrue(s.ui.value!!.canAdd)
        s.add()
        advanceUntilIdle()
        assertTrue(s.ui.value!!.addRequested)
        assertFalse(s.ui.value!!.canAdd)
        assertNull(Graph.vocab.byLemma("rizz"))

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(SaveStatus.Created, s.ui.value!!.save)
        assertFalse(s.ui.value!!.addRequested)
        assertEquals("AI 뜻", Graph.vocab.byLemma("rizz")!!.info.meaningKo)
    }

    @Test fun existingCard_removeMarksKnown_addRestores() = runTest {
        val old = Card(
            info = WordInfo(surface = "mitigated", lemma = "mitigate", isPhrase = false, meaningKo = "완화하다", exampleEn = "Old example."),
            sentence = "Officials mitigated the risk.", answerStart = 10, answerEnd = 19,
            articleId = null, articleTitle = "Flood plan", articleUrl = "https://example.com/a",
        )
        Graph.vocab.addFromTap(old)
        val s = session()
        s.open("mitigate", QuickSource.SENT)
        advanceUntilIdle()
        assertEquals(SaveStatus.Existing, s.ui.value!!.save)
        assertTrue(s.ui.value!!.canRemove)
        assertFalse(s.ui.value!!.canAdd)
        // 창에는 새 예문, 그 글에서 넣은 카드의 예문은 그대로.
        assertEquals("Example mitigate.", s.ui.value!!.info!!.exampleEn)
        assertEquals("Old example.", Graph.vocab.byLemma("mitigate")!!.info.exampleEn)

        // 빼기 = 읽기 화면 "단어장에서 빼기"와 같이 markKnown.
        s.remove()
        advanceUntilIdle()
        assertEquals(SaveStatus.NotSaved, s.ui.value!!.save)
        assertNull(Graph.vocab.byLemma("mitigate"))
        assertTrue(Graph.vocab.isKnown("mitigate"))

        // 다시 추가하면 지운 카드를 그대로 되살린다(원래 문장·출처).
        s.add()
        advanceUntilIdle()
        assertEquals(SaveStatus.Created, s.ui.value!!.save)
        val back = Graph.vocab.byLemma("mitigate")!!
        assertEquals("Officials mitigated the risk.", back.sentence)
        assertEquals("Flood plan", back.articleTitle)
        assertFalse(Graph.vocab.isKnown("mitigate"))
    }

    @Test fun functionWord_showsMeaningButCannotBeAdded() = runTest {
        val s = session()
        s.open("The", QuickSource.SENT)
        advanceUntilIdle()
        val ui = s.ui.value!!
        assertEquals(SaveStatus.Skipped, ui.save)
        assertEquals("그", ui.info!!.meaningKo)
        assertFalse(ui.canAdd)
        s.add()
        advanceUntilIdle()
        assertEquals(0, Graph.vocab.count())
    }

    @Test fun inflectedForm_showsBaseFormAndKeepsSentForm() = runTest {
        val s = session()
        s.open("eroded", QuickSource.SENT)
        advanceUntilIdle()
        val ui = s.ui.value!!
        assertEquals("erode", ui.headword)
        assertTrue(ui.inflected)
        assertEquals("과거형", ui.formLabel)
        assertEquals(2, ui.senses.size)
        assertEquals(listOf("details:erode"), ai.calls)
        s.add()
        advanceUntilIdle()
        val card = Graph.vocab.byLemma("erode")!!
        assertEquals("eroded", card.answer)
        assertEquals("과거형", card.formLabel())
    }

    @Test fun documentlessCard_worksInReview() = runTest {
        val s = session()
        s.open("mitigate", QuickSource.SENT)
        advanceUntilIdle()
        s.add()
        advanceUntilIdle()
        val card = ReviewRepo.dueCards().single()
        assertEquals("mitigate", card.answer)
        assertEquals(listOf("mitigate"), WordSlots.split(card.answer))
        assertNull(card.sourceLabel)
        assertNull(card.formLabel())
        val verdict = AnswerCheck.grade("mitigate", card.answer, hintUsed = false, elapsedMs = 60_000)
        assertTrue(verdict.isCorrect)
        val updated = ReviewRepo.applyAnswer(card, verdict.rating, "mitigate", 60_000, hintUsed = false, typo = false)
        assertEquals(1, ReviewRepo.reviewCount(card.id))
        assertEquals(1, Graph.vocab.get(card.id)!!.reps)
        assertTrue(updated.due > card.due)
        // "알아요"(markKnown)도 문서 없이 된다.
        assertNotNull(Graph.vocab.markKnown(card.info.lemma))
        assertEquals(0, Graph.vocab.count())
    }

    // ── PC(JSON) ─────────────────────────────────────────────

    @Test fun json_carriesDisplayFields() = runTest {
        val s = session()
        s.open("eroded", QuickSource.COPIED)
        advanceUntilIdle()
        val j = s.ui.value!!.toJson()
        assertEquals("eroded", j.getString("text"))
        assertEquals("COPIED", j.getString("source"))
        assertTrue(j.getBoolean("ready"))
        assertTrue(j.getBoolean("inDictionary"))
        assertEquals("erode", j.getString("headword"))
        assertEquals("과거형", j.getString("form"))
        assertEquals("/ai/", j.getString("ipa"))
        assertEquals("v.", j.getString("pos"))
        assertEquals(2, j.getJSONArray("senses").length())
        assertEquals("좀먹다, 부식하다", j.getJSONArray("senses").getJSONObject(0).getString("ko"))
        assertEquals("Example erode.", j.getJSONObject("info").getString("exampleEn"))
        assertEquals("DONE", j.getString("ai"))
        assertEquals("NotSaved", j.getString("save"))
        assertTrue(j.getBoolean("canAdd"))
        assertFalse(j.getBoolean("needsLogin"))
        assertTrue(j.isNull("error"))
    }
}
