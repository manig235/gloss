package io.github.manig235.gloss.sources

import io.github.manig235.gloss.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/** RSS에서 받은 기사 한 건(아직 본문 없음). url은 [ArticleUrl.clean]으로 정리된 주소. */
data class FeedItem(
    val url: String,
    val title: String,
    val summary: String?,
    val sourceId: String,
    val topicId: String?,
    val publishedAt: Long?,
    val imageUrl: String? = null,
)

data class TodayPicks(val featured: FeedItem?, val others: List<FeedItem>, val fetchedAt: Long) {
    /** 대표 + 후보를 한 목록으로. */
    val all: List<FeedItem> get() = listOfNotNull(featured) + others
    val isEmpty: Boolean get() = featured == null && others.isEmpty()
}

/**
 * 오늘의 기사(대표 1편 + 후보 3~4편). 고른 매체·주제의 공식 RSS에서 뽑고 이미 저장·읽은 기사는 뺀다.
 * 결과는 파일에 캐시해서 하루 동안 같은 목록을 보여 주고(refresh=true면 새로 뽑음), 오프라인이면 마지막 결과를 쓴다.
 */
object TodayRepository {
    private const val TAG = "GlossToday"
    private const val CACHE_FILE = "today_picks.json"
    /** 매체 하나에서 한 번에 받는 주제 피드 수(요청 수를 줄이려고 날마다 돌려 가며 고른다). */
    private const val MAX_TOPICS_PER_SOURCE = 3

    private val mutex = Mutex()
    @Volatile private var memory: Cached? = null

    /** 오늘 고른 결과(하루 동안 캐시). refresh=true면 다시 뽑는다. 네트워크를 쓰므로 IO에서 부른다. */
    suspend fun today(refresh: Boolean = false): TodayPicks = withContext(Dispatchers.IO) {
        mutex.withLock {
            val settings = Graph.settings
            val selected = settings.selectedSources
            val key = selectionKey(selected) { settings.topicsFor(it) }
            val day = today()
            val prev = load()
            if (!refresh && prev != null && prev.day == day && prev.key == key && !prev.picks.isEmpty) {
                return@withLock prev.picks
            }
            val now = System.currentTimeMillis()
            val seed = if (refresh) now else LocalDate.now().toEpochDay()
            val items = fetchAll(selected, seed) { settings.topicsFor(it) }
            if (items.isEmpty()) {
                // 네트워크 없음 등: 마지막 결과라도 보여 준다.
                return@withLock prev?.picks ?: TodayPicks(null, emptyList(), now)
            }
            val avoid = if (refresh) prev?.picks?.all?.map { it.url }?.toSet().orEmpty() else emptySet()
            val picks = TodayPicker.pick(items, now, seed, avoid) { url -> Graph.articles.findByUrl(url) != null }
            save(Cached(day, key, picks))
            picks
        }
    }

    /** 네트워크 없이 마지막으로 고른 결과(알림 문구용). */
    fun cached(): TodayPicks? = load()?.picks

    /** 이 기사를 이미 앱에 저장했으면 그 id(홈 화면에서 "읽음" 표시나 바로 열기용). DB를 읽으므로 IO에서 부른다. */
    fun savedArticleId(item: FeedItem): Long? = Graph.articles.findByUrl(item.url)?.id

    // ---- 받기 ------------------------------------------------------------------

    private suspend fun fetchAll(selected: Set<String>, seed: Long, topicsFor: (String) -> Set<String>): List<FeedItem> {
        val jobs = feedPlan(selected, seed, topicsFor)
        if (jobs.isEmpty()) return emptyList()
        val gate = Semaphore(6)
        return coroutineScope {
            jobs.map { job ->
                async(Dispatchers.IO) { gate.withPermit { RssFetcher.fetch(job.url, job.sourceId, job.topicId) } }
            }.awaitAll().flatten()
        }.also { SourcesPlatform.log(TAG, "fetched ${it.size} items from ${jobs.size} feeds") }
    }

    internal data class FeedJob(val sourceId: String, val topicId: String, val url: String)

