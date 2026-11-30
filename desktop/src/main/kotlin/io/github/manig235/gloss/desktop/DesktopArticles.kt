package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.codex.CodexLog
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.sources.ArticleUrl
import io.github.manig235.gloss.sources.ExtractScript
import io.github.manig235.gloss.sources.Extracted
import io.github.manig235.gloss.sources.FaviconLinks
import io.github.manig235.gloss.sources.FeedItem
import io.github.manig235.gloss.sources.ParagraphCleaner
import io.github.manig235.gloss.sources.PaywallDetector
import io.github.manig235.gloss.sources.RssFetcher
import io.github.manig235.gloss.sources.Source
import io.github.manig235.gloss.sources.SourceCatalog
import io.github.manig235.gloss.sources.SourcesPlatform
import io.github.manig235.gloss.sources.TodayPicks
import io.github.manig235.gloss.sources.TodayRepository
import io.github.manig235.gloss.sources.Verdict
import io.github.manig235.gloss.sources.normalizeInput
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.kxml2.io.KXmlParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * PC의 기사 기능: 매체·주제 설정, 오늘의 기사(공식 RSS, 안드로이드와 같은 [TodayRepository]), 파비콘,
 * 앱 안 브라우저(셸 main.cjs의 browser.cjs)가 뽑은 본문 정리·저장. 사용자가 앱을 쓸 때만 네트워크를 쓴다(백그라운드 크롤링 없음).
 */
class DesktopArticles(private val paths: AppPaths) {
    init {
        SourcesPlatform.newXmlParser = { KXmlParser() }
        SourcesPlatform.log = { tag, message -> CodexLog.line("[$tag] $message") }
        SourcesPlatform.filesDir = paths.root
    }

    /** 추출 스크립트(Readability.js + gloss-extract.js, 안드로이드 assets와 같은 파일을 클래스패스에서). */
    private val script: String by lazy {
        ExtractScript.build { name -> DesktopArticles::class.java.classLoader.getResourceAsStream(name) ?: error("$name 없음") }
    }

    suspend fun dispatch(action: String, c: JSONObject): Any? = when (action) {
        "sources.state" -> sourcesState()
        "sources.set" -> { setSources(c); sourcesState() }
        "sources.favicon" -> JSONObject().put("data", favicon(c.getString("sourceId")) ?: JSONObject.NULL)
        "today" -> today(c.optBoolean("refresh"), c.optBoolean("cachedOnly"))
        "articles.resolve" -> resolve(c)
        "articles.script" -> JSONObject().put("script", script)
        "articles.extracted" -> extracted(c)
        else -> throw IllegalArgumentException("지원하지 않는 요청이에요")
    }

    // ── 매체·주제 ──────────────────────────────────────────

    fun sourcesState(): JSONObject {
        val s = Graph.settings
        val overrides = JSONObject()
        for (src in SourceCatalog.sources) if (s.hasTopicsOverride(src.id)) overrides.put(src.id, JSONArray(s.topicsFor(src.id).sorted()))
        return JSONObject()
            .put("sources", JSONArray(SourceCatalog.sources.map(::sourceJson)))
            .put("topics", JSONArray(SourceCatalog.topics.map { JSONObject().put("id", it.id).put("name", it.nameKo) }))
            .put("selected", JSONArray(SourceCatalog.sources.map { it.id }.filter { it in s.selectedSources }))
            .put("common", JSONArray(SourceCatalog.topics.map { it.id }.filter { it in s.topics }))
            .put("overrides", overrides)
    }

    private fun sourceJson(s: Source) = JSONObject()
        .put("id", s.id).put("name", s.name).put("short", shortName(s)).put("homepage", s.homepage).put("paid", s.paid)
        .put("note", s.note ?: JSONObject.NULL).put("initial", s.initial).put("hasFeeds", s.feeds.isNotEmpty())
        // 이 매체가 피드를 가진 주제(설정의 매체별 주제 칩). 피드가 없으면 전부.
        .put("topics", JSONArray(SourceCatalog.topics.map { it.id }.filter { s.feeds.isEmpty() || it in s.feeds }))

