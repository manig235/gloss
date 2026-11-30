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

    const val KIND_QUIZ = "quiz"
    const val KIND_REENCOUNTER = "reencounter"
}
