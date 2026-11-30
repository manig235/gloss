package io.github.manig235.gloss.dict

import android.content.Context

/** 안드로이드: APK assets에서 사전을 읽는다(없는 자산은 null → .gz 이름으로 다시 시도). */
fun Dictionary.warmUp(context: Context) {
    val assets = context.applicationContext.assets
    warmUp { name -> runCatching { assets.open(name) }.getOrNull() }
}
