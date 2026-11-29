package io.github.manig235.gloss.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayPickerTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun item(src: String, topic: String, n: Int, ageH: Long, image: Boolean = true, summary: Boolean = true) = FeedItem(
        url = "https://$src.example.com/2026/11/story-$topic-$n",
        title = "$src $topic $n",
        summary = if (summary) "Summary $n" else null,
        sourceId = src,
        topicId = topic,
        publishedAt = now - ageH * hour,
        imageUrl = if (image) "https://img/$src/$n.jpg" else null,
    )

    @Test
    fun picksOneFeaturedAndFourOthers_diverseSources() {
        val items = listOf("a", "b", "c").flatMap { s ->
            listOf(item(s, "world", 1, 1), item(s, "business", 2, 2), item(s, "science", 3, 3))
        }
        val p = TodayPicker.pick(items, now, seed = 7) { false }
        assertNotNull(p.featured)
        assertEquals(4, p.others.size)
        val all = p.all
        assertEquals(5, all.map { it.url }.toSet().size)
        // 세 매체가 모두 나온다.
        assertEquals(setOf("a", "b", "c"), all.map { it.sourceId }.toSet())
        // 매체 한 곳이 3편 이상 차지하지 않는다.
        assertTrue(all.groupBy { it.sourceId }.values.all { it.size <= 2 })
        // 주제도 섞인다.
        assertTrue(all.map { it.topicId }.toSet().size >= 3)
    }

    @Test
    fun excludesKnownAndNonArticlesAndDuplicates() {
        val known = item("a", "world", 1, 1)
        val video = item("a", "world", 2, 1).copy(url = "https://a.example.com/video/2026/11/clip")
        val live = item("b", "world", 3, 1).copy(url = "https://b.example.com/world/live/2026/nov/29/updates")
        val ok1 = item("b", "business", 4, 2)
        val dup = ok1.copy(topicId = "world")
        val ok2 = item("c", "science", 5, 3)
        val p = TodayPicker.pick(listOf(known, video, live, ok1, dup, ok2), now, 1) { it == known.url }
        val urls = p.all.map { it.url }
        assertEquals(setOf(ok1.url, ok2.url), urls.toSet())
        assertEquals(2, urls.size)
    }

    @Test
    fun skipsPuzzlesCartoonsAndNewsletterPromos() {
        val junk = listOf(
            "Solution to Evan Birnholz’s Nov. 29 crossword, ‘Redesigning Cities’",
            "Pepper…and Salt",
            "The War Room newsletter: The best armies in history",
            "Arts Calendar: Happenings for the Week of November 30",
            "Watch: Flames rise from burning ship",
        ).mapIndexed { i, t -> item("a", "culture", i, 1).copy(title = t) }
        val good = item("b", "world", 9, 1)
        val p = TodayPicker.pick(junk + good, now, 1) { false }
        assertEquals(listOf(good.url), p.all.map { it.url })
    }

    @Test
    fun prefersRecent48h_butFallsBackWhenTooFew() {
        val recent = (1..5).map { item("s$it", "world", it, it.toLong()) }
        val old = (6..9).map { item("s$it", "world", it, 24L * 10) }
        val p = TodayPicker.pick(recent + old, now, 3) { false }
        assertTrue(p.all.all { now - it.publishedAt!! <= TodayPicker.RECENT_MS })

        // 최근 기사가 부족하면 오래된 것도 쓴다.
        val p2 = TodayPicker.pick(recent.take(2) + old, now, 3) { false }
        assertEquals(5, p2.all.size)
    }

    @Test
    fun featuredPrefersImageAndSummary() {
        val items = listOf(
            item("a", "world", 1, 1, image = false),
            item("b", "world", 2, 1, image = false),
            item("c", "world", 3, 5, image = true),
        )
        repeat(5) { seed ->
            val p = TodayPicker.pick(items, now, seed.toLong()) { false }
            assertEquals("c", p.featured!!.sourceId)
        }
    }

    @Test
    fun stableForSameSeed_variesAcrossSeeds() {
        val items = ('a'..'f').flatMap { s -> listOf(item("$s", "world", 1, 1), item("$s", "culture", 2, 2)) }
        val a = TodayPicker.pick(items, now, 42) { false }
        val b = TodayPicker.pick(items, now, 42) { false }
        assertEquals(a, b)
        val featuredSources = (0L..20L).map { TodayPicker.pick(items, now, it) { false }.featured!!.sourceId }.toSet()
        assertTrue(featuredSources.size > 1)
    }

    @Test
    fun refreshAvoidsPreviousPicksWhenEnoughLeft() {
        val items = ('a'..'e').flatMap { s -> (1..3).map { n -> item("$s", "world", n, n.toLong()) } }
        val first = TodayPicker.pick(items, now, 1) { false }
        val second = TodayPicker.pick(items, now, 2, avoid = first.all.map { it.url }.toSet()) { false }
        assertTrue(second.all.none { it.url in first.all.map { f -> f.url } })
    }

    @Test
    fun singleSource_givesMixedTopics() {
        val items = listOf("world", "business", "science", "culture", "opinion").flatMapIndexed { i, t ->
            listOf(item("only", t, i * 2, i.toLong() + 1), item("only", t, i * 2 + 1, i.toLong() + 1))
        }
        val p = TodayPicker.pick(items, now, 9) { false }
        assertEquals(5, p.all.size)
        assertEquals(5, p.all.map { it.topicId }.toSet().size)
    }

    @Test
    fun empty() {
        val p = TodayPicker.pick(emptyList(), now, 1) { false }
        assertNull(p.featured)
        assertTrue(p.others.isEmpty())
        assertTrue(p.isEmpty)
        assertFalse(TodayPicker.pick(listOf(item("a", "world", 1, 1)), now, 1) { false }.isEmpty)
    }

    @Test
    fun feedPlan_respectsTopicsAndDedupsUrls() {
        val plan = TodayRepository.feedPlan(setOf("bbc", "aljazeera", "ap", "unknown"), seed = 1) { id ->
            if (id == "bbc") setOf("technology", "opinion") else setOf("world", "science")
        }
        // BBC는 오피니언 피드가 없어 기술만, 알자지라는 같은 피드 한 번만, AP는 피드 없음.
        assertEquals(listOf("aljazeera" to "world", "bbc" to "technology"), plan.map { it.sourceId to it.topicId })
        // 주제를 하나도 고르지 않았으면 매체의 모든 주제(최대 3개).
        val all = TodayRepository.feedPlan(setOf("guardian"), 1) { emptySet() }
        assertEquals(3, all.size)
    }

    @Test
    fun cacheRoundTrip() {
        val picks = TodayPicks(item("a", "world", 1, 1), listOf(item("b", "science", 2, 2, image = false, summary = false)), now)
        val c = TodayRepository.Cached("2026-11-29", "a:world", picks)
        val back = TodayRepository.decode(org.json.JSONObject(TodayRepository.encode(c).toString()))
        assertEquals(c, back)
    }
}
