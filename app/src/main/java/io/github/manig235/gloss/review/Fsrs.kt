package io.github.manig235.gloss.review

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardState
import io.github.manig235.gloss.data.Rating
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * FSRS-6 스케줄러(순수 Kotlin, 안드로이드 의존 없음).
 *
 * 참고 구현: open-spaced-repetition/py-fsrs 6.3.4 `fsrs/scheduler.py` (Scheduler.review_card 와 그 보조 함수).
 * 공식·상수·분기(학습/재학습 단계, 같은 날 복습의 단기 안정도, fuzz 범위)를 그대로 옮겼다.
 * 테스트(FsrsTest)의 기준값은 py-fsrs 6.3.4를 fuzz 없이 실행해 얻은 값이다.
 *
 * py-fsrs와 다른 점(저장 모델 때문):
 *  - [Card]에 학습 단계(step) 컬럼이 없다. 단계 간격이 서로 달라서(1분/5.5분 = 0단계, 10분 = 1단계)
 *    마지막 복습 → due 간격으로 단계를 되살린다([learningStep]).
 *  - py-fsrs의 "stability=None"(새 카드)은 state=NEW 또는 lastReview=null 로 본다.
 *  - reps는 복습마다 +1, lapses는 REVIEW 상태에서 AGAIN일 때 +1 (ts-fsrs/Anki 관례; py-fsrs 6에는 없음).
 *  - 시간은 epoch ms. 경과 일수는 py-fsrs의 `timedelta.days`처럼 24시간 단위 내림.
 */
