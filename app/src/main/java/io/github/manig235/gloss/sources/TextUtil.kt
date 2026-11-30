package io.github.manig235.gloss.sources

import java.net.URI
import java.net.URLDecoder

/** RSS 요약·추출 본문에 쓰는 문자열 도구. 안드로이드 API 없이 JVM 단위 테스트가 돌도록 순수 Kotlin으로 둔다. */
internal object TextUtil {

    private val TAG = Regex("<[^>]*>")
    private val BLOCK_TAG = Regex("(?i)</?(p|div|br|li|h[1-6]|blockquote|tr)\\b[^>]*>")
    private val SCRIPT = Regex("(?is)<(script|style)\\b.*?</\\1>")
    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z][a-zA-Z0-9]*);")
    private val SPACES = Regex("[ \\t\\u00A0\\u2009\\u200A\\u202F]+")
    private val BLANK_LINES = Regex("\\s*\\n\\s*")

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’",
        "ldquo" to "“", "rdquo" to "”", "laquo" to "«", "raquo" to "»", "bull" to "•", "middot" to "·",
        "copy" to "©", "reg" to "®", "trade" to "™", "pound" to "£", "euro" to "€", "yen" to "¥",
        "cent" to "¢", "deg" to "°", "times" to "×", "eacute" to "é", "egrave" to "è", "aacute" to "á",
        "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "ntilde" to "ñ", "uuml" to "ü", "ouml" to "ö",
        "auml" to "ä", "ccedil" to "ç", "thinsp" to " ", "zwj" to "", "zwnj" to "", "shy" to "",
    )

    /** "&amp;", "&#8217;", "&#x2019;" 같은 HTML 엔티티를 글자로 바꾼다. 모르는 이름은 그대로 둔다. */
    fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return ENTITY.replace(s) { m ->
            val e = m.groupValues[1]
            when {
                e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let(::codePoint) ?: m.value
                e.startsWith("#") -> e.substring(1).toIntOrNull()?.let(::codePoint) ?: m.value
                else -> NAMED[e] ?: NAMED[e.lowercase()] ?: m.value
            }
        }
    }

    private fun codePoint(cp: Int): String? =
        if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else null

    /** HTML 조각 → 한 줄 평문(태그·스크립트 제거, 엔티티 해석, 공백 정리). RSS 요약용. */
    fun stripHtml(html: String): String {
        var s = SCRIPT.replace(html, " ")
        s = BLOCK_TAG.replace(s, " ")
        s = TAG.replace(s, "")
        s = decodeEntities(s)
        return SPACES.replace(s.replace('\n', ' ').replace('\r', ' '), " ").trim()
    }

    /** 공백 정리: 연속 공백은 하나로, 줄바꿈 주변 공백 제거, 앞뒤 공백 제거. */
    fun normalizeSpaces(s: String): String =
        BLANK_LINES.replace(SPACES.replace(s, " "), "\n").trim()

    /** 긴 요약을 문장·단어 경계에서 자른다. */
    fun ellipsize(s: String, max: Int): String {
        if (s.length <= max) return s
        val cut = s.substring(0, max)
        val sentence = cut.lastIndexOfAny(charArrayOf('.', '!', '?'))
        if (sentence >= max / 2) return cut.substring(0, sentence + 1)
        val space = cut.lastIndexOf(' ')
        return (if (space > max / 2) cut.substring(0, space) else cut).trimEnd(',', ';', ':', ' ') + "…"
    }
}

/**
 * 기사 주소 정리: 추적용 쿼리(utm_*, mod, traffic_source, syn-…)와 #조각을 뺀다.
 * RSS 주소와 브라우저에서 저장한 주소를 같은 모양으로 맞춰야 "이미 읽은 기사" 판별(findByUrl)이 맞는다.
 */
object ArticleUrl {
    private val TRACKING_EXACT = setOf(
        "mod", "traffic_source", "smid", "smtyp", "cmp", "ito", "src", "ref", "referrer", "fbclid", "gclid",
        "dclid", "mc_cid", "mc_eid", "ns_mchannel", "ns_source", "ns_campaign", "ns_linkname", "ns_fee",
        "at_medium", "at_campaign", "at_custom1", "at_custom2", "at_custom3", "at_custom4", "partner",
        "taid", "giftcopy", "unlocked_article_code", "sh", "s_id", "itid", "guccounter", "share",
        "shareid", "emc", "xtor", "ocid", "sref", "cid", "tpcc", "reflink", "utm",
    )
    private val TRACKING_PREFIX = listOf("utm_", "syn-", "at_", "ns_", "mc_", "pk_", "hsa_", "_hs")

    fun clean(url: String): String {
        val trimmed = url.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        if (uri.scheme == null || uri.host == null) return trimmed
        val scheme = uri.scheme.lowercase()
        if (scheme != "http" && scheme != "https") return trimmed
        val kept = uri.rawQuery?.split('&')?.filter { part ->
            if (part.isEmpty()) return@filter false
            val key = decode(part.substringBefore('=')).lowercase()
            key !in TRACKING_EXACT && TRACKING_PREFIX.none { key.startsWith(it) }
        }.orEmpty()
        val host = uri.host.lowercase()
        val port = if (uri.port == -1) "" else ":${uri.port}"
        val path = (uri.rawPath ?: "").ifEmpty { "/" }
        val query = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        return "$scheme://$host$port$path$query"
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    /** 같은 기사인지(호스트+경로 비교, www·끝 슬래시 무시). 로그인 뒤 돌아온 페이지 판별용. */
    fun sameArticle(a: String, b: String): Boolean {
        val ua = runCatching { URI(a) }.getOrNull() ?: return false
        val ub = runCatching { URI(b) }.getOrNull() ?: return false
        return hostOf(a) == hostOf(b) && (ua.rawPath ?: "").trimEnd('/') == (ub.rawPath ?: "").trimEnd('/')
    }

    /** 기사 본문이 아닌 주소(영상·라이브 블로그·팟캐스트·사진 모음 등). 오늘의 기사에서 뺀다. */
    private val NON_ARTICLE = Regex(
        "/(video|videos|live|live-news|liveblog|podcasts?|audio|sounds|programmes|program|gallery|galleries|" +
            "picture|pictures|in-pictures|interactive|crosswords|games|newsletters?|puzzles)(/|$)",
        RegexOption.IGNORE_CASE,
    )

    fun looksLikeArticle(url: String): Boolean {
        val path = runCatching { URI(url).rawPath }.getOrNull() ?: return false
        if (path.length < 8) return false
        return !NON_ARTICLE.containsMatchIn(path)
    }
}

/** 기본 WebView UA에서 WebView 표시를 뺀다. (단위 테스트 대상) */
internal fun modernUserAgent(ua: String): String =
    ua.replace("; wv)", ")").replace(Regex("Version/\\d+(\\.\\d+)* "), "")

/** 입력값 → 열 주소. "nytimes.com/..."처럼 scheme이 없으면 https를 붙인다. 주소가 아니면 null. */
internal fun normalizeInput(raw: String): String? {
    val s = raw.trim()
    val found = Regex("https?://\\S+").find(s)?.value
    val candidate = found ?: if (Regex("^[\\w.-]+\\.[a-z]{2,}(/\\S*)?$", RegexOption.IGNORE_CASE).matches(s)) "https://$s" else return null
    return candidate.trimEnd('.', ',', ')', '>', '"', '\'').takeIf { hostOf(it) != null }
}
