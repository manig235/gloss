package io.github.manig235.gloss.review

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardState
import io.github.manig235.gloss.data.Rating
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.review.Fsrs.Companion.DAY
import io.github.manig235.gloss.review.Fsrs.Companion.MINUTE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 기준값은 py-fsrs 6.3.4 (Scheduler(enable_fuzzing=False), 기본 파라미터·학습 단계 1분/10분·재학습 10분)를
 * 같은 순서로 실행해서 얻었다. 예: `Card(); review_card(c, Rating.Good, t0)` → S=2.3065, D=2.118103970459016, due=+10분.
 */
class FsrsTest {
    private val fsrs = Fsrs(enableFuzz = false)
    private val t0 = 1_767_225_600_000L // 2026-01-01T00:00Z
    private val eps = 1e-9

    private fun newCard() = Card(
        id = 1,
        info = WordInfo("mitigate", "mitigate", false, "완화하다"),
        sentence = "They tried to mitigate the damage.",
        answerStart = 14, answerEnd = 22,
        articleId = null, articleTitle = null, articleUrl = null,
        createdAt = t0, due = t0,
    )

    /** (직전 복습 뒤 분, 평가) 순서대로 복습하고 매 단계 카드를 돌려준다. */
    private fun run(vararg seq: Pair<Long, Rating>): List<Card> {
        var c = newCard()
        var t = t0
        return seq.map { (mins, r) ->
            t += mins * MINUTE
            c = fsrs.review(c, r, t)
            c
        }
    }

    private fun dueInMin(c: Card) = (c.due - c.lastReview!!) / MINUTE.toDouble()

    @Test fun firstReviewStabilityEqualsW0toW3() {
        val w = Fsrs.DEFAULT_PARAMETERS
        Rating.entries.forEachIndexed { i, r ->
            val c = run(0L to r).single()
            assertEquals(w[i], c.stability, eps)
        }
    }

    @Test fun firstReviewMatchesPyFsrs() {
        run(0L to Rating.AGAIN).single().let {
            assertEquals(6.4133, it.difficulty, eps); assertEquals(CardState.LEARNING, it.state); assertEquals(1.0, dueInMin(it), eps)
        }
        run(0L to Rating.HARD).single().let {
            assertEquals(5.112170705601056, it.difficulty, eps); assertEquals(5.5, dueInMin(it), eps)
        }
        run(0L to Rating.GOOD).single().let {
            assertEquals(2.118103970459016, it.difficulty, eps); assertEquals(10.0, dueInMin(it), eps)
            assertEquals(1, fsrs.learningStep(it))
        }
        run(0L to Rating.EASY).single().let {
            assertEquals(1.0, it.difficulty, eps); assertEquals(CardState.REVIEW, it.state); assertEquals(8 * DAY, it.due - it.lastReview!!)
        }
    }

    @Test fun goodChainMatchesPyFsrs() {
        val cs = run(0L to Rating.GOOD, 10L to Rating.GOOD, 6 * 1440L to Rating.GOOD, 15 * 1440L to Rating.GOOD)
        assertEquals(CardState.REVIEW, cs[1].state)
        assertEquals(2.3065, cs[1].stability, eps)
        assertEquals(2.111214235785395, cs[1].difficulty, eps)
        assertEquals(2 * DAY, cs[1].due - cs[1].lastReview!!)
        assertEquals(19.905742449863826, cs[2].stability, 1e-9)
        assertEquals(2.1043313908464483, cs[2].difficulty, eps)
        assertEquals(20 * DAY, cs[2].due - cs[2].lastReview!!)
        assertEquals(66.94941596926066, cs[3].stability, 1e-9)
        assertEquals(67 * DAY, cs[3].due - cs[3].lastReview!!)
        assertEquals(4, cs[3].reps)
        assertEquals(0, cs[3].lapses)
    }

    @Test fun againThenGoodMatchesPyFsrs() {
        val cs = run(0L to Rating.AGAIN, 1L to Rating.GOOD, 10L to Rating.GOOD)
        assertEquals(0.24668918777567272, cs[1].stability, eps)
        assertEquals(6.402115069296838, cs[1].difficulty, eps)
        assertEquals(10.0, dueInMin(cs[1]), eps)
        assertEquals(0.2842063592758949, cs[2].stability, eps)
        assertEquals(6.3909413235243795, cs[2].difficulty, eps)
        assertEquals(CardState.REVIEW, cs[2].state)
        assertEquals(1 * DAY, cs[2].due - cs[2].lastReview!!)
    }

    @Test fun reviewLapseGoesToRelearningAndCountsLapse() {
        val cs = run(0L to Rating.EASY, 8 * 1440L to Rating.AGAIN, 10L to Rating.GOOD)
        assertEquals(CardState.RELEARNING, cs[1].state)
        assertEquals(1.3886324609821161, cs[1].stability, eps)
        assertEquals(7.0269895692968385, cs[1].difficulty, eps)
        assertEquals(10.0, dueInMin(cs[1]), eps)
        assertEquals(1, cs[1].lapses)
        assertEquals(CardState.REVIEW, cs[2].state)
        assertEquals(1.427881680763876, cs[2].stability, eps)
        assertEquals(1 * DAY, cs[2].due - cs[2].lastReview!!)
        assertEquals(1, cs[2].lapses) // 재학습 중 GOOD은 lapse가 아니다
    }

