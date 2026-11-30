package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.sources.RssFetcher
import io.github.manig235.gloss.sources.SourcesPlatform
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 기사 기능(매체·주제 설정, 앱 안 브라우저 결과 저장)을 UI·셸이 보내는 요청 그대로 돌린다. 네트워크 없이. */
class ArticlesFlowTest {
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

    private fun reply(action: String, params: JSONObject = JSONObject()): JSONObject {
        val id = ids.incrementAndGet()
        controller.handle(params.put("id", id).put("action", action))
        val until = System.currentTimeMillis() + 30_000
        while (true) {
            val m = messages.poll(until - System.currentTimeMillis(), TimeUnit.MILLISECONDS) ?: error("시간 초과")
            if (m.optString("type") == "reply" && m.optInt("id") == id) return m
        }
    }

    private fun call(action: String, params: JSONObject = JSONObject()): Any? {
        val r = reply(action, params)
        check(r.getBoolean("ok")) { "$action: ${r.optString("error")}" }
        return r.opt("result")
    }

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

    @Test fun sourcesAndTopics() {
        val first = call("sources.state") as JSONObject
        assertEquals(0, first.getJSONArray("selected").length())
        val nyt = (0 until first.getJSONArray("sources").length()).map { first.getJSONArray("sources").getJSONObject(it) }.first { it.getString("id") == "nyt" }
        assertTrue(nyt.getBoolean("paid"))
        assertTrue(nyt.getString("note").contains("nytimes.com/passes"))
        assertEquals(6, first.getJSONArray("topics").length())

        call("sources.set", JSONObject().put("selected", JSONArray(listOf("guardian", "nyt", "nope"))).put("topics", JSONArray(listOf("world", "science", "x"))))
        val s = call("sources.set", JSONObject().put("override", JSONObject().put("sourceId", "guardian").put("topics", JSONArray(listOf("culture"))))) as JSONObject
        assertEquals(listOf("nyt", "guardian"), strings(s.getJSONArray("selected")))
        assertEquals(listOf("world", "science"), strings(s.getJSONArray("common")))
        assertEquals(listOf("culture"), strings(s.getJSONObject("overrides").getJSONArray("guardian")))
        // 덮어쓰기 해제 → 공통 주제를 따른다.
        val back = call("sources.set", JSONObject().put("override", JSONObject().put("sourceId", "guardian").put("topics", JSONObject.NULL))) as JSONObject
        assertFalse(back.getJSONObject("overrides").has("guardian"))
        assertFalse(reply("sources.set", JSONObject().put("override", JSONObject().put("sourceId", "evil"))).getBoolean("ok"))

        // 매체가 없으면 오늘의 기사는 "매체 고르기".
        call("sources.set", JSONObject().put("selected", JSONArray()))
        val today = call("today", JSONObject().put("cachedOnly", true)) as JSONObject
        assertFalse(today.getBoolean("hasSources"))
    }

