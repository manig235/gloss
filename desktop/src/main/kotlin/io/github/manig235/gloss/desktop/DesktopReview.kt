package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.Rating
import io.github.manig235.gloss.data.ReviewLog
import io.github.manig235.gloss.review.AnswerCheck
import io.github.manig235.gloss.review.DueFormat
import io.github.manig235.gloss.review.Fsrs
import io.github.manig235.gloss.review.ReviewRepo
import io.github.manig235.gloss.review.WordSlots
import io.github.manig235.gloss.vocab.formLabel
import org.json.JSONArray
import org.json.JSONObject

/**
 * 복습 한 판(안드로이드 review/ReviewSession과 같은 규칙, Compose 상태 대신 JSON으로 UI에 보낸다).
 *
 * - 큐: 지금 복습할 카드([ReviewRepo.dueCards] — 새 카드는 하루 상한까지). 답한 뒤 FSRS의 다음 복습이 [LEARN_AHEAD_MS] 안이면 이번 판 끝에 다시 넣는다.
 * - "알아요"([known]): 카드를 단어장에서 빼고 다시 자동으로 넣지 않는다. 바로 앞의 것만 되돌릴 수 있다([undoKnown]).
 * - 채점은 [AnswerCheck](정답 = 문장에 나온 형태, 대소문자 무시, 4글자 이상 한 글자 오타는 HARD), 힌트 = 첫 글자 → HARD,
 *   빨리 맞히면 EASY. 걸린 시간은 문제를 낸 뒤 제출까지(이 프로세스 시계).
 * - 입력칸 나누기·자동 넘김은 UI가 [WordSlots]와 같은 규칙(desktop/ui/src/wordSlots.ts)으로 한다. 여기에는 칸별 정답 단어(targets)만 보낸다.
 * 모든 함수는 IO 스레드에서 부른다(Controller가 직렬로).
 */
class DesktopReview(private val clock: () -> Long = System::currentTimeMillis, private val ticks: () -> Long = { System.nanoTime() / 1_000_000 }) {

    private data class Attempt(val card: Card, val typed: String, val verdict: AnswerCheck.Verdict, val hintUsed: Boolean, val updated: Card, val firstTry: Boolean)

    private var phase = "idle"
    private var current: Card? = null
    private var hintUsed = false
    private var askedAt = 0L
    private var total = 0
    private var done = 0
    private val queue = ArrayDeque<Card>()
    private val attempts = mutableListOf<Attempt>()
    private val seen = mutableSetOf<Long>()
    private var last: Attempt? = null
    private var empty: JSONObject? = null
    private var known = 0
    /** 마지막으로 "알아요"로 뺀 카드(되돌리기용). */
    private var lastKnown: Card? = null

    @Synchronized
    fun start(): JSONObject {
        val now = clock()
        val cards = ReviewRepo.dueCards(now)
        queue.clear(); attempts.clear(); seen.clear(); last = null; known = 0; lastKnown = null
        if (cards.isEmpty()) {
            val next = ReviewRepo.nextReview(now)
            empty = JSONObject().put("hasCards", Graph.vocab.count() > 0).put("nextDue", next.at ?: JSONObject.NULL)
                .put("nextDueText", next.at?.let { DueFormat.relative(it, now) } ?: JSONObject.NULL).put("nextDueCount", next.count)
                .put("newWaiting", next.newWaiting)
            phase = "empty"
            current = null
            return state()
        }
        queue.addAll(cards)
        total = cards.size
        done = 0
        advance()
        return state()
    }

    /** 힌트: 첫 글자 공개(UI가 빈 첫 칸에 채운다). 맞혀도 HARD. */
    @Synchronized
    fun hint(): JSONObject {
        if (phase == "asking") hintUsed = true
        return state()
    }

    /** 채점 → FSRS → 저장. [giveUp]이면 입력과 상관없이 오답. */
    @Synchronized
    fun submit(typed: String, giveUp: Boolean): JSONObject {
        val card = current ?: return state()
        if (phase != "asking") return state()
        if (!giveUp && typed.isBlank()) return state()
        val now = clock()
        val elapsed = ticks() - askedAt
        val input = if (giveUp) "" else typed
        val verdict = if (giveUp) AnswerCheck.Verdict(AnswerCheck.Outcome.WRONG, Rating.AGAIN)
        else AnswerCheck.grade(input, card.answer, hintUsed, elapsed)
        val updated = Fsrs.default.review(card, verdict.rating, now, Fsrs.seededRandom(card))
        Graph.vocab.applyReview(updated, ReviewLog(
            cardId = card.id, reviewedAt = now, rating = verdict.rating, typed = input, elapsedMs = elapsed,
            hintUsed = hintUsed, typo = verdict.outcome == AnswerCheck.Outcome.TYPO, kind = ReviewRepo.KIND_QUIZ,
        ))
        val attempt = Attempt(card, input, verdict, hintUsed, updated, firstTry = seen.add(card.id))
        attempts += attempt
        last = attempt
        if (updated.due <= now + LEARN_AHEAD_MS) queue.addLast(updated) else done++
        phase = "feedback"
        return state()
    }

