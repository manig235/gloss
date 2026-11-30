package io.github.manig235.gloss.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 앱 설정(SharedPreferences). 여러 기능이 같이 읽으므로 키는 여기에만 둔다.
 * 비밀값(ChatGPT 토큰 등)은 여기 두지 않는다 — codex/ 패키지의 Keystore 저장소를 쓴다.
 */
class GlossSettings(context: Context) {
    private val p = context.getSharedPreferences("gloss_settings", Context.MODE_PRIVATE)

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

    /** 홈 위 전환 탭: 0 = 기사, 1 = 책. 마지막으로 본 탭을 기억한다. */
    var homeTab: Int
        get() = p.getInt("home_tab", 0)
        set(v) = edit { putInt("home_tab", v) }

    /** 성경 읽기 화면에 각주 표시(a, b…)를 보일지. 기본 켬. */
    var showBibleNotes: Boolean
        get() = p.getBoolean("show_bible_notes", true)
        set(v) = edit { putBoolean("show_bible_notes", v) }

    private inline fun edit(f: android.content.SharedPreferences.Editor.() -> Unit) {
        p.edit().apply(f).apply()
        _version.value++
    }
}
