package io.github.manig235.gloss.data

/** 단어장 카드와 복습 기록. 쓰기 후 [GlossDatabase.bumpCards]. */
class VocabStore(private val db: GlossDatabase) {

    /**
     * 단어를 누르면 호출한다. 같은 lemma 카드가 없으면 새로 만들고 id를 돌려준다.
     * 이미 있으면 아무것도 바꾸지 않고 기존 id와 함께 created=false를 돌려준다
     * (다시 만난 단어 처리는 review 쪽 스케줄러가 [Rating.AGAIN] 기록으로 한다).
     */
    fun addFromTap(card: Card): Pair<Long, Boolean> {
        byLemma(card.info.lemma)?.let { return it.id to false }
        val id = db.insert("cards", values(card))
        db.bumpCards()
        return id to true
    }

    fun get(id: Long): Card? = query("SELECT * FROM cards WHERE id=?", id.toString()).firstOrNull()
    fun byLemma(lemma: String): Card? = query("SELECT * FROM cards WHERE lemma=?", lemma).firstOrNull()
    fun all(): List<Card> = query("SELECT * FROM cards ORDER BY created_at DESC")
    fun count(): Int = db.count("SELECT COUNT(*) FROM cards")

    /** 새 기사에서 밑줄로 표시할 lemma 집합. */
    fun lemmas(): Set<String> =
        db.query("SELECT lemma FROM cards") { it.str(0)!! }.toSet()

    fun due(now: Long = System.currentTimeMillis(), limit: Int = 200): List<Card> =
        query("SELECT * FROM cards WHERE due<=? ORDER BY due LIMIT ?", now, limit)

    fun dueCount(now: Long = System.currentTimeMillis()): Int =
        db.count("SELECT COUNT(*) FROM cards WHERE due<=?", now)

    /** FSRS 결과 반영 + 기록 추가를 한 트랜잭션으로. */
    fun applyReview(updated: Card, log: ReviewLog) {
        try {
            db.transaction {
                db.update("cards", values(updated), "id=?", updated.id)
                db.insert("review_logs", mapOf(
                    "card_id" to log.cardId, "reviewed_at" to log.reviewedAt, "rating" to log.rating.code,
                    "typed" to log.typed, "elapsed_ms" to log.elapsedMs,
                    "hint_used" to (if (log.hintUsed) 1 else 0), "typo" to (if (log.typo) 1 else 0), "kind" to log.kind,
                ))
            }
        } finally {
            db.bumpCards()
        }
    }

    /** 카드의 발음·유의어·반의어·예문을 채운다(뜻·형태·복습 상태는 그대로). */
    fun updateDetails(lemma: String, info: WordInfo) {
        val n = db.update("cards", mapOf(
            "ipa" to info.ipa,
            "synonyms" to org.json.JSONArray(info.synonyms).toString(),
            "antonyms" to org.json.JSONArray(info.antonyms).toString(),
            "example_en" to info.exampleEn,
            "example_ko" to info.exampleKo,
        ), "lemma=?", lemma)
        if (n > 0) db.bumpCards()
    }

    /** 카드 전체를 바꾼다(단어장 파일 가져오기에서 더 새 복습 상태로 덮을 때). */
    fun replace(card: Card) {
        db.update("cards", values(card), "id=?", card.id)
        db.bumpCards()
    }

    /** 단어장 정리: 조건에 맞는 lemma의 카드를 지운다(기능어 정리 등). 지운 수. */
    fun deleteWhereLemma(predicate: (String) -> Boolean): Int {
        val doomed = lemmas().filter(predicate)
        doomed.forEach { db.delete("cards", "lemma=?", it) }
        if (doomed.isNotEmpty()) db.bumpCards()
        return doomed.size
    }

    /** 단어 팝업의 "아는 단어": 카드를 지운다. */
    fun delete(id: Long) {
        db.delete("cards", "id=?", id)
        db.bumpCards()
    }

    fun deleteByLemma(lemma: String) {
        db.delete("cards", "lemma=?", lemma)
        db.bumpCards()
    }

    private fun query(sql: String, vararg args: Any?): List<Card> = db.query(sql, *args, map = ::read)

    private fun values(c: Card): Map<String, Any?> = LinkedHashMap<String, Any?>().apply {
        GlossDatabase.putWord(this, c.info)
        put("sentence", c.sentence); put("answer_start", c.answerStart); put("answer_end", c.answerEnd)
        put("article_id", c.articleId); put("article_title", c.articleTitle); put("article_url", c.articleUrl)
        put("created_at", c.createdAt); put("due", c.due); put("stability", c.stability); put("difficulty", c.difficulty)
        put("reps", c.reps); put("lapses", c.lapses); put("state", c.state.code); put("last_review", c.lastReview)
        val src = c.source
        put("source_kind", if (src == null) 0 else 1)
        put("source_book", src?.book); put("source_chapter", src?.chapter); put("source_paragraph", src?.paragraph)
        put("source_verse", src?.verse); put("source_label", src?.label)
    }

    private fun read(c: SqlRow) = Card(
        id = c.long("id"), info = GlossDatabase.readWord(c), sentence = c.str("sentence")!!,
        answerStart = c.int("answer_start"), answerEnd = c.int("answer_end"),
        articleId = c.longOrNull("article_id"), articleTitle = c.str("article_title"), articleUrl = c.str("article_url"),
        createdAt = c.long("created_at"), due = c.long("due"), stability = c.dbl("stability"), difficulty = c.dbl("difficulty"),
        reps = c.int("reps"), lapses = c.int("lapses"), state = CardState.of(c.int("state")), lastReview = c.longOrNull("last_review"),
        source = if (c.int("source_kind") == 1 && c.str("source_book") != null) CardSource(
            book = c.str("source_book")!!,
            chapter = c.longOrNull("source_chapter")?.toInt() ?: 0,
            paragraph = c.longOrNull("source_paragraph")?.toInt() ?: 0,
            label = c.str("source_label") ?: c.str("article_title").orEmpty(),
            verse = c.longOrNull("source_verse")?.toInt(),
        ) else null,
    )
}
