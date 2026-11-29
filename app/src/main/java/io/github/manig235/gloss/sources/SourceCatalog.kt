package io.github.manig235.gloss.sources

/**
 * 매체 목록. 아이콘은 앱에 넣지 않고 실행 시 파비콘을 받아온다(공식 로고 번들 금지).
 * RSS 주소는 sources/ 담당 작업이 실제로 받아 보고 확정한다(아래 값은 초안).
 */
data class Source(
    val id: String,
    val name: String,
    val homepage: String,
    val paid: Boolean,
    /** 공통 주제 id → RSS 주소들. */
    val feeds: Map<String, List<String>>,
    /** 매체 선택 화면에 띄울 짧은 안내(예: NYT의 서울대 Academic Pass). */
    val note: String? = null,
)

data class Topic(val id: String, val nameKo: String)

object SourceCatalog {
    val topics = listOf(
        Topic("world", "세계"),
        Topic("business", "경제"),
        Topic("technology", "기술"),
        Topic("science", "과학"),
        Topic("opinion", "오피니언"),
        Topic("culture", "문화"),
    )

    val sources: List<Source> = listOf(
        Source("nyt", "The New York Times", "https://www.nytimes.com", paid = true,
            feeds = mapOf(
                "world" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/World.xml"),
                "business" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Business.xml"),
                "technology" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Technology.xml"),
                "science" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Science.xml"),
                "opinion" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Opinion.xml"),
                "culture" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Arts.xml"),
            ),
            note = "서울대생은 학교 메일로 무료 (nytimes.com/passes)"),
        Source("guardian", "The Guardian", "https://www.theguardian.com", paid = false,
            feeds = mapOf(
                "world" to listOf("https://www.theguardian.com/world/rss"),
                "business" to listOf("https://www.theguardian.com/business/rss"),
                "technology" to listOf("https://www.theguardian.com/technology/rss"),
                "science" to listOf("https://www.theguardian.com/science/rss"),
                "opinion" to listOf("https://www.theguardian.com/commentisfree/rss"),
                "culture" to listOf("https://www.theguardian.com/culture/rss"),
            )),
        Source("bbc", "BBC News", "https://www.bbc.com/news", paid = false,
            feeds = mapOf(
                "world" to listOf("https://feeds.bbci.co.uk/news/world/rss.xml"),
                "business" to listOf("https://feeds.bbci.co.uk/news/business/rss.xml"),
                "technology" to listOf("https://feeds.bbci.co.uk/news/technology/rss.xml"),
                "science" to listOf("https://feeds.bbci.co.uk/news/science_and_environment/rss.xml"),
                "culture" to listOf("https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml"),
            )),
        Source("npr", "NPR", "https://www.npr.org", paid = false,
            feeds = mapOf(
                "world" to listOf("https://feeds.npr.org/1004/rss.xml"),
                "business" to listOf("https://feeds.npr.org/1006/rss.xml"),
                "technology" to listOf("https://feeds.npr.org/1019/rss.xml"),
                "science" to listOf("https://feeds.npr.org/1007/rss.xml"),
                "culture" to listOf("https://feeds.npr.org/1008/rss.xml"),
            )),
        Source("wsj", "The Wall Street Journal", "https://www.wsj.com", paid = true, feeds = emptyMap()),
        Source("economist", "The Economist", "https://www.economist.com", paid = true, feeds = emptyMap()),
        Source("wapo", "The Washington Post", "https://www.washingtonpost.com", paid = true, feeds = emptyMap()),
        Source("ap", "AP News", "https://apnews.com", paid = false, feeds = emptyMap()),
    )

    fun byId(id: String): Source? = sources.firstOrNull { it.id == id }

    /** 파비콘 주소(실행 시 받아온다). */
    fun faviconUrl(s: Source): String = "${s.homepage.trimEnd('/').substringBefore("/news")}/favicon.ico"
}
