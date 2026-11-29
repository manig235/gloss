package io.github.manig235.gloss.sources

import java.net.URI

/**
 * 매체 목록. 아이콘은 앱에 넣지 않고 실행 시 파비콘을 받아온다(공식 로고 번들 금지, [FaviconLoader]).
 * RSS 주소는 2026-11-29에 하나씩 받아 보고 확정했다(공식 피드만).
 */
data class Source(
    val id: String,
    val name: String,
    val homepage: String,
    val paid: Boolean,
    /** 공통 주제 id → RSS 주소들. 공식 공개 피드가 없으면 비어 있다(앱 안 브라우저로 직접 고르기만 가능). */
    val feeds: Map<String, List<String>>,
    /** 매체 선택 화면에 띄울 짧은 안내(예: NYT의 서울대 Academic Pass). */
    val note: String? = null,
    /** 이 매체 기사로 볼 호스트(하위 도메인 포함). 비우면 homepage 호스트. */
    val domains: List<String> = emptyList(),
    /**
     * 매체의 전체 화면 로그인 페이지. "{url}"은 로그인 뒤 돌아갈 기사 주소(인코딩)로 바뀐다.
     * 기사 페이지 안의 로그인 팝업은 앱 안 브라우저에서 잘려 보이는 경우가 있어(NYT) 별도 페이지로 연다.
     */
    val loginUrl: String? = null,
) {
    fun loginUrlFor(returnUrl: String): String? =
        loginUrl?.replace("{url}", java.net.URLEncoder.encode(returnUrl, "UTF-8"))

    /** 주소 → 매체 판별에 쓰는 도메인(www. 뺀 것). */
    val hosts: List<String>
        get() = domains.ifEmpty { listOfNotNull(hostOf(homepage)) }

    /** 매체 이름 첫 글자(대체 아이콘용). "The New York Times" → "N". */
    val initial: String
        get() = name.removePrefix("The ").trim().take(1).uppercase()
}

data class Topic(val id: String, val nameKo: String)

object SourceCatalog {
    /** 공유로 받은 기사 등 목록에 없는 매체. */
    const val WEB = "web"

    val topics = listOf(
        Topic("world", "세계"),
        Topic("business", "경제"),
        Topic("technology", "기술"),
        Topic("science", "과학"),
        Topic("opinion", "오피니언"),
        Topic("culture", "문화"),
    )

