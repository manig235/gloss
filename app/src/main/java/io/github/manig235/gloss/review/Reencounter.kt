package io.github.manig235.gloss.review

import android.util.Log
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Rating
import io.github.manig235.gloss.data.ReviewLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 새 기사에서 단어장 단어(밑줄)를 다시 눌렀을 때 읽기 화면이 부른다.
 * "다시 봤는데 기억이 안 났다" = Rating.AGAIN, kind="reencounter"로 FSRS에 반영한다.
 * 같은 카드는 하루(로컬 0시 기준)에 한 번만 반영한다 — 한 기사에서 여러 번 눌러도 이중으로 깎지 않는다.
 */
object Reencounter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** UI 스레드에서 불러도 된다(DB 작업은 IO에서). */
    fun record(cardId: Long) {
        scope.launch {
            runCatching { recordNow(cardId) }.onFailure { Log.w("Reencounter", "record($cardId) 실패", it) }
        }
    }

    /** 바로 반영하고 실제로 기록했으면 true. IO 스레드에서 부른다. */
    @Synchronized
    fun recordNow(cardId: Long, now: Long = System.currentTimeMillis()): Boolean {
        val card = Graph.vocab.get(cardId) ?: return false
        if (ReviewRepo.hasLogSince(cardId, ReviewRepo.KIND_REENCOUNTER, ReviewRepo.startOfDay(now))) return false
        val updated = Fsrs.default.review(card, Rating.AGAIN, now, Fsrs.seededRandom(card))
        Graph.vocab.applyReview(
            updated,
            ReviewLog(
                cardId = cardId, reviewedAt = now, rating = Rating.AGAIN, typed = "",
                elapsedMs = 0, hintUsed = false, typo = false, kind = ReviewRepo.KIND_REENCOUNTER,
            ),
        )
        return true
    }
}
