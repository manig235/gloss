package io.github.manig235.gloss.reader

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.manig235.gloss.R

/**
 * 공유 창 맨 윗줄(바로 공유)의 "Gloss로 분석" 아이콘.
 *
 * 글 선택 메뉴에서 다른 앱 항목의 자리는 앱이 정할 수 없어(시스템 앱 뒤, 기기마다 ⋮ 아래) "Gloss로 분석"을 찾으려면 내려야 한다.
 * 선택 막대 앞쪽에 늘 있는 "공유"를 누르면 공유 창 첫 줄에 이 아이콘이 떠서 바로 [QuickLookActivity]로 보낼 수 있다
 * (res/xml/shortcuts.xml의 share-target — 받는 화면에 SEND 필터가 있어야 뜬다).
 *
 * 공유 창에 뜨려면 앱 아이콘을 길게 눌렀을 때의 메뉴에도 보여야 한다(런처에서 빼면 공유 창에도 안 뜬다, 에뮬레이터 확인).
 * 그 메뉴에서 누르면 복사해 둔 글을 연다([QuickLookActivity]): 짧으면 뜻 창, 길면 확인을 받은 뒤 읽기 화면.
 */
object ShareShortcut {
    const val ID = "analyze-text"
    const val CATEGORY = "io.github.manig235.gloss.category.ANALYZE_TEXT"

    /** 앱이 켜질 때 한 번(이미 있으면 덮어쓴다). */
    fun publish(context: Context) {
        val shortcut = ShortcutInfoCompat.Builder(context, ID)
            .setShortLabel("Gloss로 분석")
            .setLongLabel("Gloss로 분석")
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            // 앱 아이콘 메뉴에서 열 때(복사한 글). 바로 공유로 열 때는 시스템이 share-target에 ACTION_SEND로 글을 넘긴다.
            .setIntent(Intent(context, QuickLookActivity::class.java).setAction(Intent.ACTION_VIEW))
            .setCategories(setOf(CATEGORY))
            .setLongLived(true)
            .build()
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }
            .onFailure { android.util.Log.w("GlossShare", "공유 바로가기를 올리지 못했어요", it) }
    }

    /** 이 바로가기로 보냈다(공유 창이 자주 쓴 것을 앞에 둔다). */
    fun reportUsed(context: Context) {
        runCatching { ShortcutManagerCompat.reportShortcutUsed(context, ID) }
    }
}
