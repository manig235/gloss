package io.github.manig235.gloss.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

/**
 * 폰 안의 유일한 저장소(서버 없음). Room 대신 SQLiteOpenHelper를 쓴다(빌드 단순화).
 *
 * 변경 알림: 테이블 그룹마다 [StateFlow] 버전 카운터가 있다. 쓰기 함수가 올리고,
 * 화면은 `version.collect { 다시 읽기 }` 식으로 관찰한다.
 *
 * 스키마를 바꿀 때는 DB_VERSION을 올리고 onUpgrade에 마이그레이션을 추가한다.
 */
class GlossDb(context: Context) : SQLiteOpenHelper(context, "gloss.db", null, DB_VERSION) {

    val articlesVersion = MutableStateFlow(0L)
    val cardsVersion = MutableStateFlow(0L)

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE articles (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              url TEXT NOT NULL UNIQUE,
              source_id TEXT NOT NULL,
              title TEXT NOT NULL,
              byline TEXT,
              published_at INTEGER,
              fetched_at INTEGER NOT NULL,
              read_at INTEGER
            )""")
        db.execSQL("""
            CREATE TABLE paragraphs (
              article_id INTEGER NOT NULL REFERENCES articles(id) ON DELETE CASCADE,
              idx INTEGER NOT NULL,
              text TEXT NOT NULL,
              state INTEGER NOT NULL DEFAULT 0,
              PRIMARY KEY (article_id, idx)
            )""")
        db.execSQL("""
            CREATE TABLE sentences (
              article_id INTEGER NOT NULL REFERENCES articles(id) ON DELETE CASCADE,
              paragraph_idx INTEGER NOT NULL,
              idx INTEGER NOT NULL,
              start INTEGER NOT NULL,
              "end" INTEGER NOT NULL,
              translation_ko TEXT,
              explanation_ko TEXT,
              PRIMARY KEY (article_id, paragraph_idx, idx)
            )""")
        db.execSQL("""
            CREATE TABLE annotations (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              article_id INTEGER NOT NULL REFERENCES articles(id) ON DELETE CASCADE,
              paragraph_idx INTEGER NOT NULL,
              start INTEGER NOT NULL,
              "end" INTEGER NOT NULL,
              ${WORD_COLUMNS_DDL}
            )""")
        db.execSQL("CREATE INDEX annotations_para ON annotations(article_id, paragraph_idx)")
        db.execSQL("""
            CREATE TABLE cards (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              ${WORD_COLUMNS_DDL},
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
            )""")
        db.execSQL("CREATE UNIQUE INDEX cards_lemma ON cards(lemma)")
        db.execSQL("CREATE INDEX cards_due ON cards(due)")
        db.execSQL("""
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
            )""")
        // 미리 분석 기준(흔한 단어 상위 N개 제외)을 나중에 자동 조정하려고 누른 기록만 쌓아 둔다.
        db.execSQL("""
            CREATE TABLE taps (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              lemma TEXT NOT NULL,
              freq_rank INTEGER,
              pre_analyzed INTEGER NOT NULL,
              tapped_at INTEGER NOT NULL
            )""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1이 첫 스키마. 이후 버전부터 여기에 단계별 마이그레이션을 추가한다.
    }

    fun bumpArticles() { articlesVersion.value++ }
    fun bumpCards() { cardsVersion.value++ }

    companion object {
        const val DB_VERSION = 1

        /** annotations와 cards가 공유하는 WordInfo 컬럼. */
        private const val WORD_COLUMNS_DDL = """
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

        fun putWord(v: ContentValues, w: WordInfo) {
            v.put("surface", w.surface)
            v.put("lemma", w.lemma)
            v.put("is_phrase", if (w.isPhrase) 1 else 0)
            v.put("meaning_ko", w.meaningKo)
            v.put("pos", w.pos)
            v.put("ipa", w.ipa)
            v.put("synonyms", JSONArray(w.synonyms).toString())
            v.put("antonyms", JSONArray(w.antonyms).toString())
            v.put("example_en", w.exampleEn)
            v.put("example_ko", w.exampleKo)
        }

        fun readWord(c: Cursor) = WordInfo(
            surface = c.str("surface")!!,
            lemma = c.str("lemma")!!,
            isPhrase = c.int("is_phrase") == 1,
            meaningKo = c.str("meaning_ko")!!,
            pos = c.str("pos"),
            ipa = c.str("ipa"),
            synonyms = jsonList(c.str("synonyms")),
            antonyms = jsonList(c.str("antonyms")),
            exampleEn = c.str("example_en"),
            exampleKo = c.str("example_ko"),
        )

        private fun jsonList(s: String?): List<String> {
            if (s.isNullOrBlank()) return emptyList()
            val a = JSONArray(s)
            return List(a.length()) { a.getString(it) }
        }
    }
}

internal fun Cursor.str(col: String): String? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getString(it) }
internal fun Cursor.int(col: String): Int = getInt(getColumnIndexOrThrow(col))
internal fun Cursor.long(col: String): Long = getLong(getColumnIndexOrThrow(col))
internal fun Cursor.longOrNull(col: String): Long? = getColumnIndexOrThrow(col).let { if (isNull(it)) null else getLong(it) }
internal fun Cursor.dbl(col: String): Double = getDouble(getColumnIndexOrThrow(col))

internal inline fun <T> Cursor.mapAll(f: (Cursor) -> T): List<T> = use { c ->
    val out = ArrayList<T>(c.count)
    while (c.moveToNext()) out += f(c)
    out
}
