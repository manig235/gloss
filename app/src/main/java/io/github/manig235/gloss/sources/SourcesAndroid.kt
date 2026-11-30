package io.github.manig235.gloss.sources

import android.content.Context
import android.util.Log
import android.util.Xml

/** 안드로이드에서 [SourcesPlatform]을 채운다(AppInit에서 한 번). PC(desktop/)는 이 파일을 컴파일하지 않는다. */
fun SourcesPlatform.installAndroid(context: Context) {
    newXmlParser = { Xml.newPullParser() }
    log = { tag, message -> Log.i(tag, message) }
    filesDir = context.applicationContext.filesDir
}
