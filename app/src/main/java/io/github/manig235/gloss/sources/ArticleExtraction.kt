package io.github.manig235.gloss.sources

import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/** Readability가 뽑은 블록 하나. kind: "p" 문단, "h" 소제목, "li" 목록, "q" 인용. */
data class Block(val kind: String, val text: String)

/** 앱 안 브라우저에서 뽑은 결과(아직 정리 전). */
data class Extracted(
    val title: String,
    val byline: String?,
    val publishedAt: Long?,
    val siteName: String?,
    val url: String?,
    val canonical: String?,
    val blocks: List<Block>,
    /** 화면 글자에서 찾은 유료 벽 문구. */
    val hints: List<String>,
    /** JSON-LD isAccessibleForFree=false(유료 기사 표시). 로그인해도 그대로라 길이와 같이 본다. */
    val notFree: Boolean,
    /** 화면에 보이는 유료 벽·로그인 벽 요소가 있다. */
    val wall: Boolean,
    /** og:type("article", "website" …). 홈·목록 페이지 판별에 쓴다. */
    val ogType: String? = null,
    /** 디버그: 스크립트 오류·지운 상자 수. */
    val debug: String? = null,
) {
    companion object {
        /** evaluateJavascript 결과(JSON) → [Extracted]. 실패하면 null. (단위 테스트 대상) */
        fun fromJson(json: String?): Extracted? {
            if (json.isNullOrBlank() || json == "null") return null
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val blocks = o.optJSONArray("blocks") ?: JSONArray()
            val hints = o.optJSONArray("hints") ?: JSONArray()
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k).trim().takeIf { it.isNotEmpty() }
            return Extracted(
                title = TextUtil.normalizeSpaces(str("title") ?: "").replace('\n', ' '),
                byline = str("byline")?.let(ParagraphCleaner::cleanByline),
                publishedAt = str("published")?.let(RssFetcher::parseDate),
                siteName = str("siteName"),
                url = str("url"),
                canonical = str("canonical"),
                blocks = (0 until blocks.length()).mapNotNull { i ->
                    val b = blocks.optJSONObject(i) ?: return@mapNotNull null
                    Block(b.optString("k", "p"), b.optString("x", ""))
                },
                hints = (0 until hints.length()).map { hints.optString(it) },
                notFree = o.optBoolean("notFree", false),
                wall = o.optBoolean("wall", false),
                ogType = str("ogType"),
                debug = "removed=${o.optInt("removed", -1)} error=${str("error")} first=${blocks.optJSONObject(0)?.optString("x")?.take(60)}",
            )
        }
    }
}

/**
 * 뽑은 블록 → 읽기 화면에 넣을 문단(평문). 광고·뉴스레터 상자·사진 설명·공유 버튼 글자를 빼고,
 * 문장 중간에 끊긴 조각은 앞뒤 문단과 합친다. (단위 테스트 대상)
 */
object ParagraphCleaner {

    /** 짧은 블록에서 이 패턴이면 버린다(대소문자 무시). */
    private val JUNK = listOf(
        "advertisement", "skip advertisement", "supported by", "story continues below advertisement",
        "continue reading( the main story)?", "sign up( now)?( for| to)\\b.*", "subscribe\\b.*", "newsletter\\b.*",
        "(read|see) (more|also)\\b.*", "related( articles| stories| coverage| content)?:?",
        "related( articles| stories| coverage| content)?: .*",
        "(image|photo|photograph|picture|video)( source| credit)?:.*", "credit\\.\\.\\..*", "getty images",
        "(share|share this|share on .*|email|print|save|copy link|gift (this )?article)( this)?( article| story)?",
        "listen to (this|the) (article|story).*", "follow (us|.* on (twitter|x|facebook|instagram|threads)).*",
        "this (article|story) (was|has been) (amended|updated|corrected).*", "read next.*",
        "most (read|viewed|popular).*", "you (might|may) also like.*", "watch:.*", "copyright.*",
        "all rights reserved.*", "recommended( stories| reading)?:?", "reuse this content",
        "thank you for (reading|your patience).*", "(click|tap) here.*", "download the .* app.*",
        "get (our|the) .* newsletter.*", "\\(image credit: .*\\)", "loading\\.?\\.?\\.?", "ad", "ads",
        "by [\\p{L} ,'’-]{2,60}", "updated \\d.*", "published \\d.*", "\\d+ (min|minute)s? read",
        "add .* (as a )?preferred source on google.*", "explore more on these topics", "topics", "comments?",
        "more on this story", "top stories", "related topics", "around the bbc", "image caption,.*",
    ).map { Regex("^(?:$it)$", RegexOption.IGNORE_CASE) }

