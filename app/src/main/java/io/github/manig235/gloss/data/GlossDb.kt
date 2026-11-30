package io.github.manig235.gloss.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 폰 안의 유일한 저장소(서버 없음). Room 대신 SQLiteOpenHelper를 쓴다(빌드 단순화).
 * 저장소들이 쓰는 SQL 창구([SqlDb])와 변경 알림은 [GlossDatabase](공통)에 있다. PC는 desktop/의 JDBC 구현을 쓴다.
 *
 * 스키마를 바꿀 때는 GlossSchema.VERSION을 올리고 GlossSchema.migrate에 단계를 추가한다.
 */
class GlossDb(context: Context) : GlossDatabase() {

    private val helper = object : SQLiteOpenHelper(context, "gloss.db", null, DB_VERSION) {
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
    }

    /** 디버그 도구용 직접 접근(앱 코드는 [SqlDb] 함수를 쓴다). */
    val writableDatabase: SQLiteDatabase get() = helper.writableDatabase
    val readableDatabase: SQLiteDatabase get() = helper.readableDatabase

    override fun exec(sql: String, vararg args: Any?) {
        if (args.isEmpty()) writableDatabase.execSQL(sql) else writableDatabase.execSQL(sql, args)
    }

    override fun execUpdate(sql: String, vararg args: Any?): Int =
        writableDatabase.compileStatement(sql).use { st ->
            args.forEachIndexed { i, v -> DatabaseUtils.bindObjectToProgram(st, i + 1, v) }
            st.executeUpdateDelete()
        }

    override fun insert(table: String, values: Map<String, Any?>, replace: Boolean): Long {
        val cv = values.toContentValues()
        return if (replace) writableDatabase.insertWithOnConflict(table, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        else writableDatabase.insertOrThrow(table, null, cv)
    }

    override fun update(table: String, values: Map<String, Any?>, where: String, vararg args: Any?): Int =
        writableDatabase.update(table, values.toContentValues(), where, args.strings())

    override fun delete(table: String, where: String, vararg args: Any?): Int =
        writableDatabase.delete(table, where, args.strings())

    override fun <T> query(sql: String, vararg args: Any?, map: (SqlRow) -> T): List<T> =
        readableDatabase.rawQuery(sql, args.strings()).use { c ->
            val row = CursorRow(c)
            val out = ArrayList<T>(c.count)
            while (c.moveToNext()) out += map(row)
            out
        }

    override fun <T> transaction(block: () -> T): T {
        val w = writableDatabase
        w.beginTransaction()
        try {
            val result = block()
            w.setTransactionSuccessful()
            return result
        } finally {
            w.endTransaction()
        }
    }

    private class CursorRow(private val c: Cursor) : SqlRow {
        private fun i(col: String) = c.getColumnIndexOrThrow(col)
        override fun isNull(col: String) = c.isNull(i(col))
        override fun str(col: String): String? = i(col).let { if (c.isNull(it)) null else c.getString(it) }
        override fun int(col: String) = c.getInt(i(col))
        override fun long(col: String) = c.getLong(i(col))
        override fun dbl(col: String) = c.getDouble(i(col))
        override fun isNull(index: Int) = c.isNull(index)
        override fun str(index: Int): String? = if (c.isNull(index)) null else c.getString(index)
        override fun int(index: Int) = c.getInt(index)
        override fun long(index: Int) = c.getLong(index)
    }

    private companion object {
        fun Array<out Any?>.strings(): Array<String>? = if (isEmpty()) null else Array(size) { this[it].toString() }

        fun Map<String, Any?>.toContentValues() = ContentValues(size).also { cv ->
            for ((k, v) in this) when (v) {
                null -> cv.putNull(k)
                is String -> cv.put(k, v)
                is Int -> cv.put(k, v)
                is Long -> cv.put(k, v)
                is Double -> cv.put(k, v)
                is Float -> cv.put(k, v)
                is Boolean -> cv.put(k, if (v) 1 else 0)
                is ByteArray -> cv.put(k, v)
                else -> cv.put(k, v.toString())
            }
        }
    }
}
