package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.books.Book
import io.github.manig235.gloss.books.BookCatalog
import io.github.manig235.gloss.books.BookChapter
import io.github.manig235.gloss.books.BookLibrary
import io.github.manig235.gloss.books.BookReaderContent
import io.github.manig235.gloss.books.BookState
import io.github.manig235.gloss.books.BookUi
import io.github.manig235.gloss.books.CatalogBook
import io.github.manig235.gloss.books.ReadMode
import io.github.manig235.gloss.books.bible.Bible
import io.github.manig235.gloss.books.bible.BibleNotes
import io.github.manig235.gloss.books.bible.BibleText
import io.github.manig235.gloss.codex.CodexLog
import io.github.manig235.gloss.data.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.kxml2.io.KXmlParser
import java.io.File

/**
 * 책(소설·성경) 요청 처리. 안드로이드 books/의 화면(BooksHome·BookDetailScreen·BibleScreens)이 하던 데이터 읽기를
 * JSON으로 돌려주고, 읽기 화면은 [ReaderHub.open]에 공유 [BookReaderContent]를 넘긴다(단어 팝업·분석·저장은 기사와 같다).
 *
 * 요청: books.home · books.detail{slug} · books.download{slug} · books.delete{slug} · books.open{slug,chapter?,paragraph?}
 * · books.mode{readerId,mode} · books.chapter{readerId,index} · books.source{slug,chapter} ·
 * bible.home · bible.book{code} · bible.notes{code,chapter} · bible.locate{code,chapter,verse?}.
 * 알림: "books"(책 DB가 바뀜 — 받기 진행률 등, 0.25초에 한 번까지).
 */
class DesktopBooks(private val paths: AppPaths, private val readers: ReaderHub, private val emit: (String, JSONObject) -> Unit) {

    fun start(scope: CoroutineScope) {
        BookLibrary.install(
            userAgent = "Gloss/${Controller.APP_VERSION} (Desktop)",
            cacheDir = { File(paths.root, "cache").apply { mkdirs() } },
            parser = { KXmlParser() },
            log = { msg, e -> CodexLog.line("[books] $msg" + (e?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: "")) },
        )
        // 성경 자산(app/src/main/assets/bible)은 클래스패스에 실려 있다.
        Bible.init { name -> DesktopBooks::class.java.classLoader.getResourceAsStream(name) }
        // 받다가 앱이 꺼진 책은 실패(중단됨)로 — 서재에서 "다시 받기".
        runCatching { Graph.books.failInterrupted() }
        scope.launch {
            Graph.db.booksVersion.drop(1).conflate().collect { v ->
                emit("books", JSONObject().put("version", v))
                delay(250)
            }
        }
    }

    fun command(action: String, c: JSONObject): Any? = when (action) {
        "books.home" -> home()
        "books.detail" -> detail(c.getString("slug"))
        "books.download" -> { BookLibrary.download(entry(c.getString("slug"))); null }
        "books.delete" -> { Graph.books.bySlug(c.getString("slug"))?.let { BookLibrary.delete(it.id) }; null }
        "books.open" -> JSONObject().put("id", readers.open(BookReaderContent(
            c.getString("slug").also(::checkSlug),
            c.optIntOrNull("chapter"),
            c.optIntOrNull("paragraph"),
        )))
        "books.mode" -> { readers.onContent(c.getString("readerId")) { (it as? BookReaderContent)?.setMode(if (c.getString("mode") == "continuous") ReadMode.CONTINUOUS else ReadMode.CHAPTER) }; null }
        "books.chapter" -> { readers.onContent(c.getString("readerId")) { (it as? BookReaderContent)?.goChapter(c.getInt("index")) }; null }
        "books.source" -> sourceTarget(c.getString("slug"), c.getInt("chapter"))
        "bible.home" -> bibleHome()
        "bible.book" -> bibleBook(c.getString("code"))
        "bible.notes" -> bibleNotes(c.getString("code"), c.getInt("chapter"))
        "bible.locate" -> bibleLocate(c.getString("code"), c.getInt("chapter"), c.optIntOrNull("verse"))
        else -> throw IllegalArgumentException("지원하지 않는 요청이에요")
    }

