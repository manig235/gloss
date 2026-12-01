package io.github.manig235.gloss.reader

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.AnalysisQueue
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.DocKey
import io.github.manig235.gloss.sources.SourceCatalog
import io.github.manig235.gloss.sources.TextDoc
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 기사 하나. 전체를 백그라운드로 위에서부터 분석하고, 보고 있는 문단을 앞당긴다.
 * 다른 앱에서 고른 글([TextDoc])도 기사로 저장돼 여기서 열린다: 내부 주소는 카드에 넣지 않고, 짧은 글은 자동 추가를 하지 않는다.
 */
class ArticleContent(private val articleId: Long) : ReaderContent {
    private val doc = DocKey.article(articleId)
    @Volatile private var article: Article? = null
    /** 본문이 있는 문단 수(자동 추가 단위 크기). */
    @Volatile private var size = 0
    /** 글 문서([TextDoc])의 단어 수(기사면 0). */
    @Volatile private var textWords = 0
    private val isText: Boolean get() = TextDoc.isTextDoc(article?.url)

    override val changes: Flow<Any> = Graph.db.articlesVersion

    override suspend fun load(): ContentSnapshot? {
        val a = Graph.articles.get(articleId) ?: return null
        article = a
        val rows = Graph.articles.paragraphs(articleId).map { ReaderRow(it.index, doc, it.index, it.text, it.state) }
        size = rows.count { it.text.isNotBlank() }
        val meta = if (TextDoc.isTextDoc(a.url)) {
            textWords = TextDoc.wordCount(rows.map { it.text })
            // 단어 하나만 보내면 복습 문제도 그 단어뿐이다.
            if (textWords < TextDoc.SHORT_WORDS) "문장째 골라 보내면 그 문장으로 복습해요" else formatDate(a.fetchedAt)
        } else {
            listOfNotNull(a.byline?.takeIf { it.isNotBlank() }, formatDate(a.publishedAt ?: a.fetchedAt)).joinToString("  ·  ")
        }
        return ContentSnapshot(
            head = ReaderHead(a.title, sourceName(a), meta, autoAdd = Graph.settings.autoAdd && (!TextDoc.isTextDoc(a.url) || textWords >= TextDoc.AUTO_ADD_MIN_WORDS)),
            rows = rows,
            sentences = Graph.analysis.sentences(doc),
            annotations = Graph.analysis.annotations(doc),
            extra = a,
        )
    }

    override fun onOpen() = Graph.articles.markRead(articleId)
    override fun resume() = AnalysisQueue.start(doc)
    override fun pause() = AnalysisQueue.stop(doc)
    override fun onScroll(firstOrd: Int, lastOrd: Int) = AnalysisQueue.prioritize(doc, firstOrd)

    override suspend fun retry(row: ReaderRow) {
        Graph.analysis.setParagraphState(doc, row.local, AnalysisState.PENDING)
        AnalysisQueue.prioritize(doc, row.local)
        AnalysisQueue.start(doc)
    }

    /** 글 문서의 내부 주소는 카드(CSV·공유)에 넣지 않는다. */
    override fun origin(row: ReaderRow, offset: Int): CardOrigin =
        CardOrigin(articleId, article?.title, article?.url?.takeUnless { TextDoc.isTextDoc(it) })

    override fun isSameOrigin(card: Card): Boolean = card.source == null && card.articleId == articleId

    /** 짧은 글 문서(단어 하나·짧은 문장을 보러 온 것)는 자동 추가를 하지 않는다. */
    override fun unitOf(row: ReaderRow): PickUnit? {
        if (isText && textWords < TextDoc.AUTO_ADD_MIN_WORDS) return null
        return size.takeIf { it > 0 }?.let { PickUnit("article:$articleId", it) }
    }

    private fun sourceName(a: Article): String =
        if (a.sourceId == TextDoc.SOURCE_ID) TextDoc.DISPLAY_NAME
        else SourceCatalog.sources.firstOrNull { it.id == a.sourceId }?.name
            ?: runCatching { java.net.URI(a.url).host?.removePrefix("www.") }.getOrNull()
            ?: a.sourceId

    private companion object {
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
        fun formatDate(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DATE)
    }
}