    /** 고른 매체·주제 → 받을 피드 주소 목록(같은 주소는 한 번만). */
    internal fun feedPlan(selected: Set<String>, seed: Long, topicsFor: (String) -> Set<String>): List<FeedJob> {
        val jobs = mutableListOf<FeedJob>()
        val seen = HashSet<String>()
        for (id in selected.sorted()) {
            val src = SourceCatalog.byId(id) ?: continue
            if (src.feeds.isEmpty()) continue
            val wanted = topicsFor(id)
            var topics = SourceCatalog.topics.map { it.id }.filter { it in wanted && it in src.feeds }
            if (topics.isEmpty()) {
                // 주제를 안 골랐으면 전부, 고른 주제가 이 매체에 없으면 첫 피드(보통 세계).
                topics = if (wanted.isEmpty()) src.feeds.keys.toList() else listOf(src.feeds.keys.first())
            }
            if (topics.size > MAX_TOPICS_PER_SOURCE) {
                topics = topics.shuffled(Random(seed + id.hashCode())).take(MAX_TOPICS_PER_SOURCE)
            }
            for (t in topics) for (url in src.feeds[t].orEmpty()) {
                if (seen.add(url)) jobs += FeedJob(id, t, url)
            }
        }
        return jobs
    }

    /** 고른 매체·주제가 바뀌면 캐시를 버리려고 쓰는 키. */
    internal fun selectionKey(selected: Set<String>, topicsFor: (String) -> Set<String>): String =
        selected.sorted().joinToString(";") { id -> id + ":" + topicsFor(id).sorted().joinToString(",") }

    private fun today(): String = LocalDate.now(ZoneId.systemDefault()).toString()

    // ---- 캐시 ------------------------------------------------------------------

    internal data class Cached(val day: String, val key: String, val picks: TodayPicks)

    private fun cacheFile(): File? = SourcesPlatform.filesDir?.let { File(it, CACHE_FILE) }

    private fun load(): Cached? {
        memory?.let { return it }
        return runCatching {
            val f = cacheFile() ?: return null
            if (!f.isFile) return null
            decode(JSONObject(f.readText())).also { memory = it }
        }.getOrNull()
    }

    private fun save(c: Cached) {
        memory = c
        runCatching {
            val f = cacheFile() ?: return
            val tmp = File(f.parentFile, "$CACHE_FILE.tmp")
            tmp.writeText(encode(c).toString())
            tmp.renameTo(f)
        }.onFailure { SourcesPlatform.log(TAG, "cache save failed: ${it.javaClass.simpleName}") }
    }

    internal fun encode(c: Cached): JSONObject = JSONObject().apply {
        put("day", c.day)
        put("key", c.key)
        put("fetchedAt", c.picks.fetchedAt)
        c.picks.featured?.let { put("featured", encodeItem(it)) }
        put("others", JSONArray().apply { c.picks.others.forEach { put(encodeItem(it)) } })
    }

    internal fun decode(o: JSONObject): Cached {
        val others = o.optJSONArray("others") ?: JSONArray()
        return Cached(
            day = o.optString("day"),
            key = o.optString("key"),
            picks = TodayPicks(
                featured = o.optJSONObject("featured")?.let(::decodeItem),
                others = (0 until others.length()).map { decodeItem(others.getJSONObject(it)) },
                fetchedAt = o.optLong("fetchedAt"),
            ),
        )
    }

    private fun encodeItem(i: FeedItem) = JSONObject().apply {
        put("url", i.url); put("title", i.title); put("summary", i.summary ?: JSONObject.NULL)
        put("sourceId", i.sourceId); put("topicId", i.topicId ?: JSONObject.NULL)
        put("publishedAt", i.publishedAt ?: JSONObject.NULL); put("imageUrl", i.imageUrl ?: JSONObject.NULL)
    }

    private fun decodeItem(o: JSONObject) = FeedItem(
        url = o.getString("url"),
        title = o.getString("title"),
        summary = o.optStringOrNull("summary"),
        sourceId = o.getString("sourceId"),
        topicId = o.optStringOrNull("topicId"),
        publishedAt = if (o.isNull("publishedAt")) null else o.optLong("publishedAt"),
        imageUrl = o.optStringOrNull("imageUrl"),
    )

    private fun JSONObject.optStringOrNull(k: String): String? = if (isNull(k)) null else optString(k)
}