    @Test fun resolveAndExtract() {
        val r = call("articles.resolve", JSONObject().put("url", "Look: https://www.nytimes.com/2026/11/30/world/x.html?smid=nytcore-ios-share&utm_source=a.")) as JSONObject
        assertEquals("https://www.nytimes.com/2026/11/30/world/x.html?smid=nytcore-ios-share&utm_source=a", r.getString("open"))
        assertEquals("https://www.nytimes.com/2026/11/30/world/x.html", r.getString("clean"))
        assertEquals("nyt", r.getString("sourceId"))
        assertTrue(r.getBoolean("paid"))
        assertTrue(r.getString("loginUrl").startsWith("https://myaccount.nytimes.com/"))
        assertTrue(r.isNull("existingId"))
        assertFalse(reply("articles.resolve", JSONObject().put("url", "hello world")).getBoolean("ok"))
        val home = call("articles.resolve", JSONObject().put("sourceId", "bbc")) as JSONObject
        assertEquals("https://www.bbc.com/news", home.getString("open"))
        assertTrue(home.getBoolean("manual"))

        val script = (call("articles.script") as JSONObject).getString("script")
        assertTrue(script.contains("__glossExtract(") && script.contains("Readability"))

        // 유료 매체에서 본문이 짧으면 유료 벽 → 저장 안 함.
        val wall = JSONObject().put("title", "Big story").put("blocks", JSONArray().put(JSONObject().put("k", "p").put("x", "Subscribe to continue reading this article.")))
            .put("hints", JSONArray().put("subscribe to continue")).put("wall", true)
        val paywalled = call("articles.extracted", JSONObject().put("json", wall.toString()).put("here", r.getString("open")).put("target", r.getString("open")).put("auto", true)) as JSONObject
        assertEquals("PAYWALL", paywalled.getString("verdict"))
        assertFalse(paywalled.has("id"))

        // 전체 기사 → 처음 요청한(정리된) 주소로 저장, 같은 주소를 다시 열면 그 id.
        val body = (1..6).map { "Paragraph $it of the story explains what happened in the city council meeting today, and why it matters for the many residents who rely on the buses to get to work, school and hospital appointments every day." }
        val full = JSONObject().put("title", "Council votes on buses").put("byline", "By Jane Doe").put("published", "2026-11-30T08:00:00Z")
            .put("canonical", "https://www.nytimes.com/2026/11/30/world/x.html")
            .put("blocks", JSONArray(body.map { JSONObject().put("k", "p").put("x", it) } + JSONObject().put("k", "p").put("x", "Advertisement")))
        val ok = call("articles.extracted", JSONObject().put("json", full.toString()).put("here", r.getString("open")).put("target", r.getString("open")).put("auto", true)) as JSONObject
        assertEquals("OK", ok.getString("verdict"))
        assertEquals(6, ok.getInt("paragraphs"))
        val id = ok.getLong("id")
        val again = call("articles.resolve", JSONObject().put("url", "https://www.nytimes.com/2026/11/30/world/x.html")) as JSONObject
        assertEquals(id, again.getLong("existingId"))
        val list = call("articles.list") as JSONArray
        val saved = list.getJSONObject(0)
        assertEquals("Council votes on buses", saved.getString("title"))
        assertEquals("nyt", saved.getString("sourceId"))
        assertEquals("Jane Doe", saved.getString("byline"))
        assertEquals(6, saved.getInt("paragraphs"))
        // 읽기 화면으로 바로 연다.
        assertNotNull((call("reader.open", JSONObject().put("articleId", id)) as JSONObject).getString("id"))

        // 기사 아닌 페이지(목록).
        val listing = JSONObject().put("title", "News").put("ogType", "website")
            .put("blocks", JSONArray((1..20).map { JSONObject().put("k", "p").put("x", "Short headline number $it here") }))
        val no = call("articles.extracted", JSONObject().put("json", listing.toString()).put("here", "https://www.bbc.com/news")) as JSONObject
        assertEquals("NOT_ARTICLE", no.getString("verdict"))
    }

    @Test fun faviconHelpers() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0, 0, 0, 13, 'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte(), 0, 0, 0, 120, 0, 0, 0, 120)
        assertEquals("image/png", DesktopArticles.imageType(png))
        assertEquals(120, DesktopArticles.imageWidth(png))
        val ico = byteArrayOf(0, 0, 1, 0, 2, 0, 16, 16, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        assertEquals("image/x-icon", DesktopArticles.imageType(ico))
        assertEquals(256, DesktopArticles.imageWidth(ico))
        assertEquals(null, DesktopArticles.imageType("<html>".toByteArray()))
    }

    /** 실제 공식 RSS(무료 매체) 받기: GLOSS_LIVE=1일 때만(네트워크). */
    @Test fun liveRss() {
        assumeTrue(System.getenv("GLOSS_LIVE") == "1")
        val items = RssFetcher.fetch("https://feeds.bbci.co.uk/news/world/rss.xml", "bbc", "world")
        println("BBC world: ${items.size} items, first=${items.firstOrNull()?.title}")
        assertTrue(items.size >= 5)
        assertTrue(items.all { it.url.startsWith("https://") })
        call("sources.set", JSONObject().put("selected", JSONArray(listOf("bbc", "guardian"))).put("topics", JSONArray(listOf("world", "technology"))))
        val today = call("today", JSONObject().put("refresh", true)) as JSONObject
        val picks = today.getJSONObject("picks")
        println("today: featured=${picks.optJSONObject("featured")?.optString("title")} others=${picks.getJSONArray("others").length()}")
        assertNotNull(picks.optJSONObject("featured"))
        assertTrue(picks.getJSONArray("others").length() in 3..4)
        assertTrue(java.io.File(SourcesPlatform.filesDir, "today_picks.json").isFile)
        val icon = (call("sources.favicon", JSONObject().put("sourceId", "guardian")) as JSONObject).optString("data")
        println("guardian favicon: ${icon.take(40)}")
        assertTrue(icon.startsWith("data:image/"))
    }
}
