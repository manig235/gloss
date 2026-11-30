package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.books.BookState
import io.github.manig235.gloss.books.BookStore
import io.github.manig235.gloss.books.NewParagraph
import io.github.manig235.gloss.books.StandardEbooksSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 책 흐름을 UI와 같은 요청으로(네트워크 없이): 성경 권·장 격자 → 장 열기(처음 열 때 자산에서 만듦) → 각주·다른 구절 →
 * 단어 저장(카드 출처 "Genesis 1:1") → 읽음·읽던 위치 → 소설(받은 것처럼 DB에 넣음) 장 이동·모드·카드 출처 "Pooh · 2장" → 삭제.
 * 실제 Standard Ebooks 받기는 [RealBookDownloadTest](GLOSS_TEST_NETWORK=1).
 */
class BooksFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var controller: Controller
    private val messages = LinkedBlockingQueue<JSONObject>()
    private val ids = AtomicInteger()
    private val backlog = ArrayList<JSONObject>()

    @Before fun start() {
        System.setProperty("gloss.data", tmp.root.path)
        controller = Controller(AppPaths(tmp.root)) { messages.put(JSONObject(it.toString())) }
        controller.start()
    }

    @After fun stop() { controller.close(); System.clearProperty("gloss.data") }

    private fun next(timeoutMs: Long, match: (JSONObject) -> Boolean): JSONObject {
        backlog.firstOrNull(match)?.let { backlog.remove(it); return it }
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = until - System.currentTimeMillis()
            check(left > 0) { "시간 초과" }
            val m = messages.poll(left, TimeUnit.MILLISECONDS) ?: continue
            if (match(m)) return m
            backlog += m
            if (backlog.size > 3000) backlog.removeAt(0)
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

    private fun ui(rid: String, match: (JSONObject) -> Boolean): JSONObject =
        event("reader.ui") { d -> d.getString("id") == rid && d.optJSONObject("ui")?.let(match) == true }.getJSONObject("ui")

    private fun popup(rid: String, match: (JSONObject) -> Boolean): JSONObject =
        event("reader.popup") { d -> d.getString("id") == rid && d.optJSONObject("popup")?.let(match) == true }.getJSONObject("popup")

    private fun paragraphs(ui: JSONObject): List<JSONObject> = ui.getJSONArray("paragraphs").let { a -> (0 until a.length()).map(a::getJSONObject) }

    /** 문단에서 [word] 토큰 범위. */
    private fun token(p: JSONObject, word: String): Pair<Int, Int> {
        val t = p.getJSONArray("tokens")
        val text = p.getString("text")
        for (i in 0 until t.length() step 2) if (text.substring(t.getInt(i), t.getInt(i + 1)) == word) return t.getInt(i) to t.getInt(i + 1)
        error("토큰 없음: $word")
    }

    private fun tapAndAdd(rid: String, p: JSONObject, word: String) {
        val (s, e) = token(p, word)
        call("reader.word", JSONObject().put("readerId", rid).put("paragraph", p.getInt("index")).put("start", s).put("end", e))
        popup(rid) { it.optJSONObject("word")?.optBoolean("canAdd") == true }
        call("reader.add", JSONObject().put("readerId", rid))
        popup(rid) { it.optJSONObject("word")?.optString("save") == "Created" }
    }

    private fun waitUntil(what: String, f: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!f()) { check(System.currentTimeMillis() < until) { "시간 초과: $what" }; Thread.sleep(50) }
    }

    @Test fun bibleFlow() {
        val home = call("bible.home") as JSONObject
        assertEquals(66, home.getJSONArray("books").length())
        assertTrue(home.getString("attribution").contains("Berean"))
        val gen = call("bible.book", JSONObject().put("code", "GEN")) as JSONObject
        assertEquals(50, gen.getJSONArray("chapters").length())
        assertFalse(gen.getBoolean("started"))

        val rid = (call("books.open", JSONObject().put("slug", "bsb/GEN").put("chapter", 0)) as JSONObject).getString("id")
        val first = ui(rid) { it.getJSONArray("paragraphs").length() > 5 }
        val book = first.getJSONObject("book")
        assertEquals("GEN", book.getString("bible"))
        assertEquals("chapter", book.getString("mode"))
        assertEquals("Genesis 1", book.getString("chapterLabel"))
        assertEquals("Berean Standard Bible (BSB) · public domain", book.getString("attribution"))
        val paras = paragraphs(first)
        assertEquals(10_000, paras.first().getInt("index"))
        // 소제목 문단과 절 위치(extra)가 실린다.
        assertTrue(paras.first().getBoolean("heading"))
        val verse1 = paras.first { it.getString("text").startsWith("In the beginning") }
        assertTrue(verse1.getString("extra").contains("\"v\""))

        // 각주: 장 안 차례 글자, 다른 구절은 갈 곳까지.
        val notes = (call("bible.notes", JSONObject().put("code", "GEN").put("chapter", 1)) as JSONObject).getJSONArray("notes")
        assertTrue(notes.length() > 0)
        val n0 = notes.getJSONObject(0)
        assertEquals("a", n0.getString("label"))
        val ref = n0.getJSONArray("segs").let { s -> (0 until s.length()).map(s::getJSONObject) }.first { !it.isNull("ref") }.getJSONObject("ref")
        assertEquals("2CO", ref.getString("code"))
        val loc = call("bible.locate", JSONObject().put("code", ref.getString("code")).put("chapter", ref.getInt("chapter")).put("verse", ref.getInt("verse"))) as JSONObject
        assertEquals("bsb/2CO", loc.getString("slug"))
        assertEquals(3, loc.getInt("chapter"))
        assertFalse(loc.isNull("paragraph"))
        // 설정을 끄면 각주 없음.
        call("settings.set", JSONObject().put("settings", JSONObject().put("showBibleNotes", false)))
        assertEquals(0, (call("bible.notes", JSONObject().put("code", "GEN").put("chapter", 1)) as JSONObject).getJSONArray("notes").length())
        call("settings.set", JSONObject().put("settings", JSONObject().put("showBibleNotes", true)))

        // 단어 저장 → 카드 출처 "Genesis 1:1", 책 자리.
        tapAndAdd(rid, verse1, "beginning")
        val card = (call("vocab.list") as JSONArray).getJSONObject(0)
        assertEquals("Genesis 1:1", card.getString("source"))
        assertEquals("bsb/GEN", card.getJSONObject("book").getString("slug"))
        assertEquals(0, card.getJSONObject("book").getInt("chapter"))
        assertEquals("read", (call("books.source", JSONObject().put("slug", "bsb/GEN").put("chapter", 0)) as JSONObject).getString("target"))

        // 보이는 문단만 분석: 멈춘 자리(처음 몇 문단) + 뒤 2개.
        val last = paras.last().getInt("index")
        call("reader.settled", JSONObject().put("readerId", rid).put("first", 10_000).put("last", 10_003))
        ui(rid) { u -> paragraphs(u).filter { it.getInt("index") <= 10_005 && !it.getBoolean("heading") }.all { it.getString("state") == "DONE" } }
        assertTrue(paragraphs(ui(rid) { true }).any { it.getInt("index") > 10_008 && it.getString("state") == "PENDING" })

        // 읽던 위치: 다른 자리에서 멈추면 저장, 마지막 문단이 보이면 장은 읽음.
        call("reader.settled", JSONObject().put("readerId", rid).put("first", last - 2).put("last", last))
        waitUntil("읽음") { (call("bible.book", JSONObject().put("code", "GEN")) as JSONObject).getJSONArray("chapters").getJSONObject(0).getBoolean("read") }
        waitUntil("위치") { Graph.books.bySlug("bsb/GEN")!!.posParagraph == last - 2 - 10_000 }

        // 한번에 읽기로 전환(책마다 기억).
        call("books.mode", JSONObject().put("readerId", rid).put("mode", "continuous"))
        ui(rid) { it.getJSONObject("book").getString("mode") == "continuous" }
        call("reader.close", JSONObject().put("readerId", rid))
        waitUntil("모드 저장") { Graph.books.bySlug("bsb/GEN")!!.readMode.name == "CONTINUOUS" }

        // 다시 열면 읽던 자리로 스크롤 요청.
        val rid2 = (call("books.open", JSONObject().put("slug", "bsb/GEN")) as JSONObject).getString("id")
        val scroll = event("reader.scroll") { it.getString("id") == rid2 }
        assertEquals(last - 2, scroll.getInt("ord"))
        // 이어 읽기 카드.
        val cont = (call("books.home") as JSONObject).getJSONObject("continue")
        assertEquals("bsb/GEN", cont.getString("slug"))
        assertEquals("1장", cont.getString("chapterTitle"))
    }

    /** 받다가 앱이 꺼진 책은 다음 시작 때 "실패(중단됨)" → 서재 "내 책"에 남고 다시 받기를 누를 수 있다. */
    @Test fun interruptedDownloadFails() {
        Graph.books.ensureBook("mary-shelley/frankenstein", StandardEbooksSource.SOURCE, "Frankenstein", "Mary Shelley", 3, BookState.DOWNLOADING)
        controller.close()
        controller = Controller(AppPaths(tmp.root)) { messages.put(JSONObject(it.toString())) }
        controller.start()
        val mine = (call("books.home") as JSONObject).getJSONArray("mine")
        assertEquals(1, mine.length())
        assertEquals("FAILED", mine.getJSONObject(0).getJSONObject("book").getString("state"))
        assertEquals("받지 못했어요 (중단됨)", mine.getJSONObject(0).getString("status"))
    }

    @Test fun novelFlow() {
        val home = call("books.home") as JSONObject
        assertEquals(43, home.getJSONArray("available").length())
        assertEquals(0, home.getJSONArray("mine").length())
        assertTrue(home.isNull("continue"))

        // 받은 것처럼 넣는다(받기·EPUB 파싱은 EpubParserTest·RealBookDownloadTest).
        val slug = "a-a-milne/winnie-the-pooh"
        val store = Graph.books
        val id = store.ensureBook(slug, StandardEbooksSource.SOURCE, "Winnie-the-Pooh", "A. A. Milne", 1, BookState.IMPORTING)
        val chs = store.addOutline(id, emptyList(), listOf(
            BookStore.OutlineChapter("In Which We Are Introduced", null, 2, 20),
            BookStore.OutlineChapter("In Which Pooh Goes Visiting", null, 2, 20),
        ))
        store.fillChapter(chs[0], listOf(NewParagraph("Here is Edward Bear, coming downstairs now, bump, bump, bump."), NewParagraph("Sometimes he feels there really is another way.")))
        store.fillChapter(chs[1], listOf(NewParagraph("Edward Bear, known to his friends as Winnie-the-Pooh, was walking through the forest."), NewParagraph("He was humming proudly to himself.")))
        store.setWordCount(id, 40)
        store.setState(id, BookState.READY, 1f)

        val shelf = call("books.home") as JSONObject
        assertEquals(1, shelf.getJSONArray("mine").length())
        assertEquals("40단어", shelf.getJSONArray("mine").getJSONObject(0).getString("status"))
        val detail = call("books.detail", JSONObject().put("slug", slug)) as JSONObject
        assertEquals(2, detail.getJSONArray("chapters").length())

        val rid = (call("books.open", JSONObject().put("slug", slug)) as JSONObject).getString("id")
        val u0 = ui(rid) { it.getJSONArray("paragraphs").length() == 2 }
        assertEquals(0, u0.getJSONObject("book").getInt("chapter"))
        assertEquals(1, u0.getJSONObject("book").getJSONObject("next").getInt("index"))
        // 장 이동 → 그 장 첫 문단으로 스크롤 요청.
        call("books.chapter", JSONObject().put("readerId", rid).put("index", 1))
        val u1 = ui(rid) { it.getJSONObject("book").optInt("chapter") == 1 && paragraphs(it).firstOrNull()?.getString("text")?.startsWith("Edward") == true }
        assertEquals(chs[1].firstOrd, event("reader.scroll") { it.getString("id") == rid && it.getInt("ord") == chs[1].firstOrd }.getInt("ord"))
        tapAndAdd(rid, paragraphs(u1)[1], "humming")
        val card = (call("vocab.list") as JSONArray).getJSONObject(0)
        assertEquals("Pooh · 2장", card.getString("source"))
        assertEquals("https://standardebooks.org/ebooks/$slug", card.getString("url"))
        assertEquals(1, card.getJSONObject("book").getInt("chapter"))
        assertEquals(1, card.getJSONObject("book").getInt("paragraph"))

        // 한번에 읽기: 장 머리(제목)가 문단 위에 붙고 두 장이 이어진다.
        call("books.mode", JSONObject().put("readerId", rid).put("mode", "continuous"))
        val cu = ui(rid) { it.getJSONObject("book").getString("mode") == "continuous" && it.getJSONArray("paragraphs").length() == 4 }
        assertEquals(2, cu.getJSONObject("book").getJSONArray("heads").length())
        call("reader.close", JSONObject().put("readerId", rid))

        // 삭제: 본문은 지우고 카드는 남는다. 카드의 "책에서 보기"는 상세(다시 받기)로.
        call("books.delete", JSONObject().put("slug", slug))
        waitUntil("삭제") { Graph.books.bySlug(slug) == null }
        assertEquals(1, (call("vocab.list") as JSONArray).length())
        assertEquals("detail", (call("books.source", JSONObject().put("slug", slug).put("chapter", 1)) as JSONObject).getString("target"))
        assertNotNull(call("books.detail", JSONObject().put("slug", slug)))
    }
}
