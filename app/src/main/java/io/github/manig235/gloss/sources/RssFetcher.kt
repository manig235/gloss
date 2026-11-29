package io.github.manig235.gloss.sources

import android.util.Log
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 공식 RSS 2.0 / Atom 피드를 받아 [FeedItem]으로 바꾼다.
 * 사용자가 앱을 열었을 때만 부른다(백그라운드 크롤링 없음).
 */
object RssFetcher {
    private const val TAG = "GlossRss"

    /**
     * 브라우저처럼 보이는 UA를 쓰면 Guardian 등이 봇으로 보고 403을 준다. 피드 리더라고 솔직히 밝힌다.
     */
    const val USER_AGENT = "Gloss/0.1 (Android; RSS reader)"

    /** 피드 하나를 받아 파싱한다. 실패하면 빈 목록(로그만). 네트워크를 쓰므로 IO에서 부른다. */
    fun fetch(url: String, sourceId: String, topicId: String?, maxItems: Int = 30): List<FeedItem> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/xml;q=0.8, */*;q=0.5")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "http $code ${hostOf(url)}")
                emptyList()
            } else {
                BufferedInputStream(conn.inputStream).use { input ->
                    val parser = Xml.newPullParser()
                    parse(parser, input, sourceId, topicId, maxItems)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetch failed ${hostOf(url)}: ${e.javaClass.simpleName}")
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * XML → [FeedItem]. parser는 바깥에서 받는다(앱: android.util.Xml, 단위 테스트: kxml2).
     * 네임스페이스 처리는 끄고 "media:content"처럼 접두사 붙은 이름 그대로 본다.
     */
    fun parse(parser: XmlPullParser, input: InputStream, sourceId: String, topicId: String?, maxItems: Int = 30): List<FeedItem> {
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        // 피드에 선언 안 된 HTML 엔티티(&nbsp; 등)가 섞여 있어도 멈추지 않게(kxml 관대 모드).
        runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        parser.setInput(input, null)
        val out = mutableListOf<FeedItem>()
        try {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && out.size < maxItems) {
                if (event == XmlPullParser.START_TAG && (parser.name == "item" || parser.name == "entry")) {
                    readItem(parser, parser.name, sourceId, topicId)?.let(out::add)
                }
                event = parser.next()
            }
        } catch (e: Exception) {
            // 깨진 XML: 그때까지 읽은 기사만 쓴다.
            if (out.isEmpty()) throw e
        }
        return out
    }

    private class Draft {
        var title: String? = null
        var link: String? = null
        var guidLink: String? = null
        var summary: String? = null
        var content: String? = null
        var date: Long? = null
        var image: String? = null
        var imageWidth = -1
    }

    private fun readItem(p: XmlPullParser, endTag: String, sourceId: String, topicId: String?): FeedItem? {
        val d = Draft()
        val depth = p.depth
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.END_TAG && p.depth == depth && p.name == endTag) break
            if (ev != XmlPullParser.START_TAG) continue
            when (p.name) {
                "title" -> d.title = readText(p)
                "link" -> {
                    val href = p.getAttributeValue(null, "href")
                    if (href != null) {
                        // Atom: rel이 없거나 alternate인 것이 기사 주소.
                        val rel = p.getAttributeValue(null, "rel")
                        if ((rel == null || rel == "alternate") && d.link == null) d.link = href.trim()
                        skip(p)
                    } else {
                        readText(p).takeIf { it.startsWith("http") }?.let { if (d.link == null) d.link = it }
                    }
                }
                "guid", "id" -> {
                    val perma = p.getAttributeValue(null, "isPermaLink")
                    val text = readText(p)
                    if (perma != "false" && text.startsWith("http")) d.guidLink = text
                }
                "description", "summary" -> d.summary = readText(p)
                "content:encoded", "content" -> d.content = readText(p)
                "pubDate", "published", "dc:date", "updated" -> {
                    val parsed = parseDate(readText(p))
                    // published가 updated보다 우선(먼저 나온 값을 덮지 않음, 단 updated는 비어 있을 때만).
                    if (parsed != null && (d.date == null || p.name != "updated")) d.date = parsed
                }
                "media:content", "media:thumbnail" -> {
                    val url = p.getAttributeValue(null, "url")
                    val medium = p.getAttributeValue(null, "medium")
                    val type = p.getAttributeValue(null, "type")
                    val width = p.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                    val isImage = medium == "image" || type?.startsWith("image/") == true ||
                        (medium == null && type == null)
                    if (url != null && isImage && (d.image == null || width > d.imageWidth)) {
                        d.image = url; d.imageWidth = width
                    }
                    // media:content 안에 media:thumbnail 등이 들어 있을 수 있어 건너뛰지 않고 계속 읽는다.
                }
                "enclosure" -> {
                    val url = p.getAttributeValue(null, "url")
                    val type = p.getAttributeValue(null, "type")
                    if (url != null && type?.startsWith("image/") == true && d.image == null) d.image = url
                    skip(p)
                }
            }
        }
        val link = (d.link ?: d.guidLink)?.takeIf { it.startsWith("http") } ?: return null
        val title = d.title?.let { TextUtil.stripHtml(it) }?.takeIf { it.isNotBlank() } ?: return null
        val rawSummary = d.summary ?: d.content
        val summary = rawSummary?.let { TextUtil.stripHtml(it) }
            ?.removeSuffix("Continue reading...")?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { TextUtil.ellipsize(it, 300) }
        val image = d.image ?: firstImage(d.content) ?: firstImage(d.summary)
        return FeedItem(
            url = ArticleUrl.clean(link),
            title = title,
            summary = summary,
            sourceId = sourceId,
            topicId = topicId,
            publishedAt = d.date,
            imageUrl = image?.let(TextUtil::decodeEntities),
        )
    }

    private val IMG = Regex("<img\\b[^>]*?\\bsrc\\s*=\\s*['\"]([^'\"]+)['\"]", RegexOption.IGNORE_CASE)

    /** HTML 본문의 첫 번째 사진(추적 픽셀은 뺀다). */
    private fun firstImage(html: String?): String? {
        if (html == null) return null
        return IMG.findAll(html).map { it.groupValues[1] }
            .firstOrNull { it.startsWith("http") && !it.contains("pixel") && !it.contains("tracking") }
    }

    /** 현재 태그 안의 글자를 모두 모은다(안쪽 태그는 무시, CDATA 포함). 끝나면 END_TAG에 선다. */
    private fun readText(p: XmlPullParser): String {
        val sb = StringBuilder()
        val depth = p.depth
        while (true) {
            val ev = p.next()
            when (ev) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> sb.append(p.text ?: "")
                XmlPullParser.END_TAG -> if (p.depth == depth) break
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString().trim()
    }

    private fun skip(p: XmlPullParser) {
        if (p.eventType != XmlPullParser.START_TAG) return
        val depth = p.depth
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) return
            if (ev == XmlPullParser.END_TAG && p.depth == depth) return
        }
    }

    private val RFC822_FALLBACKS = listOf(
        "EEE, d MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm zzz",
        "d MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss Z",
    ).map { DateTimeFormatter.ofPattern(it, Locale.US) }

    /** RFC 822(RSS)·ISO 8601(Atom) 날짜 → epoch ms. 모르면 null. */
    fun parseDate(raw: String): Long? {
        val s = raw.trim().replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(s).toEpochMilli() }
        runCatching { return ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        for (f in RFC822_FALLBACKS) {
            runCatching { return ZonedDateTime.parse(s, f).toInstant().toEpochMilli() }
        }
        return null
    }
}
