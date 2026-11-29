package io.github.manig235.gloss.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionTest {

    private fun p(x: String) = Block("p", x)
    private val long1 = "The government announced on Tuesday that it would expand the programme to cover every region of the country by next spring."
    private val long2 = "Critics said the plan was underfunded and warned that local councils would struggle to hire enough staff to run it."

    @Test
    fun dropsAdsCaptionsNewsletterAndShare() {
        val out = ParagraphCleaner.clean(
            listOf(
                p("Advertisement"),
                p("By Jane Doe"),
                p(long1),
                p("SKIP ADVERTISEMENT"),
                p("Sign up for our morning newsletter to get the news delivered."),
                p("Protesters gathered outside parliament. Photograph: John Smith/Reuters"),
                p("Share"),
                p(long2),
                p("Most viewed"),
            ),
            title = "Some title",
        )
        assertEquals(listOf(long1, long2), out)
    }

    @Test
    fun mergesFragmentsAndKeepsParagraphBoundaries() {
        val out = ParagraphCleaner.clean(
            listOf(
                p("The minister said that the decision"),
                p("was taken after weeks of talks with unions."),
                p(long1),
                Block("h", "What happens next"),
                p(long2),
            )
        )
        assertEquals(
            listOf("The minister said that the decision was taken after weeks of talks with unions.", long1, "What happens next", long2),
            out,
        )
    }

    @Test
    fun normalizesWhitespaceDedupsAndDropsTitleAndTrailingHeading() {
        val out = ParagraphCleaner.clean(
            listOf(
                p("Big News Today"),
                p("  $long1\n  "),
                p(long1),
                p("Prices rose&nbsp;3%   last  month."),
                Block("h", "Related"),
            ),
            title = "Big news today",
        )
        assertEquals(listOf(long1, "Prices rose 3% last month."), out)
    }

    @Test
    fun stopsAtEndOfArticleMarkers() {
        val out = ParagraphCleaner.clean(
            listOf(p(long1), p(long2), p("A third paragraph that is long enough to count as text."),
                p("Explore more on these topics"), p("Unrelated teaser paragraph for another story entirely, quite long."))
        )
        assertEquals(3, out.size)
    }

    @Test
    fun byline() {
        assertEquals("Jane Doe and John Roe", ParagraphCleaner.cleanByline("By Jane Doe and John Roe"))
        assertNull(ParagraphCleaner.cleanByline("  "))
    }

    private fun ex(notFree: Boolean = false, wall: Boolean = false, hints: List<String> = emptyList()) =
        Extracted("T", null, null, null, null, null, emptyList(), hints, notFree, wall)

    @Test
    fun paywallVerdicts() {
        val full = List(20) { long1 }
        val teaser = listOf(long1, long2)
        assertEquals(Verdict.OK, PaywallDetector.judge(ex(), full, paidSource = false))
        // 로그인한 유료 기사: isAccessibleForFree=false지만 본문이 길다.
        assertEquals(Verdict.OK, PaywallDetector.judge(ex(notFree = true), full, paidSource = true))
        assertEquals(Verdict.PAYWALL, PaywallDetector.judge(ex(wall = true), teaser, paidSource = true))
        assertEquals(Verdict.PAYWALL, PaywallDetector.judge(ex(hints = listOf("already a subscriber")), teaser, false))
        assertEquals(Verdict.PAYWALL, PaywallDetector.judge(ex(), emptyList(), paidSource = true))
        assertEquals(Verdict.NOT_ARTICLE, PaywallDetector.judge(ex(), listOf("Home"), paidSource = false))
        assertEquals(Verdict.OK, PaywallDetector.judge(ex(), teaser + long1 + long2 + long1, paidSource = false))
        // 홈페이지: 짧은 제목만 여러 개.
        val headlines = List(30) { "Headline number $it about something" }
        assertEquals(Verdict.NOT_ARTICLE, PaywallDetector.judge(ex(), headlines, paidSource = false))
        assertEquals(Verdict.NOT_ARTICLE, PaywallDetector.judge(ex().copy(ogType = "website"), teaser + long1, false))
        assertEquals(Verdict.OK, PaywallDetector.judge(ex().copy(ogType = "article"), teaser + long1 + long2 + long1, false))
    }

    @Test
    fun parsesExtractJson() {
        val json = """{"title":"  A  title ","byline":"By Kim","published":"2026-11-29T08:00:00Z","url":"https://x.com/a",
            "canonical":null,"blocks":[{"k":"p","x":"One"},{"k":"h","x":"Two"}],"hints":["to continue reading"],
            "notFree":true,"wall":false}"""
        val e = Extracted.fromJson(json)!!
        assertEquals("A title", e.title)
        assertEquals("Kim", e.byline)
        assertEquals(java.time.Instant.parse("2026-11-29T08:00:00Z").toEpochMilli(), e.publishedAt)
        assertNull(e.canonical)
        assertEquals(listOf(Block("p", "One"), Block("h", "Two")), e.blocks)
        assertTrue(e.notFree)
        assertFalse(e.wall)
        assertNull(Extracted.fromJson("null"))
        assertNull(Extracted.fromJson("garbage"))
    }

    @Test
    fun urlCleaning() {
        assertEquals("https://www.ft.com/content/f795cbde", ArticleUrl.clean("https://www.ft.com/content/f795cbde?syn-25a6b1a6=1"))
        assertEquals("https://www.aljazeera.com/news/2026/11/29/x", ArticleUrl.clean("https://www.aljazeera.com/news/2026/11/29/x?traffic_source=rss"))
        assertEquals("https://example.com/a?id=5", ArticleUrl.clean("https://Example.com/a?utm_source=x&id=5&utm_medium=y#frag"))
        assertTrue(ArticleUrl.sameArticle("https://www.nytimes.com/2026/11/29/world/x.html", "https://nytimes.com/2026/11/29/world/x.html?unlocked=1"))
        assertFalse(ArticleUrl.looksLikeArticle("https://www.bbc.com/news/videos/c123"))
        assertTrue(ArticleUrl.looksLikeArticle("https://www.bbc.com/news/articles/c123abc"))
    }

    @Test
    fun sourceIdForUrl() {
        assertEquals("bbc", SourceCatalog.sourceIdForUrl("https://www.bbc.co.uk/news/articles/x"))
        assertEquals("nyt", SourceCatalog.sourceIdForUrl("https://www.nytimes.com/2026/11/29/x.html"))
        assertEquals("wsj", SourceCatalog.sourceIdForUrl("https://www.wsj.com/world/x"))
        assertEquals("guardian", SourceCatalog.sourceIdForUrl("https://amp.theguardian.com/world/x"))
        assertEquals("web", SourceCatalog.sourceIdForUrl("https://example.org/a"))
        assertEquals("web", SourceCatalog.sourceIdForUrl("https://notnytimes.com/a"))
    }

    @Test
    fun inputAndUserAgent() {
        assertEquals("https://www.npr.org/2026/11/29/x", normalizeInput("Read this https://www.npr.org/2026/11/29/x."))
        assertEquals("https://bbc.com/news/x", normalizeInput("bbc.com/news/x"))
        assertNull(normalizeInput("hello world"))
        val ua = "Mozilla/5.0 (Linux; Android 14; SM-S918N Build/UP1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36"
        assertEquals("Mozilla/5.0 (Linux; Android 14; SM-S918N Build/UP1A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36", modernUserAgent(ua))
    }

    @Test
    fun faviconLinks() {
        val html = """<html><head>
            <link rel="apple-touch-icon" href="https://cdn.x/icon.svg" sizes="any">
            <link rel="apple-touch-icon" href="https://cdn.x/apple-512.png" sizes="512x512">
            <link rel="apple-touch-icon" sizes="180x180" href="/apple-180.png">
            <link rel="icon" type="image/png" sizes="32x32" href="favicon-32.png">
            <link rel="shortcut icon" href="/favicon.ico">
            <link rel="mask-icon" href="/mask.png">
            <link rel="stylesheet" href="/a.css">
            </head><body><link rel="icon" href="/late.png"></body></html>"""
        val links = FaviconLoader.iconLinks(html, "https://www.example.com/news")
        assertEquals(
            listOf(
                "https://www.example.com/apple-180.png",
                "https://www.example.com/favicon-32.png",
                "https://www.example.com/favicon.ico",
                "https://cdn.x/apple-512.png",
            ),
            links,
        )
    }
}