    val sources: List<Source> = listOf(
        // ---- 유료(사용자 본인 구독으로 앱 안 브라우저에서 로그인) ----
        Source("nyt", "The New York Times", "https://www.nytimes.com", paid = true,
            feeds = mapOf(
                "world" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/World.xml"),
                "business" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Business.xml"),
                "technology" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Technology.xml"),
                "science" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Science.xml"),
                "opinion" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Opinion.xml"),
                "culture" to listOf("https://rss.nytimes.com/services/xml/rss/nyt/Arts.xml"),
            ),
            note = "서울대생은 학교 메일로 무료 (nytimes.com/passes)",
            domains = listOf("nytimes.com"),
            loginUrl = "https://myaccount.nytimes.com/auth/enter-email?response_type=cookie&client_id=vi&redirect_uri={url}"),
        // WSJ 공식 피드(wsj.com/news/rss-news-and-feeds). 옛 feeds.a.dj.com은 2025-01 이후 멈췄다.
        Source("wsj", "The Wall Street Journal", "https://www.wsj.com", paid = true,
            feeds = mapOf(
                "world" to listOf("https://feeds.content.dowjones.io/public/rss/RSSWorldNews"),
                "business" to listOf(
                    "https://feeds.content.dowjones.io/public/rss/WSJcomUSBusiness",
                    "https://feeds.content.dowjones.io/public/rss/RSSMarketsMain",
                ),
                "technology" to listOf("https://feeds.content.dowjones.io/public/rss/RSSWSJD"),
                "science" to listOf("https://feeds.content.dowjones.io/public/rss/socialhealth"),
                "opinion" to listOf("https://feeds.content.dowjones.io/public/rss/RSSOpinion"),
                "culture" to listOf("https://feeds.content.dowjones.io/public/rss/RSSArtsCulture"),
            )),
        Source("economist", "The Economist", "https://www.economist.com", paid = true,
            feeds = mapOf(
                "world" to listOf("https://www.economist.com/international/rss.xml"),
                "business" to listOf(
                    "https://www.economist.com/business/rss.xml",
                    "https://www.economist.com/finance-and-economics/rss.xml",
                ),
                "technology" to listOf("https://www.economist.com/science-and-technology/rss.xml"),
                "science" to listOf("https://www.economist.com/science-and-technology/rss.xml"),
                "opinion" to listOf("https://www.economist.com/leaders/rss.xml"),
                "culture" to listOf("https://www.economist.com/culture/rss.xml"),
            )),
        Source("wapo", "The Washington Post", "https://www.washingtonpost.com", paid = true,
            feeds = mapOf(
                "world" to listOf("https://feeds.washingtonpost.com/rss/world"),
                "business" to listOf("https://feeds.washingtonpost.com/rss/business"),
                "technology" to listOf("https://feeds.washingtonpost.com/rss/business/technology"),
                "science" to listOf("https://feeds.washingtonpost.com/rss/national/health-science"),
                "opinion" to listOf("https://feeds.washingtonpost.com/rss/opinions"),
                "culture" to listOf(
                    "https://feeds.washingtonpost.com/rss/entertainment",
                    "https://feeds.washingtonpost.com/rss/lifestyle",
                ),
            )),
        Source("ft", "Financial Times", "https://www.ft.com", paid = true,
            feeds = mapOf(
                "world" to listOf("https://www.ft.com/world?format=rss"),
                "business" to listOf(
                    "https://www.ft.com/companies?format=rss",
                    "https://www.ft.com/global-economy?format=rss",
                ),
                "technology" to listOf("https://www.ft.com/technology?format=rss"),
                "science" to listOf("https://www.ft.com/science?format=rss"),
                "opinion" to listOf("https://www.ft.com/opinion?format=rss"),
                "culture" to listOf("https://www.ft.com/arts?format=rss"),
            )),
        // 월 몇 편 무료 뒤 구독 필요(미터제) → 유료로 표시.
        Source("atlantic", "The Atlantic", "https://www.theatlantic.com", paid = true,
            feeds = mapOf(
                "world" to listOf("https://www.theatlantic.com/feed/channel/international/"),
                "business" to listOf("https://www.theatlantic.com/feed/channel/economy/"),
                "technology" to listOf("https://www.theatlantic.com/feed/channel/technology/"),
                "science" to listOf("https://www.theatlantic.com/feed/channel/science/"),
                "opinion" to listOf("https://www.theatlantic.com/feed/channel/ideas/"),
                "culture" to listOf("https://www.theatlantic.com/feed/channel/culture/"),
            )),

        // ---- 무료 ----
        Source("guardian", "The Guardian", "https://www.theguardian.com", paid = false,
            feeds = mapOf(
                "world" to listOf("https://www.theguardian.com/world/rss"),
                "business" to listOf("https://www.theguardian.com/business/rss"),
                "technology" to listOf("https://www.theguardian.com/technology/rss"),
                "science" to listOf("https://www.theguardian.com/science/rss"),
                "opinion" to listOf("https://www.theguardian.com/commentisfree/rss"),
                "culture" to listOf("https://www.theguardian.com/culture/rss"),
            ),
            domains = listOf("theguardian.com", "guardian.co.uk")),
        Source("bbc", "BBC News", "https://www.bbc.com/news", paid = false,
            feeds = mapOf(
                "world" to listOf("https://feeds.bbci.co.uk/news/world/rss.xml"),
                "business" to listOf("https://feeds.bbci.co.uk/news/business/rss.xml"),
                "technology" to listOf("https://feeds.bbci.co.uk/news/technology/rss.xml"),
                "science" to listOf("https://feeds.bbci.co.uk/news/science_and_environment/rss.xml"),
                "culture" to listOf("https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml"),
            ),
            domains = listOf("bbc.com", "bbc.co.uk")),
        Source("npr", "NPR", "https://www.npr.org", paid = false,
            feeds = mapOf(
                "world" to listOf("https://feeds.npr.org/1004/rss.xml"),
                "business" to listOf("https://feeds.npr.org/1006/rss.xml"),
                "technology" to listOf("https://feeds.npr.org/1019/rss.xml"),
                "science" to listOf("https://feeds.npr.org/1007/rss.xml"),
                "culture" to listOf("https://feeds.npr.org/1008/rss.xml"),
            )),
        // 공식 피드는 전체 하나뿐(주제별 피드 없음) → 모든 주제에 같은 피드.
        Source("aljazeera", "Al Jazeera", "https://www.aljazeera.com", paid = false,
            feeds = topics.associate { it.id to listOf("https://www.aljazeera.com/xml/rss/all.xml") }),
        // AP는 공식 공개 RSS가 없다(apnews.com/*.rss 모두 403). 앱 안 브라우저로 직접 고르기만.
        Source("ap", "AP News", "https://apnews.com", paid = false, feeds = emptyMap()),
    )

    fun byId(id: String): Source? = sources.firstOrNull { it.id == id }

    /** 기사 주소 → 매체 id. 목록에 없으면 [WEB]. */
    fun sourceIdForUrl(url: String): String {
        val host = hostOf(url) ?: return WEB
        return sources.firstOrNull { s -> s.hosts.any { host == it || host.endsWith(".$it") } }?.id ?: WEB
    }

    /** 파비콘 기본 주소(실행 시 받아온다). 실제로는 [FaviconLoader]가 홈페이지의 link 태그부터 본다. */
    fun faviconUrl(s: Source): String = "${originOf(s.homepage)}/favicon.ico"

    /** "https://www.bbc.com/news" → "https://www.bbc.com". */
    fun originOf(url: String): String = runCatching {
        val u = URI(url)
        "${u.scheme}://${u.authority}"
    }.getOrDefault(url.trimEnd('/'))
}

/** 주소의 호스트(소문자, "www." 뺌). 잘못된 주소면 null. */
internal fun hostOf(url: String): String? = runCatching { URI(url.trim()).host }.getOrNull()
    ?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() }
