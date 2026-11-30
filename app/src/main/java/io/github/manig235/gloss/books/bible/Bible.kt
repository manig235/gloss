package io.github.manig235.gloss.books.bible

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.books.Book
import io.github.manig235.gloss.books.BookChapter
import io.github.manig235.gloss.books.BookPart
import io.github.manig235.gloss.books.BookParagraph
import io.github.manig235.gloss.books.BookSourceAdapter
import io.github.manig235.gloss.books.BookSources
import io.github.manig235.gloss.books.BookState
import io.github.manig235.gloss.data.CardSource
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * 성경(BSB) 진입점. 자산(assets/bible/)에서 권 목록을 읽고, 권을 처음 열 때 책 행과 장 자리(빈 장)를 만든다.
 * 장 본문은 읽기 화면이 그 장을 열기 직전에 [BsbSource.ensureChapter]가 자산에서 그 장만 읽어 넣는다.
 * 플랫폼 독립: 자산은 사전(Dictionary.warmUp)처럼 "이름 → InputStream" 함수로 읽는다(안드로이드 assets, PC 클래스패스).
 */
object Bible {
    @Volatile private var cached: BibleIndex? = null
    private val openLock = Any()
    /** "bible/books.json" 같은 자산 이름 → 스트림(없으면 null). [init]이 넣는다. */
    @Volatile private var assets: (String) -> InputStream? = { null }

    /** 자산 하나 열기(없으면 FileNotFoundException). */
    fun open(name: String): InputStream = assets(name) ?: throw FileNotFoundException(name)

    fun index(): BibleIndex = cached ?: synchronized(this) {
        cached ?: BibleText.parseIndex(open("bible/books.json").bufferedReader().use { it.readText() }).also { cached = it }
    }

    /** 앱 시작 때 한 줄(안드로이드 AppInit, PC Controller): 자산 열기 함수 + 출처 등록. */
    fun init(assets: (String) -> InputStream?) {
        this.assets = assets
        BookSources.register(BibleText.SOURCE, BsbSource)
    }

    /** 권을 연다(IO): 책 행이 없으면 만들고, 장 자리가 없으면 1..ch장 모두 만든다. 책 id. */
    fun openBook(book: BibleBook): Long = synchronized(openLock) {
        val store = Graph.books
        val id = store.ensureBook(book.slug, BibleText.SOURCE, book.title, null, null, BookState.READY)
        val have = store.chapters(id).mapTo(HashSet()) { it.index }
        for (ch in 1..book.chapters) {
            if (ch - 1 in have) continue
            store.addChapterShell(id, null, index = ch - 1, title = ch.toString(), firstOrd = ch * BibleText.ORD_STRIDE)
        }
        id
    }

    /** 자산에서 [chapter]장(1부터) 문단들. */
    fun loadChapter(bookId: String, chapter: Int) =
        open("bible/text/$bookId.jsonl").bufferedReader().use { r ->
            BibleText.chapterLine(r, chapter)?.let(BibleText::parseChapter)
        } ?: emptyList()
}

/** BSB 출처 동작. */
object BsbSource : BookSourceAdapter {
    /** 읽기 화면 머리의 짧은 출처 표기(전문은 성경 첫 화면 아래). */
    const val SHORT_ATTRIBUTION = "Berean Standard Bible (BSB) · public domain"

    private fun bibleBook(book: Book): BibleBook? = Bible.index().bySlug(book.slug)

    override suspend fun ensureChapter(book: Book, chapter: BookChapter) {
        if (chapter.ready) return
        val bb = bibleBook(book) ?: return
        val paras = Bible.loadChapter(bb.id, chapter.index + 1)
        if (paras.isNotEmpty()) Graph.books.fillChapter(chapter, paras)
    }

    override fun cardSource(
        book: Book, chapter: BookChapter, part: BookPart?, partChapterCount: Int, paragraphInChapter: Int, paragraph: BookParagraph, offset: Int,
    ): CardSource {
        val bb = bibleBook(book)
        val verse = BibleBlock.parse(paragraph.extra)?.verseAt(offset)
        val n = chapter.index + 1
        val label = bb?.let { BibleText.label(it, n, verse) } ?: "${book.title} $n"
        return CardSource(book = book.slug, chapter = chapter.index, paragraph = paragraphInChapter, label = label, verse = verse)
    }

    override fun pageUrl(book: Book): String? = null

    override fun attribution(book: Book): String = SHORT_ATTRIBUTION

    /** 장 제목: "Genesis 1", "Psalm 23". */
    override fun chapterTitle(book: Book, chapter: BookChapter): String =
        bibleBook(book)?.let { "${it.cite} ${chapter.index + 1}" } ?: chapter.title
}
