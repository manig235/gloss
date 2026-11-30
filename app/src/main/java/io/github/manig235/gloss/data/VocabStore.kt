package io.github.manig235.gloss.data

import android.content.ContentValues
import android.database.Cursor

/** 단어장 카드와 복습 기록. 쓰기 후 [GlossDb.bumpCards]. */
class VocabStore(private val db: GlossDb) {

    /**
     * 단어를 누르면 호출한다. 같은 lemma 카드가 없으면 새로 만들고 id를 돌려준다.
     * 이미 있으면 아무것도 바꾸지 않고 기존 id와 함께 created=false를 돌려준다
     * (다시 만난 단어 처리는 review 쪽 스케줄러가 [Rating.AGAIN] 기록으로 한다).
     */
    fun addFromTap(card: Card): Pair<Long, Boolean> {
        byLemma(card.info.lemma)?.let { return it.id to false }
        val id = db.writableDatabase.insertOrThrow("cards", null, values(card))
        db.bumpCards()
        return id to true
    }

    fun get(id: Long): Card? = query("SELECT * FROM cards WHERE id=?", id.toString()).firstOrNull()
    fun byLemma(lemma: String): Card? = query("SELECT * FROM cards WHERE lemma=?", lemma).firstOrNull()
    fun all(): List<Card> = query("SELECT * FROM cards ORDER BY created_at DESC")
    fun count(): Int = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM cards", null).use { it.moveToFirst(); it.getInt(0) }

    /** 새 기사에서 밑줄로 표시할 lemma 집합. */
    fun lemmas(): Set<String> =
        db.readableDatabase.rawQuery("SELECT lemma FROM cards", null).mapAll { it.getString(0) }.toSet()

    fun due(now: Long = System.currentTimeMillis(), limit: Int = 200): List<Card> =
        query("SELECT * FROM cards WHERE due<=? ORDER BY due LIMIT ?", now.toString(), limit.toString())

    fun dueCount(now: Long = System.currentTimeMillis()): Int =
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM cards WHERE due<=?", arrayOf(now.toString())).use { it.moveToFirst(); it.getInt(0) }

    /** FSRS 결과 반영 + 기록 추가를 한 트랜잭션으로. */
    fun applyReview(updated: Card, log: ReviewLog) {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            w.update("cards", values(updated), "id=?", arrayOf(updated.id.toString()))
            w.insertOrThrow("review_logs", null, ContentValues().apply {
                put("card_id", log.cardId); put("reviewed_at", log.reviewedAt); put("rating", log.rating.code)
                put("typed", log.typed); put("elapsed_ms", log.elapsedMs)
                put("hint_used", if (log.hintUsed) 1 else 0); put("typo", if (log.typo) 1 else 0); put("kind", log.kind)
            })
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
            db.bumpCards()
        }
    }

    /** 카드의 발음·유의어·반의어·예문을 채운다(뜻·형태·복습 상태는 그대로). */
    fun updateDetails(lemma: String, info: WordInfo) {
        val n = db.writableDatabase.update("cards", ContentValues().apply {
            put("ipa", info.ipa)
            put("synonyms", org.json.JSONArray(info.synonyms).toString())
            put("antonyms", org.json.JSONArray(info.antonyms).toString())
            put("example_en", info.exampleEn)
            put("example_ko", info.exampleKo)
        }, "lemma=?", arrayOf(lemma))
        if (n > 0) db.bumpCards()
    }

    /** 단어장 정리: 조건에 맞는 lemma의 카드를 지운다(기능어 정리 등). 지운 수. */
    fun deleteWhereLemma(predicate: (String) -> Boolean): Int {
        val doomed = lemmas().filter(predicate)
        doomed.forEach { db.writableDatabase.delete("cards", "lemma=?", arrayOf(it)) }
        if (doomed.isNotEmpty()) db.bumpCards()
        return doomed.size
    }

    /** 단어 팝업의 "아는 단어": 카드를 지운다. */
    fun delete(id: Long) {
        db.writableDatabase.delete("cards", "id=?", arrayOf(id.toString()))
        db.bumpCards()
    }

    fun deleteByLemma(lemma: String) {
        db.writableDatabase.delete("cards", "lemma=?", arrayOf(lemma))
        db.bumpCards()
    }

    private fun query(sql: String, vararg args: String): List<Card> =
        db.readableDatabase.rawQuery(sql, args).mapAll(::read)

    private fun values(c: Card) = ContentValues().apply {
        GlossDb.putWord(this, c.info)
        put("sentence", c.sentence); put("answer_start", c.answerStart); put("answer_end", c.answerEnd)
        put("article_id", c.articleId); put("article_title", c.articleTitle); put("article_url", c.articleUrl)
        put("created_at", c.createdAt); put("due", c.due); put("stability", c.stability); put("difficulty", c.difficulty)
        put("reps", c.reps); put("lapses", c.lapses); put("state", c.state.code); put("last_review", c.lastReview)
        val src = c.source
        put("source_kind", if (src == null) 0 else 1)
        put("source_book", src?.book); put("source_chapter", src?.chapter); put("source_paragraph", src?.paragraph)
        put("source_verse", src?.verse); put("source_label", src?.label)
    }

    private fun read(c: Cursor) = Card(
        id = c.long("id"), info = GlossDb.readWord(c), sentence = c.str("sentence")!!,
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
