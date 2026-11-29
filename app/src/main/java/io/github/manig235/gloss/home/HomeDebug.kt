package io.github.manig235.gloss.home

import android.content.Context
import android.content.pm.ApplicationInfo
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.sources.FeedItem
import io.github.manig235.gloss.sources.TodayPicks

/**
 * 디버그 빌드 전용 "가짜 데이터로 홈 보기". 실제 RSS·단어장이 비어 있어도 채워진 홈을 확인하려고 둔다.
 * 설정 화면 맨 아래(디버그 빌드에서만 보임)에서 켜고 끈다. 릴리스 빌드에서는 항상 꺼져 있다.
 */
internal object HomeDebug {
    private const val PREFS = "gloss_home_debug"

    fun isDebuggable(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    fun enabled(context: Context): Boolean =
        isDebuggable(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("fake_home", false)

    fun setEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("fake_home", value).apply()
    }

    const val FAKE_DUE = 12

    fun today(now: Long = System.currentTimeMillis()): TodayPicks {
        val h = 60 * 60_000L
        return TodayPicks(
            featured = FeedItem(
                url = "https://www.theguardian.com/environment/2026/nov/29/cities-plastic-rivers",
                title = "Cities race to curb plastic waste before it reaches the sea",
                summary = "From Jakarta to Lagos, local governments are testing river barriers, deposit schemes and bans on single-use packaging — with mixed results.",
                sourceId = "guardian", topicId = "science", publishedAt = now - 2 * h,
            ),
            others = listOf(
                FeedItem("https://www.bbc.com/news/technology-1", "Why chipmakers are betting on smaller, slower AI models", null, "bbc", "technology", now - 3 * h),
                FeedItem("https://www.nytimes.com/2026/11/29/business/rates.html", "Central banks signal a long pause as inflation cools unevenly", null, "nyt", "business", now - 5 * h),
                FeedItem("https://www.npr.org/2026/11/29/culture-1", "The quiet comeback of the neighborhood bookstore", null, "npr", "culture", now - 7 * h),
                FeedItem("https://www.theguardian.com/world/2026/nov/29/talks", "Diplomats inch toward a ceasefire framework after marathon talks", null, "guardian", "world", now - 9 * h),
            ),
            fetchedAt = now - 20 * 60_000L,
        )
    }

    fun recent(now: Long = System.currentTimeMillis()): List<Article> {
        val d = 24 * 60 * 60_000L
        return listOf(
            Article(-1, "https://www.bbc.com/news/science-1", "bbc", "Astronomers spot a planet that should not exist", fetchedAt = now - 3 * 60 * 60_000L, readAt = now - 3 * 60 * 60_000L),
            Article(-2, "https://www.nytimes.com/2026/11/27/opinion/x.html", "nyt", "The case for boring infrastructure", fetchedAt = now - d - 60_000L, readAt = now - d),
            Article(-3, "https://www.ft.com/content/abc", "web", "How small exporters are rewriting supply chains", fetchedAt = now - 3 * d, readAt = now - 3 * d),
        )
    }
}
