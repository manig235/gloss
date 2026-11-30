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
    const val BOOK = "book?slug={slug}"       // 책 상세·목차(books/)
    const val BOOK_READ = "bookread?slug={slug}&chapter={chapter}&para={para}" // 책 읽기(books/, reader/ 재사용)
    const val BIBLE = "bible"                 // 성경 첫 화면: 구약/신약 권 격자(books/bible/)
    const val BIBLE_BOOK = "bible/{code}"     // 성경 권 하나의 장 격자(books/bible/)

    fun load(url: String) = "load?url=${Uri.encode(url)}"
    fun reader(articleId: Long) = "reader/$articleId"
    fun bibleBook(code: String) = "bible/$code"
    fun book(slug: String) = "book?slug=${Uri.encode(slug)}"
    /** chapter·paragraph가 null이면 읽던 위치에서 연다. */
    fun bookRead(slug: String, chapter: Int? = null, paragraph: Int? = null) =
        "bookread?slug=${Uri.encode(slug)}&chapter=${chapter ?: -1}&para=${paragraph ?: -1}"
}
