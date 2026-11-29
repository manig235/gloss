package io.github.manig235.gloss

import android.net.Uri

/** 화면 경로. MainActivity의 NavHost가 이 경로로 각 기능 화면을 붙인다. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val LOAD = "load?url={url}"        // 앱 안 브라우저로 기사 가져오기(sources/)
    const val READER = "reader/{articleId}"   // 읽기 화면(reader/)
    const val REVIEW = "review"               // 복습 퀴즈(review/)
    const val VOCAB = "vocab"                 // 단어장 목록·CSV 내보내기(vocab/)
    const val SETTINGS = "settings"           // 설정(settings/)

    fun load(url: String) = "load?url=${Uri.encode(url)}"
    fun reader(articleId: Long) = "reader/$articleId"
}
