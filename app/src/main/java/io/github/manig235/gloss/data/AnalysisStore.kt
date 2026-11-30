package io.github.manig235.gloss.data

/**
 * 문서 키([DocKey])로 나눈 분석 결과 저장: 문장(sentences), 단어 해설(annotations), 누른 기록(taps), 문단 분석 상태.
 * 기사와 책이 같은 테이블을 쓴다. 문단 상태만 문서 종류마다 다른 본문 테이블(paragraphs / book_paragraphs)에 있다.
 * 쓰기 후 문서 종류에 맞는 버전(기사: articlesVersion, 책: booksVersion)을 올린다.
 */
class AnalysisStore(private val db: GlossDatabase) {

    fun setParagraphState(doc: DocKey, index: Int, state: AnalysisState) {
        writeState(doc, index, state)
        bump(doc.kind)
    }

    /** 문서의 RUNNING(지난번에 끊긴) 문단을 PENDING으로 돌린다. 책은 조각 여러 개를 한 번에. */
    fun resetRunning(kind: DocKind, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val (table, col) = bodyTable(kind)
        db.exec(
            "UPDATE $table SET state=${AnalysisState.PENDING.code} WHERE state=${AnalysisState.RUNNING.code} AND $col IN (${ids.joinToString(",")})")
        bump(kind)
    }

    /** 문단 하나의 분석 결과를 한 번에 저장한다(기존 결과는 교체). */
    fun saveAnalysis(doc: DocKey, paragraphIndex: Int, sentences: List<Sentence>, annotations: List<Annotation>) {
        try {
            db.transaction {
                val args = arrayOf<Any?>(doc.kind.code, doc.id, paragraphIndex)
                db.delete("sentences", "doc_kind=? AND doc_id=? AND paragraph_idx=?", *args)
                db.delete("annotations", "doc_kind=? AND doc_id=? AND paragraph_idx=?", *args)
                sentences.forEach { s -> insertSentence(s) }
                annotations.forEach { a -> insertAnnotation(a) }
                writeState(doc, paragraphIndex, AnalysisState.DONE)
            }
        } finally {
            bump(doc.kind)
        }
    }

    /** 즉석 조회(미리 분석되지 않은 단어)나 숙어 드래그 결과를 추가한다. */
    fun addAnnotation(a: Annotation): Long {
        val id = insertAnnotation(a)
        bump(a.doc.kind)
        return id
    }

    /** 누를 때 채운 세부(발음·유의어 등)로 해설을 갱신한다. */
    fun updateAnnotationInfo(doc: DocKey, paragraphIndex: Int, start: Int, end: Int, info: WordInfo) {
        db.update("annotations", LinkedHashMap<String, Any?>().also { GlossDatabase.putWord(it, info) },
            "doc_kind=? AND doc_id=? AND paragraph_idx=? AND start=? AND \"end\"=?",
            doc.kind.code, doc.id, paragraphIndex, start, end)
        bump(doc.kind)
    }

    /** 같은 종류 문서 여러 개의 문장(책: 화면에 올린 조각들). */
    fun sentences(kind: DocKind, ids: Collection<Long>): List<Sentence> {
        if (ids.isEmpty()) return emptyList()
        return db.query(
            "SELECT * FROM sentences WHERE doc_kind=? AND doc_id IN (${ids.joinToString(",")}) ORDER BY doc_id, paragraph_idx, idx",
            kind.code) {
            Sentence(DocKey(kind, it.long("doc_id")), it.int("paragraph_idx"), it.int("idx"), it.int("start"), it.int("end"), it.str("translation_ko"), it.str("explanation_ko"))
        }
    }

    fun sentences(doc: DocKey): List<Sentence> = sentences(doc.kind, listOf(doc.id))

    fun setSentenceExplanation(doc: DocKey, paragraphIndex: Int, sentenceIndex: Int, explanationKo: String) {
        db.exec(
            "UPDATE sentences SET explanation_ko=? WHERE doc_kind=? AND doc_id=? AND paragraph_idx=? AND idx=?",
            explanationKo, doc.kind.code, doc.id, paragraphIndex, sentenceIndex)
        bump(doc.kind)
    }

    fun annotations(kind: DocKind, ids: Collection<Long>): List<Annotation> {
        if (ids.isEmpty()) return emptyList()
        return db.query(
            "SELECT * FROM annotations WHERE doc_kind=? AND doc_id IN (${ids.joinToString(",")}) ORDER BY doc_id, paragraph_idx, start",
            kind.code) {
            Annotation(it.long("id"), DocKey(kind, it.long("doc_id")), it.int("paragraph_idx"), it.int("start"), it.int("end"), GlossDatabase.readWord(it))
        }
    }

    fun annotations(doc: DocKey): List<Annotation> = annotations(doc.kind, listOf(doc.id))

    fun logTap(lemma: String, freqRank: Int?, preAnalyzed: Boolean, doc: DocKey? = null) {
        // 기록은 실패해도 화면 동작을 막지 않는다(안드로이드 insert와 같은 성질).
        runCatching {
            db.insert("taps", LinkedHashMap<String, Any?>().apply {
                put("lemma", lemma); freqRank?.let { put("freq_rank", it) }
                put("pre_analyzed", if (preAnalyzed) 1 else 0); put("tapped_at", System.currentTimeMillis())
                doc?.let { put("doc_kind", it.kind.code); put("doc_id", it.id) }
            })
        }
    }

    private fun bodyTable(kind: DocKind): Pair<String, String> = when (kind) {
        DocKind.ARTICLE -> "paragraphs" to "article_id"
        DocKind.BOOK -> "book_paragraphs" to "segment_id"
    }

    private fun writeState(doc: DocKey, index: Int, state: AnalysisState) {
        val (table, col) = bodyTable(doc.kind)
        db.exec("UPDATE $table SET state=? WHERE $col=? AND idx=?", state.code, doc.id, index)
    }

    private fun bump(kind: DocKind) = when (kind) {
        DocKind.ARTICLE -> db.bumpArticles()
        DocKind.BOOK -> db.bumpBooks()
    }

    private fun insertSentence(s: Sentence) {
        db.insert("sentences", mapOf(
            "doc_kind" to s.doc.kind.code, "doc_id" to s.doc.id, "paragraph_idx" to s.paragraphIndex, "idx" to s.index,
            "start" to s.start, "end" to s.end,
            "translation_ko" to s.translationKo, "explanation_ko" to s.explanationKo,
        ), replace = true)
    }

    private fun insertAnnotation(a: Annotation): Long =
        db.insert("annotations", LinkedHashMap<String, Any?>().apply {
            put("doc_kind", a.doc.kind.code); put("doc_id", a.doc.id); put("paragraph_idx", a.paragraphIndex)
            put("start", a.start); put("end", a.end)
            GlossDatabase.putWord(this, a.info)
        })
}