class Fsrs(
    val w: DoubleArray = DEFAULT_PARAMETERS,
    val desiredRetention: Double = 0.9,
    /** 학습 단계(ms). py-fsrs 기본값 (1분, 10분). */
    val learningSteps: List<Long> = listOf(MINUTE, 10 * MINUTE),
    /** 재학습 단계(ms). py-fsrs 기본값 (10분). */
    val relearningSteps: List<Long> = listOf(10 * MINUTE),
    val maximumInterval: Int = 36500,
    val enableFuzz: Boolean = true,
) {
    init {
        require(w.size == 21) { "FSRS-6 파라미터는 21개(w0..w20)여야 한다: ${w.size}" }
    }

    // py-fsrs: self._DECAY = -parameters[20]; self._FACTOR = 0.9 ** (1 / self._DECAY) - 1
    private val decay = -w[20]
    private val factor = 0.9.pow(1.0 / decay) - 1.0

    /**
     * 카드 하나를 [rating]으로 복습한 결과. [random]은 fuzz용(0..1 균등). 재현이 필요하면 시드 고정 Random을 넘긴다.
     * 반환 카드의 due/lastReview/state/stability/difficulty/reps/lapses가 갱신된다.
     */
    fun review(card: Card, rating: Rating, now: Long, random: Random = Random.Default): Card {
        val isNew = card.state == CardState.NEW || card.lastReview == null
        // py-fsrs: days_since_last_review = (review_datetime - card.last_review).days
        val daysSince: Long? = card.lastReview?.let { Math.floorDiv(now - it, DAY) }
        var s = card.stability
        var d = card.difficulty
        var state = if (isNew) CardState.LEARNING else card.state
        var step = if (isNew) 0 else learningStep(card)
        val interval: Long // ms

        when (state) {
            CardState.LEARNING, CardState.RELEARNING -> {
                val steps = if (state == CardState.LEARNING) learningSteps else relearningSteps
                if (isNew) {
                    s = initialStability(rating)
                    d = initialDifficulty(rating, clamp = true)
                } else if (daysSince != null && daysSince < 1) {
                    s = shortTermStability(s, rating)
                    d = nextDifficulty(d, rating)
                } else {
                    s = nextStability(d, s, retrievability(card, now), rating)
                    d = nextDifficulty(d, rating)
                }
                if (steps.isEmpty() || (step >= steps.size && rating != Rating.AGAIN)) {
                    state = CardState.REVIEW
                    interval = nextInterval(s) * DAY
                } else when (rating) {
                    Rating.AGAIN -> { step = 0; interval = steps[0] }
                    Rating.HARD -> interval = when {
                        step == 0 && steps.size == 1 -> (steps[0] * 1.5).toLong()
                        step == 0 && steps.size >= 2 -> (steps[0] + steps[1]) / 2
                        else -> steps[step]
                    }
                    Rating.GOOD -> if (step + 1 == steps.size) {
                        state = CardState.REVIEW
                        interval = nextInterval(s) * DAY
                    } else {
                        step += 1
                        interval = steps[step]
                    }
                    Rating.EASY -> {
                        state = CardState.REVIEW
                        interval = nextInterval(s) * DAY
                    }
                }
            }
            CardState.REVIEW -> {
                s = if (daysSince != null && daysSince < 1) shortTermStability(s, rating)
                else nextStability(d, s, retrievability(card, now), rating)
                d = nextDifficulty(d, rating)
                interval = if (rating == Rating.AGAIN && relearningSteps.isNotEmpty()) {
                    state = CardState.RELEARNING
                    relearningSteps[0]
                } else {
                    nextInterval(s) * DAY
                }
            }
            CardState.NEW -> error("unreachable")
        }

        val finalInterval = if (enableFuzz && state == CardState.REVIEW) fuzzedInterval(interval, random) else interval
        val lapse = card.state == CardState.REVIEW && rating == Rating.AGAIN
        return card.copy(
            due = now + finalInterval,
            lastReview = now,
            state = state,
            stability = s,
            difficulty = d,
            reps = card.reps + 1,
            lapses = card.lapses + if (lapse) 1 else 0,
        )
    }

    /**
     * 현재 학습/재학습 단계. [Card]에 step 컬럼이 없어서 마지막 간격으로 추정한다:
     * 1단계(10분)로 넘어간 카드만 간격이 learningSteps[1] 이상이다(0단계는 1분 또는 HARD 5.5분).
     */
    fun learningStep(card: Card): Int {
        val last = card.lastReview ?: return 0
        val steps = when (card.state) {
            CardState.LEARNING -> learningSteps
            CardState.RELEARNING -> relearningSteps
            else -> return 0
        }
        val gap = card.due - last
        var step = 0
        for (i in 1 until steps.size) if (gap >= steps[i]) step = i
        return step
    }

    /** 회상 확률 R(t, S). py-fsrs get_card_retrievability: 경과 일수는 정수(내림). */
    fun retrievability(card: Card, now: Long): Double {
        val last = card.lastReview ?: return 0.0
        if (card.state == CardState.NEW || card.stability <= 0.0) return 0.0
        val elapsedDays = max(0L, Math.floorDiv(now - last, DAY)).toDouble()
        return (1 + factor * elapsedDays / card.stability).pow(decay)
    }

    /** 다음 간격(일). desiredRetention=0.9면 round(S)와 같다. */
    fun nextInterval(stability: Double): Long {
        val ivl = (stability / factor) * (desiredRetention.pow(1.0 / decay) - 1)
        // py round()는 은행가 반올림 → Math.rint
        return min(max(Math.rint(ivl).toLong(), 1L), maximumInterval.toLong())
    }

    fun initialStability(rating: Rating): Double = max(w[rating.code - 1], STABILITY_MIN)

    fun initialDifficulty(rating: Rating, clamp: Boolean): Double {
        val d = w[4] - exp(w[5] * (rating.code - 1)) + 1
        return if (clamp) clampD(d) else d
    }

    fun nextDifficulty(d: Double, rating: Rating): Double {
        val delta = -(w[6] * (rating.code - 3))
        val damped = d + (10.0 - d) * delta / 9.0                 // linear damping
        val reverted = w[7] * initialDifficulty(Rating.EASY, clamp = false) + (1 - w[7]) * damped // mean reversion
        return clampD(reverted)
    }

    fun shortTermStability(s: Double, rating: Rating): Double {
        var inc = exp(w[17] * (rating.code - 3 + w[18])) * s.pow(-w[19])
        if (rating != Rating.AGAIN) inc = max(inc, 1.0)
        return max(s * inc, STABILITY_MIN)
    }

    fun nextStability(d: Double, s: Double, r: Double, rating: Rating): Double {
        val next = if (rating == Rating.AGAIN) nextForgetStability(d, s, r) else nextRecallStability(d, s, r, rating)
        return max(next, STABILITY_MIN)
    }

    private fun nextForgetStability(d: Double, s: Double, r: Double): Double {
        val longTerm = w[11] * d.pow(-w[12]) * ((s + 1).pow(w[13]) - 1) * exp((1 - r) * w[14])
        val shortTerm = s / exp(w[17] * w[18])
        return min(longTerm, shortTerm)
    }

    private fun nextRecallStability(d: Double, s: Double, r: Double, rating: Rating): Double {
        val hardPenalty = if (rating == Rating.HARD) w[15] else 1.0
        val easyBonus = if (rating == Rating.EASY) w[16] else 1.0
        return s * (1 + exp(w[8]) * (11 - d) * s.pow(-w[9]) * (exp((1 - r) * w[10]) - 1) * hardPenalty * easyBonus)
    }

    /** py-fsrs _get_fuzz_range: 2.5일 미만은 그대로. */
    fun fuzzRange(intervalDays: Long): Pair<Long, Long> {
        var delta = 1.0
        for ((start, end, f) in FUZZ_RANGES) delta += f * max(min(intervalDays.toDouble(), end) - start, 0.0)
        var lo = Math.rint(intervalDays - delta).toLong()
        var hi = Math.rint(intervalDays + delta).toLong()
        lo = max(2L, lo)
        hi = min(hi, maximumInterval.toLong())
        lo = min(lo, hi)
        return lo to hi
    }

    private fun fuzzedInterval(intervalMs: Long, random: Random): Long {
        val days = intervalMs / DAY
        if (days < 2.5) return intervalMs
        val (lo, hi) = fuzzRange(days)
        val fuzzed = min(floor(random.nextDouble() * (hi - lo + 1) + lo).toLong(), maximumInterval.toLong())
        return fuzzed * DAY
    }

    private fun clampD(d: Double) = d.coerceIn(1.0, 10.0)

    companion object {
        const val MINUTE = 60_000L
        const val DAY = 86_400_000L
        const val STABILITY_MIN = 0.001

        /** FSRS-6 기본 파라미터 w0..w20 (py-fsrs 6.3.4 DEFAULT_PARAMETERS). */
        val DEFAULT_PARAMETERS = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956,
            6.4133, 0.8334, 3.0194, 0.001,
            1.8722, 0.1666, 0.796, 1.4835,
            0.0614, 0.2629, 1.6483, 0.6014,
            1.8729, 0.5425, 0.0912, 0.0658,
            0.1542,
        )

        private val FUZZ_RANGES = listOf(
            Triple(2.5, 7.0, 0.15),
            Triple(7.0, 20.0, 0.1),
            Triple(20.0, Double.POSITIVE_INFINITY, 0.05),
        )

        /** 앱에서 쓰는 기본 스케줄러. fuzz는 카드 id·reps로 시드를 고정해 같은 입력이면 같은 결과가 나온다. */
        val default = Fsrs()

        fun seededRandom(card: Card): Random = Random(card.id * 31 + card.reps)
    }
}
