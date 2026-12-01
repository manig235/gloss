package io.github.manig235.gloss.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 키-값 설정 저장소. 안드로이드는 SharedPreferences([AndroidPrefs]), PC는 desktop/의 JSON 파일 구현.
 * SharedPreferences와 같은 모양으로 둬서 [GlossSettings]가 두 플랫폼에서 그대로 돈다.
 */
interface Prefs {
    fun getBoolean(key: String, def: Boolean): Boolean
    fun getInt(key: String, def: Int): Int
    fun getString(key: String, def: String?): String?
    fun getStringSet(key: String, def: Set<String>?): Set<String>?
    fun contains(key: String): Boolean
    /** [block]의 변경을 한 번에 저장한다. */
    fun edit(block: Editor.() -> Unit)

    interface Editor {
        fun putBoolean(key: String, v: Boolean)
        fun putInt(key: String, v: Int)
        fun putString(key: String, v: String)
        fun putStringSet(key: String, v: Set<String>)
        fun remove(key: String)
    }
}

/**
 * 앱 설정. 여러 기능이 같이 읽으므로 키는 여기에만 둔다.
 * 비밀값(ChatGPT 토큰 등)은 여기 두지 않는다 — codex/ 패키지의 암호화 저장소를 쓴다.
 */
class GlossSettings(private val p: Prefs) {

    /** 설정이 바뀔 때마다 올라간다. 화면은 이걸 관찰해서 다시 읽는다. */
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    var onboardingDone: Boolean
        get() = p.getBoolean("onboarding_done", false)
        set(v) = edit { putBoolean("onboarding_done", v) }

    /** 첫 실행에서 체크한 매체 id (sources/SourceCatalog). */
    var selectedSources: Set<String>
        get() = p.getStringSet("selected_sources", emptySet())!!.toSet()
        set(v) = edit { putStringSet("selected_sources", v) }

    /** 공통 주제 id ("world", "business", "technology", "science", "opinion", "culture"). */
    var topics: Set<String>
        get() = p.getStringSet("topics", emptySet())!!.toSet()
        set(v) = edit { putStringSet("topics", v) }

    /** 매체별로 공통 주제를 덮어쓴 값. 없으면 [topics]를 쓴다. */
    fun topicsFor(sourceId: String): Set<String> =
        p.getStringSet("topics_$sourceId", null)?.toSet() ?: topics

    /** 이 매체가 공통 주제 대신 자기 주제를 쓰는가(설정 화면 표시용). */
    fun hasTopicsOverride(sourceId: String): Boolean = p.contains("topics_$sourceId")

    fun setTopicsFor(sourceId: String, value: Set<String>?) = edit {
        if (value == null) remove("topics_$sourceId") else putStringSet("topics_$sourceId", value)
    }

    /** 하루 한 번 알림 시각(분 단위, 0..1439). 기본 7:30. */
    var notifyMinuteOfDay: Int
        get() = p.getInt("notify_minute", 7 * 60 + 30)
        set(v) = edit { putInt("notify_minute", v) }

    var notifyEnabled: Boolean
        get() = p.getBoolean("notify_enabled", true)
        set(v) = edit { putBoolean("notify_enabled", v) }

    /** AI 모델. null = 자동(쓸 수 있는 모델 중 가장 빠른 것 + 낮은 추론 강도). */
    var model: String?
        get() = p.getString("model", null)
        set(v) = edit { if (v == null) remove("model") else putString("model", v) }

    /** 미리 분석에서 뺄 흔한 단어 수(빈도 순위). v0.1은 2000 고정, 나중에 누른 기록으로 자동 조정. */
    var skipTopN: Int
        get() = p.getInt("skip_top_n", 2000)
        set(v) = edit { putInt("skip_top_n", v) }

    /** 읽은 문단의 어려운 단어를 단어장에 자동으로 넣는다(기사·책의 장마다 최대 10개, vocab/AutoPick). 기본 켬. */
    var autoAdd: Boolean
        get() = p.getBoolean("auto_add", true)
        set(v) = edit { putBoolean("auto_add", v) }

    /** 자동 추가 안내(읽기 화면 아래 알림)를 이미 보였나. 처음 한 번만 보인다. */
    var autoAddTipShown: Boolean
        get() = p.getBoolean("auto_add_tip_shown", false)
        set(v) = edit { putBoolean("auto_add_tip_shown", v) }

    /** 복습에 하루 새로 내는 단어 수(0 = 제한 없음). 기본 20. */
    var newPerDay: Int
        get() = p.getInt("new_per_day", 20)
        set(v) = edit { putInt("new_per_day", v) }

    /** 홈 위 전환 탭: 0 = 기사, 1 = 책. 마지막으로 본 탭을 기억한다. */
    var homeTab: Int
        get() = p.getInt("home_tab", 0)
        set(v) = edit { putInt("home_tab", v) }

    /** 성경 읽기 화면에 각주 표시(a, b…)를 보일지. 기본 켬. */
    var showBibleNotes: Boolean
        get() = p.getBoolean("show_bible_notes", true)
        set(v) = edit { putBoolean("show_bible_notes", v) }

    private fun edit(f: Prefs.Editor.() -> Unit) {
        p.edit(f)
        _version.value++
    }
}
