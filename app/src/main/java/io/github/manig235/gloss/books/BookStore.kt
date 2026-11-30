package io.github.manig235.gloss.books

import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.GlossDatabase
import io.github.manig235.gloss.data.SqlRow

/**
 * 책 본문 저장(books, book_parts, book_chapters, book_segments, book_paragraphs). 쓰기 후 [GlossDatabase.bumpBooks].
 * 분석 결과는 [io.github.manig235.gloss.data.AnalysisStore]가 문서 키 DocKey.bookSegment(조각 id)로 저장한다.
 */
class BookStore(private val db: GlossDatabase) {

    // ── 책 ──────────────────────────────────────────────────

    fun all(): List<Book> = db.query("SELECT * FROM books ORDER BY added_at", map = ::readBook)
    fun get(id: Long): Book? = db.query("SELECT * FROM books WHERE id=?", id, map = ::readBook).firstOrNull()
    fun bySlug(slug: String): Book? = db.query("SELECT * FROM books WHERE slug=?", slug, map = ::readBook).firstOrNull()

    /** 가장 최근에 연 책(이어 읽기). */
    fun recentlyOpened(limit: Int = 3): List<Book> = db.query(
        "SELECT * FROM books WHERE opened_at IS NOT NULL ORDER BY opened_at DESC LIMIT ?", limit, map = ::readBook)

    /** 책 행이 없으면 만든다. 있으면 그대로 두고 id를 돌려준다. */
    fun ensureBook(slug: String, source: String, title: String, author: String?, level: Int?, state: BookState = BookState.NONE): Long {
        bySlug(slug)?.let { return it.id }
        val id = db.insert("books", mapOf(
            "slug" to slug, "source" to source, "title" to title, "author" to author, "level" to level,
            "state" to state.code, "added_at" to System.currentTimeMillis(),
        ))
        db.bumpBooks()
        return id
    }

    fun setState(id: Long, state: BookState, progress: Float = 0f, error: String? = null) {
        db.update("books", mapOf("state" to state.code, "progress" to progress, "error" to error), "id=?", id)
        db.bumpBooks()
    }

    fun setWordCount(id: Long, words: Int) {
        db.exec("UPDATE books SET word_count=? WHERE id=?", words, id)
    }

    fun setReadMode(id: Long, mode: ReadMode) {
        db.exec("UPDATE books SET read_mode=? WHERE id=?", mode.code, id)
        db.bumpBooks()
    }

    /** 읽던 위치(두 모드 공통). 스크롤마다 불리므로 버전은 올리지 않는다(홈은 돌아올 때 다시 읽는다). */
    fun savePosition(id: Long, chapter: Int, paragraph: Int) {
        db.exec("UPDATE books SET pos_chapter=?, pos_paragraph=?, opened_at=? WHERE id=?",
            chapter, paragraph, System.currentTimeMillis(), id)
    }

    /** 끝까지 읽은 장 표시(이미 읽은 장은 그대로). 새로 표시한 장이 있으면 버전을 올린다(장 격자·목차가 다시 읽게). */
    fun markRead(chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        val n = db.execUpdate(
            "UPDATE book_chapters SET read_at=? WHERE read_at IS NULL AND id IN (${chapterIds.joinToString(",")})",
            System.currentTimeMillis())
        if (n > 0) db.bumpBooks()
    }

    fun touchOpened(id: Long) {
        db.exec("UPDATE books SET opened_at=? WHERE id=?", System.currentTimeMillis(), id)
        db.bumpBooks()
    }

    /** 책 삭제: 본문·분석 결과(트리거)를 지운다. 카드는 문장을 따로 들고 있어 남는다. */
    fun delete(id: Long) {
        db.delete("books", "id=?", id)
        db.bumpBooks()
    }