    private fun JSONObject.optIntOrNull(key: String): Int? = if (has(key) && !isNull(key)) getInt(key) else null

    private fun entry(slug: String): CatalogBook = BookCatalog.byPath(slug) ?: throw IllegalArgumentException("서재에 없는 책이에요")

    private fun checkSlug(slug: String) {
        require(BookCatalog.byPath(slug) != null || Bible.index().bySlug(slug) != null) { "책을 찾을 수 없어요" }
    }

    // ── 서재 ──────────────────────────────────────────────

    /** 홈 책 탭: 이어 읽기 → 소설 서재(내 책 · 받을 수 있는 책) → 성경(안드로이드 BooksHome.loadBooksHome과 같은 규칙). */
    private fun home(): JSONObject {
        val store = Graph.books
        val bySlug = store.all().associateBy { it.slug }
        val shelf = BookCatalog.launch.map { it to bySlug[it.path] }
        val recent = store.recentlyOpened(5).firstOrNull { it.state != BookState.FAILED }
        val cont = recent?.let { b ->
            val bb = Bible.index().bySlug(b.slug)
            val sub = if (bb != null) "${b.posChapter + 1}${bb.chapterWord}" else {
                val ch = store.chapters(b.id).firstOrNull { it.index == b.posChapter }
                val part = ch?.partId?.let { pid -> store.parts(b.id).firstOrNull { it.id == pid } }
                listOfNotNull(part?.title, ch?.title?.takeIf { part == null || it != part.title }).joinToString(" · ").ifBlank { null }
            }
            JSONObject().put("slug", b.slug).put("title", b.title).put("chapterTitle", sub ?: JSONObject.NULL).put("bible", bb != null)
        }
        val mine = shelf.filter { (_, b) -> b != null && b.state != BookState.NONE }
        val available = shelf.filter { (_, b) -> b == null || b.state == BookState.NONE }
        return JSONObject()
            .put("continue", cont ?: JSONObject.NULL)
            .put("mine", JSONArray(mine.map { (e, b) -> shelfJson(e, b) }))
            .put("available", JSONArray(available.map { (e, b) -> shelfJson(e, b) }))
    }

    private fun shelfJson(e: CatalogBook, b: Book?): JSONObject = JSONObject()
        .put("slug", e.path).put("title", e.title).put("author", e.author).put("level", e.level.code).put("levelLabel", e.level.label)
        .put("pageUrl", e.pageUrl)
        .put("book", b?.let(::bookJson) ?: JSONObject.NULL)
        .put("status", statusText(b) ?: JSONObject.NULL)

    private fun bookJson(b: Book): JSONObject = JSONObject()
        .put("id", b.id).put("slug", b.slug).put("title", b.title).put("author", b.author ?: JSONObject.NULL)
        .put("state", b.state.name).put("progress", b.progress.toDouble()).put("error", b.error ?: JSONObject.NULL)
        .put("wordCount", b.wordCount).put("opened", b.openedAt != null).put("mode", modeName(b.readMode))
        .put("posChapter", b.posChapter)

    private fun modeName(m: ReadMode) = if (m == ReadMode.CONTINUOUS) "continuous" else "chapter"

    /** 받기 상태 한 줄(안드로이드 BooksHome.statusText와 같은 문구). */
    private fun statusText(b: Book?): String? = when (b?.state) {
        null, BookState.NONE -> null
        BookState.DOWNLOADING -> "받는 중 ${(b.progress * 100).toInt()}%"
        BookState.IMPORTING -> "넣는 중 ${(b.progress * 100).toInt()}% · 들어간 장부터 읽을 수 있어요"
        BookState.READY -> if (b.wordCount > 0) "%,d단어".format(b.wordCount) else "받음"
        BookState.FAILED -> "받지 못했어요" + (b.error?.let { " ($it)" } ?: "")
    }

