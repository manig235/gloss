package io.github.manig235.gloss.sources

import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** WebView에 Readability.js(+ Gloss 추출 스크립트)를 넣어 본문을 뽑는다. 메인 스레드에서 부른다. */
class WebExtractor(private val context: Context) {
    private val script: String by lazy {
        val assets = context.applicationContext.assets
        ExtractScript.build { name -> assets.open(name) }
    }

    suspend fun extract(webView: WebView): Extracted? {
        val raw = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                webView.evaluateJavascript(script) { result -> if (cont.isActive) cont.resume(result) }
            }
        }
        return Extracted.fromJson(raw)
    }
}
