package io.github.manig235.gloss.sources

/** RSS에서 받은 기사 한 건(아직 본문 없음). */
data class FeedItem(
    val url: String,
    val title: String,
    val summary: String?,
    val sourceId: String,
    val topicId: String?,
    val publishedAt: Long?,
    val imageUrl: String? = null,
)

data class TodayPicks(val featured: FeedItem?, val others: List<FeedItem>, val fetchedAt: Long)

/**
 * 오늘의 기사(대표 1편 + 후보 3~4편). 고른 매체·주제의 RSS에서 뽑고 이미 읽은 기사는 뺀다.
 * 자리표시 구현. sources/ 담당 작업이 채운다. 공개 시그니처는 유지.
 */
object TodayRepository {
    /** 오늘 고른 결과(하루 동안 캐시). refresh=true면 다시 뽑는다. 네트워크를 쓰므로 IO에서 부른다. */
    suspend fun today(refresh: Boolean = false): TodayPicks = TodayPicks(null, emptyList(), System.currentTimeMillis())

    /** 네트워크 없이 마지막으로 고른 결과(알림 문구용). */
    fun cached(): TodayPicks? = null
}