    /** 책 상세·목차. 편(단편집)이 있으면 편마다 장 목록. */
    private fun detail(slug: String): JSONObject {
        val e = BookCatalog.byPath(slug)
        val b = Graph.books.bySlug(slug)
        require(e != null || b != null) { "책을 찾을 수 없어요" }
        val parts = b?.let { Graph.books.parts(it.id) }.orEmpty()
        val chapters = b?.let { Graph.books.chapters(it.id) }.orEmpty()
        return JSONObject()
            .put("slug", slug).put("title", b?.title ?: e!!.title).put("author", b?.author ?: e?.author ?: JSONObject.NULL)
            .put("level", e?.level?.code ?: b?.level ?: JSONObject.NULL).put("levelLabel", e?.level?.label ?: JSONObject.NULL)
            .put("pageUrl", e?.pageUrl ?: JSONObject.NULL).put("inCatalog", e != null)
            .put("book", b?.let(::bookJson) ?: JSONObject.NULL).put("status", statusText(b) ?: JSONObject.NULL)
            .put("parts", JSONArray(parts.map { JSONObject().put("id", it.id).put("title", it.title) }))
            .put("chapters", JSONArray(chapters.map(::chapterJson)))
    }

    private fun chapterJson(ch: BookChapter): JSONObject = JSONObject()
        .put("index", ch.index).put("title", ch.title).put("partId", ch.partId ?: JSONObject.NULL)
        .put("ready", ch.ready).put("read", ch.read).put("words", ch.wordCount)

    /** 단어 카드의 "책에서 보기": 지운 소설이면 상세(다시 받기), 그 밖은 그 자리를 연다. */
    private fun sourceTarget(slug: String, chapter: Int): JSONObject {
        val ready = Graph.books.bySlug(slug)?.let { b -> Graph.books.chapters(b.id).any { it.index == chapter && it.ready } } == true
        val detail = !ready && BookCatalog.byPath(slug) != null
        return JSONObject().put("target", if (detail) "detail" else "read")
    }

    // ── 성경 ──────────────────────────────────────────────

    private fun bibleHome(): JSONObject {
        val idx = Bible.index()
        val mine = Graph.books.all().filter { it.source == BibleText.SOURCE }.associateBy { it.slug }
        val last = mine.values.filter { it.openedAt != null }.maxByOrNull { it.openedAt!! }
        return JSONObject()
            .put("attribution", idx.attribution)
            .put("books", JSONArray(idx.books.map { bb ->
                val b = mine[bb.slug]?.takeIf { it.openedAt != null }
                JSONObject().put("code", bb.id).put("slug", bb.slug).put("en", bb.en).put("ko", bb.ko).put("ot", bb.oldTestament)
                    .put("chapters", bb.chapters).put("chapterWord", bb.chapterWord).put("pos", b?.posChapter ?: JSONObject.NULL)
            }))
            .put("last", last?.let { b ->
                val bb = idx.bySlug(b.slug)
                JSONObject().put("slug", b.slug).put("ot", bb?.oldTestament ?: true)
                    .put("label", bb?.let { "${it.en} ${it.ko} ${b.posChapter + 1}${it.chapterWord}" } ?: b.title)
            } ?: JSONObject.NULL)
    }

    /** 권 하나의 장 격자. 처음 열면 책 행과 장 자리를 만든다. */
    private fun bibleBook(code: String): JSONObject {
        val bb = Bible.index().book(code) ?: throw IllegalArgumentException("권을 찾을 수 없어요")
        val id = Bible.openBook(bb)
        val b = Graph.books.get(id)!!
        return JSONObject().put("code", bb.id).put("slug", bb.slug).put("en", bb.en).put("ko", bb.ko)
            .put("chapterWord", bb.chapterWord).put("chapterCount", bb.chapters)
            .put("started", b.openedAt != null).put("pos", b.posChapter)
            .put("chapters", JSONArray(Graph.books.chapters(id).map { JSONObject().put("index", it.index).put("read", it.read) }))
    }