    /** 피드백 → 다음 문제 또는 요약. */
    @Synchronized
    fun next(): JSONObject {
        if (phase != "feedback") return state()
        proceed()
        return state()
    }

    /** "알아요": 낸 문제의 카드를 단어장에서 빼고(다시 자동으로 넣지 않음) 다음 문제로. */
    @Synchronized
    fun known(): JSONObject {
        val card = current ?: return state()
        if (phase != "asking") return state()
        Graph.vocab.markKnown(card.info.lemma)
        queue.removeAll { it.id == card.id }
        known++
        done++
        lastKnown = card
        proceed()
        return state().put("knownLemma", card.answer)
    }

    /** 바로 앞의 "알아요" 되돌리기: 카드를 그 복습 상태 그대로 다시 넣는다(이번 판에는 다시 내지 않는다). */
    @Synchronized
    fun undoKnown(): JSONObject {
        val card = lastKnown ?: return state()
        lastKnown = null
        known = (known - 1).coerceAtLeast(0)
        Graph.vocab.addFromTap(card.copy(id = 0))
        return state()
    }

    private fun proceed() {
        if (queue.isEmpty()) { current = null; phase = "summary" } else advance()
    }

    private fun advance() {
        current = queue.removeFirst()
        hintUsed = false
        askedAt = ticks()
        phase = "asking"
    }

    @Synchronized
    fun state(): JSONObject {
        val out = JSONObject().put("phase", phase).put("total", total).put("done", done).put("hintUsed", hintUsed)
        when (phase) {
            "empty" -> out.put("empty", empty)
            "asking" -> out.put("card", question(current!!))
            "feedback" -> {
                val a = last!!
                out.put("card", question(a.card)).put("result", JSONObject()
                    .put("typed", a.typed).put("answer", a.card.answer).put("outcome", a.verdict.outcome.name)
                    .put("rating", a.verdict.rating.name).put("correct", a.verdict.isCorrect)
                    .put("nextDueText", DueFormat.relative(a.updated.due, clock())))
            }
            "summary" -> {
                val nextDue = ReviewRepo.nextReview(clock()).at
                out.put("summary", JSONObject()
                    .put("reviewed", seen.size)
                    .put("known", known)
                    .put("firstTryCorrect", attempts.count { it.firstTry && it.verdict.isCorrect })
                    .put("nextDueText", nextDue?.let { DueFormat.relative(it, clock()) } ?: JSONObject.NULL)
                    .put("attempts", JSONArray(attempts.map {
                        JSONObject().put("answer", it.card.answer).put("meaning", it.card.info.meaningKo).put("typed", it.typed)
                            .put("outcome", it.verdict.outcome.name).put("rating", it.verdict.rating.name)
                    })))
            }
        }
        return out
    }

    /** 문제: 문장(빈칸 위치), 문맥 뜻·품사·형태 이름, 칸별 정답 단어(자동 넘김 판정용, 화면에는 글자 수만 보인다). */
    private fun question(c: Card): JSONObject {
        val targets = WordSlots.split(c.answer)
        return JSONObject().put("id", c.id).put("before", c.sentence.substring(0, c.answerStart)).put("after", c.sentence.substring(c.answerEnd))
            .put("meaning", c.info.meaningKo).put("pos", c.info.pos ?: JSONObject.NULL).put("form", c.formLabel() ?: JSONObject.NULL)
            .put("source", c.sourceLabel ?: JSONObject.NULL)
            .put("targets", JSONArray(targets)).put("lengths", JSONArray(targets.map { it.length }))
            .put("first", c.answer.first().toString())
    }

    companion object {
        /** 안드로이드 ReviewSession.LEARN_AHEAD_MS와 같은 20분(Anki 기본 "미리 학습" 한도). */
        const val LEARN_AHEAD_MS = 20 * 60_000L
    }
}