    /** 본문만 비운다(다시 받기 전). 책 행·읽던 위치는 남긴다. */
    fun clearContent(id: Long) {
        try {
            db.transaction {
                db.delete("book_chapters", "book_id=?", id)
                db.delete("book_parts", "book_id=?", id)
            }
        } finally {
            db.bumpBooks()
        }
    }

    // ── 구조 ────────────────────────────────────────────────

    fun parts(bookId: Long): List<BookPart> = db.query(
        "SELECT * FROM book_parts WHERE book_id=? ORDER BY idx", bookId) {
        BookPart(it.long("id"), it.long("book_id"), it.int("idx"), it.str("title")!!)
    }

    fun chapters(bookId: Long): List<BookChapter> = db.query(
        "SELECT * FROM book_chapters WHERE book_id=? ORDER BY idx", bookId, map = ::readChapter)

    fun segments(bookId: Long): List<BookSegment> = db.query(
        "SELECT * FROM book_segments WHERE book_id=? ORDER BY first_ord", bookId, map = ::readSegment)

    fun paragraphs(segmentIds: Collection<Long>): List<BookParagraph> {
        if (segmentIds.isEmpty()) return emptyList()
        return db.query(
            "SELECT * FROM book_paragraphs WHERE segment_id IN (${segmentIds.joinToString(",")}) ORDER BY segment_id, idx") {
            BookParagraph(it.long("segment_id"), it.int("idx"), it.int("kind"), it.str("text")!!, AnalysisState.of(it.int("state")), it.str("extra"))
        }
    }

    fun addPart(bookId: Long, index: Int, title: String): Long {
        val id = db.insert("book_parts", mapOf("book_id" to bookId, "idx" to index, "title" to title))
        db.bumpBooks()
        return id
    }

    /**
     * 목차를 먼저 넣는다(본문은 아직, ready=0). 장의 firstOrd는 앞 장들의 문단 수를 이어 붙여 정한다.
     * parts는 편 제목, chapters의 partIndex는 parts 안 번호(없으면 null). 넣은 장 목록을 돌려준다.
     */
    fun addOutline(bookId: Long, parts: List<String>, chapters: List<OutlineChapter>): List<BookChapter> {
        try {
            db.transaction {
                val partIds = parts.mapIndexed { i, t ->
                    db.insert("book_parts", mapOf("book_id" to bookId, "idx" to i, "title" to t))
                }
                var ord = 0
                chapters.forEachIndexed { i, c ->
                    db.insert("book_chapters", mapOf(
                        "book_id" to bookId, "part_id" to c.partIndex?.let { partIds[it] }, "idx" to i, "title" to c.title,
                        "first_ord" to ord, "para_count" to c.paragraphCount, "word_count" to c.wordCount, "ready" to 0,
                    ))
                    ord += c.paragraphCount
                }
            }
        } finally {
            db.bumpBooks()
        }
        return chapters(bookId)
    }

    /**
     * 장 하나의 본문을 넣는다: 약 [BookText.SEGMENT_WORDS]단어 조각으로 나눠 저장하고 ready=1.
     * 이미 들어 있던 본문(같은 장)은 지우고 다시 넣는다.
     */
    fun fillChapter(chapter: BookChapter, paragraphs: List<NewParagraph>) {
        val ranges = BookText.segment(paragraphs.map { it.text })
        db.transaction {
            db.delete("book_segments", "chapter_id=?", chapter.id)
            ranges.forEachIndexed { si, r ->
                val segId = db.insert("book_segments", mapOf(
                    "book_id" to chapter.bookId, "chapter_id" to chapter.id, "idx" to si,
                    "first_ord" to chapter.firstOrd + r.first, "para_count" to r.count(),
                    "word_count" to r.sumOf { BookText.wordCount(paragraphs[it].text) },
                ))
                for ((pi, p) in r.withIndex()) {
                    val para = paragraphs[p]
                    db.insert("book_paragraphs", mapOf(
                        "segment_id" to segId, "idx" to pi, "kind" to para.kind, "text" to para.text,
                        "state" to AnalysisState.PENDING.code, "extra" to para.extra,
                    ))
                }
            }
            db.exec("UPDATE book_chapters SET ready=1, para_count=?, word_count=? WHERE id=?",
                paragraphs.size, paragraphs.sumOf { BookText.wordCount(it.text) }, chapter.id)
        }
        db.bumpBooks()
    }