    /** 이 블록이 나오면 본문이 끝난 것으로 보고 뒤는 버린다(문단이 어느 정도 모인 뒤에만). */
    private val STOP = listOf(
        "explore more on these topics", "most viewed", "more on this story", "related topics", "top stories",
        "read more about", "related articles", "around the bbc",
    ).map { Regex("^(?:$it)\\b.*", RegexOption.IGNORE_CASE) }

    /** 사진 설명·출처 꼬리(짧은 블록에서만). */
    private val CAPTION = Regex(
        "(photograph:|photo:|illustration:|image:|credit:|\\(photo by|/getty images|/reuters|/afp|/ap\\b|/bloomberg|via getty|" +
            "/shutterstock|/alamy|/epa)",
        RegexOption.IGNORE_CASE,
    )

    /** 앞 문단에 이어 붙는 조각의 첫 글자. */
    private const val CONTINUATION = ",.;:)]—–-’”"

    private val SENTENCE_END = Regex("[.!?…:;\"”’')\\]]$")

    fun clean(blocks: List<Block>, title: String? = null): List<String> {
        data class P(val kind: String, var text: String)
        val items = mutableListOf<P>()
        val seen = HashSet<String>()
        val titleKey = title?.trim()?.lowercase()
        for (b in blocks) {
            val t = TextUtil.normalizeSpaces(TextUtil.decodeEntities(b.text)).replace('\n', ' ').trim()
            if (t.isEmpty()) continue
            if (items.count { it.kind != "h" } >= 3 && t.length < 80 && STOP.any { it.matches(t) }) break
            if (isJunk(t)) continue
            val key = t.lowercase()
            if (key == titleKey) continue
            if (!seen.add(key)) continue
            items += P(b.kind, t)
        }

        // 조각 합치기: 문장 끝이 아닌 짧은 블록 + 소문자로 시작하는 다음 블록.
        val merged = mutableListOf<P>()
        for (p in items) {
            val prev = merged.lastOrNull()
            if (prev != null && prev.kind != "h" && p.kind != "h" &&
                !SENTENCE_END.containsMatchIn(prev.text) &&
                (p.text.first().isLowerCase() || p.text.first() in CONTINUATION)
            ) {
                prev.text = prev.text + " " + p.text
                continue
            }
            merged += p
        }

        // 남은 아주 짧은 조각(문장도 소제목도 아님)은 버리고, 끝에 남은 소제목도 버린다.
        val out = merged.filter { p ->
            when (p.kind) {
                "h" -> p.text.length <= 120
                else -> words(p.text) >= 4 || SENTENCE_END.containsMatchIn(p.text) && words(p.text) >= 2
            }
        }.toMutableList()
        while (out.isNotEmpty() && out.last().kind == "h") out.removeAt(out.lastIndex)
        // 연달은 소제목은 마지막 것만.
        val result = mutableListOf<String>()
        for (i in out.indices) {
            if (out[i].kind == "h" && i + 1 < out.size && out[i + 1].kind == "h") continue
            result += out[i].text
        }
        return result
    }

