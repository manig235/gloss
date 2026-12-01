package io.github.manig235.gloss.review

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.Rating
import io.github.manig235.gloss.data.ReviewLog
import io.github.manig235.gloss.data.count
import io.github.manig235.gloss.data.longOrNull
import java.util.Calendar

/**
 * 복습 쪽에서 쓰는 저장소 도우미. 카드 쓰기는 [io.github.manig235.gloss.data.VocabStore.applyReview]만 쓰고,
 * VocabStore에 없는 review_logs 조회만 여기서 직접 읽는다(data/ 패키지는 건드리지 않는다). 모두 IO 스레드에서 부른다.
 */
object ReviewRepo {

    /** 퀴즈 한 문제 결과를 FSRS로 계산해 저장하고 갱신된 카드를 돌려준다. */
    fun applyAnswer(
        card: Card, rating: Rating, typed: String, elapsedMs: Long, hintUsed: Boolean, typo: Boolean,
        now: Long = System.currentTimeMillis(),
    ): Card {
        val updated = Fsrs.default.review(card, rating, now, Fsrs.seededRandom(card))
        Graph.vocab.applyReview(
            updated,
            ReviewLog(
                cardId = card.id, reviewedAt = now, rating = rating, typed = typed,
                elapsedMs = elapsedMs, hintUsed = hintUsed, typo = typo, kind = KIND_QUIZ,
            ),
        )
        return updated
    }

    /** 카드의 복습 기록 수(퀴즈 + 다시 만남). */
    fun reviewCount(cardId: Long, kind: String? = null): Int {
        return if (kind == null) Graph.db.count("SELECT COUNT(*) FROM review_logs WHERE card_id=?", cardId)
        else Graph.db.count("SELECT COUNT(*) FROM review_logs WHERE card_id=? AND kind=?", cardId, kind)
    }

    fun hasLogSince(cardId: Long, kind: String, since: Long): Boolean =
        Graph.db.query(
            "SELECT 1 FROM review_logs WHERE card_id=? AND kind=? AND reviewed_at>=? LIMIT 1",
            cardId, kind, since,
        ) { true }.isNotEmpty()

    /** 오늘 더 낼 수 있는 새 카드 수(설정 "하루 새 단어", 0 = 제한 없음). */
    fun newLimit(now: Long = System.currentTimeMillis()): Int {
        val cap = Graph.settings.newPerDay
        if (cap <= 0) return Int.MAX_VALUE
        return (cap - Graph.vocab.startedSince(startOfDay(now))).coerceAtLeast(0)
    }

    /** 지금 복습할 카드(새 카드는 하루 상한까지). 복습 화면은 이걸로 한 판을 만든다. */
    fun dueCards(now: Long = System.currentTimeMillis()): List<Card> = Graph.vocab.due(now, newLimit = newLimit(now))

    /** 지금 복습할 카드 수(홈 배지·알림). [dueCards]와 같은 규칙. */
    fun dueCount(now: Long = System.currentTimeMillis()): Int = Graph.vocab.dueCount(now, newLimit(now))

    /**
     * 지금 복습할 카드가 없을 때의 다음 복습.
     * @property at 다음 복습 시각(없으면 null)
     * @property count 그날 끝까지 복습할 카드 수
     * @property newWaiting 오늘 상한을 다 써서 내일로 미룬 새 카드 수
     */
    data class NextReview(val at: Long?, val count: Int, val newWaiting: Int)

    fun nextReview(now: Long = System.currentTimeMillis()): NextReview {
        val waiting = if (newLimit(now) == 0) Graph.vocab.newDueCount(now) else 0
        val learned = nextDueAfter(now)
        val tomorrow = startOfNextDay(now)
        val at = if (waiting > 0 && (learned == null || learned >= tomorrow)) tomorrow else learned
            ?: return NextReview(null, 0, waiting)
        val end = startOfNextDay(at)
        var count = dueBetween(now, end)
        // 미룬 새 카드는 내일 0시부터 하루 상한만큼 나온다.
        if (waiting > 0 && end > tomorrow) {
            val cap = Graph.settings.newPerDay
            count += if (cap <= 0) waiting else minOf(waiting, cap)
        }
        return NextReview(at, count, waiting)
    }

    /** 지금 이후 가장 이른 복습 시각(없으면 null). */
    fun nextDueAfter(now: Long = System.currentTimeMillis()): Long? =
        Graph.db.longOrNull("SELECT MIN(due) FROM cards WHERE due>?", now)

    /** [from, to] 사이에 복습 시각이 오는 카드 수. */
    fun dueBetween(from: Long, to: Long): Int =
        Graph.db.count("SELECT COUNT(*) FROM cards WHERE due>? AND due<=?", from, to)

    /** 로컬 시간대 기준 그날 0시. */
    fun startOfDay(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** 다음 날 0시(서머타임이 있어도 하루 뒤). */
    fun startOfNextDay(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = startOfDay(now)
        add(Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis

    const val KIND_QUIZ = "quiz"
    const val KIND_REENCOUNTER = "reencounter"
}
