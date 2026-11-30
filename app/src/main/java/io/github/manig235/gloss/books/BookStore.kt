package io.github.manig235.gloss.books

import android.content.ContentValues
import android.database.Cursor
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.GlossDb
import io.github.manig235.gloss.data.int
import io.github.manig235.gloss.data.long
import io.github.manig235.gloss.data.longOrNull
import io.github.manig235.gloss.data.mapAll
import io.github.manig235.gloss.data.str

/**
 * 책 본문 저장(books, book_parts, book_chapters, book_segments, book_paragraphs). 쓰기 후 [GlossDb.bumpBooks].
 * 분석 결과는 [io.github.manig235.gloss.data.AnalysisStore]가 문서 키 DocKey.bookSegment(조각 id)로 저장한다.
 */
class BookStore(private val db: GlossDb) {

    // ── 책 ──────────────────────────────────────────────────

    fun all(): List<Book> = db.readableDatabase.rawQuery("SELECT * FROM books ORDER BY added_at", null).mapAll(::readBook)
    fun get(id: Long): Book? = db.readableDatabase.rawQuery("SELECT * FROM books WHERE id=?", arrayOf(id.toString())).mapAll(::readBook).firstOrNull()
    fun bySlug(slug: String): Book? = db.readableDatabase.rawQuery("SELECT * FROM books WHERE slug=?", arrayOf(slug)).mapAll(::readBook).firstOrNull()

    /** 가장 최근에 연 책(이어 읽기). */
    fun recentlyOpened(limit: Int = 3): List<Book> = db.readableDatabase.rawQuery(
        "SELECT * FROM books WHERE opened_at IS NOT NULL ORDER BY opened_at DESC LIMIT ?", arrayOf(limit.toString())).mapAll(::readBook)

    /** 책 행이 없으면 만든다. 있으면 그대로 두고 id를 돌려준다. */
    fun ensureBook(slug: String, source: String, title: String, author: String?, level: Int?, state: BookState = BookState.NONE): Long {
        bySlug(slug)?.let { return it.id }
        val id = db.writableDatabase.insertOrThrow("books", null, ContentValues().apply {
            put("slug", slug); put("source", source); put("title", title); put("author", author); put("level", level)
            put("state", state.code); put("added_at", System.currentTimeMillis())
        })
        db.bumpBooks()
        return id
    }

    fun setState(id: Long, state: BookState, progress: Float = 0f, error: String? = null) {
        db.writableDatabase.update("books", ContentValues().apply {
            put("state", state.code); put("progress", progress); put("error", error)
        }, "id=?", arrayOf(id.toString()))
        db.bumpBooks()
    }

    fun setWordCount(id: Long, words: Int) {
        db.writableDatabase.execSQL("UPDATE books SET word_count=? WHERE id=?", arrayOf<Any>(words, id))
    }

    fun setReadMode(id: Long, mode: ReadMode) {
        db.writableDatabase.execSQL("UPDATE books SET read_mode=? WHERE id=?", arrayOf<Any>(mode.code, id))
        db.bumpBooks()
    }

    /** 읽던 위치(두 모드 공통). 스크롤마다 불리므로 버전은 올리지 않는다(홈은 돌아올 때 다시 읽는다). */
    fun savePosition(id: Long, chapter: Int, paragraph: Int) {
        db.writableDatabase.execSQL("UPDATE books SET pos_chapter=?, pos_paragraph=?, opened_at=? WHERE id=?",
            arrayOf<Any>(chapter, paragraph, System.currentTimeMillis(), id))
    }

    /** 끝까지 읽은 장 표시(이미 읽은 장은 그대로). 새로 표시한 장이 있으면 버전을 올린다(장 격자·목차가 다시 읽게). */
    fun markRead(chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        val n = db.writableDatabase.compileStatement(
            "UPDATE book_chapters SET read_at=? WHERE read_at IS NULL AND id IN (${chapterIds.joinToString(",")})").use {
            it.bindLong(1, System.currentTimeMillis())
            it.executeUpdateDelete()
        }
        if (n > 0) db.bumpBooks()
    }

    fun touchOpened(id: Long) {
        db.writableDatabase.execSQL("UPDATE books SET opened_at=? WHERE id=?", arrayOf<Any>(System.currentTimeMillis(), id))
        db.bumpBooks()
    }