    private fun isJunk(t: String): Boolean {
        if (t.length > 160) return false
        if (JUNK.any { it.matches(t) }) return true
        // 사진 설명: 짧고, 출처 표시가 있고, 문장으로 끝나지 않음.
        if (t.length < 140 && CAPTION.containsMatchIn(t) && !t.endsWith(".")) return true
        return false
    }

    private fun words(s: String) = s.split(' ').count { it.isNotBlank() }

    /** "By Jane Doe and John Roe" → "Jane Doe and John Roe". 너무 길면(소개 문장) 버린다. */
    fun cleanByline(raw: String): String? {
        val s = TextUtil.normalizeSpaces(raw).replace('\n', ' ')
            .replace(Regex("^(by|written by)\\s+", RegexOption.IGNORE_CASE), "").trim()
        return s.takeIf { it.isNotEmpty() && it.length <= 120 }
    }
}

enum class Verdict { OK, PAYWALL, NOT_ARTICLE }

/** 뽑은 결과가 전체 기사인지, 유료·로그인 벽에 막힌 건지, 기사 페이지가 아닌지. (단위 테스트 대상) */
object PaywallDetector {
    /** 화면 글자에서 찾을 유료 벽 문구(소문자). */
    val PHRASES = listOf(
        "subscribe to continue", "to continue reading", "continue reading your article", "already a subscriber",
        "log in to continue", "sign in to continue", "create a free account", "create your free account",
        "this article is for subscribers", "subscribe to read", "for subscribers only", "subscribers only",
        "you have reached your limit", "you've reached your limit", "unlock this article", "become a subscriber",
        "subscribe for full access", "want to keep reading", "register to continue", "subscribe now to read",
        "thank you for your patience while we verify access", "keep reading with", "to read the full article",
        "this content is for subscribers", "log in or subscribe",
    )

    fun judge(ex: Extracted, paragraphs: List<String>, paidSource: Boolean): Verdict {
        val chars = paragraphs.sumOf { it.length }
        val signal = ex.notFree || ex.wall || ex.hints.isNotEmpty()
        val avg = if (paragraphs.isEmpty()) 0 else chars / paragraphs.size
        // 홈·섹션 목록 페이지: 짧은 제목 조각만 잔뜩, 또는 og:type이 article이 아님.
        val listing = (avg < 80 && chars < 6000) || (ex.ogType != null && ex.ogType != "article" && chars < 3000)
        return when {
            paragraphs.size < 2 || chars < 350 -> if (signal || paidSource) Verdict.PAYWALL else Verdict.NOT_ARTICLE
            listing && !signal -> Verdict.NOT_ARTICLE
            ex.wall && chars < 3000 -> Verdict.PAYWALL
            ex.notFree && chars < 2000 -> Verdict.PAYWALL
            ex.hints.isNotEmpty() && chars < 1500 -> Verdict.PAYWALL
            paidSource && chars < 1000 -> Verdict.PAYWALL
            else -> Verdict.OK
        }
    }
}

/** WebView에 Readability.js(+ Gloss 추출 스크립트)를 넣어 본문을 뽑는다. 메인 스레드에서 부른다. */
class WebExtractor(private val context: Context) {
    private val script: String by lazy {
        val assets = context.applicationContext.assets
        val readability = assets.open("readability/Readability.js").bufferedReader().use { it.readText() }
        val extract = assets.open("readability/gloss-extract.js").bufferedReader().use { it.readText() }
        val phrases = JSONArray(PaywallDetector.PHRASES).toString()
        // 페이지 전역을 더럽히지 않게 함수 안에서 실행한다.
        "(function(){\n$readability\n$extract\nreturn __glossExtract($phrases);\n})();"
    }

    suspend fun extract(webView: WebView): Extracted? {
        val raw = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                webView.evaluateJavascript(script) { result -> if (cont.isActive) cont.resume(result) }
            }
        }
        return Extracted.fromJson(raw)
    }
}
