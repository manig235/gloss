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
 * 큐: 지금 복습할 카드([ReviewRepo.dueCards] — 새 카드는 하루 상한까지). 답한 뒤 FSRS가 정한 다음 복습이 [LEARN_AHEAD_MS] 안이면
 * (학습 단계 1분/10분, 재학습 10분) Anki의 "미리 학습"처럼 이번 판 끝에 다시 넣는다.
 * "알아요"는 카드를 단어장에서 빼고 다시 자동으로 넣지 않는다([markKnown]).
 */
class ReviewSession(private val clock: () -> Long = System::currentTimeMillis) {

    sealed interface Phase {
        data object Loading : Phase
        /** 복습할 카드가 없음. hasCards=false면 단어장 자체가 비었다. newWaiting = 오늘 상한을 넘어 내일로 미룬 새 단어 수. */
        data class Empty(val hasCards: Boolean, val nextDue: Long?, val nextDueCount: Int, val newWaiting: Int = 0) : Phase
        data object Asking : Phase
        data class Feedback(val attempt: Attempt) : Phase
        data class Summary(val reviewed: Int, val firstTryCorrect: Int, val attempts: List<Attempt>, val nextDue: Long?, val known: Int = 0) : Phase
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
    /** 정답 단어별 칸([WordSlots.split]). */
    var targets by mutableStateOf<List<String>>(emptyList())
        private set
    /** 칸별 입력값(커서 위치 포함: 힌트로 첫 글자를 채우거나 칸을 옮기면 커서를 끝에 둔다). */
    var slots by mutableStateOf<List<TextFieldValue>>(emptyList())
        private set
    /** 포커스를 둘 칸. 화면이 이 값을 따라 포커스를 옮긴다. */
    var focusedSlot by mutableIntStateOf(0)
        private set
    /** 문제를 낼 때마다 1씩: 화면의 칸별 FocusRequester를 새로 만드는 열쇠. */
    var askSeq by mutableIntStateOf(0)
        private set
    /** 채점용 한 줄(칸을 공백 하나로 이음). */
    val input: String get() = WordSlots.join(slots.map { it.text })

    /** [i] 칸 입력이 바뀜: 공백은 버리고, 맞힌 칸은 다음 칸으로([WordSlots.edit]). */
    fun onSlotChange(i: Int, value: TextFieldValue) {
        if (phase != Phase.Asking || i !in slots.indices) return
        val e = WordSlots.edit(slots.map { it.text }, i, value.text.replace("\n", " "), targets)
        slots = e.slots.mapIndexed { j, text ->
            when {
                j == i && text == value.text -> value
                text == slots[j].text -> slots[j]
                else -> TextFieldValue(text, TextRange(text.length))
            }
        }
        moveFocus(e.focus)
    }

    /** 빈 칸에서 지우기 → 앞 칸. 옮겼으면 true. */
    fun onBackspace(i: Int): Boolean {
        if (phase != Phase.Asking || i !in slots.indices) return false
        val to = WordSlots.backspaceTarget(slots.map { it.text }, i)
        if (to == i) return false
        moveFocus(to)
        return true
    }

    /** 사용자가 칸을 직접 눌러 포커스가 옮겨졌을 때. */
    fun onSlotFocused(i: Int) {
        if (i in slots.indices) focusedSlot = i
    }

    private fun moveFocus(to: Int) {
        if (to != focusedSlot && to in slots.indices) {
            // 옮겨 간 칸은 커서를 끝에(앞 칸으로 돌아가 바로 지울 수 있게).
            val v = slots[to]
            slots = slots.toMutableList().also { it[to] = v.copy(selection = TextRange(v.text.length)) }
        }
        focusedSlot = to
    }
    var hintUsed by mutableStateOf(false)
        private set
    var total by mutableIntStateOf(0)
        private set
    var done by mutableIntStateOf(0)
        private set
    /** 이번 판에서 "알아요"로 뺀 카드 수. */
    var knownCount by mutableIntStateOf(0)
        private set

    private val queue = ArrayDeque<Card>()
    private val attempts = mutableListOf<Attempt>()
    private val seen = mutableSetOf<Long>()
    private var askedAt = 0L

    val progress: Float get() = if (total == 0) 0f else done.toFloat() / total

    suspend fun load() {
        val now = clock()
        val cards = withContext(Dispatchers.IO) { ReviewRepo.dueCards(now) }
        if (cards.isEmpty()) {
            phase = withContext(Dispatchers.IO) { emptyPhase(now) }
            return
        }
        queue.clear(); queue.addAll(cards)
        attempts.clear(); seen.clear()
        total = cards.size
        done = 0
        knownCount = 0
        advance()
    }

    private fun emptyPhase(now: Long): Phase.Empty {
        val next = ReviewRepo.nextReview(now)
        return Phase.Empty(hasCards = Graph.vocab.count() > 0, nextDue = next.at, nextDueCount = next.count, newWaiting = next.newWaiting)
    }

    /**
     * "알아요": 문제를 낸 카드를 단어장에서 빼고(다시 자동으로 넣지 않는다) 다음 문제로.
     * 뺀 카드를 돌려준다(되돌리기는 [undoKnown]).
     */
    fun markKnown(scope: CoroutineScope): Card? {
        val card = current ?: return null
        if (phase != Phase.Asking) return null
        writeScope.launch { Graph.vocab.markKnown(card.info.lemma) }
        queue.removeAll { it.id == card.id }
        knownCount++
        done++
        proceed(scope)
        return card
    }

    /** "알아요" 되돌리기: 뺀 카드를 그 복습 상태 그대로 단어장에 다시 넣는다(이번 판에는 다시 내지 않는다). */
    fun undoKnown(card: Card) {
        knownCount = (knownCount - 1).coerceAtLeast(0)
        writeScope.launch { Graph.vocab.addFromTap(card.copy(id = 0)) }
    }

    /** 힌트: 첫 글자 공개(입력칸이 비었으면 채워 준다). 맞혀도 HARD. */
    fun useHint() {
        val card = current ?: return
        if (phase != Phase.Asking) return
        hintUsed = true
        val first = card.answer.first().toString()
        if (input.isBlank() && slots.isNotEmpty()) {
            slots = slots.toMutableList().also { it[0] = TextFieldValue(first, TextRange(first.length)) }
            focusedSlot = 0
        }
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
        proceed(scope)
    }

    /** 다음 문제, 없으면 요약. */
    private fun proceed(scope: CoroutineScope) {
        if (queue.isEmpty()) {
            current = null
            if (phase == Phase.Asking) phase = Phase.Loading
            val snapshot = attempts.toList()
            val known = knownCount
            scope.launch {
                val nextDue = withContext(Dispatchers.IO) { ReviewRepo.nextReview(clock()).at }
                phase = Phase.Summary(
                    reviewed = seen.size,
                    firstTryCorrect = snapshot.count { it.firstTry && it.verdict.isCorrect },
                    attempts = snapshot,
                    nextDue = nextDue,
                    known = known,
                )
            }
        } else {
            advance()
        }
    }

    private fun advance() {
        val card = queue.removeFirst()
        current = card
        targets = WordSlots.split(card.answer)
        slots = List(targets.size) { TextFieldValue("") }
        focusedSlot = 0
        askSeq++
        hintUsed = false
        askedAt = SystemClock.elapsedRealtime()
        phase = Phase.Asking
    }

    companion object {
        /** Anki 기본 "미리 학습" 한도와 같은 20분. */
        const val LEARN_AHEAD_MS = 20 * 60_000L
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}
