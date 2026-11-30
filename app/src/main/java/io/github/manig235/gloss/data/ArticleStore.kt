package io.github.manig235.gloss.data

import android.content.ContentValues

/** 기사와 문단 저장. 문장·해설 같은 분석 결과는 [AnalysisStore](문서 키 = DocKey.article(id)). 쓰기 후 [GlossDb.bumpArticles]. */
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

    private fun readArticle(c: android.database.Cursor) = Article(
        id = c.long("id"), url = c.str("url")!!, sourceId = c.str("source_id")!!, title = c.str("title")!!,
        byline = c.str("byline"), publishedAt = c.longOrNull("published_at"),
        fetchedAt = c.long("fetched_at"), readAt = c.longOrNull("read_at"),
    )
}
