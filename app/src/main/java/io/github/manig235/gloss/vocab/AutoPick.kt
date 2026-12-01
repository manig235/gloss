package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.WordInfo

/**
 * 어려운 단어 자동 추가 규칙(순수 함수, 단위 테스트 대상). 읽기 화면(reader/ReaderSession)이 읽은 문단의
 * 미리 분석 단어 중에서 골라 단어장에 넣는다.
 *
 * - 단위: 기사 하나 / 책의 장 하나. 단위마다 3문단에 1개꼴, 많아야 [MAX_PER_UNIT]개([cap]).
 * - 읽은 만큼만: 화면에 [dwellMs] 넘게 머문 문단만 "읽음"이고, 읽은 문단 수에 비례해 고를 수 있는 수가 늘어난다([allowed]).
 *   나눠 읽으면 화면마다 더해진다(단위 상한은 넘지 않는다).
 * - 어려운 것부터: 난이도(AI가 매긴 CEFR, 없으면 빈도 순위로 추정) → 더 드문 단어 → 나중에 읽은 문단(같으면 고른 단어가
 *   글 앞쪽에 몰리지 않고 읽어 나간 자리에서 나온다). B2([MIN_LEVEL]) 아래는 넣지 않는다.
 * - 빼는 것: 기능어, 이미 단어장에 있는 단어, "아는 단어", 이 단위에서 이미 고른 단어(나중에 뺀 것 포함).
 */
object AutoPick {
    const val MAX_PER_UNIT = 10
    const val PARAGRAPHS_PER_WORD = 3
    /** 이 난이도(B2) 아래는 넣지 않는다. */
    const val MIN_LEVEL = 4
    /** 스크롤이 멈춘 뒤 문단이 이만큼 화면에 있어야 "읽음"(테스트는 줄인다). */
    @Volatile var dwellMs: Long = 4_000L

    /** 후보: 화면 문단 [ord]의 [start, end) 범위에 붙은 해설. */
    data class Candidate(val ord: Int, val start: Int, val end: Int, val info: WordInfo)

    /** 문단 [unitSize]개짜리 단위에서 넣을 수 있는 최대 수. */
    fun cap(unitSize: Int): Int =
        if (unitSize <= 0) 0 else minOf(MAX_PER_UNIT, (unitSize + PARAGRAPHS_PER_WORD - 1) / PARAGRAPHS_PER_WORD)

    /** 한 화면에서 [read]개 문단을 읽었을 때 그 화면이 넣을 수 있는 수(올림 — 첫 문단부터 하나는 고를 수 있다). */
    fun allowed(unitSize: Int, read: Int): Int {
        if (unitSize <= 0 || read <= 0) return 0
        val c = cap(unitSize)
        return minOf(c, ((c.toLong() * minOf(read, unitSize) + unitSize - 1) / unitSize).toInt())
    }

    /** CEFR → 1(A1)…6(C2). 모르는 값이면 null. */
    fun levelOf(level: String?): Int? = when (level?.trim()?.uppercase()) {
        "A1" -> 1; "A2" -> 2; "B1" -> 3; "B2" -> 4; "C1" -> 5; "C2" -> 6
        else -> null
    }

    /**
     * 난이도(1…6). AI 등급이 없으면(옛 분석·즉석 조회) 추정한다: 숙어 C1, 빈도 목록 밖 C1,
     * 흔한 단어 상위 [skipTopN] 밖 B2, 그 안 B1.
     */
    fun difficulty(info: WordInfo, rank: Int?, skipTopN: Int): Int =
        levelOf(info.level) ?: when {
            info.isPhrase -> 5
            rank == null -> 5
            rank > skipTopN -> 4
            else -> 3
        }

    /**
     * 후보 중 [budget]개를 어려운 순으로 고른다(같으면 더 드문 단어, 그다음 나중 문단). 같은 기본형은 글에서 처음 나온 것 하나만.
     * @param exclude 넣지 않을 기본형(소문자): 단어장·아는 단어·이 단위에서 이미 고른 것
     * @param rank 단어 빈도 순위(1 = 가장 흔함, 목록 밖이면 null). 숙어에는 부르지 않는다.
     */
    fun choose(
        candidates: List<Candidate>,
        budget: Int,
        exclude: Set<String>,
        skipTopN: Int,
        rank: (String) -> Int?,
        isStopword: (String) -> Boolean,
    ): List<Candidate> {
        if (budget <= 0) return emptyList()
        val seen = HashSet<String>()
        val scored = ArrayList<Scored>()
        for (c in candidates.sortedWith(compareBy<Candidate>({ it.ord }, { it.start }))) {
            val lemma = c.info.lemma.trim()
            val key = lemma.lowercase()
            if (lemma.isEmpty() || key in exclude || !seen.add(key)) continue
            if (!c.info.isPhrase && (isStopword(lemma) || isStopword(c.info.surface))) continue
            val r = if (c.info.isPhrase) null else rank(lemma)
            val d = difficulty(c.info, r, skipTopN)
            if (d < MIN_LEVEL) continue
            scored += Scored(c, d, r ?: Int.MAX_VALUE)
        }
        return scored
            .sortedWith(compareByDescending<Scored> { it.difficulty }.thenByDescending { it.rarity }.thenByDescending { it.c.ord }.thenBy { it.c.start })
            .take(budget)
            .map { it.c }
    }

    private class Scored(val c: Candidate, val difficulty: Int, val rarity: Int)
}