    /** 책 삭제: 본문·분석 결과(트리거)를 지운다. 카드는 문장을 따로 들고 있어 남는다. */
    fun delete(id: Long) {
        db.writableDatabase.delete("books", "id=?", arrayOf(id.toString()))
        db.bumpBooks()
    }

    /** 본문만 비운다(다시 받기 전). 책 행·읽던 위치는 남긴다. */
    fun clearContent(id: Long) {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            w.delete("book_chapters", "book_id=?", arrayOf(id.toString()))
            w.delete("book_parts", "book_id=?", arrayOf(id.toString()))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
            db.bumpBooks()
        }
    }

    // ── 구조 ────────────────────────────────────────────────

    fun parts(bookId: Long): List<BookPart> = db.readableDatabase.rawQuery(
        "SELECT * FROM book_parts WHERE book_id=? ORDER BY idx", arrayOf(bookId.toString())).mapAll {
        BookPart(it.long("id"), it.long("book_id"), it.int("idx"), it.str("title")!!)
    }

    fun chapters(bookId: Long): List<BookChapter> = db.readableDatabase.rawQuery(
        "SELECT * FROM book_chapters WHERE book_id=? ORDER BY idx", arrayOf(bookId.toString())).mapAll(::readChapter)

    fun segments(bookId: Long): List<BookSegment> = db.readableDatabase.rawQuery(
        "SELECT * FROM book_segments WHERE book_id=? ORDER BY first_ord", arrayOf(bookId.toString())).mapAll(::readSegment)

    fun paragraphs(segmentIds: Collection<Long>): List<BookParagraph> {
        if (segmentIds.isEmpty()) return emptyList()
        return db.readableDatabase.rawQuery(
            "SELECT * FROM book_paragraphs WHERE segment_id IN (${segmentIds.joinToString(",")}) ORDER BY segment_id, idx", null).mapAll {
            BookParagraph(it.long("segment_id"), it.int("idx"), it.int("kind"), it.str("text")!!, AnalysisState.of(it.int("state")), it.str("extra"))
        }
    }

    fun addPart(bookId: Long, index: Int, title: String): Long {
        val id = db.writableDatabase.insertOrThrow("book_parts", null, ContentValues().apply {
            put("book_id", bookId); put("idx", index); put("title", title)
        })
        db.bumpBooks()
        return id
    }

    /**
     * 목차를 먼저 넣는다(본문은 아직, ready=0). 장의 firstOrd는 앞 장들의 문단 수를 이어 붙여 정한다.
     * parts는 편 제목, chapters의 partIndex는 parts 안 번호(없으면 null). 넣은 장 목록을 돌려준다.
     */
    fun addOutline(bookId: Long, parts: List<String>, chapters: List<OutlineChapter>): List<BookChapter> {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            val partIds = parts.mapIndexed { i, t ->
                w.insertOrThrow("book_parts", null, ContentValues().apply { put("book_id", bookId); put("idx", i); put("title", t) })
            }
            var ord = 0
            chapters.forEachIndexed { i, c ->
                w.insertOrThrow("book_chapters", null, ContentValues().apply {
                    put("book_id", bookId); put("part_id", c.partIndex?.let { partIds[it] }); put("idx", i); put("title", c.title)
                    put("first_ord", ord); put("para_count", c.paragraphCount); put("word_count", c.wordCount); put("ready", 0)
                })
                ord += c.paragraphCount
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
            db.bumpBooks()
        }
        return chapters(bookId)
    }

    /**
     * 장 하나의 본문을 넣는다: 약 [BookText.SEGMENT_WORDS]단어 조각으로 나눠 저장하고 ready=1.
     * 이미 들어 있던 본문(같은 장)은 지우고 다시 넣는다.
     */
    fun fillChapter(chapter: BookChapter, paragraphs: List<NewParagraph>) {
        val w = db.writableDatabase
        val ranges = BookText.segment(paragraphs.map { it.text })
        w.beginTransaction()
        try {
            w.delete("book_segments", "chapter_id=?", arrayOf(chapter.id.toString()))
            ranges.forEachIndexed { si, r ->
                val segId = w.insertOrThrow("book_segments", null, ContentValues().apply {
                    put("book_id", chapter.bookId); put("chapter_id", chapter.id); put("idx", si)
                    put("first_ord", chapter.firstOrd + r.first); put("para_count", r.count())
                    put("word_count", r.sumOf { BookText.wordCount(paragraphs[it].text) })
                })
                for ((pi, p) in r.withIndex()) {
                    val para = paragraphs[p]
                    w.insertOrThrow("book_paragraphs", null, ContentValues().apply {
                        put("segment_id", segId); put("idx", pi); put("kind", para.kind); put("text", para.text)
                        put("state", AnalysisState.PENDING.code); put("extra", para.extra)
                    })
                }
            }
            w.execSQL("UPDATE book_chapters SET ready=1, para_count=?, word_count=? WHERE id=?",
                arrayOf<Any>(paragraphs.size, paragraphs.sumOf { BookText.wordCount(it.text) }, chapter.id))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        db.bumpBooks()
    }

    /**
     * 장 하나를 목차와 본문까지 한 번에 만든다(성경처럼 처음 열 때 만드는 장).
     * firstOrd는 책 안 문단 순서의 시작값으로, 다른 장과 겹치지 않게 정한다(예: 장 번호 × 10,000).
     */
    fun addChapter(bookId: Long, partId: Long?, index: Int, title: String, firstOrd: Int, paragraphs: List<NewParagraph>): BookChapter {
        val id = db.writableDatabase.insertOrThrow("book_chapters", null, ContentValues().apply {
            put("book_id", bookId); put("part_id", partId); put("idx", index); put("title", title)
            put("first_ord", firstOrd); put("para_count", paragraphs.size); put("word_count", 0); put("ready", 0)
        })
        val ch = BookChapter(id, bookId, partId, index, title, firstOrd, paragraphs.size, 0, false)
        fillChapter(ch, paragraphs)
        return ch.copy(ready = true)
    }

    /**
     * 본문 없는 장 자리(ready=0)만 만든다. 성경처럼 장을 처음 열 때 채우는 책은 권을 처음 열 때 모든 장을 이걸로 만들어 두면
     * 목차·"다음 장"·한번에 읽기가 동작하고, 읽기 화면이 그 장을 열기 직전에 BookSourceAdapter.ensureChapter → [fillChapter]를 부른다.
     */
    fun addChapterShell(bookId: Long, partId: Long?, index: Int, title: String, firstOrd: Int): Long {
        val id = db.writableDatabase.insertOrThrow("book_chapters", null, ContentValues().apply {
            put("book_id", bookId); put("part_id", partId); put("idx", index); put("title", title)
            put("first_ord", firstOrd); put("para_count", 0); put("word_count", 0); put("ready", 0)
        })
        db.bumpBooks()
        return id
    }

    /** 받다가 앱이 꺼진 책(받는 중·넣는 중으로 남은 것)을 실패로 돌린다. 앱 시작 때 한 번. */
    fun failInterrupted() {
        db.writableDatabase.execSQL("UPDATE books SET state=?, error=? WHERE state IN (?, ?)",
            arrayOf<Any>(BookState.FAILED.code, "중단됨", BookState.DOWNLOADING.code, BookState.IMPORTING.code))
    }

    data class OutlineChapter(val title: String, val partIndex: Int?, val paragraphCount: Int, val wordCount: Int)

    private fun readBook(c: Cursor) = Book(
        id = c.long("id"), slug = c.str("slug")!!, source = c.str("source")!!, title = c.str("title")!!, author = c.str("author"),
        level = c.longOrNull("level")?.toInt(), wordCount = c.int("word_count"), state = BookState.of(c.int("state")),
        progress = c.getFloat(c.getColumnIndexOrThrow("progress")), error = c.str("error"), readMode = ReadMode.of(c.int("read_mode")),
        posChapter = c.int("pos_chapter"), posParagraph = c.int("pos_paragraph"), openedAt = c.longOrNull("opened_at"), addedAt = c.long("added_at"),
    )

    private fun readChapter(c: Cursor) = BookChapter(
        id = c.long("id"), bookId = c.long("book_id"), partId = c.longOrNull("part_id"), index = c.int("idx"), title = c.str("title")!!,
        firstOrd = c.int("first_ord"), paragraphCount = c.int("para_count"), wordCount = c.int("word_count"), ready = c.int("ready") == 1,
        read = c.longOrNull("read_at") != null,
    )

    private fun readSegment(c: Cursor) = BookSegment(
        id = c.long("id"), bookId = c.long("book_id"), chapterId = c.long("chapter_id"), index = c.int("idx"),
        firstOrd = c.int("first_ord"), paragraphCount = c.int("para_count"), wordCount = c.int("word_count"),
    )
}
