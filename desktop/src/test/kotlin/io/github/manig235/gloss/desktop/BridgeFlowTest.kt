package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.ai.AnalyzerException
import io.github.manig235.gloss.ai.ParagraphAnalysis
import io.github.manig235.gloss.data.WordInfo
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * UI가 보내는 것과 같은 요청으로 백엔드 흐름 전체를 돌린다(Codex 없이 → 오프라인 분석기, 샘플 기사는 SampleAnalyzer):
 * 샘플 기사 → 읽기 화면 분석 → 단어 팝업 → 단어장에 추가/빼기 → 숙어 → 문장 해설 → 복습 → 내보내기/가져오기,
 * 다른 곳에서 보낸 글(긴 글 → 글 문서, 단어·짧은 구 → 뜻 창).
 */
class BridgeFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var controller: Controller
    private val messages = LinkedBlockingQueue<JSONObject>()
    private val ids = AtomicInteger()

    @Before fun start() {
        System.setProperty("gloss.data", tmp.root.path)
        controller = Controller(AppPaths(tmp.root)) { messages.put(JSONObject(it.toString())) }
        controller.start()
    }

    @After fun stop() { controller.close(); System.clearProperty("gloss.data") }

    private val backlog = ArrayList<JSONObject>()

    private fun next(timeoutMs: Long, match: (JSONObject) -> Boolean): JSONObject {
        backlog.firstOrNull(match)?.let { backlog.remove(it); return it }
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = until - System.currentTimeMillis()
            check(left > 0) { "시간 초과" }
            val m = messages.poll(left, TimeUnit.MILLISECONDS) ?: continue
            if (match(m)) return m
            backlog += m
            if (backlog.size > 2000) backlog.removeAt(0)
        }
    }

    private fun call(action: String, params: JSONObject = JSONObject()): Any? {
        val id = ids.incrementAndGet()
        controller.handle(params.put("id", id).put("action", action))
        val r = next(30_000) { it.optString("type") == "reply" && it.optInt("id") == id }
        check(r.getBoolean("ok")) { "$action: ${r.optString("error")}" }
        return r.opt("result")
    }

    private fun event(name: String, timeoutMs: Long = 30_000, match: (JSONObject) -> Boolean): JSONObject =
        next(timeoutMs) { it.optString("type") == "event" && it.optString("name") == name && match(it.getJSONObject("data")) }.getJSONObject("data")

    private fun popup(rid: String, match: (JSONObject) -> Boolean): JSONObject =
        event("reader.popup") { d -> d.getString("id") == rid && d.optJSONObject("popup")?.let(match) == true }.getJSONObject("popup")

    /** 뜻 창 상태 알림("quick.state")의 ui. */
    private fun quick(match: (JSONObject) -> Boolean): JSONObject =
        event("quick.state") { d -> d.optJSONObject("ui")?.let(match) == true }.getJSONObject("ui")

    /** 셸이 받은 gloss://text를 뜻 창으로 여는 것과 같은 요청. 열었으면 창 key. */
    private fun quickOpen(text: String): Long = (call("quick.open", JSONObject().put("text", text)) as JSONObject).getLong("key")

    private fun quickCall(action: String, key: Long) = call(action, JSONObject().put("key", key))

    /** 뜻 창 테스트용 분석기: 뜻은 바로, 예문·유의어는 조금 뒤. [loggedIn]이 false면 "로그인 필요". */
    private class StubAnalyzer : Analyzer {
        @Volatile var loggedIn = true

        override suspend fun quickLookup(selection: String, sentence: String): WordInfo {
            check()
            delay(50)
            return WordInfo(surface = selection, lemma = selection.lowercase(), isPhrase = selection.contains(' '), meaningKo = "AI 뜻", pos = "n.")
        }

        override suspend fun details(info: WordInfo, sentence: String): WordInfo {
            check()
            delay(400)
            return info.copy(ipa = "/stub/", synonyms = listOf("lessen", "ease"), exampleEn = "Example ${info.lemma}.", exampleKo = "예문")
        }

        private fun check() {
            if (!loggedIn) throw AnalyzerException("ChatGPT 로그인이 필요해요").apply { needsLogin = true }
        }

        override suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis = error("쓰지 않음")
        override suspend fun lookup(selection: String, sentence: String): WordInfo = error("쓰지 않음")
        override suspend fun explainSentence(sentence: String, paragraph: String): String = error("쓰지 않음")
    }

    /**
     * 다른 곳에서 보낸 짧은 글(gloss://text → 셸 → quick.open): 확인 창·글 문서 없이 뜻 창 상태("quick.state")가 온다.
     * 폰 안 사전(클래스패스의 실제 사전) 뜻·원형·형태·발음은 바로. 단어장에는 저절로 넣지 않고 quick.add로 넣고 quick.remove로 뺀다(아는 단어).
     * 뜻 창의 기본 분석기는 실제 Codex 분석기라 로그인 전에 가짜 뜻이 보이거나 저장되지 않는다(이 테스트 PC에는 Codex가 없어 AI 단계는 실패로 멈춤).
     * 긴 글(문장 이상)은 열지 않는다(opened=false → 셸이 지금처럼 확인 창 → 글 문서, [sentTextOpensAsTextDocument]).
     */
    @Test fun shortSentTextOpensQuickMeaning() {
        val opened = call("quick.open", JSONObject().put("text", " “Eroded,” ")) as JSONObject
        assertTrue(opened.getBoolean("opened"))
        val key = opened.getLong("key")
        var ui = quick { it.getLong("key") == key && it.getBoolean("ready") && it.optString("save") == "NotSaved" }
        assertEquals("Eroded", ui.getString("text"))
        assertEquals("SENT", ui.getString("source"))
        assertTrue(ui.getBoolean("inDictionary"))
        assertEquals("erode", ui.getString("headword"))
        assertTrue(ui.getBoolean("inflected"))
        assertEquals("과거형", ui.getString("form"))
        assertEquals("v.", ui.getString("pos"))
        assertFalse(ui.isNull("ipa"))
        val senses = ui.getJSONArray("senses")
        assertEquals(2, senses.length())
        assertEquals("좀먹다, 부식하다", senses.getJSONObject(0).getString("ko"))
        assertTrue(ui.getBoolean("canAdd"))

        // AI(예문·유의어): 로그인 전 + Codex 없음 → 실패로 멈춘다. 뜻은 사전 뜻 그대로(오프라인 가짜 분석기의 "…의 문맥 뜻"이 아니다).
        ui = quick { it.getLong("key") == key && it.getString("ai") == "FAILED" }
        assertFalse(ui.isNull("error"))
        assertFalse(ui.getBoolean("needsLogin"))
        assertEquals("좀먹다, 부식하다", ui.getJSONObject("info").getString("meaningKo"))
        assertTrue(ui.getJSONObject("info").isNull("exampleEn"))
        // 저절로 넣지 않고, 글 문서도 만들지 않는다.
        assertEquals(0, (call("vocab.list") as JSONArray).length())
        assertEquals(0, (call("articles.list") as JSONArray).length())

        // [단어장에 추가] → 문서 없는 카드(출처·주소 없음, 문장 = 정답 = 보낸 형태).
        quickCall("quick.add", key)
        ui = quick { it.getLong("key") == key && it.optString("save") == "Created" }
        assertTrue(ui.getBoolean("canRemove"))
        assertFalse(ui.getBoolean("canAdd"))
        val vocab = call("vocab.list") as JSONArray
        assertEquals(1, vocab.length())
        val card = vocab.getJSONObject(0)
        assertEquals("erode", card.getString("lemma"))
        assertEquals("Eroded", card.getString("answer"))
        assertEquals("Eroded", card.getString("sentence"))
        assertEquals("과거형", card.getString("form"))
        assertEquals("좀먹다, 부식하다", card.getString("meaningKo"))
        assertTrue(card.isNull("source"))
        assertTrue(card.isNull("url"))
        assertTrue(card.isNull("book"))
        assertFalse(card.getBoolean("auto"))
        assertEquals(0, (call("articles.list") as JSONArray).length())

        // 빼기(= 아는 단어, 복습 "알아요"와 같다) → 다시 추가하면 되살린다.
        // 추가 전 알림(NotSaved·canAdd)이 밀린 알림에 남아 있으면 빼기가 끝나기 전에 그것에 걸리므로 지난 알림은 버린다.
        backlog.removeAll { it.optString("name") == "quick.state" }
        quickCall("quick.remove", key)
        quick { it.getLong("key") == key && it.optString("save") == "NotSaved" && it.getBoolean("canAdd") }
        assertEquals(0, (call("vocab.list") as JSONArray).length())
        quickCall("quick.add", key)
        quick { it.getLong("key") == key && it.optString("save") == "Created" }
        assertEquals(1, (call("vocab.list") as JSONArray).length())

        // 같은 단어를 다시 보내면 새 창: "단어장에 있어요 · 빼기".
        val again = quickOpen("erode")
        assertTrue(again > key)
        quick { it.getLong("key") == again && it.optString("save") == "Existing" && it.getBoolean("canRemove") && it.getString("ai") == "FAILED" }
        // 지난 창 key로 온 요청은 무시한다(그 사이 새 글이 와서 바뀐 창에 잘못 하지 않게).
        quickCall("quick.remove", key)
        quickCall("quick.close", key)
        Thread.sleep(300)
        assertEquals(1, (call("vocab.list") as JSONArray).length())

        // 기능어: 뜻만, 추가 버튼 없음.
        val the = quickOpen("The")
        ui = quick { it.getLong("key") == the && it.optString("save") == "Skipped" }
        assertFalse(ui.getBoolean("canAdd"))
        assertFalse(ui.getBoolean("canRemove"))

        // 사전에 없는 말: AI가 뜻을 찾아야 하는데 로그인 전(Codex 없음) → 뜻이 없어 추가도 안 된다(가짜 뜻 저장 없음).
        val odd = quickOpen("glorptastic")
        ui = quick { it.getLong("key") == odd && it.getString("ai") == "FAILED" }
        assertFalse(ui.getBoolean("inDictionary"))
        assertTrue(ui.isNull("info"))
        assertFalse(ui.getBoolean("canAdd"))
        quickCall("quick.add", odd)
        Thread.sleep(300)
        assertEquals(1, (call("vocab.list") as JSONArray).length())

        // 닫기 → 창 없음(처음 시작할 때 온 "창 없음" 알림과 헷갈리지 않게 지난 알림은 버린다).
        backlog.removeAll { it.optString("name") == "quick.state" }
        quickCall("quick.close", odd)
        event("quick.state") { it.isNull("ui") }
        backlog.removeAll { it.optString("name") == "quick.state" }

        // 긴 글·링크: 뜻 창을 열지 않는다(상태 알림도 없음) → 셸이 지금처럼 확인 창.
        for (long in listOf("The council reached a tentative compromise after weeks of debate.", "one two three four five", "https://example.com/a")) {
            val r = call("quick.open", JSONObject().put("text", long)) as JSONObject
            assertFalse(long, r.getBoolean("opened"))
            assertTrue(r.isNull("key"))
        }
        assertNull(runCatching { event("quick.state", 500) { true } }.getOrNull())
        assertEquals(0, (call("articles.list") as JSONArray).length())
    }

    /** 뜻 창의 AI 단계(테스트 분석기): 사전 뜻 → 몇 초 뒤 예문·유의어(먼저 넣은 카드에도), 사전에 없는 말은 AI 뜻, 로그인 필요 → 다시 시도. */
    @Test fun quickMeaningAiSteps() {
        val ai = StubAnalyzer()
        controller.quickAnalyzer = { ai }

        // 사전에 있는 단어: 사전 뜻은 바로, 예문·유의어는 불러오는 중(DETAILS). 그 사이 추가해도 예문은 오는 대로 카드에.
        var key = quickOpen("mitigated")
        var ui = quick { it.getLong("key") == key && it.getBoolean("detailsLoading") }
        assertEquals("mitigate", ui.getString("headword"))
        assertTrue(ui.getJSONArray("senses").length() > 0)
        quickCall("quick.add", key)
        ui = quick { it.getLong("key") == key && it.getString("ai") == "DONE" && it.optString("save") == "Created" }
        assertEquals("/stub/", ui.getString("ipa"))
        assertEquals("Example mitigate.", ui.getJSONObject("info").getString("exampleEn"))
        assertEquals(listOf("lessen", "ease"), ui.getJSONObject("info").getJSONArray("synonyms").let { a -> (0 until a.length()).map(a::getString) })
        val card = (call("vocab.list") as JSONArray).getJSONObject(0)
        assertEquals("mitigated", card.getString("answer"))
        assertEquals(listOf("lessen", "ease"), card.getJSONArray("synonyms").let { a -> (0 until a.length()).map(a::getString) })

        // 사전에 없는 말: AI가 뜻을 찾고(MEANING) 예문까지.
        key = quickOpen("rizzler")
        ui = quick { it.getLong("key") == key && it.getString("ai") == "DONE" }
        assertFalse(ui.getBoolean("inDictionary"))
        assertEquals("rizzler", ui.getString("headword"))
        assertEquals("AI 뜻", ui.getJSONObject("info").getString("meaningKo"))
        assertTrue(ui.getBoolean("canAdd"))

        // 로그인 필요 → (로그인 뒤) 다시 시도.
        ai.loggedIn = false
        key = quickOpen("glorptastic")
        ui = quick { it.getLong("key") == key && it.getString("ai") == "NEEDS_LOGIN" }
        assertTrue(ui.getBoolean("needsLogin"))
        assertEquals("ChatGPT 로그인이 필요해요.", ui.getString("error"))
        assertFalse(ui.getBoolean("canAdd"))
        ai.loggedIn = true
        quickCall("quick.retry", key)
        ui = quick { it.getLong("key") == key && it.getString("ai") == "DONE" }
        assertEquals("AI 뜻", ui.getJSONObject("info").getString("meaningKo"))
        assertTrue(ui.isNull("error"))
        assertEquals(1, (call("vocab.list") as JSONArray).length())
        quickCall("quick.close", key)
    }

    /** "단어장에 추가"는 AI 뜻을 기다리지 않고 바로 뜬다. 뜻이 오기 전에 누르면 뜻이 오는 대로 저장한다. */
    @Test fun addBeforeMeaningArrives() {
        val articleId = (call("articles.sample") as JSONObject).getLong("id")
        val rid = (call("reader.open", JSONObject().put("articleId", articleId)) as JSONObject).getString("id")
        val ui = event("reader.ui") { d -> d.getString("id") == rid && (d.optJSONObject("ui")?.getJSONArray("paragraphs")?.length() ?: 0) > 0 }.getJSONObject("ui")
        val text = ui.getJSONArray("paragraphs").getJSONObject(5).getString("text")
        // 아직 분석 전인 마지막 문단의 가장 긴 단어.
        val target = Regex("[A-Za-z]+").findAll(text).maxBy { it.value.length }
        call("reader.word", JSONObject().put("readerId", rid).put("paragraph", 5).put("start", target.range.first).put("end", target.range.last + 1))
        val early = popup(rid) { it.optString("kind") == "word" }.getJSONObject("word")
        assertTrue("뜻이 오기 전에도 추가 버튼", early.getBoolean("canAdd"))
        assertTrue(early.isNull("save"))

        call("reader.add", JSONObject().put("readerId", rid))
        val done = popup(rid) { it.optString("kind") == "word" && it.getJSONObject("word").optString("save") == "Created" }.getJSONObject("word")
        assertFalse(done.getBoolean("canAdd"))
        assertFalse(done.getBoolean("addRequested"))
        assertEquals(1, (call("vocab.list") as JSONArray).length())
        call("reader.close", JSONObject().put("readerId", rid))
    }

    /**
     * 어려운 단어 자동 추가: 스크롤이 멈춘 채 머문 문단만 "읽음" → 단위(기사)마다 정해진 수만 넣는다(6문단 → 2개).
     * 하루 새 단어 상한, 복습의 "알아요"(빼고 다시 안 넣음)·되돌리기, 다시 열어도 더 넣지 않는 것까지.
     */
    @Test fun autoAddFromReadParagraphs() {
        val dwell = io.github.manig235.gloss.vocab.AutoPick.dwellMs
        io.github.manig235.gloss.vocab.AutoPick.dwellMs = 150
        try {
            val settings = (call("app.state") as JSONObject).getJSONObject("settings")
            assertTrue(settings.getBoolean("autoAdd"))
            assertEquals(20, settings.getInt("newPerDay"))

            val articleId = (call("articles.sample") as JSONObject).getLong("id")
            val rid = (call("reader.open", JSONObject().put("articleId", articleId)) as JSONObject).getString("id")
            event("reader.ui", 60_000) { d ->
                d.getString("id") == rid && d.optJSONObject("ui")?.getJSONArray("paragraphs")?.let { ps -> (0 until ps.length()).all { ps.getJSONObject(it).getString("state") == "DONE" } } == true
            }
            assertEquals(0, (call("vocab.list") as JSONArray).length())

            // 첫 두 문단만 보다가 멈춤 → 6문단 기사의 상한 2개 중 읽은 만큼(2/6 → 1개).
            call("reader.settled", JSONObject().put("readerId", rid).put("first", 0).put("last", 1))
            val first = event("reader.autoAdded") { it.getString("id") == rid }
            assertTrue("처음 한 번은 안내", first.getBoolean("firstTime"))
            assertEquals(1, first.getJSONArray("lemmas").length())
            // 끝까지 읽음 → 2개(상한). 두 번째는 안내 없이.
            call("reader.settled", JSONObject().put("readerId", rid).put("first", 2).put("last", 5))
            assertFalse(event("reader.autoAdded") { it.getString("id") == rid }.getBoolean("firstTime"))
            val vocab = call("vocab.list") as JSONArray
            assertEquals(2, vocab.length())
            assertTrue((0 until vocab.length()).all { vocab.getJSONObject(it).getBoolean("auto") && vocab.getJSONObject(it).getString("state") == "NEW" })
            // 단어장 밑줄로 보인다.
            event("reader.ui") { d ->
                val ps = d.optJSONObject("ui")?.getJSONArray("paragraphs")
                d.getString("id") == rid && ps != null && (0 until ps.length()).sumOf { ps.getJSONObject(it).getJSONArray("deck").length() } >= 2 * 2 // 단어 2개 × (시작, 끝)
            }
            call("reader.close", JSONObject().put("readerId", rid))

            // 하루 새 단어 1개 → 한 판에 하나만, 남은 하나는 내일.
            call("settings.set", JSONObject().put("settings", JSONObject().put("newPerDay", 1)))
            assertEquals(1, (call("app.state") as JSONObject).getJSONObject("counts").getInt("due"))
            var review = call("review.start") as JSONObject
            assertEquals(1, review.getInt("total"))
            // 맞힐 때까지(학습 단계면 이번 판 끝에 다시 나온다).
            repeat(5) {
                if (review.getString("phase") != "asking") return@repeat
                val answer = review.getJSONObject("card").getJSONArray("targets").let { a -> (0 until a.length()).joinToString(" ") { a.getString(it) } }
                call("review.submit", JSONObject().put("typed", answer))
                review = call("review.next") as JSONObject
            }
            assertEquals("summary", review.getString("phase"))
            review = call("review.start") as JSONObject
            assertEquals("empty", review.getString("phase"))
            assertEquals(1, review.getJSONObject("empty").getInt("newWaiting"))
            assertFalse(review.getJSONObject("empty").isNull("nextDueText"))

            // 제한 없음 → 남은 새 단어. "알아요" → 단어장에서 빠지고, 되돌리면 돌아온다.
            call("settings.set", JSONObject().put("settings", JSONObject().put("newPerDay", 0)))
            review = call("review.start") as JSONObject
            assertEquals("asking", review.getString("phase"))
            review = call("review.known") as JSONObject
            assertTrue(review.getString("knownLemma").isNotBlank())
            assertEquals(1, review.getJSONObject("summary").getInt("known"))
            assertEquals(1, (call("vocab.list") as JSONArray).length())
            call("review.undoKnown")
            assertEquals(2, (call("vocab.list") as JSONArray).length())
            call("review.start")
            call("review.known")
            val left = call("vocab.list") as JSONArray
            assertEquals(1, left.length())

            // 다시 열어 끝까지 읽어도 이 기사에서는 더 넣지 않는다(상한 2개를 이미 골랐고, 뺀 단어는 "아는 단어").
            val rid2 = (call("reader.open", JSONObject().put("articleId", articleId)) as JSONObject).getString("id")
            event("reader.ui") { d -> d.getString("id") == rid2 && (d.optJSONObject("ui")?.getJSONArray("paragraphs")?.length() ?: 0) == 6 }
            call("reader.settled", JSONObject().put("readerId", rid2).put("first", 0).put("last", 5))
            Thread.sleep(1_000)
            assertEquals(1, (call("vocab.list") as JSONArray).length())
            call("reader.close", JSONObject().put("readerId", rid2))

            // 단어장에서 지운 단어도 "아는 단어"(다시 자동으로 넣지 않음).
            call("vocab.delete", JSONObject().put("cardId", left.getJSONObject(0).getLong("id")))
            assertEquals(0, (call("vocab.list") as JSONArray).length())

            // 끄면 넣지 않는다.
            call("settings.set", JSONObject().put("settings", JSONObject().put("autoAdd", false)))
            assertFalse((call("app.state") as JSONObject).getJSONObject("settings").getBoolean("autoAdd"))
        } finally {
            io.github.manig235.gloss.vocab.AutoPick.dwellMs = dwell
        }
    }

    /**
     * 다른 곳에서 보낸 글(gloss://text → 셸 확인 → articles.text): 글 문서로 저장해 읽기 화면에서 연다.
     * 같은 글이면 같은 문서, 내부 주소는 화면·카드에 나가지 않고, 짧은 글은 자동 추가를 하지 않는다.
     */
    @Test fun sentTextOpensAsTextDocument() {
        val dwell = io.github.manig235.gloss.vocab.AutoPick.dwellMs
        io.github.manig235.gloss.vocab.AutoPick.dwellMs = 150
        try {
            val text = "The council reached a tentative compromise after weeks of acrimonious debate.\n\nResidents greeted the news with guarded optimism."
            val id = (call("articles.text", JSONObject().put("text", text)) as JSONObject).getLong("id")
            assertEquals(id, (call("articles.text", JSONObject().put("text", text)) as JSONObject).getLong("id"))
            val bad = run {
                val rid = ids.incrementAndGet()
                controller.handle(JSONObject().put("id", rid).put("action", "articles.text").put("text", " 123 "))
                next(30_000) { it.optString("type") == "reply" && it.optInt("id") == rid }
            }
            assertFalse("글자가 없는 글은 받지 않는다", bad.getBoolean("ok"))

            val row = (call("articles.list") as JSONArray).let { a -> (0 until a.length()).map(a::getJSONObject) }.first { it.getLong("id") == id }
            assertEquals("보낸 글", row.getString("sourceName"))
            assertTrue(row.getBoolean("textDoc"))
            assertEquals(2, row.getInt("paragraphs"))

            val rid = (call("reader.open", JSONObject().put("articleId", id)) as JSONObject).getString("id")
            val ui = event("reader.ui", 60_000) { d ->
                d.getString("id") == rid && d.optJSONObject("ui")?.getJSONArray("paragraphs")?.let { ps -> ps.length() == 2 && (0 until ps.length()).all { ps.getJSONObject(it).getString("state") == "DONE" } } == true
            }.getJSONObject("ui")
            assertEquals("보낸 글", ui.getJSONObject("head").getString("sourceName"))
            assertTrue("내부 주소는 화면에 넘기지 않는다", ui.getJSONObject("article").isNull("url"))

            // 짧은 글: 읽어도 자동 추가 없음.
            call("reader.settled", JSONObject().put("readerId", rid).put("first", 0).put("last", 1))
            Thread.sleep(1_000)
            assertEquals(0, (call("vocab.list") as JSONArray).length())

            // 직접 넣은 카드에는 내부 주소가 없다(CSV·공유에 안 나감), 출처는 글 제목.
            val p0 = ui.getJSONArray("paragraphs").getJSONObject(0).getString("text")
            val s = p0.indexOf("tentative")
            call("reader.word", JSONObject().put("readerId", rid).put("paragraph", 0).put("start", s).put("end", s + "tentative".length))
            event("reader.popup") { d -> d.getString("id") == rid && d.optJSONObject("popup")?.optJSONObject("word")?.optBoolean("canAdd") == true }
            call("reader.add", JSONObject().put("readerId", rid))
            event("reader.popup") { d -> d.getString("id") == rid && d.optJSONObject("popup")?.optJSONObject("word")?.optString("save") == "Created" }
            val card = (call("vocab.list") as JSONArray).getJSONObject(0)
            assertTrue(card.isNull("url"))
            assertTrue(card.getString("source").startsWith("The council reached"))
            assertFalse((call("vocab.csv") as JSONObject).getString("text").contains("gloss-text:"))
            call("reader.close", JSONObject().put("readerId", rid))
        } finally {
            io.github.manig235.gloss.vocab.AutoPick.dwellMs = dwell
        }
    }

    @Test fun readingVocabReviewFlow() {
        val state = call("app.state") as JSONObject
        assertEquals("offline", state.getString("analyzer"))
        assertEquals("loggedOut", state.getJSONObject("auth").getString("state"))

        val articleId = (call("articles.sample") as JSONObject).getLong("id")
        assertEquals(articleId, (call("articles.sample") as JSONObject).getLong("id"))
        val rid = (call("reader.open", JSONObject().put("articleId", articleId)) as JSONObject).getString("id")

        // 모든 문단 분석 끝(SampleAnalyzer: 문단마다 1.4초, 동시에 2개).
        val ui = event("reader.ui", 60_000) { d ->
            d.getString("id") == rid && d.optJSONObject("ui")?.getJSONArray("paragraphs")?.let { ps -> (0 until ps.length()).all { ps.getJSONObject(it).getString("state") == "DONE" } } == true
        }.getJSONObject("ui")
        val paragraphs = ui.getJSONArray("paragraphs")
        assertEquals(6, paragraphs.length())
        val p1 = paragraphs.getJSONObject(1).getString("text")

        // 미리 분석된 단어: 뜻이 바로, 아직 단어장에 없으니 "단어장에 추가".
        val s = p1.indexOf("mitigate")
        call("reader.word", JSONObject().put("readerId", rid).put("paragraph", 1).put("start", s).put("end", s + "mitigate".length))
        var word = popup(rid) { it.optString("kind") == "word" && it.getJSONObject("word").optString("save") == "NotSaved" }.getJSONObject("word")
        assertEquals("mitigate", word.getString("lemma"))
        assertTrue(word.getJSONObject("info").getString("meaningKo").isNotBlank())
        assertTrue(word.getBoolean("canAdd"))

        call("reader.add", JSONObject().put("readerId", rid))
        popup(rid) { it.getJSONObject("word").optString("save") == "Created" }
        val vocab = call("vocab.list") as JSONArray
        assertEquals(listOf("mitigate"), (0 until vocab.length()).map { vocab.getJSONObject(it).getString("lemma") })

        // 빼기 → 다시 추가할 수 있다.
        call("reader.remove", JSONObject().put("readerId", rid))
        popup(rid) { it.getJSONObject("word").optString("save") == "NotSaved" }
        assertEquals(0, (call("vocab.list") as JSONArray).length())
        call("reader.add", JSONObject().put("readerId", rid))
        popup(rid) { it.getJSONObject("word").optString("save") == "Created" }

        // 문장 해설: 팝업을 열 때 만들기 시작한다.
        val sentence = popup(rid) { !it.getJSONObject("sentence").isNull("explanation") }.getJSONObject("sentence")
        assertTrue(sentence.getString("text").contains("mitigate"))

        // 끌어서 고른 숙어.
        val p2 = paragraphs.getJSONObject(2).getString("text")
        val ps = p2.indexOf("collateral damage")
        call("reader.word", JSONObject().put("readerId", rid).put("paragraph", 2).put("start", ps).put("end", ps + "collateral damage".length).put("phrase", true))
        word = popup(rid) { it.optString("kind") == "word" && it.getJSONObject("word").optString("surface") == "collateral damage" && !it.getJSONObject("word").isNull("info") }.getJSONObject("word")
        assertTrue(word.getBoolean("isPhrase"))

        // 문장 끝(단어 아닌 곳) → 문장 팝업.
        call("reader.sentence", JSONObject().put("readerId", rid).put("paragraph", 0).put("offset", 3))
        popup(rid) { it.optString("kind") == "sentence" }
        call("reader.close", JSONObject().put("readerId", rid))

        // 복습: 새 카드는 바로 복습 대상. 단어별 입력을 이어 붙여 제출한다.
        var review = call("review.start") as JSONObject
        assertEquals("asking", review.getString("phase"))
        assertEquals(listOf("mitigate"), review.getJSONObject("card").getJSONArray("targets").let { a -> (0 until a.length()).map { a.getString(it) } })
        review = call("review.submit", JSONObject().put("typed", "Mitigate")) as JSONObject
        assertEquals("feedback", review.getString("phase"))
        assertTrue(review.getJSONObject("result").getBoolean("correct"))
        review = call("review.next") as JSONObject
        assertTrue(review.getString("phase") in setOf("asking", "summary"))

        // 단어장 파일 내보내기 → 지우기 → 가져오기, CSV(BOM).
        val exported = (call("vocab.export") as JSONObject).getString("text")
        val csv = (call("vocab.csv") as JSONObject).getString("text")
        assertTrue(csv.startsWith("﻿단어,"))
        call("vocab.delete", JSONObject().put("cardId", (call("vocab.list") as JSONArray).getJSONObject(0).getLong("id")))
        assertEquals(0, (call("vocab.list") as JSONArray).length())
        val imported = call("vocab.import", JSONObject().put("text", exported)) as JSONObject
        assertEquals(1, imported.getInt("added"))
        assertEquals(1, (call("vocab.list") as JSONArray).length())
        assertFalse((call("app.state") as JSONObject).getJSONObject("codex").getBoolean("available"))
    }
}
