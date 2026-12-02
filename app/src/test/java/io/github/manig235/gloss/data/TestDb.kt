package io.github.manig235.gloss.data

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.settings.GlossSettings
import io.github.manig235.gloss.settings.Prefs
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

/**
 * 단위 테스트용 메모리 DB(sqlite-jdbc, [GlossSchema] 그대로). 안드로이드 단위 테스트와 PC 테스트가 같이 쓴다
 * (PC 본 구현 desktop/JdbcGlossDb를 줄인 사본 — 연결 하나, 호출마다 잠금, 중첩 트랜잭션은 바깥에 합침).
 */
class TestDb : GlossDatabase() {
    private val conn: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")
    private val lock = Any()
    private var depth = 0
    private var rollbackOnly = false

    init {
        conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
        transaction { GlossSchema.create { exec(it) } }
    }

    fun close() = synchronized(lock) { conn.close() }

    override fun exec(sql: String, vararg args: Any?) {
        synchronized(lock) {
            if (args.isEmpty()) conn.createStatement().use { it.execute(sql) } else prepare(sql, args).use { it.execute() }
        }
    }

    override fun execUpdate(sql: String, vararg args: Any?): Int = synchronized(lock) { prepare(sql, args).use { it.executeUpdate() } }

    override fun insert(table: String, values: Map<String, Any?>, replace: Boolean): Long = synchronized(lock) {
        val cols = values.keys.toList()
        val sql = "INSERT ${if (replace) "OR REPLACE " else ""}INTO $table (${cols.joinToString(",") { "\"$it\"" }}) VALUES (${cols.joinToString(",") { "?" }})"
        prepare(sql, cols.map { values[it] }.toTypedArray()).use { it.executeUpdate() }
        conn.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) } }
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
                val row = Row(rs)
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
            block().also { ok = true }
        } finally {
            depth--
            if (!ok) rollbackOnly = true
            if (depth == 0) {
                try { if (rollbackOnly) conn.rollback() else conn.commit() } finally { conn.autoCommit = true }
            }
        }
    }

    private fun prepare(sql: String, args: Array<out Any?>): PreparedStatement = conn.prepareStatement(sql).also { st ->
        args.forEachIndexed { i, v ->
            when (v) {
                null -> st.setObject(i + 1, null)
                is Int -> st.setInt(i + 1, v)
                is Long -> st.setLong(i + 1, v)
                is Double -> st.setDouble(i + 1, v)
                is Float -> st.setDouble(i + 1, v.toDouble())
                is Boolean -> st.setInt(i + 1, if (v) 1 else 0)
                else -> st.setString(i + 1, v.toString())
            }
        }
    }

    private class Row(private val rs: ResultSet) : SqlRow {
        override fun isNull(col: String): Boolean = isNull(rs.findColumn(col) - 1)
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

/** 테스트용 메모리 설정(안드로이드 SharedPreferences·PC 파일 자리). */
class TestPrefs : Prefs {
    private val map = HashMap<String, Any>()
    override fun getBoolean(key: String, def: Boolean): Boolean = map[key] as? Boolean ?: def
    override fun getInt(key: String, def: Int): Int = map[key] as? Int ?: def
    override fun getString(key: String, def: String?): String? = map[key] as? String ?: def
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, def: Set<String>?): Set<String>? = map[key] as? Set<String> ?: def
    override fun contains(key: String): Boolean = key in map
    override fun edit(block: Prefs.Editor.() -> Unit) {
        object : Prefs.Editor {
            override fun putBoolean(key: String, v: Boolean) { map[key] = v }
            override fun putInt(key: String, v: Int) { map[key] = v }
            override fun putString(key: String, v: String) { map[key] = v }
            override fun putStringSet(key: String, v: Set<String>) { map[key] = v }
            override fun remove(key: String) { map.remove(key) }
        }.block()
    }
}

/** [Graph]에 새 메모리 DB·설정을 넣고 DB를 돌려준다(테스트마다 새로). */
fun installTestGraph(): TestDb = TestDb().also { Graph.install(it, GlossSettings(TestPrefs())) }
