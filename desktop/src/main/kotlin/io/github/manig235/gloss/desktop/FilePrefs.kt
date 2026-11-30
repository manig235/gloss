package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.settings.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * [Prefs]의 PC 구현: 사용자 데이터 폴더의 settings.json 하나(안드로이드 SharedPreferences 자리).
 * 비밀값은 두지 않는다(로그인은 [SecretVault]).
 */
class FilePrefs(private val file: File) : Prefs {
    private val values: JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }

    @Synchronized override fun getBoolean(key: String, def: Boolean) = if (values.has(key)) values.optBoolean(key, def) else def
    @Synchronized override fun getInt(key: String, def: Int) = if (values.has(key)) values.optInt(key, def) else def
    @Synchronized override fun getString(key: String, def: String?): String? = if (values.has(key) && !values.isNull(key)) values.optString(key) else def
    @Synchronized override fun getStringSet(key: String, def: Set<String>?): Set<String>? =
        values.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: def
    @Synchronized override fun contains(key: String) = values.has(key)

    @Synchronized override fun edit(block: Prefs.Editor.() -> Unit) {
        object : Prefs.Editor {
            override fun putBoolean(key: String, v: Boolean) { values.put(key, v) }
            override fun putInt(key: String, v: Int) { values.put(key, v) }
            override fun putString(key: String, v: String) { values.put(key, v) }
            override fun putStringSet(key: String, v: Set<String>) { values.put(key, JSONArray(v.sorted())) }
            override fun remove(key: String) { values.remove(key) }
        }.block()
        atomicWrite(file, values.toString(2).toByteArray(Charsets.UTF_8))
    }
}
