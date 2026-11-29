package io.github.manig235.gloss.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/** 기사, 문단, 문장, 단어 해설(annotations) 저장. 쓰기 후 [GlossDb.bumpArticles]. */
class ArticleStore(private val db: GlossDb) {

    /**
     * 기사와 문단을 저장한다. 같은 URL이 이미 있으면 기존 id를 돌려주고 아무것도 바꾸지 않는다.
     * 문장 경계는 저장하지 않는다(분석 결과로 [saveSentences]가 채운다).
     */
    fun insert(article: Article, paragraphs: List<String>): Long {
        val w = db.writableDatabase
        findByUrl(article.url)?.let { return it.id }
        w.beginTransaction()
        try {
            val id = w.insertOrThrow("articles", null, ContentValues().apply {
                put("url", article.url)
                put("source_id", article.sourceId)
                put("title", article.title)
                put("byline", article.byline)
                article.publishedAt?.let { put("published_at", it) }
                put("fetched_at", article.fetchedAt)
            })
            paragraphs.forEachIndexed { i, text ->
                w.insertOrThrow("paragraphs", null, ContentValues().apply {
                    put("article_id", id); put("idx", i); put("text", text); put("state", AnalysisState.PENDING.code)
                })
            }
            w.setTransactionSuccessful()
            return id
        } finally {
            w.endTransaction()
            db.bumpArticles()
        }
    }

    fun get(id: Long): Article? =
        db.readableDatabase.rawQuery("SELECT * FROM articles WHERE id=?", arrayOf(id.toString())).mapAll(::readArticle).firstOrNull()

    fun findByUrl(url: String): Article? =
        db.readableDatabase.rawQuery("SELECT * FROM articles WHERE url=?", arrayOf(url)).mapAll(::readArticle).firstOrNull()

    fun recent(limit: Int = 50): List<Article> =
        db.readableDatabase.rawQuery("SELECT * FROM articles ORDER BY fetched_at DESC LIMIT ?", arrayOf(limit.toString())).mapAll(::readArticle)

    fun markRead(id: Long, at: Long = System.currentTimeMillis()) {
        db.writableDatabase.execSQL("UPDATE articles SET read_at=COALESCE(read_at, ?) WHERE id=?", arrayOf<Any>(at, id))
        db.bumpArticles()
    }

    fun paragraphs(articleId: Long): List<Paragraph> =
        db.readableDatabase.rawQuery("SELECT * FROM paragraphs WHERE article_id=? ORDER BY idx", arrayOf(articleId.toString())).mapAll {
            Paragraph(it.long("article_id"), it.int("idx"), it.str("text")!!, AnalysisState.of(it.int("state")))
        }

    fun setParagraphState(articleId: Long, index: Int, state: AnalysisState) {
        db.writableDatabase.execSQL("UPDATE paragraphs SET state=? WHERE article_id=? AND idx=?", arrayOf<Any>(state.code, articleId, index))
        db.bumpArticles()
    }

    /** 문단 하나의 분석 결과를 한 번에 저장한다(기존 결과는 교체). */
    fun saveAnalysis(articleId: Long, paragraphIndex: Int, sentences: List<Sentence>, annotations: List<Annotation>) {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            val args = arrayOf(articleId.toString(), paragraphIndex.toString())
            w.delete("sentences", "article_id=? AND paragraph_idx=?", args)
            w.delete("annotations", "article_id=? AND paragraph_idx=?", args)
            sentences.forEach { s -> insertSentence(w, s) }
            annotations.forEach { a -> insertAnnotation(w, a) }
            w.execSQL("UPDATE paragraphs SET state=? WHERE article_id=? AND idx=?", arrayOf<Any>(AnalysisState.DONE.code, articleId, paragraphIndex))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
            db.bumpArticles()
        }
    }

    /** 즉석 조회(미리 분석되지 않은 단어)나 숙어 드래그 결과를 추가한다. */
    fun addAnnotation(a: Annotation): Long {
        val id = insertAnnotation(db.writableDatabase, a)
        db.bumpArticles()
        return id
    }

    /** 누를 때 채운 세부(발음·유의어 등)로 해설을 갱신한다. */
    fun updateAnnotationInfo(articleId: Long, paragraphIndex: Int, start: Int, end: Int, info: WordInfo) {
        db.writableDatabase.update("annotations", ContentValues().apply { GlossDb.putWord(this, info) },
            "article_id=? AND paragraph_idx=? AND start=? AND \"end\"=?",
            arrayOf(articleId.toString(), paragraphIndex.toString(), start.toString(), end.toString()))
        db.bumpArticles()
    }

    fun sentences(articleId: Long): List<Sentence> =
        db.readableDatabase.rawQuery("SELECT * FROM sentences WHERE article_id=? ORDER BY paragraph_idx, idx", arrayOf(articleId.toString())).mapAll {
            Sentence(it.long("article_id"), it.int("paragraph_idx"), it.int("idx"), it.int("start"), it.int("end"), it.str("translation_ko"), it.str("explanation_ko"))
        }

    fun setSentenceExplanation(articleId: Long, paragraphIndex: Int, sentenceIndex: Int, explanationKo: String) {
        db.writableDatabase.execSQL(
            "UPDATE sentences SET explanation_ko=? WHERE article_id=? AND paragraph_idx=? AND idx=?",
            arrayOf<Any>(explanationKo, articleId, paragraphIndex, sentenceIndex))
        db.bumpArticles()
    }

    fun annotations(articleId: Long): List<Annotation> =
        db.readableDatabase.rawQuery("SELECT * FROM annotations WHERE article_id=? ORDER BY paragraph_idx, start", arrayOf(articleId.toString())).mapAll {
            Annotation(it.long("id"), it.long("article_id"), it.int("paragraph_idx"), it.int("start"), it.int("end"), GlossDb.readWord(it))
        }

    fun logTap(lemma: String, freqRank: Int?, preAnalyzed: Boolean) {
        db.writableDatabase.insert("taps", null, ContentValues().apply {
            put("lemma", lemma); freqRank?.let { put("freq_rank", it) }
            put("pre_analyzed", if (preAnalyzed) 1 else 0); put("tapped_at", System.currentTimeMillis())
        })
    }

    private fun insertSentence(w: SQLiteDatabase, s: Sentence) {
        w.insertWithOnConflict("sentences", null, ContentValues().apply {
            put("article_id", s.articleId); put("paragraph_idx", s.paragraphIndex); put("idx", s.index)
            put("start", s.start); put("end", s.end)
            put("translation_ko", s.translationKo); put("explanation_ko", s.explanationKo)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun insertAnnotation(w: SQLiteDatabase, a: Annotation): Long =
        w.insertOrThrow("annotations", null, ContentValues().apply {
            put("article_id", a.articleId); put("paragraph_idx", a.paragraphIndex)
            put("start", a.start); put("end", a.end)
            GlossDb.putWord(this, a.info)
        })

    private fun readArticle(c: android.database.Cursor) = Article(
        id = c.long("id"), url = c.str("url")!!, sourceId = c.str("source_id")!!, title = c.str("title")!!,
        byline = c.str("byline"), publishedAt = c.longOrNull("published_at"),
        fetchedAt = c.long("fetched_at"), readAt = c.longOrNull("read_at"),
    )
}
