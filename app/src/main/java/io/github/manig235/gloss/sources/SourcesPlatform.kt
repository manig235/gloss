package io.github.manig235.gloss.sources

import org.xmlpull.v1.XmlPullParser
import java.io.File

/**
 * sources/ 공유 코드(RSS·오늘의 기사)가 쓰는 플랫폼 기능. 안드로이드는 SourcesAndroid.kt의 [installAndroid]가,
 * PC는 desktop/의 시작 코드가 채운다. 채우기 전에도 부를 수는 있다(로그 없음, 캐시 없음).
 */
object SourcesPlatform {
    /** XmlPullParser 만들기(안드로이드: android.util.Xml, PC: kxml2). */
    @Volatile var newXmlParser: () -> XmlPullParser = { error("XmlPullParser가 설치되지 않았어요") }

    /** 진단 로그(태그, 내용). 기사 내용·토큰은 넣지 않는다. */
    @Volatile var log: (tag: String, message: String) -> Unit = { _, _ -> }

    /** 오늘의 기사 캐시 등을 둘 폴더(안드로이드 filesDir, PC 데이터 폴더). null이면 메모리에만. */
    @Volatile var filesDir: File? = null
}
