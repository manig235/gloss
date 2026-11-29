package io.github.manig235.gloss.review

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.Rating
import io.github.manig235.gloss.data.ReviewLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 복습 한 판의 상태(화면 회전 정도는 신경 쓰지 않는 단순 보관소). [ReviewScreen]이 remember로 들고 있는다.
 *
 * 큐: 지금 복습할 카드(`Graph.vocab.due()`). 답한 뒤 FSRS가 정한 다음 복습이 [LEARN_AHEAD_MS] 안이면
 * (학습 단계 1분/10분, 재학습 10분) Anki의 "미리 학습"처럼 이번 판 끝에 다시 넣는다.
 */
class ReviewSession(private val clock: () -> Long = System::currentTimeMillis) {

    sealed interface Phase {
        data object Loading : Phase
        /** 복습할 카드가 없음. hasCards=false면 단어장 자체가 비었다. */
        data class Empty(val hasCards: Boolean, val nextDue: Long?, val nextDueCount: Int) : Phase
        data object Asking : Phase
        data class Feedback(val attempt: Attempt) : Phase
        data class Summary(val reviewed: Int, val firstTryCorrect: Int, val attempts: List<Attempt>, val nextDue: Long?) : Phase
    }

    data class Attempt(
        val card: Card,
        val typed: String,
        val verdict: AnswerCheck.Verdict,
        val hintUsed: Boolean,
        val updated: Card,
        val firstTry: Boolean,
    )

    var phase by mutableStateOf<Phase>(Phase.Loading)
        private set
    var current by mutableStateOf<Card?>(null)
        private set
    /** 입력칸 값(커서 위치 포함: 힌트로 첫 글자를 채우면 커서를 끝에 둔다). */
    var answerField by mutableStateOf(TextFieldValue(""))
    val input: String get() = answerField.text
    var hintUsed by mutableStateOf(false)
        private set
    var total by mutableIntStateOf(0)
        private set
    var done by mutableIntStateOf(0)
        private set

    private val queue = ArrayDeque<Card>()
    private val attempts = mutableListOf<Attempt>()
    private val seen = mutableSetOf<Long>()
    private var askedAt = 0L

    val progress: Float get() = if (total == 0) 0f else done.toFloat() / total

    suspend fun load() {
        val now = clock()
        val cards = withContext(Dispatchers.IO) { Graph.vocab.due(now) }
        if (cards.isEmpty()) {
            phase = withContext(Dispatchers.IO) { emptyPhase(now) }
            return
        }
        queue.clear(); queue.addAll(cards)
        attempts.clear(); seen.clear()
        total = cards.size
        done = 0
        advance()
    }

    private fun emptyPhase(now: Long): Phase.Empty {
        val next = ReviewRepo.nextDueAfter(now)
        val count = if (next == null) 0 else ReviewRepo.dueBetween(now, ReviewRepo.startOfDay(next) + DAY)
        return Phase.Empty(hasCards = Graph.vocab.count() > 0, nextDue = next, nextDueCount = count)
    }

    /** 힌트: 첫 글자 공개(입력칸이 비었으면 채워 준다). 맞혀도 HARD. */
    fun useHint() {
        val card = current ?: return
        if (phase != Phase.Asking) return
        hintUsed = true
        val first = card.answer.first().toString()
        if (input.isBlank()) answerField = TextFieldValue(first, TextRange(first.length))
    }

    /** 채점 → FSRS → 저장(IO). [giveUp]이면 입력과 상관없이 오답. */
    fun submit(scope: CoroutineScope, giveUp: Boolean = false) {
        val card = current ?: return
        if (phase != Phase.Asking) return
        if (!giveUp && input.isBlank()) return
        val now = clock()
        val elapsed = SystemClock.elapsedRealtime() - askedAt
        val typed = if (giveUp) "" else input
        val verdict = if (giveUp) AnswerCheck.Verdict(AnswerCheck.Outcome.WRONG, Rating.AGAIN)
        else AnswerCheck.grade(typed, card.answer, hintUsed, elapsed)
        val updated = Fsrs.default.review(card, verdict.rating, now, Fsrs.seededRandom(card))
        val log = ReviewLog(
            cardId = card.id, reviewedAt = now, rating = verdict.rating, typed = typed, elapsedMs = elapsed,
            hintUsed = hintUsed, typo = verdict.outcome == AnswerCheck.Outcome.TYPO, kind = ReviewRepo.KIND_QUIZ,
        )
        // 화면을 나가도 저장은 끝까지, 순서대로(같은 카드를 곧 다시 풀 수 있다)
        writeScope.launch { Graph.vocab.applyReview(updated, log) }

        val attempt = Attempt(card, typed, verdict, hintUsed, updated, firstTry = seen.add(card.id))
        attempts += attempt
        if (updated.due <= now + LEARN_AHEAD_MS) queue.addLast(updated) else done++
        phase = Phase.Feedback(attempt)
    }

    /** 피드백 → 다음 문제 또는 요약. */
    fun next(scope: CoroutineScope) {
        if (phase !is Phase.Feedback) return
        if (queue.isEmpty()) {
            current = null
            val snapshot = attempts.toList()
            scope.launch {
                val nextDue = withContext(Dispatchers.IO) { ReviewRepo.nextDueAfter(clock()) }
                phase = Phase.Summary(
                    reviewed = seen.size,
                    firstTryCorrect = snapshot.count { it.firstTry && it.verdict.isCorrect },
                    attempts = snapshot,
                    nextDue = nextDue,
                )
            }
        } else {
            advance()
        }
    }

    private fun advance() {
        current = queue.removeFirst()
        answerField = TextFieldValue("")
        hintUsed = false
        askedAt = SystemClock.elapsedRealtime()
        phase = Phase.Asking
    }

    companion object {
        /** Anki 기본 "미리 학습" 한도와 같은 20분. */
        const val LEARN_AHEAD_MS = 20 * 60_000L
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
        private const val DAY = 86_400_000L
    }
}
