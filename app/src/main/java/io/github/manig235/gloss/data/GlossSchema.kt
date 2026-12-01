package io.github.manig235.gloss.data

/**
 * DB 스키마 SQL(순수 문자열). [GlossDb]가 실행하고, 단위 테스트가 sqlite-jdbc로 같은 SQL을 돌려 마이그레이션을 확인한다.
 *
 * 새로 설치할 때도 v1을 만든 뒤 마이그레이션을 차례로 적용한다(새 설치와 업그레이드가 같은 스키마가 되게).
 */
object GlossSchema {
    const val VERSION = 4

    /** annotations와 cards가 공유하는 WordInfo 컬럼. */
    const val WORD_COLUMNS_DDL = """
              surface TEXT NOT NULL,
              lemma TEXT NOT NULL,
              is_phrase INTEGER NOT NULL,
              meaning_ko TEXT NOT NULL,
              pos TEXT,
              ipa TEXT,
              synonyms TEXT NOT NULL DEFAULT '[]',
              antonyms TEXT NOT NULL DEFAULT '[]',
              example_en TEXT,
              example_ko TEXT"""

    private const val WORD_COLUMNS = "surface, lemma, is_phrase, meaning_ko, pos, ipa, synonyms, antonyms, example_en, example_ko"

    /** v1(0.1.x) 스키마. 바꾸지 않는다. */
    val V1: List<String> = listOf(
        """
        CREATE TABLE articles (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          url TEXT NOT NULL UNIQUE,
          source_id TEXT NOT NULL,
          title TEXT NOT NULL,
          byline TEXT,
          published_at INTEGER,
          fetched_at INTEGER NOT NULL,
          read_at INTEGER
        )""",
        """
        CREATE TABLE paragraphs (
          article_id INTEGER NOT NULL REFERENCES articles(id) ON DELETE CASCADE,
          idx INTEGER NOT NULL,
          text TEXT NOT NULL,
          state INTEGER NOT NULL DEFAULT 0,
          PRIMARY KEY (article_id, idx)
        )""",
        """
        CREATE TABLE sentences (
          article_id INTEGER NOT NULL REFERENCES articles(id) ON DELETE CASCADE,
          paragraph_idx INTEGER NOT NULL,
          idx INTEGER NOT NULL,
          start INTEGER NOT NULL,
          "end" INTEGER NOT NULL,
          translation_ko TEXT,
          explanation_ko TEXT,
          PRIMARY KEY (article_id, paragraph_idx, idx)
        )""",
        """
        CREATE TABLE annotations (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          article_id INTEGER NOT NULL REFERENCES articles(id) ON DELETE CASCADE,
          paragraph_idx INTEGER NOT NULL,
          start INTEGER NOT NULL,
          "end" INTEGER NOT NULL,
          $WORD_COLUMNS_DDL
        )""",
        "CREATE INDEX annotations_para ON annotations(article_id, paragraph_idx)",
        """
        CREATE TABLE cards (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          $WORD_COLUMNS_DDL,
          sentence TEXT NOT NULL,
          answer_start INTEGER NOT NULL,
          answer_end INTEGER NOT NULL,
          article_id INTEGER REFERENCES articles(id) ON DELETE SET NULL,
          article_title TEXT,
          article_url TEXT,
          created_at INTEGER NOT NULL,
          due INTEGER NOT NULL,
          stability REAL NOT NULL DEFAULT 0,
          difficulty REAL NOT NULL DEFAULT 0,
          reps INTEGER NOT NULL DEFAULT 0,
          lapses INTEGER NOT NULL DEFAULT 0,
          state INTEGER NOT NULL DEFAULT 0,
          last_review INTEGER
        )""",
        "CREATE UNIQUE INDEX cards_lemma ON cards(lemma)",
        "CREATE INDEX cards_due ON cards(due)",
        """
        CREATE TABLE review_logs (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          card_id INTEGER NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
          reviewed_at INTEGER NOT NULL,
          rating INTEGER NOT NULL,
          typed TEXT NOT NULL,
          elapsed_ms INTEGER NOT NULL,
          hint_used INTEGER NOT NULL,
          typo INTEGER NOT NULL,
          kind TEXT NOT NULL DEFAULT 'quiz'
        )""",
        // 미리 분석 기준(흔한 단어 상위 N개 제외)을 나중에 자동 조정하려고 누른 기록만 쌓아 둔다.
        """
        CREATE TABLE taps (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          lemma TEXT NOT NULL,
          freq_rank INTEGER,
          pre_analyzed INTEGER NOT NULL,
          tapped_at INTEGER NOT NULL
        )""",
    )

