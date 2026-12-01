package io.github.manig235.gloss.data

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray

/**
 * 플랫폼 독립 SQL 창구. 안드로이드는 [GlossDb](SQLiteOpenHelper), PC는 desktop/의 JDBC(sqlite-jdbc) 구현이 맡는다.
 * 저장소(ArticleStore·VocabStore·AnalysisStore·BookStore)는 이 계약만 쓴다(android.database에 기대지 않는다).
 *
 * 인자(args)는 String·Int·Long·Double·Float·null. 열 값(values)도 같고, Boolean은 넣지 않는다(0/1로 넣는다).
 */
interface SqlDb {
    /** 결과 없는 SQL(UPDATE·DELETE·PRAGMA 등). */
    fun exec(sql: String, vararg args: Any?)

    /** UPDATE/DELETE 후 바뀐 행 수가 필요할 때. */
    fun execUpdate(sql: String, vararg args: Any?): Int

    /** 한 행 넣고 rowid를 돌려준다. 실패하면 예외. [replace]면 INSERT OR REPLACE. */
    fun insert(table: String, values: Map<String, Any?>, replace: Boolean = false): Long

    /** `UPDATE table SET … WHERE where`. 바뀐 행 수. */
    fun update(table: String, values: Map<String, Any?>, where: String, vararg args: Any?): Int

    /** `DELETE FROM table WHERE where`. 지운 행 수. */
    fun delete(table: String, where: String, vararg args: Any?): Int

    /** 행마다 [map]을 불러 목록으로. */
    fun <T> query(sql: String, vararg args: Any?, map: (SqlRow) -> T): List<T>

    /** [block]을 트랜잭션 하나로(예외면 되돌림). 중첩되면 바깥 트랜잭션에 합친다. */
    fun <T> transaction(block: () -> T): T
}

/** 결과 한 행. 열 이름 또는 0부터 세는 위치로 읽는다. */
interface SqlRow {
    fun isNull(col: String): Boolean
    fun str(col: String): String?
    fun int(col: String): Int
    fun long(col: String): Long
    fun dbl(col: String): Double
    fun isNull(index: Int): Boolean
    fun str(index: Int): String?
    fun int(index: Int): Int
    fun long(index: Int): Long

    fun longOrNull(col: String): Long? = if (isNull(col)) null else long(col)
    fun float(col: String): Float = dbl(col).toFloat()
}

/** 첫 행 첫 칸(정수). 행이 없거나 NULL이면 null. */
fun SqlDb.longOrNull(sql: String, vararg args: Any?): Long? =
    query(sql, *args) { if (it.isNull(0)) null else it.long(0) }.firstOrNull()

fun SqlDb.count(sql: String, vararg args: Any?): Int = query(sql, *args) { it.int(0) }.firstOrNull() ?: 0

/**
 * Gloss 데이터베이스 공통 부분: SQL 창구 + 테이블 그룹별 변경 알림.
 *
 * 변경 알림: 테이블 그룹마다 버전 카운터([MutableStateFlow])가 있다. 쓰기 함수가 올리고,
 * 화면은 `version.collect { 다시 읽기 }` 식으로 관찰한다.
 *
 * 스키마를 바꿀 때는 GlossSchema.VERSION을 올리고 GlossSchema.migrate에 단계를 추가한다(안드로이드·PC가 같은 SQL을 쓴다).
 */
abstract class GlossDatabase : SqlDb {
    val articlesVersion = MutableStateFlow(0L)
    val cardsVersion = MutableStateFlow(0L)
    /** 책 본문·받기 상태·책 문단 분석 결과. */
    val booksVersion = MutableStateFlow(0L)

    fun bumpArticles() { articlesVersion.value++ }
    fun bumpBooks() { booksVersion.value++ }
    fun bumpCards() { cardsVersion.value++ }

    companion object {
        const val DB_VERSION = GlossSchema.VERSION

        fun putWord(v: MutableMap<String, Any?>, w: WordInfo) {
            v["surface"] = w.surface
            v["lemma"] = w.lemma
            v["is_phrase"] = if (w.isPhrase) 1 else 0
            v["meaning_ko"] = w.meaningKo
            v["pos"] = w.pos
            v["ipa"] = w.ipa
            v["synonyms"] = JSONArray(w.synonyms).toString()
            v["antonyms"] = JSONArray(w.antonyms).toString()
            v["example_en"] = w.exampleEn
            v["example_ko"] = w.exampleKo
            v["level"] = w.level
        }

        fun readWord(c: SqlRow) = WordInfo(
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
            level = c.str("level"),
        )

        private fun jsonList(s: String?): List<String> {
            if (s.isNullOrBlank()) return emptyList()
            val a = JSONArray(s)
            return List(a.length()) { a.getString(it) }
        }
    }
}
