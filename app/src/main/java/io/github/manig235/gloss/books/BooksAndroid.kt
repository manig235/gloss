package io.github.manig235.gloss.books

import android.content.Context
import android.util.Log
import android.util.Xml
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.books.bible.Bible

/** 안드로이드 쪽 책 초기화(AppInit에서 한 줄). 공유 코드(BookLibrary·Bible)에 플랫폼 것을 넣는다. PC는 desktop/Controller가 한다. */
object BooksAndroid {
    fun init(context: Context) {
        val app = context.applicationContext
        BookLibrary.install(
            userAgent = "Gloss/0.2 (Android)",
            cacheDir = { app.cacheDir },
            parser = { Xml.newPullParser() },
            log = { msg, e -> if (e != null) Log.w("Gloss", msg, e) else Log.i("Gloss", msg) },
        )
        // 성경(BSB) 자산은 APK assets에서, 출처 등록(books/bible/).
        Bible.init { name -> runCatching { app.assets.open(name) }.getOrNull() }
        // 받다가 끊긴 책은 실패로.
        Thread({ runCatching { Graph.books.failInterrupted() } }, "books-init").start()
    }
}
