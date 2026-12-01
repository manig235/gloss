package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.WordInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoPickTest {

    private fun info(lemma: String, level: String? = null, phrase: Boolean = false) =
        WordInfo(surface = lemma, lemma = lemma, isPhrase = phrase, meaningKo = "뜻", level = level)

    private fun cand(ord: Int, start: Int, lemma: String, level: String? = null, phrase: Boolean = false) =
        AutoPick.Candidate(ord, start, start + lemma.length, info(lemma, level, phrase))

    private val ranks = mapOf("threshold" to 4835, "vulnerable" to 3938, "deploy" to 2321, "own" to 189)

    private fun choose(c: List<AutoPick.Candidate>, budget: Int, exclude: Set<String> = emptySet(), stop: Set<String> = emptySet()) =
        AutoPick.choose(c, budget, exclude, 2000, ranks::get) { it in stop }.map { it.info.lemma }

    @Test fun capIsOneWordPerThreeParagraphsAtMostTen() {
        assertEquals(0, AutoPick.cap(0))
        assertEquals(1, AutoPick.cap(1))
        assertEquals(2, AutoPick.cap(6))
        assertEquals(10, AutoPick.cap(30))
        assertEquals(10, AutoPick.cap(300))
    }

    @Test fun allowedGrowsWithParagraphsRead() {
        // 30문단 기사: 상한 10, 첫 문단부터 1개
        assertEquals(0, AutoPick.allowed(30, 0))
        assertEquals(1, AutoPick.allowed(30, 1))
        assertEquals(1, AutoPick.allowed(30, 3))
        assertEquals(2, AutoPick.allowed(30, 4))
        assertEquals(5, AutoPick.allowed(30, 15))
        assertEquals(10, AutoPick.allowed(30, 30))
        // 긴 장(120문단)은 끝까지 읽어야 10개(앞부분에서 다 쓰지 않는다)
        assertEquals(1, AutoPick.allowed(120, 12))
        assertEquals(5, AutoPick.allowed(120, 60))
        assertEquals(10, AutoPick.allowed(120, 120))
        // 짧은 글은 상한도 작다
        assertEquals(2, AutoPick.allowed(6, 6))
        assertEquals(2, AutoPick.allowed(6, 99))
    }

    @Test fun hardestFirstThenRarerThenLaterParagraph() {
        val c = listOf(
            cand(0, 0, "threshold", "B2"),
            cand(0, 20, "mitigate", "C1"),
            cand(1, 0, "mooring", "C2"),
            cand(1, 30, "collateral damage", "C1", phrase = true),
            cand(2, 0, "premature", "C1"),
        )
        // C2 먼저, C1끼리는 나중에 읽은 문단부터(고른 단어가 글 앞쪽에 몰리지 않게).
        assertEquals(listOf("mooring", "premature", "collateral damage"), choose(c, 3))
        // 같은 등급이면 더 드문 단어 먼저(빈도 순위가 클수록 드묾)
        assertEquals(listOf("threshold", "vulnerable"), choose(listOf(cand(0, 0, "vulnerable", "B2"), cand(1, 0, "threshold", "B2")), 2))
    }

    @Test fun skipsEasyKnownDuplicateAndFunctionWords() {
        val c = listOf(
            cand(0, 0, "own"),               // 흔한 단어(B1로 추정)
            cand(0, 5, "gamble", "B1"),       // B2 아래
            cand(0, 12, "dormant", "C1"),
            cand(1, 0, "dormant", "C1"),      // 같은 단어 두 번째
            cand(1, 9, "the", "C2"),          // 기능어
            cand(1, 14, "erode", "C1"),       // 아는 단어·이미 단어장
        )
        val picked = AutoPick.choose(c, 10, setOf("erode"), 2000, ranks::get) { it == "the" }
        assertEquals(listOf("dormant"), picked.map { it.info.lemma })
        assertEquals(0 to 12, picked[0].ord to picked[0].start) // 처음 나온 자리
        assertEquals(emptyList<String>(), choose(c, 0))
    }

    @Test fun difficultyWithoutLevelComesFromFrequency() {
        assertEquals(5, AutoPick.difficulty(info("mooring"), null, 2000))       // 빈도 목록 밖
        assertEquals(4, AutoPick.difficulty(info("threshold"), 4835, 2000))     // 흔한 2000개 밖
        assertEquals(3, AutoPick.difficulty(info("own"), 189, 2000))            // 흔한 단어
        assertEquals(5, AutoPick.difficulty(info("rule out", phrase = true), null, 2000))
        assertEquals(6, AutoPick.difficulty(info("own", level = "C2"), 189, 2000)) // AI 등급이 먼저
        assertEquals(null, AutoPick.levelOf("Z1"))
    }
}
