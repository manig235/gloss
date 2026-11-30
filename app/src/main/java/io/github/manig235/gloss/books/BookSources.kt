package io.github.manig235.gloss.books

import androidx.compose.runtime.Composable
import io.github.manig235.gloss.data.CardSource
import io.github.manig235.gloss.reader.ParagraphDecoration
import io.github.manig235.gloss.reader.ParagraphUi

/**
 * 출처(books.source)마다 다른 동작. 소설("se")은 여기 기본 구현, 성경("bsb")은 books/bible/에서
 * [BookSources.register]로 붙인다(AppInit에 한 줄).
 */
interface BookSourceAdapter {
    /**
     * 장을 열기 직전에 불린다(IO 스레드). 본문이 아직 없으면(ready=false) 여기서 만든다 — 성경은 자산에서 그 장만 읽어
     * [BookStore.fillChapter]. 소설은 받을 때 다 넣으므로 할 일이 없다(넣는 중이면 기다린다).
     */
    suspend fun ensureChapter(book: Book, chapter: BookChapter) {}

    /** 단어 카드에 남길 출처 위치·표시 문구("Alice · 3장"). [offset]은 누른 단어의 문단 안 글자 위치(성경: 절 찾기). */
    fun cardSource(book: Book, chapter: BookChapter, part: BookPart?, partChapterCount: Int, paragraphInChapter: Int, paragraph: BookParagraph, offset: Int): CardSource

    /** 카드·CSV의 URL 칸. 소설 = Standard Ebooks 책 페이지, 성경 = null. */
    fun pageUrl(book: Book): String?

    /** 읽기 화면 머리에 한 줄 보일 출처 문구(성경: 권장 출처 표기). */
    fun attribution(book: Book): String? = null

    /** 장 제목(읽기 화면의 장 머리·위 막대). 성경: "Genesis 1". */
    fun chapterTitle(book: Book, chapter: BookChapter): String = chapter.title

    /** 문단 꾸밈(글자는 그대로, 절 번호·들여쓰기 등). 없으면 null. */
    val decorate: (@Composable (ParagraphUi) -> ParagraphDecoration?)? get() = null
}

object BookSources {
    private val adapters = HashMap<String, BookSourceAdapter>()

    fun register(source: String, adapter: BookSourceAdapter) { synchronized(adapters) { adapters[source] = adapter } }

    fun of(source: String): BookSourceAdapter = synchronized(adapters) { adapters[source] } ?: StandardEbooksSource
}

/** Standard Ebooks 소설. */
object StandardEbooksSource : BookSourceAdapter {
    const val SOURCE = "se"

    override fun cardSource(book: Book, chapter: BookChapter, part: BookPart?, partChapterCount: Int, paragraphInChapter: Int, paragraph: BookParagraph, offset: Int): CardSource {
        val short = BookCatalog.byPath(book.slug)?.short ?: book.title
        val where = when {
            // 단편집: 편 이름(편 안에 장이 여럿이면 장 제목도).
            part != null && partChapterCount <= 1 -> part.title
            part != null -> "${part.title} ${chapter.title}"
            else -> "${chapter.index + 1}장"
        }
        return CardSource(book = book.slug, chapter = chapter.index, paragraph = paragraphInChapter, label = "$short · $where")
    }

    override fun pageUrl(book: Book): String = "${CatalogBook.BASE}/${book.slug}"
}
