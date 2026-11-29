package io.github.manig235.gloss.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.time.Instant

class RssFetcherTest {

    private fun parse(name: String, source: String = "x", topic: String? = "world"): List<FeedItem> =
        javaClass.getResourceAsStream("/rss/$name")!!.use { RssFetcher.parse(KXmlParser(), it, source, topic) }

    @Test
    fun rss2_guardian() {
        val items = parse("guardian.xml", "guardian")
        // 링크 없는 항목은 빠진다.
        assertEquals(2, items.size)
        val a = items[0]
        assertEquals("Mad about mara: the DIY dance movement helping young Nigerians escape the daily grind", a.title)
        // 추적 쿼리(CMP)는 지운다.
        assertEquals("https://www.theguardian.com/world/2026/nov/27/mad-about-mara", a.url)
        assertEquals("guardian", a.sourceId)
        assertEquals("world", a.topicId)
        assertEquals(Instant.parse("2026-11-27T06:00:56Z").toEpochMilli(), a.publishedAt)
        // 가장 넓은 media:content, 엔티티 해석.
        assertEquals("https://i.guim.co.uk/img/large.jpg?width=460&quality=85", a.imageUrl)
        // HTML 제거, &amp;amp; → &, "Continue reading..." 꼬리 제거.
        val s = a.summary!!
        assertTrue(s, s.startsWith("What started as one artist’s response"))
        assertTrue(s, s.contains("hostel room & producing beats."))
        assertTrue(s, !s.contains("<") && !s.contains("Continue reading"))
        // 선언 안 된 &nbsp;가 있어도 끝까지 읽는다.
        assertEquals("Live: Middle East crisis – latest updates", items[1].title)
    }

    @Test
    fun atom_atlantic() {
        val items = parse("atlantic.xml", "atlantic", "opinion")
        assertEquals(2, items.size)
        val a = items[0]
        assertEquals("The Prediction-Market Bubble", a.title)
        assertEquals("https://www.theatlantic.com/ideas/2026/11/prediction-markets/689543/", a.url)
        // published가 updated보다 우선.
        assertEquals(Instant.parse("2026-11-29T12:00:00Z").toEpochMilli(), a.publishedAt)
        assertEquals("Gambling has eaten the economy.", a.summary)
        assertEquals("https://cdn.theatlantic.com/lead.jpg", a.imageUrl)
        // rel="enclosure" 링크는 기사 주소가 아니다.
        assertEquals("https://www.theatlantic.com/culture/2026/11/second-entry/689544/", items[1].url)
        assertEquals(Instant.parse("2026-11-28T10:00:00Z").toEpochMilli(), items[1].publishedAt)
        assertNull(items[1].summary)
    }

    @Test
    fun rss2_wsj_media_and_encoded() {
        val items = parse("wsj.xml", "wsj")
        assertEquals(2, items.size)
        val a = items[0]
        assertEquals("https://www.wsj.com/world/americas/how-drug-lords-transformed-the-amazon-d6a4dd56", a.url)
        assertEquals("https://images.wsj.net/im-34406941", a.imageUrl)
        assertTrue(a.summary!!.contains("rain forest’s vast"))
        val b = items[1]
        // content:encoded의 첫 사진(추적 픽셀 제외), 오디오 enclosure는 무시.
        assertEquals("https://media.example.com/photo.jpg", b.imageUrl)
        assertEquals("Netanyahu said Saturday night that he was willing.", b.summary)
        assertEquals(Instant.parse("2026-10-03T12:00:00Z").toEpochMilli(), b.publishedAt)
    }

    @Test
    fun dates() {
        val t = Instant.parse("2026-11-29T13:23:35Z").toEpochMilli()
        assertEquals(t, RssFetcher.parseDate("Sun, 29 Nov 2026 13:23:35 +0000"))
        assertEquals(t, RssFetcher.parseDate("Sun, 29 Nov 2026 13:23:35 GMT"))
        assertEquals(t, RssFetcher.parseDate("Sun, 29 Nov 2026 08:23:35 -0500"))
        assertEquals(t, RssFetcher.parseDate("2026-11-29T08:23:35-05:00"))
        assertEquals(t, RssFetcher.parseDate("2026-11-29T13:23:35Z"))
        assertEquals(t, RssFetcher.parseDate("29 Nov 2026 13:23:35 GMT"))
        assertNull(RssFetcher.parseDate("yesterday"))
    }

    @Test
    fun stripHtmlAndEllipsize() {
        assertEquals("A & B “quoted” — ok", TextUtil.stripHtml("<p>A &amp; B &#8220;quoted&#x201D; &mdash; ok</p>"))
        assertEquals("one two", TextUtil.stripHtml("<p>one</p><p>two</p><script>x()</script>"))
        val long = "First sentence here. " + "word ".repeat(100)
        assertEquals("First sentence here.", TextUtil.ellipsize(long, 30))
    }
}