    private fun setSources(c: JSONObject) {
        val s = Graph.settings
        val known = SourceCatalog.sources.map { it.id }.toSet()
        val topicIds = SourceCatalog.topics.map { it.id }.toSet()
        c.optJSONArray("selected")?.let { a -> s.selectedSources = strings(a).filter { it in known }.toSet() }
        c.optJSONArray("topics")?.let { a -> s.topics = strings(a).filter { it in topicIds }.toSet() }
        c.optJSONObject("override")?.let { o ->
            val id = o.getString("sourceId")
            require(id in known) { "모르는 매체예요" }
            val t = o.optJSONArray("topics")
            s.setTopicsFor(id, t?.let { strings(it).filter { x -> x in topicIds }.toSet() })
        }
    }

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

    // ── 오늘의 기사 ─────────────────────────────────────────

    private suspend fun today(refresh: Boolean, cachedOnly: Boolean): JSONObject {
        val hasSources = Graph.settings.selectedSources.any { SourceCatalog.byId(it)?.feeds?.isNotEmpty() == true }
        val picks = when {
            !hasSources -> null
            cachedOnly -> TodayRepository.cached()
            else -> TodayRepository.today(refresh)
        }
        val out = JSONObject().put("hasSources", hasSources)
        if (picks == null) return out.put("picks", JSONObject.NULL)
        return out.put("picks", picksJson(picks))
    }

    private fun picksJson(p: TodayPicks) = JSONObject()
        .put("featured", p.featured?.let(::itemJson) ?: JSONObject.NULL)
        .put("others", JSONArray(p.others.map(::itemJson)))
        .put("fetchedAt", p.fetchedAt)

    private fun itemJson(i: FeedItem) = JSONObject()
        .put("url", i.url).put("title", i.title).put("summary", i.summary ?: JSONObject.NULL)
        .put("sourceId", i.sourceId).put("sourceName", SourceCatalog.byId(i.sourceId)?.let(::shortName) ?: hostLabel(i.url))
        .put("topic", SourceCatalog.topics.firstOrNull { it.id == i.topicId }?.nameKo ?: JSONObject.NULL)
        .put("publishedAt", i.publishedAt ?: JSONObject.NULL)
        .put("savedId", Graph.articles.findByUrl(i.url)?.id ?: JSONObject.NULL)

    // ── 앱 안 브라우저 ──────────────────────────────────────

    /**
     * 열 주소 확인(셸 전용): 붙여 넣은 글 → 주소, 이미 저장한 기사면 그 id, 매체 정보(브라우저 창의 partition·로그인 주소).
     * sourceId만 주면 그 매체 홈(직접 둘러보기).
     */
    private fun resolve(c: JSONObject): JSONObject {
        val bySource = c.optString("sourceId").takeIf { it.isNotEmpty() }
        val open = if (bySource != null) {
            SourceCatalog.byId(bySource)?.homepage ?: throw IllegalArgumentException("모르는 매체예요")
        } else {
            normalizeInput(c.getString("url")) ?: throw IllegalArgumentException("기사 주소를 확인해 주세요")
        }
        require(open.startsWith("https://") || open.startsWith("http://")) { "기사 주소를 확인해 주세요" }
        val clean = ArticleUrl.clean(open)
        val sourceId = SourceCatalog.sourceIdForUrl(open)
        val src = SourceCatalog.byId(sourceId)
        val existing = if (bySource == null) Graph.articles.findByUrl(clean)?.id else null
        return JSONObject()
            .put("open", open).put("clean", clean).put("manual", bySource != null)
            .put("existingId", existing ?: JSONObject.NULL)
            .put("sourceId", sourceId).put("sourceName", src?.name ?: hostLabel(open)).put("paid", src?.paid == true)
            .put("loginUrl", src?.loginUrlFor(clean) ?: JSONObject.NULL)
            .put("note", src?.note ?: JSONObject.NULL)
    }