    @Test fun longLapseMatchesPyFsrs() {
        val cs = run(0L to Rating.EASY, 8 * 1440L to Rating.GOOD, 30 * 1440L to Rating.AGAIN, 2 * 1440L to Rating.GOOD)
        assertEquals(38.90514998232684, cs[1].stability, 1e-9)
        assertEquals(39 * DAY, cs[1].due - cs[1].lastReview!!)
        assertEquals(2.7831751376802525, cs[2].stability, eps)
        assertEquals(6.715100642877847, cs[3].stability, eps)
        assertEquals(7 * DAY, cs[3].due - cs[3].lastReview!!)
    }

    @Test fun lateHardMatchesPyFsrs() {
        val cs = run(0L to Rating.GOOD, 10L to Rating.GOOD, 20 * 1440L to Rating.HARD)
        assertEquals(20.65071594470428, cs[2].stability, 1e-9)
        assertEquals(4.748284761594571, cs[2].difficulty, eps)
        assertEquals(21 * DAY, cs[2].due - cs[2].lastReview!!)
    }

    @Test fun sameDayReviewUsesShortTermStability() {
        val cs = run(0L to Rating.EASY, 60L to Rating.GOOD)
        assertEquals(8.2956, cs[1].stability, eps) // 증가율이 1 미만이라 1로 고정
        assertEquals(8 * DAY, cs[1].due - cs[1].lastReview!!)
    }

    @Test fun intervalGrowsMonotonicallyWithRepeatedGood() {
        var c = run(0L to Rating.GOOD, 10L to Rating.GOOD).last()
        var prev = c.due - c.lastReview!!
        repeat(8) {
            c = fsrs.review(c, Rating.GOOD, c.due)
            val ivl = c.due - c.lastReview!!
            assertTrue("간격이 늘어야 한다: $prev → $ivl", ivl > prev)
            prev = ivl
        }
    }

    @Test fun ratingOrderGivesOrderedIntervals() {
        val base = run(0L to Rating.GOOD, 10L to Rating.GOOD).last()
        val ivls = Rating.entries.drop(1).map { r -> fsrs.review(base, r, base.due).let { it.due - it.lastReview!! } }
        assertTrue(ivls[0] <= ivls[1] && ivls[1] <= ivls[2])
    }

    @Test fun againIncreasesLapsesOnlyFromReview() {
        val learning = run(0L to Rating.AGAIN).last()
        assertEquals(0, learning.lapses)
        val review = run(0L to Rating.EASY).last()
        val lapsed = fsrs.review(review, Rating.AGAIN, review.due)
        assertEquals(1, lapsed.lapses)
        assertTrue(lapsed.stability < review.stability)
        assertTrue(lapsed.difficulty > review.difficulty)
    }

    @Test fun nextIntervalIsRoundedStabilityAtRetention90() {
        assertEquals(1, fsrs.nextInterval(0.2))
        assertEquals(2, fsrs.nextInterval(2.3065))
        assertEquals(20, fsrs.nextInterval(19.9))
        assertEquals(36500, fsrs.nextInterval(1e9))
    }

    @Test fun retrievabilityIsNinetyPercentAtStability() {
        val c = run(0L to Rating.EASY).last() // S = 8.2956
        val r = fsrs.retrievability(c, c.lastReview!! + 8 * DAY + 3 * 3600_000L) // 8일(내림)
        assertEquals(Math.pow(1 + (Math.pow(0.9, 1 / -0.1542) - 1) * 8 / 8.2956, -0.1542), r, 1e-12)
        assertTrue(r > 0.9)
    }

    @Test fun fuzzStaysInPyFsrsRange() {
        val fuzzy = Fsrs(enableFuzz = true)
        assertEquals(2L to 4L, fuzzy.fuzzRange(3))
        assertEquals(17L to 23L, fuzzy.fuzzRange(20)) // delta = 1 + 0.15*4.5 + 0.1*13 = 2.975
        val base = run(0L to Rating.GOOD, 10L to Rating.GOOD, 6 * 1440L to Rating.GOOD).last() // 원래 20일
        val rnd = Random(42)
        repeat(50) {
            val c = fuzzy.review(run(0L to Rating.GOOD, 10L to Rating.GOOD).last(), Rating.GOOD, base.lastReview!!, rnd)
            val days = (c.due - c.lastReview!!) / DAY
            assertTrue("$days", days in 17..23)
        }
    }

    @Test fun fuzzIsDeterministicWithSeed() {
        val fuzzy = Fsrs(enableFuzz = true)
        val c = run(0L to Rating.GOOD, 10L to Rating.GOOD).last()
        val a = fuzzy.review(c, Rating.GOOD, c.due + 6 * DAY, Fsrs.seededRandom(c))
        val b = fuzzy.review(c, Rating.GOOD, c.due + 6 * DAY, Fsrs.seededRandom(c))
        assertEquals(a.due, b.due)
    }
}
