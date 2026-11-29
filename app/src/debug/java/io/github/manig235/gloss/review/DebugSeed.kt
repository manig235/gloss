package io.github.manig235.gloss.review

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardState
import io.github.manig235.gloss.data.WordInfo

/**
 * 디버그 빌드 전용: 화면 확인용 예시 카드. 문장은 직접 지은 것(실제 기사 인용 아님), URL은 example.com.
 * 일부는 지금 복습할 때, 일부는 며칠 뒤로 둔다.
 */
object DebugSeed {
    private const val MIN = 60_000L
    private const val DAY = 86_400_000L

    private data class S(
        val sentence: String, val answer: String, val lemma: String, val meaning: String, val pos: String,
        val ipa: String?, val syn: List<String>, val ant: List<String>, val exEn: String?, val exKo: String?,
        val title: String, val slug: String, val phrase: Boolean = false,
    )

    private val samples = listOf(
        S("The city council voted on Tuesday to mitigate flood risks by restoring wetlands along the river.",
            "mitigate", "mitigate", "완화하다, 줄이다", "v.", "/ˈmɪtɪɡeɪt/", listOf("alleviate", "reduce"), listOf("aggravate"),
            "Planting trees can mitigate the effects of summer heat.", "나무를 심으면 여름 더위의 영향을 줄일 수 있다.",
            "Riverside Town Bets on Wetlands to Tame Floods", "wetlands-floods"),
        S("Investors grew wary after the startup missed its third quarterly target in a row.",
            "wary", "wary", "경계하는, 조심하는", "adj.", "/ˈweəri/", listOf("cautious", "guarded"), listOf("trusting"),
            "Be wary of offers that sound too good to be true.", "너무 좋아 보이는 제안은 경계하라.",
            "Startup's Missed Targets Rattle Early Backers", "startup-targets"),
        S("Rising rents have exacerbated the housing shortage in many coastal towns this year.",
            "exacerbated", "exacerbate", "악화시키다", "v.", "/ɪɡˈzæsərbeɪt/", listOf("worsen", "aggravate"), listOf("ease"),
            "Stress can exacerbate the symptoms.", "스트레스는 증상을 악화시킬 수 있다.",
            "Coastal Towns Struggle as Rents Climb", "coastal-rents"),
        S("The two unions reached a tentative agreement late on Sunday, pending a vote by members.",
            "tentative", "tentative", "잠정적인", "adj.", "/ˈtentətɪv/", listOf("provisional", "preliminary"), listOf("final", "definite"),
            "We made tentative plans to meet next week.", "우리는 다음 주에 만나기로 잠정적으로 계획했다.",
            "Unions Reach Late-Night Deal, Vote Expected", "unions-deal"),
        S("Ticket prices soared in the wake of the band's surprise reunion announcement.",
            "in the wake of", "in the wake of", "~의 여파로, ~에 뒤이어", "phrase", null, listOf("following", "after"), emptyList(),
            "New rules were introduced in the wake of the accident.", "그 사고 이후 새 규정이 도입되었다.",
            "Reunion Tour Sends Ticket Prices Soaring", "reunion-tickets", phrase = true),
        S("Researchers remain skeptical that the treatment will work outside the laboratory.",
            "skeptical", "skeptical", "회의적인", "adj.", "/ˈskeptɪkl/", listOf("doubtful", "dubious"), listOf("convinced"),
            null, null,
            "Lab Breakthrough Meets Cautious Response", "lab-breakthrough"),
        S("Officials insisted the delay was a temporary setback rather than a sign of deeper trouble.",
            "setback", "setback", "차질, 좌절", "n.", "/ˈsetbæk/", listOf("hitch", "reversal"), listOf("advance"),
            "The injury was a major setback for the team.", "그 부상은 팀에 큰 차질이었다.",
            "Rail Project Delayed Again, Officials Say", "rail-delay"),
        S("The mayor's speech was deliberately vague about how the new stadium would be funded.",
            "vague", "vague", "모호한, 막연한", "adj.", "/veɪɡ/", listOf("unclear", "hazy"), listOf("precise", "clear"),
            "He gave only a vague answer.", "그는 모호한 대답만 했다.",
            "Stadium Plan Leaves Funding Questions Open", "stadium-funding"),
    )

    /** 예시 카드를 넣는다(이미 있는 lemma는 건너뜀). 앞의 5개는 지금 복습, 나머지는 미래. 넣은 수를 돌려준다. */
    fun seed(now: Long = System.currentTimeMillis()): Int {
        var inserted = 0
        samples.forEachIndexed { i, s ->
            val start = s.sentence.indexOf(s.answer)
            require(start >= 0) { "정답이 문장에 없음: ${s.answer}" }
            val created = now - (samples.size - i) * 3 * 3600_000L
            val base = Card(
                info = WordInfo(s.answer, s.lemma, s.phrase, s.meaning, s.pos, s.ipa, s.syn, s.ant, s.exEn, s.exKo),
                sentence = s.sentence, answerStart = start, answerEnd = start + s.answer.length,
                articleId = null, articleTitle = s.title, articleUrl = "https://example.com/news/${s.slug}",
                createdAt = created, due = created,
            )
            val card = when (i) {
                0, 1, 2 -> base // 새 카드, 지금 복습
                3 -> base.copy(state = CardState.REVIEW, stability = 2.3, difficulty = 5.0, reps = 2, lastReview = now - 4 * DAY, due = now - 2 * DAY)
                4 -> base.copy(state = CardState.REVIEW, stability = 8.3, difficulty = 3.0, reps = 3, lapses = 1, lastReview = now - 9 * DAY, due = now - 2 * MIN)
                5 -> base.copy(state = CardState.REVIEW, stability = 4.0, difficulty = 4.0, reps = 2, lastReview = now - DAY, due = now + 3 * DAY)
                6 -> base.copy(state = CardState.REVIEW, stability = 12.0, difficulty = 3.5, reps = 4, lastReview = now - 2 * DAY, due = now + 10 * DAY)
                else -> base.copy(state = CardState.LEARNING, stability = 2.3, difficulty = 2.1, reps = 1, lastReview = now - 5 * MIN, due = now + 5 * MIN)
            }
            if (Graph.vocab.addFromTap(card).second) inserted++
        }
        return inserted
    }

    /** 모든 카드를 지금 복습할 때로 당긴다. */
    fun makeAllDue(now: Long = System.currentTimeMillis()) {
        Graph.db.writableDatabase.execSQL("UPDATE cards SET due=?", arrayOf(now - 1000))
        Graph.db.bumpCards()
    }

    fun clear() {
        Graph.db.writableDatabase.delete("cards", null, null)
        Graph.db.bumpCards()
    }
}