    /** [chapter]장(1부터) 각주: 블록·위치·장 안 차례 글자(a, b…)·조각(다른 구절은 갈 곳까지 풀어 둔다). 설정이 꺼져 있으면 빈 목록. */
    private fun bibleNotes(code: String, chapter: Int): JSONObject {
        val idx = Bible.index()
        val bb = idx.book(code) ?: throw IllegalArgumentException("권을 찾을 수 없어요")
        val notes = if (Graph.settings.showBibleNotes) BibleNotes.load(bb.id, chapter) else emptyList()
        return JSONObject().put("code", code).put("chapter", chapter).put("cite", bb.cite)
            .put("notes", JSONArray(notes.mapIndexed { i, n ->
                JSONObject().put("block", n.block).put("offset", n.offset).put("label", ('a' + i % 26).toString()).put("fr", n.fr)
                    .put("segs", JSONArray(n.segs.map { s ->
                        val ref = s.ref?.let { r -> BibleNotes.parseRef(r) { c -> idx.book(c)?.chapters } }
                        JSONObject().put("kind", s.kind).put("text", s.text)
                            .put("ref", ref?.let { JSONObject().put("code", it.book).put("chapter", it.chapter).put("verse", it.verse ?: JSONObject.NULL) } ?: JSONObject.NULL)
                    }))
            }))
    }

    /** 각주 안 다른 구절 → 열 자리(권을 처음이면 책 행·장 자리를 만들고, 절이 든 문단). chapter는 1부터 받아 0부터로 돌려준다. */
    private fun bibleLocate(code: String, chapter: Int, verse: Int?): JSONObject {
        val bb = Bible.index().book(code) ?: throw IllegalArgumentException("권을 찾을 수 없어요")
        require(chapter in 1..bb.chapters) { "장을 찾을 수 없어요" }
        Bible.openBook(bb)
        val para = verse?.let { v -> BibleNotes.paragraphForVerse(Bible.loadChapter(bb.id, chapter), v) }
        return JSONObject().put("slug", bb.slug).put("chapter", chapter - 1).put("paragraph", para ?: JSONObject.NULL)
    }

    companion object {
        /** 읽기 화면 알림(reader.ui)에 실을 책 덧붙임. */
        fun encodeUi(b: BookUi): JSONObject = JSONObject()
            .put("slug", b.book.slug).put("source", b.book.source).put("title", b.book.title).put("author", b.book.author ?: JSONObject.NULL)
            .put("bible", Bible.index().bySlug(b.book.slug)?.id ?: JSONObject.NULL)
            .put("mode", if (b.mode == ReadMode.CONTINUOUS) "continuous" else "chapter")
            .put("chapter", b.chapter?.index ?: JSONObject.NULL).put("chapterLabel", b.chapterLabel ?: JSONObject.NULL)
            .put("prev", b.prev?.index ?: JSONObject.NULL)
            .put("next", b.next?.let { JSONObject().put("index", it.index).put("ready", it.ready) } ?: JSONObject.NULL)
            .put("heads", JSONArray(b.heads.entries.sortedBy { it.key }.map { (ord, h) ->
                JSONObject().put("ord", ord).put("part", h.partTitle ?: JSONObject.NULL).put("chapter", h.chapterTitle ?: JSONObject.NULL)
            }))
            .put("labels", JSONArray(b.labels.map { (ord, label) -> JSONArray().put(ord).put(label) }))
            .put("moreBelow", b.moreBelow).put("atStart", b.atStart).put("waiting", b.waiting)
            .put("attribution", b.attribution ?: JSONObject.NULL)

        /** 단어장 카드의 책 출처(누르면 그 자리). */
        fun cardSource(c: Card): JSONObject? = c.source?.let { s ->
            JSONObject().put("slug", s.book).put("chapter", s.chapter).put("paragraph", s.paragraph).put("verse", s.verse ?: JSONObject.NULL)
        }
    }
}
