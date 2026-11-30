package io.github.manig235.gloss.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/**
 * 문서 키([DocKey])로 나눈 분석 결과 저장: 문장(sentences), 단어 해설(annotations), 누른 기록(taps), 문단 분석 상태.
 * 기사와 책이 같은 테이블을 쓴다. 문단 상태만 문서 종류마다 다른 본문 테이블(paragraphs / book_paragraphs)에 있다.
 * 쓰기 후 문서 종류에 맞는 버전(기사: articlesVersion, 책: booksVersion)을 올린다.
 */
class AnalysisStore(private val db: GlossDb) {

    fun setParagraphState(doc: DocKey, index: Int, state: AnalysisState) {
        writeState(db.writableDatabase, doc, index, state)
        bump(doc.kind)
    }

    /** 문서의 RUNNING(지난번에 끊긴) 문단을 PENDING으로 돌린다. 책은 조각 여러 개를 한 번에. */
    fun resetRunning(kind: DocKind, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val (table, col) = bodyTable(kind)
        db.writableDatabase.execSQL(
            "UPDATE $table SET state=${AnalysisState.PENDING.code} WHERE state=${AnalysisState.RUNNING.code} AND $col IN (${ids.joinToString(",")})")
        bump(kind)
    }

    /** 문단 하나의 분석 결과를 한 번에 저장한다(기존 결과는 교체). */
    fun saveAnalysis(doc: DocKey, paragraphIndex: Int, sentences: List<Sentence>, annotations: List<Annotation>) {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            val args = arrayOf(doc.kind.code.toString(), doc.id.toString(), paragraphIndex.toString())
            w.delete("sentences", "doc_kind=? AND doc_id=? AND paragraph_idx=?", args)
            w.delete("annotations", "doc_kind=? AND doc_id=? AND paragraph_idx=?", args)
            sentences.forEach { s -> insertSentence(w, s) }
            annotations.forEach { a -> insertAnnotation(w, a) }
            writeState(w, doc, paragraphIndex, AnalysisState.DONE)
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
            bump(doc.kind)
        }
    }

    /** 즉석 조회(미리 분석되지 않은 단어)나 숙어 드래그 결과를 추가한다. */
    fun addAnnotation(a: Annotation): Long {
        val id = insertAnnotation(db.writableDatabase, a)
        bump(a.doc.kind)
        return id
    }

    /** 누를 때 채운 세부(발음·유의어 등)로 해설을 갱신한다. */
    fun updateAnnotationInfo(doc: DocKey, paragraphIndex: Int, start: Int, end: Int, info: WordInfo) {
        db.writableDatabase.update("annotations", ContentValues().apply { GlossDb.putWord(this, info) },
            "doc_kind=? AND doc_id=? AND paragraph_idx=? AND start=? AND \"end\"=?",
            arrayOf(doc.kind.code.toString(), doc.id.toString(), paragraphIndex.toString(), start.toString(), end.toString()))
        bump(doc.kind)
    }

    /** 같은 종류 문서 여러 개의 문장(책: 화면에 올린 조각들). */
    fun sentences(kind: DocKind, ids: Collection<Long>): List<Sentence> {
        if (ids.isEmpty()) return emptyList()
        return db.readableDatabase.rawQuery(
            "SELECT * FROM sentences WHERE doc_kind=? AND doc_id IN (${ids.joinToString(",")}) ORDER BY doc_id, paragraph_idx, idx",
            arrayOf(kind.code.toString())).mapAll {
            Sentence(DocKey(kind, it.long("doc_id")), it.int("paragraph_idx"), it.int("idx"), it.int("start"), it.int("end"), it.str("translation_ko"), it.str("explanation_ko"))
        }
    }

    fun sentences(doc: DocKey): List<Sentence> = sentences(doc.kind, listOf(doc.id))

    fun setSentenceExplanation(doc: DocKey, paragraphIndex: Int, sentenceIndex: Int, explanationKo: String) {
        db.writableDatabase.execSQL(
            "UPDATE sentences SET explanation_ko=? WHERE doc_kind=? AND doc_id=? AND paragraph_idx=? AND idx=?",
            arrayOf<Any>(explanationKo, doc.kind.code, doc.id, paragraphIndex, sentenceIndex))
        bump(doc.kind)
    }

    fun annotations(kind: DocKind, ids: Collection<Long>): List<Annotation> {
        if (ids.isEmpty()) return emptyList()
        return db.readableDatabase.rawQuery(
            "SELECT * FROM annotations WHERE doc_kind=? AND doc_id IN (${ids.joinToString(",")}) ORDER BY doc_id, paragraph_idx, start",
            arrayOf(kind.code.toString())).mapAll {
            Annotation(it.long("id"), DocKey(kind, it.long("doc_id")), it.int("paragraph_idx"), it.int("start"), it.int("end"), GlossDb.readWord(it))
        }
    }

    fun annotations(doc: DocKey): List<Annotation> = annotations(doc.kind, listOf(doc.id))

    fun logTap(lemma: String, freqRank: Int?, preAnalyzed: Boolean, doc: DocKey? = null) {
        db.writableDatabase.insert("taps", null, ContentValues().apply {
            put("lemma", lemma); freqRank?.let { put("freq_rank", it) }
            put("pre_analyzed", if (preAnalyzed) 1 else 0); put("tapped_at", System.currentTimeMillis())
            doc?.let { put("doc_kind", it.kind.code); put("doc_id", it.id) }
        })
    }

    private fun bodyTable(kind: DocKind): Pair<String, String> = when (kind) {
        DocKind.ARTICLE -> "paragraphs" to "article_id"
        DocKind.BOOK -> "book_paragraphs" to "segment_id"
    }

    private fun writeState(w: SQLiteDatabase, doc: DocKey, index: Int, state: AnalysisState) {
        val (table, col) = bodyTable(doc.kind)
        w.execSQL("UPDATE $table SET state=? WHERE $col=? AND idx=?", arrayOf<Any>(state.code, doc.id, index))
    }

    private fun bump(kind: DocKind) = when (kind) {
        DocKind.ARTICLE -> db.bumpArticles()
        DocKind.BOOK -> db.bumpBooks()
    }

    private fun insertSentence(w: SQLiteDatabase, s: Sentence) {
        w.insertWithOnConflict("sentences", null, ContentValues().apply {
            put("doc_kind", s.doc.kind.code); put("doc_id", s.doc.id); put("paragraph_idx", s.paragraphIndex); put("idx", s.index)
            put("start", s.start); put("end", s.end)
            put("translation_ko", s.translationKo); put("explanation_ko", s.explanationKo)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun insertAnnotation(w: SQLiteDatabase, a: Annotation): Long =
        w.insertOrThrow("annotations", null, ContentValues().apply {
            put("doc_kind", a.doc.kind.code); put("doc_id", a.doc.id); put("paragraph_idx", a.paragraphIndex)
            put("start", a.start); put("end", a.end)
            GlossDb.putWord(this, a.info)
        })
}
