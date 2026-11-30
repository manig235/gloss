package io.github.manig235.gloss

import android.content.Context
import io.github.manig235.gloss.data.GlossDb
import io.github.manig235.gloss.settings.AndroidPrefs
import io.github.manig235.gloss.settings.GlossSettings

/** 안드로이드 쪽 [Graph] 초기화와 앱 Context. PC(desktop/)는 이 파일을 컴파일하지 않는다. */
private lateinit var appContext: Context

/** 앱 Context(안드로이드 전용). */
val Graph.app: Context get() = appContext

fun Graph.init(context: Context) {
    appContext = context.applicationContext
    install(GlossDb(appContext), GlossSettings(AndroidPrefs(appContext)))
}