    /**
     * v1 → v2: 책(소설·성경).
     * - 분석 결과 테이블(sentences·annotations)은 article_id 대신 문서 키(doc_kind, doc_id)를 쓴다.
     *   외래 키를 걸 수 없으니(문서 종류마다 부모 테이블이 다름) 지울 때는 트리거로 같이 지운다.
     * - taps에 문서 키, cards에 출처 종류·위치(책 slug, 장, 문단, 절, 표시 문구)를 더한다.
     * - 책 본문 테이블: books → book_parts(편, 선택) → book_chapters(장) → book_segments(조각) → book_paragraphs.
     */
    val V1_TO_V2: List<String> = listOf(
        """
        CREATE TABLE sentences_v2 (
          doc_kind INTEGER NOT NULL,
          doc_id INTEGER NOT NULL,
          paragraph_idx INTEGER NOT NULL,
          idx INTEGER NOT NULL,
          start INTEGER NOT NULL,
          "end" INTEGER NOT NULL,
          translation_ko TEXT,
          explanation_ko TEXT,
          PRIMARY KEY (doc_kind, doc_id, paragraph_idx, idx)
        )""",
        """INSERT INTO sentences_v2 (doc_kind, doc_id, paragraph_idx, idx, start, "end", translation_ko, explanation_ko)
           SELECT 0, article_id, paragraph_idx, idx, start, "end", translation_ko, explanation_ko FROM sentences""",
        "DROP TABLE sentences",
        "ALTER TABLE sentences_v2 RENAME TO sentences",
        """
        CREATE TABLE annotations_v2 (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          doc_kind INTEGER NOT NULL,
          doc_id INTEGER NOT NULL,
          paragraph_idx INTEGER NOT NULL,
          start INTEGER NOT NULL,
          "end" INTEGER NOT NULL,
          $WORD_COLUMNS_DDL
        )""",
        """INSERT INTO annotations_v2 (id, doc_kind, doc_id, paragraph_idx, start, "end", $WORD_COLUMNS)
           SELECT id, 0, article_id, paragraph_idx, start, "end", $WORD_COLUMNS FROM annotations""",
        "DROP TABLE annotations",
        "ALTER TABLE annotations_v2 RENAME TO annotations",
        "CREATE INDEX annotations_doc ON annotations(doc_kind, doc_id, paragraph_idx)",
        "ALTER TABLE taps ADD COLUMN doc_kind INTEGER",
        "ALTER TABLE taps ADD COLUMN doc_id INTEGER",
        // 카드 출처: source_kind 0 = 기사(기존 article_* 칸), 1 = 책. 책 카드는 article_title = 책 제목,
        // article_url = 책 페이지(소설: Standard Ebooks, 성경: 비움)를 같이 채워 CSV·공유가 그대로 동작한다.
        "ALTER TABLE cards ADD COLUMN source_kind INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE cards ADD COLUMN source_book TEXT",        // books.slug (책을 지워도 남는 값)
        "ALTER TABLE cards ADD COLUMN source_chapter INTEGER",  // book_chapters.idx
        "ALTER TABLE cards ADD COLUMN source_paragraph INTEGER", // 장 안 문단 번호
        "ALTER TABLE cards ADD COLUMN source_verse INTEGER",    // 성경 절(소설은 null)
        "ALTER TABLE cards ADD COLUMN source_label TEXT",       // 표시 문구 "Alice · 3장" / "Genesis 1:3"
        """
        CREATE TABLE books (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          slug TEXT NOT NULL UNIQUE,
          source TEXT NOT NULL,
          title TEXT NOT NULL,
          author TEXT,
          level INTEGER,
          word_count INTEGER NOT NULL DEFAULT 0,
          state INTEGER NOT NULL DEFAULT 0,
          progress REAL NOT NULL DEFAULT 0,
          error TEXT,
          read_mode INTEGER NOT NULL DEFAULT 0,
          pos_chapter INTEGER NOT NULL DEFAULT 0,
          pos_paragraph INTEGER NOT NULL DEFAULT 0,
          opened_at INTEGER,
          added_at INTEGER NOT NULL
        )""",
        """
        CREATE TABLE book_parts (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          book_id INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
          idx INTEGER NOT NULL,
          title TEXT NOT NULL,
          UNIQUE (book_id, idx)
        )""",
        """
        CREATE TABLE book_chapters (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          book_id INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
          part_id INTEGER REFERENCES book_parts(id) ON DELETE CASCADE,
          idx INTEGER NOT NULL,
          title TEXT NOT NULL,
          first_ord INTEGER NOT NULL,
          para_count INTEGER NOT NULL DEFAULT 0,
          word_count INTEGER NOT NULL DEFAULT 0,
          ready INTEGER NOT NULL DEFAULT 0,
          UNIQUE (book_id, idx)
        )""",
        """
        CREATE TABLE book_segments (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          book_id INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
          chapter_id INTEGER NOT NULL REFERENCES book_chapters(id) ON DELETE CASCADE,
          idx INTEGER NOT NULL,
          first_ord INTEGER NOT NULL,
          para_count INTEGER NOT NULL,
          word_count INTEGER NOT NULL
        )""",
        "CREATE INDEX book_segments_order ON book_segments(book_id, first_ord)",
        "CREATE INDEX book_segments_chapter ON book_segments(chapter_id, idx)",
        """
        CREATE TABLE book_paragraphs (
          segment_id INTEGER NOT NULL REFERENCES book_segments(id) ON DELETE CASCADE,
          idx INTEGER NOT NULL,
          kind INTEGER NOT NULL DEFAULT 0,
          text TEXT NOT NULL,
          state INTEGER NOT NULL DEFAULT 0,
          extra TEXT,
          PRIMARY KEY (segment_id, idx)
        )""",
        """
        CREATE TRIGGER articles_drop_analysis AFTER DELETE ON articles BEGIN
          DELETE FROM sentences WHERE doc_kind = 0 AND doc_id = OLD.id;
          DELETE FROM annotations WHERE doc_kind = 0 AND doc_id = OLD.id;
        END""",
        """
        CREATE TRIGGER book_segments_drop_analysis AFTER DELETE ON book_segments BEGIN
          DELETE FROM sentences WHERE doc_kind = 1 AND doc_id = OLD.id;
          DELETE FROM annotations WHERE doc_kind = 1 AND doc_id = OLD.id;
        END""",
    )

