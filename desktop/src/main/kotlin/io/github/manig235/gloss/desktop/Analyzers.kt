package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.ai.CodexAnalyzer
import io.github.manig235.gloss.ai.FakeAnalyzer
import io.github.manig235.gloss.ai.ParagraphAnalysis
import io.github.manig235.gloss.codex.CodexRuntime
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.reader.SampleAnalyzer
import io.github.manig235.gloss.reader.SampleArticle

/**
 * PC의 분석기 선택(호출마다): Codex 실행 파일이 있고 ChatGPT에 로그인돼 있으면 [CodexAnalyzer](안드로이드와 같은 프롬프트·JSON 계약),
 * 아니면 오프라인 분석기 — 샘플 기사 문단이면 [SampleAnalyzer], 그 밖은 [FakeAnalyzer]("(가짜 해석)" 표시).
 * 로그인하면 가짜 결과는 [clearFakeAnalysis]로 지우고 다시 분석한다.
 */
class SwitchingAnalyzer(private val loggedIn: () -> Boolean) : Analyzer {
    /**
     * 실제 Codex 분석기(로그인 전이면 "로그인 필요", 실행 파일이 없으면 실패). 뜻 창(QuickHub)은 이것만 쓴다 —
     * 오프라인 분석기로 넘어가면 가짜 뜻이 보이고 단어장에 저장될 수 있다.
     */
    val codex: Analyzer = CodexAnalyzer(loggedIn = loggedIn)
    private val fake = FakeAnalyzer()
    private val sample = SampleAnalyzer()

    val usingCodex: Boolean get() = CodexRuntime.isAvailable() && loggedIn()

    private fun isSample(text: String) = SampleArticle.paragraphs.any { it == text || it.contains(text.trim()) }
    private fun pick(text: String): Analyzer = when {
        usingCodex -> codex
        isSample(text) -> sample
        else -> fake
    }

    override suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis = pick(text).analyzeParagraph(text, skipLemmas)
    override suspend fun lookup(selection: String, sentence: String): WordInfo = pick(sentence).lookup(selection, sentence)
    override suspend fun quickLookup(selection: String, sentence: String): WordInfo = pick(sentence).quickLookup(selection, sentence)
    override suspend fun details(info: WordInfo, sentence: String): WordInfo = pick(sentence).details(info, sentence)
    override suspend fun explainSentence(sentence: String, paragraph: String): String = pick(paragraph).explainSentence(sentence, paragraph)

    companion object {
        /**
         * 로그인 전 [FakeAnalyzer]가 남긴 결과(해석이 "(가짜 해석)"으로 시작)를 지우고 그 문단을 다시 분석 대기로 돌린다.
         * 숙어·단어 즉석 조회 결과("…의 문맥 뜻")도 지운다. 지운 문단 수.
         */
        fun clearFakeAnalysis(): Int {
            val db = Graph.db
            val fakeParagraphs = db.query("SELECT DISTINCT doc_kind, doc_id, paragraph_idx FROM sentences WHERE translation_ko LIKE '(가짜 해석)%'") {
                Triple(it.int(0), it.long(1), it.int(2))
            }
            db.transaction {
                for ((kind, doc, idx) in fakeParagraphs) {
                    db.delete("sentences", "doc_kind=? AND doc_id=? AND paragraph_idx=?", kind, doc, idx)
                    db.delete("annotations", "doc_kind=? AND doc_id=? AND paragraph_idx=?", kind, doc, idx)
                    val (table, col) = if (kind == 0) "paragraphs" to "article_id" else "book_paragraphs" to "segment_id"
                    db.exec("UPDATE $table SET state=? WHERE $col=? AND idx=?", AnalysisState.PENDING.code, doc, idx)
                }
                db.exec("DELETE FROM annotations WHERE meaning_ko LIKE '‘%’의 문맥 뜻'")
                db.exec("UPDATE sentences SET explanation_ko=NULL WHERE explanation_ko LIKE '(가짜 해설)%'")
            }
            if (fakeParagraphs.isNotEmpty()) { db.bumpArticles(); db.bumpBooks() }
            return fakeParagraphs.size
        }
    }
}