    /**
     * 브라우저 창에서 뽑은 결과(셸 전용) → 정리·판정, 전체 기사면 저장. 안드로이드 ArticleLoadScreen의 attempt/save와 같은 규칙.
     * 값: json(gloss-extract 결과), here(지금 페이지 주소), target(열어 달라고 한 주소, 직접 둘러보기면 없음), auto(뒤에서 자동으로 열었나).
     */
    private fun extracted(c: JSONObject): JSONObject {
        val here = c.optString("here").takeIf { it.startsWith("http") }
        val target = c.optString("target").takeIf { it.startsWith("http") }?.let(ArticleUrl::clean)
        val ex = Extracted.fromJson(c.optString("json"))
        val src = (here ?: target)?.let { SourceCatalog.byId(SourceCatalog.sourceIdForUrl(it)) }
        val paragraphs = ex?.let { ParagraphCleaner.clean(it.blocks, it.title) }.orEmpty()
        val verdict = if (ex == null) Verdict.NOT_ARTICLE else PaywallDetector.judge(ex, paragraphs, src?.paid == true)
        val chars = paragraphs.sumOf { it.length }
        CodexLog.line("[GlossLoad] extract ${here?.let { runCatching { URI(it).host }.getOrNull() }}: $verdict, ${paragraphs.size} paragraphs, $chars chars")
        val out = JSONObject().put("verdict", verdict.name).put("paragraphs", paragraphs.size).put("chars", chars)
        if (verdict != Verdict.OK || ex == null) return out
        // 저장 주소: 자동으로 열었거나 같은 기사면 처음 요청한 주소(RSS·"이미 읽음" 판별과 맞춤), 아니면 지금 페이지.
        val canonical = ex.canonical
        val saveUrl = when {
            target != null && (c.optBoolean("auto") || here == null || ArticleUrl.sameArticle(target, here) ||
                (canonical != null && ArticleUrl.sameArticle(target, canonical))) -> target
            canonical != null && here != null && hostLabel(canonical) == hostLabel(here) -> ArticleUrl.clean(canonical)
            else -> ArticleUrl.clean(here ?: target ?: throw IllegalArgumentException("기사 주소를 확인해 주세요"))
        }
        Graph.articles.findByUrl(saveUrl)?.let { return out.put("id", it.id) }
        val sourceId = SourceCatalog.sourceIdForUrl(saveUrl)
        val title = ex.title.ifBlank { SourceCatalog.byId(sourceId)?.name ?: hostLabel(saveUrl) }
        val id = Graph.articles.insert(
            Article(url = saveUrl, sourceId = sourceId, title = title, byline = ex.byline, publishedAt = ex.publishedAt),
            paragraphs,
        )
        return out.put("id", id)
    }

    // ── 파비콘 ─────────────────────────────────────────────

    private val faviconLocks = ConcurrentHashMap<String, Mutex>()

    /**
     * 매체 파비콘을 그 매체 사이트에서 직접 받아 data: 주소로(앱 화면은 네트워크가 막혀 있다). 공식 로고를 앱에 넣지 않는다.
     * 순서·규칙은 안드로이드 FaviconLoader와 같고, 받은 파일은 데이터 폴더 favicons/에 두며 실패하면 하루 동안 다시 받지 않는다.
     */
    private suspend fun favicon(sourceId: String): String? {
        val src = SourceCatalog.byId(sourceId) ?: return null
        return faviconLocks.getOrPut(sourceId) { Mutex() }.withLock {
            val dir = File(paths.root, "favicons").apply { mkdirs() }
            val file = File(dir, "${src.id}.bin")
            val miss = File(dir, "${src.id}.miss")
            if (!file.isFile && !(miss.isFile && System.currentTimeMillis() - miss.lastModified() < RETRY_MS)) {
                val bytes = fetchBestIcon(src)
                if (bytes == null) runCatching { miss.writeText(""); miss.setLastModified(System.currentTimeMillis()) }
                else runCatching { file.writeBytes(bytes); miss.delete() }
            }
            file.takeIf { it.isFile }?.readBytes()?.let { b -> imageType(b)?.let { "data:$it;base64," + Base64.getEncoder().encodeToString(b) } }
        }
    }

