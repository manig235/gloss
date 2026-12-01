package io.github.manig235.gloss.reader

import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Annotation
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardSource
import io.github.manig235.gloss.data.DocKey
import io.github.manig235.gloss.data.Sentence
import kotlinx.coroutines.flow.Flow

/**
 * 읽기 화면이 보여 주는 문단 한 줄. [ord]는 화면 안 순서 번호(= ParagraphUi.index, 팝업의 paragraphIndex)이고,
 * DB에서는 문서 키 [doc]의 [local]번 문단이다(기사: ord = local, 책: ord = 조각.firstOrd + local).
 */
data class ReaderRow(
    val ord: Int,
    val doc: DocKey,
    val local: Int,
    val text: String,
    val state: AnalysisState,
    val heading: Boolean = false,
    val extra: String? = null,
)

/** 머리글(제목·매체/저자·날짜 등 한 줄). [autoAdd] = 이 글에서 어려운 단어 자동 추가가 도는가(안내 문구용). */
data class ReaderHead(val title: String, val sourceName: String, val meta: String?, val autoAdd: Boolean = true)

/** 한 번 읽은 결과. [extra]는 문서 종류별 덧붙임(기사: Article, 책: BookUi). */
class ContentSnapshot(
    val head: ReaderHead,
    val rows: List<ReaderRow>,
    val sentences: List<Sentence>,
    val annotations: List<Annotation>,
    val extra: Any? = null,
)

/** 단어 카드에 남길 출처. 기사면 article*, 책이면 [source]도. */
data class CardOrigin(val articleId: Long?, val title: String?, val url: String?, val source: CardSource? = null)

/** 어려운 단어 자동 추가의 단위(기사 하나·책의 장 하나): 고른 단어를 세는 [key]와 단위의 문단 수 [size]. */
data class PickUnit(val key: String, val size: Int)

/**
 * 읽기 화면에 무엇을 보여 줄지(기사 하나 / 책의 보이는 조각들). [ReaderViewModel]은 이 계약만 보고 단어 팝업·저장을 한다.
 * 기사 = [ArticleContent], 책 = books.BookReaderContent.
 */
interface ReaderContent {
    /** 바뀌면 다시 읽을 DB 버전 흐름(카드 버전은 화면이 따로 본다). */
    val changes: Flow<Any>

    /** DB에서 지금 보여 줄 내용을 읽는다(IO). null이면 문서가 없다. */
    suspend fun load(): ContentSnapshot?

    /** 화면을 처음 열 때 한 번(IO): 읽음 표시 등. */
    fun onOpen() {}

    /** 화면이 보일 때/가려질 때: 분석을 켜고 끈다. */
    fun resume()
    fun pause()

    /** 스크롤할 때마다(메인 스레드): 보이는 첫·끝 ord. */
    fun onScroll(firstOrd: Int, lastOrd: Int) {}

    /** 스크롤이 잠시 멈췄을 때(메인 스레드): 보이는 문단들(순서대로) + 그 뒤 문단들. */
    fun onSettled(visible: List<ReaderRow>, after: List<ReaderRow>) {}

    /** 분석 실패 문단 다시 시도. */
    suspend fun retry(row: ReaderRow)

    /** 카드 출처. [offset]은 누른 단어의 문단 안 글자 위치. */
    fun origin(row: ReaderRow, offset: Int = 0): CardOrigin

    /** 이미 있는 카드가 이 문서에서 저장된 것인가(다른 문서에서 저장한 단어를 다시 누르면 "다시 만남"). */
    fun isSameOrigin(card: Card): Boolean

    /** 이 문단이 속한 자동 추가 단위(vocab/AutoPick). null이면 이 문단에서는 자동으로 넣지 않는다. */
    fun unitOf(row: ReaderRow): PickUnit? = null
}
