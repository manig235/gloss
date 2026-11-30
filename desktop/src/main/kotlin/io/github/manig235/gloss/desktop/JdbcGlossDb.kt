package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.data.GlossDatabase
import io.github.manig235.gloss.data.GlossSchema
import io.github.manig235.gloss.data.SqlRow
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement

/**
 * PC의 Gloss DB: sqlite-jdbc로 안드로이드와 같은 스키마([GlossSchema], 같은 DB 버전)를 쓴다.
 * 버전은 SQLiteOpenHelper처럼 `PRAGMA user_version`에 둔다(안드로이드 DB 파일을 그대로 열어도 같은 규칙으로 올라간다).
 *
 * 연결 하나를 모든 스레드가 같이 쓰고, 호출마다 잠금을 잡는다. 트랜잭션은 잠금을 끝까지 쥔다(중첩은 바깥에 합친다).
 */
class JdbcGlossDb(url: String) : GlossDatabase() {
    constructor(file: File) : this("jdbc:sqlite:${file.absolutePath}")

    private val conn: Connection = DriverManager.getConnection(url)
    private val lock = Any()
    private var depth = 0
    private var rollbackOnly = false

    init {
        synchronized(lock) {
            conn.createStatement().use { st ->
                st.execute("PRAGMA foreign_keys = ON")
                runCatching { st.execute("PRAGMA journal_mode = WAL") } // 메모리 DB는 WAL이 없다
                st.execute("PRAGMA busy_timeout = 5000")
            }
            val current = conn.createStatement().use { st -> st.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) } }
            when {
                current == 0 -> transaction { GlossSchema.create { exec(it) }; setVersion(DB_VERSION) }
                current < DB_VERSION -> transaction { GlossSchema.migrate(current, DB_VERSION) { exec(it) }; setVersion(DB_VERSION) }
                current > DB_VERSION -> throw IllegalStateException("이 데이터는 더 새 Gloss(DB v$current)가 만들었어요. 앱을 업데이트해 주세요.")
            }
        }
    }

    private fun setVersion(v: Int) = conn.createStatement().use { it.execute("PRAGMA user_version = $v") }

    fun close() = synchronized(lock) { conn.close() }

    override fun exec(sql: String, vararg args: Any?) {
        synchronized(lock) {
            if (args.isEmpty()) conn.createStatement().use { it.execute(sql) }
            else prepare(sql, args).use { it.execute() }
        }
    }

    override fun execUpdate(sql: String, vararg args: Any?): Int = synchronized(lock) { prepare(sql, args).use { it.executeUpdate() } }

    override fun insert(table: String, values: Map<String, Any?>, replace: Boolean): Long = synchronized(lock) {
        val cols = values.keys.toList()
        val sql = "INSERT ${if (replace) "OR REPLACE " else ""}INTO $table (${cols.joinToString(",") { "\"$it\"" }}) VALUES (${cols.joinToString(",") { "?" }})"
        conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).use { st ->
            bind(st, cols.map { values[it] }.toTypedArray())
            st.executeUpdate()
            conn.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) } }
        }
    }

    override fun update(table: String, values: Map<String, Any?>, where: String, vararg args: Any?): Int = synchronized(lock) {
        val cols = values.keys.toList()
        val sql = "UPDATE $table SET ${cols.joinToString(",") { "\"$it\"=?" }} WHERE $where"
        prepare(sql, (cols.map { values[it] } + args.toList()).toTypedArray()).use { it.executeUpdate() }
    }

    override fun delete(table: String, where: String, vararg args: Any?): Int = synchronized(lock) {
        prepare("DELETE FROM $table WHERE $where", args).use { it.executeUpdate() }
    }

    override fun <T> query(sql: String, vararg args: Any?, map: (SqlRow) -> T): List<T> = synchronized(lock) {
        prepare(sql, args).use { st ->
            st.executeQuery().use { rs ->
                val row = ResultRow(rs)
                val out = ArrayList<T>()
                while (rs.next()) out += map(row)
                out
            }
        }
    }

    override fun <T> transaction(block: () -> T): T = synchronized(lock) {
        if (depth == 0) { conn.autoCommit = false; rollbackOnly = false }
        depth++
        var ok = false
        try {
            val r = block()
            ok = true
            r
        } finally {
            depth--
            // 안쪽이 실패하면 바깥까지 되돌린다(안드로이드 중첩 트랜잭션과 같은 결과).
            if (!ok) rollbackOnly = true
            if (depth == 0) {
                try { if (rollbackOnly) conn.rollback() else conn.commit() } finally { conn.autoCommit = true }
            }
        }
    }

    private fun prepare(sql: String, args: Array<out Any?>): PreparedStatement = conn.prepareStatement(sql).also { bind(it, args) }

    private fun bind(st: PreparedStatement, args: Array<out Any?>) {
        args.forEachIndexed { i, v ->
            val p = i + 1
            when (v) {
                null -> st.setObject(p, null)
                is Int -> st.setInt(p, v)
                is Long -> st.setLong(p, v)
                is Double -> st.setDouble(p, v)
                is Float -> st.setDouble(p, v.toDouble())
                is Boolean -> st.setInt(p, if (v) 1 else 0)
                is ByteArray -> st.setBytes(p, v)
                else -> st.setString(p, v.toString())
            }
        }
    }

    private class ResultRow(private val rs: ResultSet) : SqlRow {
        private fun i(col: String) = rs.findColumn(col)
        override fun isNull(col: String) = isNull(i(col) - 1)
        override fun str(col: String): String? = rs.getString(col)
        override fun int(col: String) = rs.getInt(col)
        override fun long(col: String) = rs.getLong(col)
        override fun dbl(col: String) = rs.getDouble(col)
        override fun isNull(index: Int): Boolean { rs.getObject(index + 1); return rs.wasNull() }
        override fun str(index: Int): String? = rs.getString(index + 1)
        override fun int(index: Int) = rs.getInt(index + 1)
        override fun long(index: Int) = rs.getLong(index + 1)
    }
}
