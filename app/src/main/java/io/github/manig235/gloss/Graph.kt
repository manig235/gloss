package io.github.manig235.gloss

import android.content.Context
import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.ai.FakeAnalyzer
import io.github.manig235.gloss.books.BookStore
import io.github.manig235.gloss.data.AnalysisStore
import io.github.manig235.gloss.data.ArticleStore
import io.github.manig235.gloss.data.GlossDb
import io.github.manig235.gloss.data.VocabStore
import io.github.manig235.gloss.settings.GlossSettings

/**
 * 간단한 서비스 로케이터(DI 라이브러리 없음). [GlossApp.onCreate]에서 init한다.
 * analyzer는 ai/ 패키지가 실제 Codex 구현이 준비되면 교체한다(기본은 FakeAnalyzer).
 */
object Graph {
    lateinit var app: Context
        private set
    lateinit var db: GlossDb
        private set
    lateinit var articles: ArticleStore
        private set
    lateinit var vocab: VocabStore
        private set
    /** 문서 키(기사·책 조각)별 분석 결과. */
    lateinit var analysis: AnalysisStore
        private set
    lateinit var books: BookStore
        private set
    lateinit var settings: GlossSettings
        private set

    @Volatile var analyzer: Analyzer = FakeAnalyzer()

    fun init(context: Context) {
        app = context.applicationContext
        db = GlossDb(app)
        articles = ArticleStore(db)
        vocab = VocabStore(db)
        analysis = AnalysisStore(db)
        books = BookStore(db)
        settings = GlossSettings(app)
    }
}