    private fun fetchBestIcon(source: Source): ByteArray? {
        val origin = SourceCatalog.originOf(source.homepage)
        val candidates = LinkedHashSet<String>()
        fetch(source.homepage, 400_000, text = true)?.let { html -> candidates += FaviconLinks.iconLinks(String(html, Charsets.UTF_8), source.homepage) }
        candidates += "$origin/apple-touch-icon.png"
        candidates += "$origin/favicon.ico"
        var best: ByteArray? = null
        var bestWidth = -1
        for (url in candidates) {
            val bytes = fetch(url, MAX_ICON_BYTES, text = false) ?: continue
            if (imageType(bytes) == null) continue
            val w = imageWidth(bytes)
            if (w > bestWidth) { best = bytes; bestWidth = w }
            if (w >= GOOD_SIDE) break
        }
        // 너무 작은 그림(16px)은 흐려서 글자 아이콘이 낫다. 크기를 모르는 그림(JPEG 등)은 쓴다.
        return best?.takeIf { bestWidth >= MIN_SIDE || bestWidth == 0 }
    }

    private fun fetch(url: String, max: Int, text: Boolean): ByteArray? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000; readTimeout = 8_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", RssFetcher.USER_AGENT)
        }
        try {
            if (c.responseCode !in 200..299) return null
            if (!text && c.contentType?.lowercase()?.startsWith("text/") == true) return null
            c.inputStream.use { readLimited(it, max) }
        } finally { c.disconnect() }
    }.getOrNull()

    private fun readLimited(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = input.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        /** 이 클래스가 처리하는 요청(Controller.dispatch가 넘긴다). */
        val ACTIONS = setOf("sources.state", "sources.set", "sources.favicon", "today", "articles.resolve", "articles.script", "articles.extracted")

        private const val MAX_ICON_BYTES = 512 * 1024
        private const val GOOD_SIDE = 64
        private const val MIN_SIDE = 32
        private const val RETRY_MS = 24L * 60 * 60 * 1000

        /** 화면에 쓰는 짧은 이름(안드로이드 홈과 같다). */
        fun shortName(s: Source): String = when (s.id) {
            "nyt" -> "NYT"; "wsj" -> "WSJ"; "wapo" -> "WaPo"; "bbc" -> "BBC"; "ap" -> "AP"; "ft" -> "FT"
            else -> s.name.removePrefix("The ")
        }

        fun hostLabel(url: String): String = runCatching { URI(url).host?.removePrefix("www.") }.getOrNull() ?: "웹 기사"

        /** 그림 형식(첫 바이트로). 그림이 아니면 null — data: 주소로 엉뚱한 내용을 넘기지 않는다. */
        fun imageType(b: ByteArray): String? = when {
            b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() -> "image/png"
            b.size >= 4 && b[0] == 0.toByte() && b[1] == 0.toByte() && b[2] == 1.toByte() && b[3] == 0.toByte() -> "image/x-icon"
            b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
            b.size >= 6 && String(b, 0, 3, Charsets.US_ASCII) == "GIF" -> "image/gif"
            b.size >= 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
            else -> null
        }

        /** PNG·ICO·GIF의 가로 크기(ICO는 가장 큰 그림). 모르면 0. */
        fun imageWidth(b: ByteArray): Int {
            fun u8(i: Int) = b[i].toInt() and 0xFF
            return when (imageType(b)) {
                "image/png" -> if (b.size >= 24) (u8(16) shl 24) or (u8(17) shl 16) or (u8(18) shl 8) or u8(19) else 0
                "image/x-icon" -> {
                    val n = if (b.size >= 6) u8(4) or (u8(5) shl 8) else 0
                    (0 until n).filter { 6 + it * 16 < b.size }.maxOfOrNull { val w = u8(6 + it * 16); if (w == 0) 256 else w } ?: 0
                }
                "image/gif" -> if (b.size >= 8) u8(6) or (u8(7) shl 8) else 0
                else -> 0
            }
        }
    }
}
