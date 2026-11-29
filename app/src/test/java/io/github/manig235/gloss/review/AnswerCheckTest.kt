package io.github.manig235.gloss.review

import io.github.manig235.gloss.data.Rating
import io.github.manig235.gloss.review.AnswerCheck.Outcome
import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerCheckTest {

    @Test fun exactIgnoringCaseAndSpaces() {
        assertEquals(Outcome.CORRECT, AnswerCheck.compare("  Mitigated ", "mitigated"))
        assertEquals(Outcome.CORRECT, AnswerCheck.compare("IN THE  WAKE of", "in the wake of"))
    }

    @Test fun curlyQuotesAndDashesAreNormalized() {
        assertEquals(Outcome.CORRECT, AnswerCheck.compare("don't", "don’t"))
        assertEquals(Outcome.CORRECT, AnswerCheck.compare("long-term", "long–term"))
        assertEquals(Outcome.CORRECT, AnswerCheck.compare("well‑known", "well-known"))
    }

    @Test fun oneEditIsTypoForLongAnswers() {
        assertEquals(Outcome.TYPO, AnswerCheck.compare("mitigatd", "mitigated"))   // 삭제
        assertEquals(Outcome.TYPO, AnswerCheck.compare("mitigateed", "mitigated")) // 삽입
        assertEquals(Outcome.TYPO, AnswerCheck.compare("mitigatod", "mitigated"))  // 치환
        assertEquals(Outcome.TYPO, AnswerCheck.compare("mitigaetd", "mitigated"))  // 인접 전치
        assertEquals(Outcome.TYPO, AnswerCheck.compare("wray", "wary"))            // 4글자 전치
    }

    @Test fun twoEditsIsWrong() {
        assertEquals(Outcome.WRONG, AnswerCheck.compare("mitgatd", "mitigated"))
        assertEquals(Outcome.WRONG, AnswerCheck.compare("alleviated", "mitigated"))
    }

    @Test fun shortAnswersGetNoTypoAllowance() {
        assertEquals(Outcome.WRONG, AnswerCheck.compare("cat", "car"))
        assertEquals(Outcome.CORRECT, AnswerCheck.compare("Car", "car"))
    }

    @Test fun emptyIsWrong() {
        assertEquals(Outcome.WRONG, AnswerCheck.compare("   ", "vague"))
    }

    @Test fun ratings() {
        val ans = "mitigated" // 9글자 → EASY 기준 2500 + 1350 = 3850ms
        assertEquals(3850L, AnswerCheck.easyThresholdMs(ans))
        assertEquals(Rating.EASY, AnswerCheck.grade("mitigated", ans, hintUsed = false, elapsedMs = 3000).rating)
        assertEquals(Rating.GOOD, AnswerCheck.grade("mitigated", ans, hintUsed = false, elapsedMs = 3850).rating)
        assertEquals(Rating.HARD, AnswerCheck.grade("mitigated", ans, hintUsed = true, elapsedMs = 1000).rating)
        assertEquals(Rating.HARD, AnswerCheck.grade("mitigatd", ans, hintUsed = false, elapsedMs = 1000).rating)
        assertEquals(Rating.AGAIN, AnswerCheck.grade("reduced", ans, hintUsed = false, elapsedMs = 1000).rating)
        assertEquals(Rating.AGAIN, AnswerCheck.grade("reduced", ans, hintUsed = true, elapsedMs = 99999).rating)
    }

    @Test fun phraseThresholdIgnoresSpaces() {
        assertEquals(2500L + 150L * 11, AnswerCheck.easyThresholdMs("in the wake of"))
    }

    @Test fun osaDistance() {
        assertEquals(0, AnswerCheck.osaDistance("abc", "abc"))
        assertEquals(1, AnswerCheck.osaDistance("abc", "acb"))
        assertEquals(3, AnswerCheck.osaDistance("kitten", "sitting"))
        assertEquals(2, AnswerCheck.osaDistance("kitten", "sitting", limit = 1))
    }
}
