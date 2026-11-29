package io.github.manig235.gloss.review

import io.github.manig235.gloss.data.Rating
import java.text.Normalizer
import java.util.Locale
import kotlin.math.min

/**
 * 복습 퀴즈 채점(순수 함수). 정답 = 기사 문장에 나온 형태 그대로.
 *  - 비교 전 정규화: 앞뒤 공백, 대소문자, 둥근 따옴표(’ “), 여러 종류의 하이픈/대시, 연속 공백.
 *  - 완전히 같으면 정답, 4글자 이상 답에서 편집 거리 1(인접 글자 바꿈 포함, Damerau)이면 오타 정답.
 *  - 평가: 오답 AGAIN / 힌트·오타 HARD / 정답 GOOD / 빨리 맞힌 정답 EASY.
 */
object AnswerCheck {

    enum class Outcome { CORRECT, TYPO, WRONG }

    data class Verdict(val outcome: Outcome, val rating: Rating) {
        val isCorrect get() = outcome != Outcome.WRONG
    }

    /** 오타를 봐주는 최소 정답 길이(정규화 후 글자 수). 짧은 단어는 한 글자 차이로 다른 단어가 되기 쉽다. */
    const val TYPO_MIN_LENGTH = 4

    /** "빠른 정답" 기준: 기본 2.5초 + 글자당 150ms. */
    fun easyThresholdMs(answer: String): Long = 2_500L + 150L * normalize(answer).count { !it.isWhitespace() }

    fun grade(typed: String, answer: String, hintUsed: Boolean, elapsedMs: Long): Verdict {
        val outcome = compare(typed, answer)
        val rating = when {
            outcome == Outcome.WRONG -> Rating.AGAIN
            hintUsed || outcome == Outcome.TYPO -> Rating.HARD
            elapsedMs < easyThresholdMs(answer) -> Rating.EASY
            else -> Rating.GOOD
        }
        return Verdict(outcome, rating)
    }

    fun compare(typed: String, answer: String): Outcome {
        val t = normalize(typed)
        val a = normalize(answer)
        if (t.isEmpty()) return Outcome.WRONG
        if (t == a) return Outcome.CORRECT
        if (a.length >= TYPO_MIN_LENGTH && osaDistance(t, a, limit = 1) <= 1) return Outcome.TYPO
        return Outcome.WRONG
    }

    fun normalize(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFC)
        val sb = StringBuilder(n.length)
        for (ch in n) {
            sb.append(
                when (ch) {
                    '‘', '’', '‛', '′', 'ʼ', '`', '´' -> '\''
                    '“', '”', '‟', '″' -> '"'
                    '‐', '‑', '‒', '–', '—', '―', '−', '﹣', '－' -> '-'
                    ' ', ' ', ' ', ' ', ' ' -> ' '
                    else -> ch
                }
            )
        }
        return sb.toString().trim().replace(WS, " ").lowercase(Locale.ROOT)
    }

    /**
     * Optimal String Alignment 거리(Damerau-Levenshtein의 제한형: 인접 전치 1회 = 1).
     * [limit]을 넘는 게 확실하면 limit+1을 바로 돌려준다.
     */
    fun osaDistance(a: String, b: String, limit: Int = Int.MAX_VALUE): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        val n = a.length
        val m = b.length
        var prev2 = IntArray(m + 1)
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, prev2[j - 2] + 1)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit) return limit + 1
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return prev[m]
    }

    private val WS = Regex("\\s+")
}
