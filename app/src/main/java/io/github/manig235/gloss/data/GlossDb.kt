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
 * 스키마를 바꿀 때는 GlossSchema.VERSION을 올리고 GlossSchema.migrate에 단계를 추가한다.
 */
class GlossDb(context: Context) : SQLiteOpenHelper(context, "gloss.db", null, DB_VERSION) {

    val articlesVersion = MutableStateFlow(0L)
    val cardsVersion = MutableStateFlow(0L)
    /** 책 본문·받기 상태·책 문단 분석 결과. */
    val booksVersion = MutableStateFlow(0L)

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        GlossSchema.create { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 단계별 마이그레이션은 GlossSchema에 둔다(단위 테스트가 같은 SQL을 확인한다).
        GlossSchema.migrate(oldVersion, newVersion) { db.execSQL(it) }
    }

    fun bumpArticles() { articlesVersion.value++ }
    fun bumpBooks() { booksVersion.value++ }
    fun bumpCards() { cardsVersion.value++ }

    companion object {
        const val DB_VERSION = GlossSchema.VERSION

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