    /**
     * 장 하나를 목차와 본문까지 한 번에 만든다(성경처럼 처음 열 때 만드는 장).
     * firstOrd는 책 안 문단 순서의 시작값으로, 다른 장과 겹치지 않게 정한다(예: 장 번호 × 10,000).
     */
    fun addChapter(bookId: Long, partId: Long?, index: Int, title: String, firstOrd: Int, paragraphs: List<NewParagraph>): BookChapter {
        val id = db.insert("book_chapters", mapOf(
            "book_id" to bookId, "part_id" to partId, "idx" to index, "title" to title,
            "first_ord" to firstOrd, "para_count" to paragraphs.size, "word_count" to 0, "ready" to 0,
        ))
        val ch = BookChapter(id, bookId, partId, index, title, firstOrd, paragraphs.size, 0, false)
        fillChapter(ch, paragraphs)
        return ch.copy(ready = true)
    }

    /**
     * 본문 없는 장 자리(ready=0)만 만든다. 성경처럼 장을 처음 열 때 채우는 책은 권을 처음 열 때 모든 장을 이걸로 만들어 두면
     * 목차·"다음 장"·한번에 읽기가 동작하고, 읽기 화면이 그 장을 열기 직전에 BookSourceAdapter.ensureChapter → [fillChapter]를 부른다.
     */
    fun addChapterShell(bookId: Long, partId: Long?, index: Int, title: String, firstOrd: Int): Long {
        val id = db.insert("book_chapters", mapOf(
            "book_id" to bookId, "part_id" to partId, "idx" to index, "title" to title,
            "first_ord" to firstOrd, "para_count" to 0, "word_count" to 0, "ready" to 0,
        ))
        db.bumpBooks()
        return id
    }

    /** 받다가 앱이 꺼진 책(받는 중·넣는 중으로 남은 것)을 실패로 돌린다. 앱 시작 때 한 번. */
    fun failInterrupted() {
        db.exec("UPDATE books SET state=?, error=? WHERE state IN (?, ?)",
            BookState.FAILED.code, "중단됨", BookState.DOWNLOADING.code, BookState.IMPORTING.code)
    }

    data class OutlineChapter(val title: String, val partIndex: Int?, val paragraphCount: Int, val wordCount: Int)

    private fun readBook(c: SqlRow) = Book(
        id = c.long("id"), slug = c.str("slug")!!, source = c.str("source")!!, title = c.str("title")!!, author = c.str("author"),
        level = c.longOrNull("level")?.toInt(), wordCount = c.int("word_count"), state = BookState.of(c.int("state")),
        progress = c.float("progress"), error = c.str("error"), readMode = ReadMode.of(c.int("read_mode")),
        posChapter = c.int("pos_chapter"), posParagraph = c.int("pos_paragraph"), openedAt = c.longOrNull("opened_at"), addedAt = c.long("added_at"),
    )

    private fun readChapter(c: SqlRow) = BookChapter(
        id = c.long("id"), bookId = c.long("book_id"), partId = c.longOrNull("part_id"), index = c.int("idx"), title = c.str("title")!!,
        firstOrd = c.int("first_ord"), paragraphCount = c.int("para_count"), wordCount = c.int("word_count"), ready = c.int("ready") == 1,
        read = c.longOrNull("read_at") != null,
    )

    private fun readSegment(c: SqlRow) = BookSegment(
        id = c.long("id"), bookId = c.long("book_id"), chapterId = c.long("chapter_id"), index = c.int("idx"),
        firstOrd = c.int("first_ord"), paragraphCount = c.int("para_count"), wordCount = c.int("word_count"),
    )
}
