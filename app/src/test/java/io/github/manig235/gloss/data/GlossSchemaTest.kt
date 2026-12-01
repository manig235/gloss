package io.github.manig235.gloss.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/** GlossSchema SQL을 실제 SQLite(sqlite-jdbc)로 돌려 v1 → v2 마이그레이션과 새 설치를 확인한다. */
class GlossSchemaTest {
    private lateinit var db: Connection

    @Before fun open() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("PRAGMA foreign_keys = ON")
    }

    @After fun close() = db.close()

    private fun exec(sql: String) { db.createStatement().use { it.execute(sql) } }
    private fun long(sql: String): Long = db.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getLong(1) } }
    private fun str(sql: String): String? = db.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getString(1) } }
    private fun columns(table: String): Set<String> = db.createStatement().use { st ->
        st.executeQuery("PRAGMA table_info($table)").use { rs -> buildSet { while (rs.next()) add(rs.getString("name")) } }
    }

    private fun seedV1() {
        GlossSchema.V1.forEach(::exec)
        exec("INSERT INTO articles (id, url, source_id, title, fetched_at) VALUES (5, 'https://x/a', 'web', 'A', 1)")
        exec("INSERT INTO paragraphs (article_id, idx, text, state) VALUES (5, 0, 'Hello world.', 2)")
        exec("""INSERT INTO sentences (article_id, paragraph_idx, idx, start, "end", translation_ko) VALUES (5, 0, 0, 0, 12, '안녕')""")
        exec("""INSERT INTO annotations (id, article_id, paragraph_idx, start, "end", surface, lemma, is_phrase, meaning_ko) VALUES (9, 5, 0, 6, 11, 'world', 'world', 0, '세계')""")
        exec("""INSERT INTO cards (surface, lemma, is_phrase, meaning_ko, sentence, answer_start, answer_end, article_id, article_title, article_url, created_at, due)
                VALUES ('world', 'world', 0, '세계', 'Hello world.', 6, 11, 5, 'A', 'https://x/a', 1, 2)""")
        exec("INSERT INTO taps (lemma, pre_analyzed, tapped_at) VALUES ('world', 1, 3)")
    }

    @Test fun v1ToV2_keepsArticleData() {
        seedV1()
        GlossSchema.migrate(1, 2, ::exec)

        assertEquals(1L, long("SELECT COUNT(*) FROM sentences WHERE doc_kind=0 AND doc_id=5 AND translation_ko='안녕'"))
        assertEquals(1L, long("SELECT COUNT(*) FROM annotations WHERE id=9 AND doc_kind=0 AND doc_id=5 AND lemma='world'"))
        assertEquals(0L, long("SELECT source_kind FROM cards WHERE lemma='world'"))
        assertEquals("https://x/a", str("SELECT article_url FROM cards WHERE lemma='world'"))
        assertEquals(1L, long("SELECT COUNT(*) FROM taps WHERE doc_kind IS NULL"))
        assertEquals(1L, long("SELECT COUNT(*) FROM paragraphs WHERE article_id=5"))
        // 새 annotation id는 기존 id 다음부터(AUTOINCREMENT 유지).
        exec("""INSERT INTO annotations (doc_kind, doc_id, paragraph_idx, start, "end", surface, lemma, is_phrase, meaning_ko) VALUES (0, 5, 0, 0, 5, 'Hello', 'hello', 0, '안녕')""")
        assertEquals(10L, long("SELECT MAX(id) FROM annotations"))

        // 기사를 지우면 트리거가 분석 결과를 같이 지운다. 카드는 남는다(article_id만 NULL).
        exec("DELETE FROM articles WHERE id=5")
        assertEquals(0L, long("SELECT COUNT(*) FROM sentences"))
        assertEquals(0L, long("SELECT COUNT(*) FROM annotations"))
        assertEquals(1L, long("SELECT COUNT(*) FROM cards WHERE article_id IS NULL"))
    }

    @Test fun deletingBook_removesBodyAndAnalysis_keepsCards() {
        GlossSchema.create(::exec)
        exec("INSERT INTO books (id, slug, source, title, added_at) VALUES (1, 'a/b', 'se', 'B', 0)")
        exec("INSERT INTO book_parts (id, book_id, idx, title) VALUES (1, 1, 0, 'P')")
        exec("INSERT INTO book_chapters (id, book_id, part_id, idx, title, first_ord, para_count) VALUES (1, 1, 1, 0, 'C', 0, 1)")
        exec("INSERT INTO book_segments (id, book_id, chapter_id, idx, first_ord, para_count, word_count) VALUES (3, 1, 1, 0, 0, 1, 2)")
        exec("INSERT INTO book_paragraphs (segment_id, idx, text) VALUES (3, 0, 'Hi there.')")
        exec("""INSERT INTO sentences (doc_kind, doc_id, paragraph_idx, idx, start, "end") VALUES (1, 3, 0, 0, 0, 9)""")
        // 같은 id의 기사 분석 결과는 건드리지 않아야 한다.
        exec("""INSERT INTO sentences (doc_kind, doc_id, paragraph_idx, idx, start, "end") VALUES (0, 3, 0, 0, 0, 9)""")
        exec("""INSERT INTO annotations (doc_kind, doc_id, paragraph_idx, start, "end", surface, lemma, is_phrase, meaning_ko) VALUES (1, 3, 0, 0, 2, 'Hi', 'hi', 0, '안녕')""")
        exec("""INSERT INTO cards (surface, lemma, is_phrase, meaning_ko, sentence, answer_start, answer_end, created_at, due, source_kind, source_book, source_chapter, source_paragraph, source_label)
                VALUES ('Hi', 'hi', 0, '안녕', 'Hi there.', 0, 2, 1, 2, 1, 'a/b', 0, 0, 'B · 1장')""")

        exec("DELETE FROM books WHERE id=1")
        assertEquals(0L, long("SELECT COUNT(*) FROM book_chapters"))
        assertEquals(0L, long("SELECT COUNT(*) FROM book_paragraphs"))
        assertEquals(0L, long("SELECT COUNT(*) FROM sentences WHERE doc_kind=1"))
        assertEquals(1L, long("SELECT COUNT(*) FROM sentences WHERE doc_kind=0"))
        assertEquals(0L, long("SELECT COUNT(*) FROM annotations"))
        assertEquals("B · 1장", str("SELECT source_label FROM cards WHERE lemma='hi'"))
    }

    @Test fun v2ToV3_addsReadAt_keepsChapters() {
        GlossSchema.V1.forEach(::exec)
        GlossSchema.migrate(1, 2, ::exec)
        exec("INSERT INTO books (id, slug, source, title, added_at) VALUES (1, 'a/b', 'se', 'B', 0)")
        exec("INSERT INTO book_chapters (id, book_id, idx, title, first_ord, para_count, ready) VALUES (1, 1, 0, 'C', 0, 1, 1)")
        GlossSchema.migrate(2, 3, ::exec)
        assert("read_at" in columns("book_chapters"))
        // 본문이 들어 있어도(ready=1) 읽음은 아니다.
        assertEquals(1L, long("SELECT COUNT(*) FROM book_chapters WHERE ready=1 AND read_at IS NULL"))
    }

    @Test fun v3ToV4_addsLevelAutoAndKnownWords_keepsCards() {
        seedV1()
        GlossSchema.migrate(1, 3, ::exec)
        GlossSchema.migrate(3, 4, ::exec)
        assert("level" in columns("annotations"))
        assert("level" in columns("cards") && "auto" in columns("cards"))
        // 원래 카드는 손으로 넣은 카드(auto=0), 난이도 없음.
        assertEquals(0L, long("SELECT auto FROM cards WHERE lemma='world'"))
        assertEquals(null, str("SELECT level FROM cards WHERE lemma='world'"))
        exec("INSERT INTO known_words (lemma, created_at) VALUES ('world', 1)")
        exec("INSERT INTO auto_picks (unit, lemma, created_at) VALUES ('article:5', 'world', 1)")
        // 같은 단위·단어는 한 줄만.
        exec("INSERT OR REPLACE INTO auto_picks (unit, lemma, created_at) VALUES ('article:5', 'world', 2)")
        assertEquals(1L, long("SELECT COUNT(*) FROM auto_picks WHERE unit='article:5'"))
        assertEquals(1L, long("SELECT COUNT(*) FROM known_words"))
    }

    @Test fun freshInstallMatchesMigratedSchema() {
        GlossSchema.create(::exec)
        val fresh = listOf("sentences", "annotations", "cards", "taps", "books", "book_chapters", "book_segments", "book_paragraphs", "known_words", "auto_picks").associateWith(::columns)
        db.close(); open()
        seedV1(); GlossSchema.migrate(1, GlossSchema.VERSION, ::exec)
        val migrated = fresh.keys.associateWith(::columns)
        assertEquals(fresh, migrated)
    }
}