    /** v2 → v3: 장 "읽음"을 본문 유무(ready)와 따로 기록(끝까지 읽은 시각). */
    val V2_TO_V3: List<String> = listOf(
        "ALTER TABLE book_chapters ADD COLUMN read_at INTEGER",
    )

    /**
     * v3 → v4: 어려운 단어 자동 추가.
     * - annotations·cards에 난이도(level, CEFR "A1"…"C2"; 옛 행은 NULL).
     * - cards.auto: 앱이 자동으로 넣은 카드(1).
     * - known_words: "알아요"·"단어장에서 빼기"로 뺀 단어 — 다시 자동으로 넣지 않는다("단어장에 추가"를 누르면 지운다).
     * - auto_picks: 단위(기사 하나·책의 장 하나)마다 자동으로 고른 단어. 나중에 빼도 남겨 둬서 단위당 개수 상한을 지킨다.
     */
    val V3_TO_V4: List<String> = listOf(
        "ALTER TABLE annotations ADD COLUMN level TEXT",
        "ALTER TABLE cards ADD COLUMN level TEXT",
        "ALTER TABLE cards ADD COLUMN auto INTEGER NOT NULL DEFAULT 0",
        """
        CREATE TABLE known_words (
          lemma TEXT PRIMARY KEY,
          created_at INTEGER NOT NULL
        )""",
        """
        CREATE TABLE auto_picks (
          unit TEXT NOT NULL,
          lemma TEXT NOT NULL,
          created_at INTEGER NOT NULL,
          PRIMARY KEY (unit, lemma)
        )""",
    )

    /** [from] 버전 DB를 [to]까지 올리는 SQL을 차례로 [exec]에 넘긴다. */
    fun migrate(from: Int, to: Int, exec: (String) -> Unit) {
        var v = from
        while (v < to) {
            when (v) {
                1 -> V1_TO_V2.forEach(exec)
                2 -> V2_TO_V3.forEach(exec)
                3 -> V3_TO_V4.forEach(exec)
                else -> error("알 수 없는 DB 버전 $v")
            }
            v++
        }
    }

    /** 새 설치: v1을 만들고 최신까지 올린다. */
    fun create(exec: (String) -> Unit) {
        V1.forEach(exec)
        migrate(1, VERSION, exec)
    }
}