/**
 * 오늘의 기사 고르기(순수 함수, 단위 테스트 대상).
 * - 기사 아닌 주소(영상·라이브 등)·이미 저장한 기사·중복 제거
 * - 최근 48시간 우선(모자라면 7일, 그래도 모자라면 전부)
 * - 대표 1편: 사진과 요약이 있는 기사 우선, 매체 순서는 seed로 섞어 날마다 바뀐다
 * - 후보 4편: 매체를 돌아가며 한 편씩, 같은 매체 안에서는 아직 안 나온 주제 우선
 */
object TodayPicker {
    const val RECENT_MS = 48L * 60 * 60 * 1000
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

    /** 읽을거리가 아닌 항목(퍼즐 정답, 만평, 뉴스레터 홍보, 일정표, 정정 공지 등) — 제목으로 거른다. */
    private val NOT_READING = Regex(
        "crossword|sudoku|wordle|\\bquiz\\b|puzzle|horoscope|newsletter:|^pepper\\W*and salt|^solution to|" +
            "^corrections?\\b|corrections and clarifications|^arts calendar|in pictures|photos of the (day|week)|" +
            "^(watch|video|listen|podcast|live)\\s*[:|–-]|cartoon",
        RegexOption.IGNORE_CASE,
    )

    fun pick(
        items: List<FeedItem>,
        now: Long,
        seed: Long,
        avoid: Set<String> = emptySet(),
        othersCount: Int = 4,
        known: (String) -> Boolean,
    ): TodayPicks {
        val need = 1 + othersCount
        val unique = LinkedHashMap<String, FeedItem>()
        for (it in items) {
            if (it.url in unique || !ArticleUrl.looksLikeArticle(it.url) || NOT_READING.containsMatchIn(it.title)) continue
            unique[it.url] = it
        }
        val fresh = unique.values.filter { !known(it.url) }

        fun within(ms: Long) = fresh.filter { it.publishedAt != null && now - it.publishedAt in -3_600_000L..ms }
        var pool = within(RECENT_MS)
        if (pool.size < need) pool = within(WEEK_MS)
        if (pool.size < need) pool = fresh
        val withoutAvoid = pool.filter { it.url !in avoid }
        // 새로고침: 방금 보여 준 기사는 다른 후보가 충분할 때만 뺀다.
        if (withoutAvoid.size >= need) pool = withoutAvoid
        if (pool.isEmpty()) return TodayPicks(null, emptyList(), now)

        // 매체별로 최신순.
        val bySource = pool.groupBy { it.sourceId }
            .mapValues { (_, v) -> v.sortedByDescending { it.publishedAt ?: Long.MIN_VALUE }.toMutableList() }
        val order = bySource.keys.sorted().shuffled(Random(seed))

        // 대표: 섞인 매체 순서대로, 사진+요약 있는 최신 기사.
        val featured = order.firstNotNullOfOrNull { s -> bySource[s]!!.firstOrNull { it.imageUrl != null && !it.summary.isNullOrBlank() } }
            ?: order.firstNotNullOfOrNull { s -> bySource[s]!!.firstOrNull { !it.summary.isNullOrBlank() } }
            ?: bySource[order.first()]!!.first()
        bySource[featured.sourceId]!!.remove(featured)

        // 후보: 대표 매체는 맨 뒤로 돌리고 매체를 돌아가며 뽑는다.
        val rotation = order.filter { it != featured.sourceId } + featured.sourceId
        val usedTopics = mutableMapOf<String, MutableSet<String?>>()
        usedTopics.getOrPut(featured.sourceId) { mutableSetOf() } += featured.topicId
        val globalTopics = mutableSetOf(featured.topicId)
        val others = mutableListOf<FeedItem>()
        while (others.size < othersCount) {
            var progressed = false
            for (s in rotation) {
                if (others.size >= othersCount) break
                val list = bySource[s]!!
                if (list.isEmpty()) continue
                val used = usedTopics.getOrPut(s) { mutableSetOf() }
                // 전체에서 아직 안 나온 주제 > 이 매체에서 안 나온 주제 > 아무거나(최신).
                val next = list.firstOrNull { it.topicId !in globalTopics }
                    ?: list.firstOrNull { it.topicId !in used }
                    ?: list.first()
                list.remove(next)
                used += next.topicId
                globalTopics += next.topicId
                others += next
                progressed = true
            }
            if (!progressed) break
        }
        return TodayPicks(featured, others, now)
    }
}
