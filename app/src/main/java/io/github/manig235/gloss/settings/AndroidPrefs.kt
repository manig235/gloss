package io.github.manig235.gloss.settings

import android.content.Context

/** [Prefs]의 안드로이드 구현(SharedPreferences "gloss_settings"). */
class AndroidPrefs(context: Context) : Prefs {
    private val p = context.getSharedPreferences("gloss_settings", Context.MODE_PRIVATE)

    override fun getBoolean(key: String, def: Boolean) = p.getBoolean(key, def)
    override fun getInt(key: String, def: Int) = p.getInt(key, def)
    override fun getString(key: String, def: String?): String? = p.getString(key, def)
    override fun getStringSet(key: String, def: Set<String>?): Set<String>? = p.getStringSet(key, def)
    override fun contains(key: String) = p.contains(key)

    override fun edit(block: Prefs.Editor.() -> Unit) {
        val e = p.edit()
        object : Prefs.Editor {
            override fun putBoolean(key: String, v: Boolean) { e.putBoolean(key, v) }
            override fun putInt(key: String, v: Int) { e.putInt(key, v) }
            override fun putString(key: String, v: String) { e.putString(key, v) }
            override fun putStringSet(key: String, v: Set<String>) { e.putStringSet(key, v) }
            override fun remove(key: String) { e.remove(key) }
        }.block()
        e.apply()
    }
}
