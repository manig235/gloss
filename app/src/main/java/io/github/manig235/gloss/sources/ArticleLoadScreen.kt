package io.github.manig235.gloss.sources

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.contents.listcell.WantedListCell
import com.wanted.android.wanted.design.feedback.fallback.WantedFallbackButtonVariant
import com.wanted.android.wanted.design.feedback.fallback.WantedFallbackView
import com.wanted.android.wanted.design.feedback.toast.WantedToast
import com.wanted.android.wanted.design.feedback.toast.showToast
import com.wanted.android.wanted.design.input.textinput.textfield.WantedTextField
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.loading.skeleton.WantedSkeletonRectangle
import com.wanted.android.wanted.design.navigations.progressindicator.WantedLinearProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBar
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Article
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 기사 가져오기: 앱 안 브라우저(WebView)로 기사를 열고 Readability로 본문만 뽑아 저장한 뒤 [onLoaded]로 읽기 화면에 넘긴다.
 *
 * - 처음엔 사이트를 보여 주지 않고 뒤에서 열어 본문을 뽑는다(로딩 화면). 바로 뽑히면 사이트가 번쩍이지 않는다.
 * - 유료·로그인 벽이면 사이트를 보여 주고 "구독 계정으로 로그인한 뒤 '본문 가져오기'를 눌러 주세요"라고 안내한다.
 *   로그인은 사용자가 매체 페이지에서 직접 한다(앱은 입력값을 읽지 않음). 쿠키는 남겨 두어 다음 기사부터는 바로 열린다.
 * - url이 없으면 주소 입력·매체 고르기 화면에서 시작하고, 사용자가 사이트를 둘러보다 "이 기사 읽기"를 누를 수 있다.
 */
@Composable
fun ArticleLoadScreen(url: String?, onLoaded: (Long) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnLoaded by rememberUpdatedState(onLoaded)
    val latestOnBack by rememberUpdatedState(onBack)
    val ctl = remember { LoadController(context, scope, startedEmpty = url.isNullOrBlank()) }
    ctl.onLoaded = { latestOnLoaded(it) }

    DisposableEffect(Unit) {
        onDispose { ctl.dispose() }
    }
    LaunchedEffect(url) {
        if (!url.isNullOrBlank()) ctl.open(url)
    }

    val toastHost = remember { SnackbarHostState() }
    LaunchedEffect(ctl.message) {
        ctl.message?.let { toastHost.showToast(scope, it); ctl.message = null }
    }

    BackHandler {
        if (!ctl.back()) latestOnBack()
    }

    run {
        val c = DesignSystemTheme.colors
        Column(
            Modifier
                .fillMaxSize()
                .background(c.backgroundNeutralPrimary)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            TopBar(ctl, onClose = { latestOnBack() }, onBack = { if (!ctl.back()) latestOnBack() })
            val phase = ctl.phase
            if (phase is Phase.Browse) {
                if (ctl.pageLoading) {
                    WantedLinearProgressIndicator(
                        currentProgress = ctl.progress.coerceIn(5, 100) / 100f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Spacer(Modifier.height(2.dp))
                }
                Banner(phase.reason, ctl.sourceForPage(), onLogin = if (ctl.canLogin()) ({ ctl.openLogin() }) else null)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // WebView는 항상 붙여 둔다(가려진 채로 불러와 본문을 뽑는다).
                AndroidView(factory = { ctl.webView }, modifier = Modifier.fillMaxSize())
                // 로그인 팝업 창은 기사 화면 위에 꽉 차게.
                ctl.popup?.let { pw ->
                    androidx.compose.runtime.key(pw) {
                        AndroidView(factory = { pw }, modifier = Modifier.fillMaxSize())
                    }
                }
                when (phase) {
                    is Phase.Choose -> Cover { ChooseContent(ctl) }
                    is Phase.Fetching -> Cover { LoadingContent(ctl.sourceFor(phase.url), "기사를 가져오는 중…") }
                    is Phase.Saving -> Cover { LoadingContent(ctl.sourceFor(phase.url), "본문을 정리하는 중…") }
                    is Phase.Failed -> Cover {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            WantedFallbackView(
                                buttonVariant = WantedFallbackButtonVariant.Vertical,
                                heading = "기사를 열지 못했어요",
                                description = phase.message,
                                main = "다시 시도",
                                alternative = "사이트에서 직접 보기",
                                onClickMain = { ctl.open(phase.url) },
                                onClickAlternative = { ctl.showPage(phase.url) },
                            )
                        }
                    }
                    is Phase.Browse -> {}
                }
                WantedToast(toastHost, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), WindowInsets(0))
            }
            if (phase is Phase.Browse) {
                BottomAction(ctl, phase.reason)
            }
        }
    }
}

// ---- 상태 ------------------------------------------------------------------------

private sealed interface Phase {
    /** 주소 입력·매체 고르기(url 없이 열었을 때). */
    data object Choose : Phase
    /** 뒤에서 기사 페이지를 열고 본문을 뽑는 중(사이트는 가려 둔다). */
    data class Fetching(val url: String) : Phase
    /** 사이트를 보여 준다(유료 벽·본문 못 찾음·직접 둘러보기). */
    data class Browse(val reason: Reason) : Phase
    data class Saving(val url: String) : Phase
    data class Failed(val url: String, val message: String) : Phase
}

private enum class Reason { MANUAL, PAYWALL, NOT_ARTICLE, SLOW }

private class LoadController(
    context: Context,
    private val scope: CoroutineScope,
    /** url 없이 열었다(뒤로 가면 고르기 화면으로). */
    private val startedEmpty: Boolean,
) {
    private val appContext = context.applicationContext
    private val extractor = WebExtractor(appContext)
    private val debuggable = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    var phase by mutableStateOf<Phase>(if (startedEmpty) Phase.Choose else Phase.Fetching(""))
    var progress by mutableIntStateOf(0)
    var pageLoading by mutableStateOf(false)
    var pageUrl by mutableStateOf<String?>(null)
    /** 사이트 안에서 뒤로 갈 수 있다(상단 아이콘을 ← 로). */
    var canGoBack by mutableStateOf(false)
    var extracting by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var urlInput by mutableStateOf("")

    var onLoaded: (Long) -> Unit = {}

    /** 사용자가 열어 달라고 한 기사 주소(정리된 것). 직접 둘러보기면 null. */
    private var target: String? = null
    private var autoJob: Job? = null
    private var timeoutJob: Job? = null
    private var autoAttempts = 0
    private var finished = false
    private var destroyed = false

    val webView: WebView = createWebView(context)

    /** 로그인 팝업 창(window.open). 있으면 기사 화면 위에 덮어 보여 준다. */
    var popup by mutableStateOf<WebView?>(null)
        private set

    fun closePopup() {
        val p = popup ?: return
        popup = null
        (p.parent as? ViewGroup)?.removeView(p)
        p.stopLoading()
        p.destroy()
    }

    private fun createPopupWebView(context: Context): WebView {
        val w = WebView(context)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = true
            userAgentString = modernUserAgent(userAgentString)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url?.scheme?.lowercase()
                return !(scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob" || scheme == "data")
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            // 로그인이 끝나면 팝업이 window.close()를 부른다 → 닫고 기사 화면으로.
            override fun onCloseWindow(window: WebView) {
                if (window === popup) closePopup()
            }
        }
        return w
    }

    // ---- 동작 ----

    /** 기사 주소를 연다: 이미 저장돼 있으면 바로 넘기고, 아니면 뒤에서 열어 본문을 뽑는다. */
    fun open(rawUrl: String) {
        val url = normalizeInput(rawUrl) ?: run { message = "기사 주소를 확인해 주세요"; return }
        val clean = ArticleUrl.clean(url)
        target = clean
        finished = false
        autoAttempts = 0
        phase = Phase.Fetching(clean)
        scope.launch {
            val existing = withContext(Dispatchers.IO) { runCatching { Graph.articles.findByUrl(clean) }.getOrNull() }
            if (existing != null) {
                log("already saved: ${existing.id}")
                finish(existing.id)
                return@launch
            }
            if (destroyed) return@launch
            webView.loadUrl(url)
            timeoutJob?.cancel()
            timeoutJob = scope.launch {
                delay(20_000)
                if (phase is Phase.Fetching) attempt(auto = true, last = true)
            }
        }
    }

    /** 사이트를 그대로 보여 준다(매체 홈에서 기사 고르기, 실패 화면의 "사이트에서 직접 보기"). */
    fun showPage(url: String, reason: Reason = Reason.MANUAL) {
        autoJob?.cancel(); timeoutJob?.cancel()
        if (reason == Reason.MANUAL) target = null
        phase = Phase.Browse(reason)
        if (webView.url != url) webView.loadUrl(url)
    }

    /** 로그인 페이지에 다녀오는 중(돌아오면 본문을 자동으로 다시 뽑는다). */
    private var loginPending = false

    /** 매체의 전체 화면 로그인 페이지를 연다. 로그인 뒤 기사로 돌아오면 자동으로 본문을 가져온다. */
    fun openLogin() {
        val back = target ?: pageUrl ?: return
        val login = sourceFor(back)?.loginUrlFor(back) ?: return
        loginPending = true
        phase = Phase.Browse(Reason.PAYWALL)
        webView.loadUrl(login)
    }

    fun canLogin(): Boolean = (target ?: pageUrl)?.let { sourceFor(it)?.loginUrl } != null

    /** 하단 버튼: 지금 페이지에서 본문을 뽑는다. */
    fun extractNow() {
        scope.launch { attempt(auto = false) }
    }

    fun reload() {
        when (val p = phase) {
            is Phase.Fetching -> open(p.url)
            else -> webView.reload()
        }
    }

    /** 뒤로: 사이트 안 뒤로 → 고르기 화면 → (false면) 화면 닫기. */
    fun back(): Boolean {
        popup?.let { pw ->
            if (pw.canGoBack()) pw.goBack() else closePopup()
            return true
        }
        val p = phase
        if (p is Phase.Browse && webView.canGoBack()) {
            webView.goBack(); return true
        }
        if (startedEmpty && p !is Phase.Choose) {
            autoJob?.cancel(); timeoutJob?.cancel()
            webView.stopLoading()
            phase = Phase.Choose
            return true
        }
        return false
    }

    fun dispose() {
        destroyed = true
        closePopup()
        autoJob?.cancel(); timeoutJob?.cancel()
        CookieManager.getInstance().flush()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.webChromeClient = null
        webView.destroy()
    }

    fun sourceFor(url: String?): Source? = url?.let { SourceCatalog.byId(SourceCatalog.sourceIdForUrl(it)) }
    fun sourceForPage(): Source? = sourceFor(pageUrl ?: target)

    // ---- 본문 뽑기 ----

    private fun scheduleAuto(delayMs: Long) {
        if (phase !is Phase.Fetching) return
        autoJob?.cancel()
        autoJob = scope.launch {
            delay(delayMs)
            attempt(auto = true)
        }
    }

    private suspend fun attempt(auto: Boolean, last: Boolean = false) {
        if (extracting || finished || destroyed) return
        extracting = true
        val ex = try { extractor.extract(webView) } catch (e: Exception) { null } finally { extracting = false }
        if (finished || destroyed) return
        val here = webView.url ?: pageUrl ?: target
        val src = sourceFor(here)
        val paragraphs = ex?.let { ParagraphCleaner.clean(it.blocks, it.title) }.orEmpty()
        val verdict = if (ex == null) Verdict.NOT_ARTICLE else PaywallDetector.judge(ex, paragraphs, src?.paid == true)
        log("extract(auto=$auto) ${hostOf(here ?: "")}: $verdict, ${paragraphs.size} paragraphs, ${paragraphs.sumOf { it.length }} chars, hints=${ex?.hints}, wall=${ex?.wall}, notFree=${ex?.notFree} ${ex?.debug}")
        if (verdict == Verdict.OK && ex != null) {
            // 저장은 새 작업에서: 지금 도는 작업이 autoJob·timeoutJob일 수 있어 그걸 취소하면 저장도 멈춘다.
            val auto2 = phase is Phase.Fetching
            finished = true
            autoJob?.cancel(); timeoutJob?.cancel()
            scope.launch { save(ex, paragraphs, here, auto2) }
            return
        }
        if (auto) {
            if (phase !is Phase.Fetching) return
            autoAttempts++
            if (!last && autoAttempts < 3 && pageLoading) { scheduleAuto(2_000); return }
            if (!last && autoAttempts < 2) { scheduleAuto(1_500); return }
            timeoutJob?.cancel()
            phase = Phase.Browse(
                when {
                    verdict == Verdict.PAYWALL -> Reason.PAYWALL
                    // 아직 본문이 안 그려졌을 때만 "늦게 열림"(목록 페이지는 광고 때문에 늘 로딩 중이라 구분).
                    pageLoading && paragraphs.size < 2 -> Reason.SLOW
                    else -> Reason.NOT_ARTICLE
                }
            )
        } else {
            message = if (verdict == Verdict.PAYWALL) "아직 전체 기사가 보이지 않아요. 로그인했는지 확인해 주세요"
            else "이 페이지에서 기사 본문을 찾지 못했어요"
            val p = phase
            if (verdict == Verdict.PAYWALL && p is Phase.Browse && p.reason != Reason.PAYWALL && target != null) {
                phase = Phase.Browse(Reason.PAYWALL)
            }
        }
    }

    private suspend fun save(ex: Extracted, paragraphs: List<String>, here: String?, auto: Boolean) {
        val t = target
        // 저장 주소: 자동으로 열었거나 같은 기사면 처음 요청한 주소(RSS·"이미 읽음" 판별과 맞춤), 아니면 지금 페이지.
        val saveUrl = when {
            t != null && (auto || here == null || ArticleUrl.sameArticle(t, here) ||
                (ex.canonical != null && ArticleUrl.sameArticle(t, ex.canonical))) -> t
            ex.canonical != null && here != null && hostOf(ex.canonical) == hostOf(here) -> ArticleUrl.clean(ex.canonical)
            else -> ArticleUrl.clean(here ?: t ?: "")
        }
        phase = Phase.Saving(saveUrl)
        val sourceId = SourceCatalog.sourceIdForUrl(saveUrl)
        val title = ex.title.ifBlank { sourceFor(saveUrl)?.name ?: hostOf(saveUrl) ?: "기사" }
        log("saving $saveUrl")
        val id = withContext(Dispatchers.IO) {
            runCatching {
                Graph.articles.insert(
                    Article(url = saveUrl, sourceId = sourceId, title = title, byline = ex.byline, publishedAt = ex.publishedAt),
                    paragraphs,
                )
            }.onFailure { log("save failed: $it") }.getOrNull()
        }
        CookieManager.getInstance().flush()
        if (id == null) {
            finished = false
            phase = Phase.Browse(Reason.NOT_ARTICLE)
            message = "저장하지 못했어요. 다시 눌러 주세요"
            return
        }
        log("saved #$id $sourceId ${paragraphs.size} paragraphs: ${paragraphs.firstOrNull()?.take(80)}")
        if (debuggable) {
            Toast.makeText(appContext, "[debug] 저장 #$id · 문단 ${paragraphs.size}개", Toast.LENGTH_SHORT).show()
        }
        finish(id)
    }

    private fun finish(id: Long) {
        finished = true
        if (destroyed) return
        onLoaded(id)
    }

    // ---- WebView ----

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context): WebView {
        val w = WebView(context)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
            // 로그인(Google 등 SSO)은 팝업 창을 열고, 끝나면 그 창이 스스로 닫히며 원래 페이지에 알린다.
            // 같은 화면에서 열면 알릴 곳이 없어 멈춘다 → 팝업을 위에 띄우는 별도 WebView로 받는다(onCreateWindow).
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            setGeolocationEnabled(false)
            builtInZoomControls = true
            displayZoomControls = false
            // "; wv"·"Version/4.0" 표시를 빼서 일반 모바일 Chrome처럼 보이게(일부 로그인 페이지가 WebView를 막는다).
            userAgentString = modernUserAgent(userAgentString)
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(w, true)          // 매체 로그인(SSO·구독 확인)이 제3자 쿠키를 쓴다
        }
        w.webViewClient = Client()
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress = newProgress
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                closePopup()
                val child = createPopupWebView(view.context)
                popup = child
                (resultMsg.obj as WebView.WebViewTransport).webView = child
                resultMsg.sendToTarget()
                return true
            }
        }
        w.setDownloadListener { _, _, _, _, _ -> message = "이 화면에서는 파일을 받을 수 없어요" }
        return w
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url ?: return true
            val scheme = u.scheme?.lowercase()
            if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob" || scheme == "data") return false
            // 앱 호출(intent:, mailto: 등)은 사용자가 누른 경우만 밖으로.
            if (request.hasGesture() && request.isForMainFrame) openExternal(u.toString())
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            pageLoading = true
            // 다른 페이지로 옮기면 "본문 못 찾음" 안내는 낡은 말이 된다 → 기본 안내로.
            val p = phase
            if (p is Phase.Browse && (p.reason == Reason.NOT_ARTICLE || p.reason == Reason.SLOW) &&
                pageUrl != null && url != null && !ArticleUrl.sameArticle(pageUrl!!, url)
            ) phase = Phase.Browse(Reason.MANUAL)
            pageUrl = url
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            canGoBack = view.canGoBack()
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            // 광고 때문에 onPageFinished가 한참 늦는 사이트: 화면이 그려지면 미리 한 번 시도.
            if (phase is Phase.Fetching && autoJob?.isActive != true) scheduleAuto(2_500)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            pageLoading = false
            pageUrl = url
            if (phase is Phase.Fetching) scheduleAuto(700)
            // 로그인 페이지에서 기사로 돌아왔다 → 잠깐 기다렸다가 본문을 다시 뽑는다.
            val t = target
            if (loginPending && url != null && t != null && ArticleUrl.sameArticle(t, url)) {
                loginPending = false
                scope.launch { delay(1_500); if (!destroyed) attempt(auto = false) }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val p = phase
            if (p is Phase.Fetching) {
                autoJob?.cancel(); timeoutJob?.cancel()
                log("load error ${error.errorCode}")
                phase = Phase.Failed(p.url, "인터넷 연결을 확인하고 다시 시도해 주세요.")
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            // 이 WebView는 더 쓸 수 없다: 화면을 닫는다.
            destroyed = true
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            message = "브라우저가 멈췄어요. 다시 열어 주세요"
            phase = Phase.Failed(target ?: "", "브라우저가 멈췄어요. 뒤로 갔다가 다시 열어 주세요.")
            return true
        }
    }

    private fun openExternal(url: String) {
        val intent = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            appContext.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            intent.getStringExtra("browser_fallback_url")?.takeIf { it.startsWith("https://") }?.let { webView.loadUrl(it) }
        } catch (_: SecurityException) {
        }
    }

    private fun log(msg: String) = Log.i(TAG, msg)

    companion object {
        const val TAG = "GlossLoad"
    }
}

/** 기본 WebView UA에서 WebView 표시를 뺀다. (단위 테스트 대상) */
internal fun modernUserAgent(ua: String): String =
    ua.replace("; wv)", ")").replace(Regex("Version/\\d+(\\.\\d+)* "), "")

/** 입력값 → 열 주소. "nytimes.com/..."처럼 scheme이 없으면 https를 붙인다. 주소가 아니면 null. */
internal fun normalizeInput(raw: String): String? {
    val s = raw.trim()
    val found = Regex("https?://\\S+").find(s)?.value
    val candidate = found ?: if (Regex("^[\\w.-]+\\.[a-z]{2,}(/\\S*)?$", RegexOption.IGNORE_CASE).matches(s)) "https://$s" else return null
    return candidate.trimEnd('.', ',', ')', '>', '"', '\'').takeIf { hostOf(it) != null }
}

// ---- 화면 조각 ---------------------------------------------------------------------

@Composable
private fun TopBar(ctl: LoadController, onClose: () -> Unit, onBack: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val phase = ctl.phase
    val canStepBack = phase is Phase.Browse && ctl.canGoBack
    WantedTopAppBar(
        windowInsets = WindowInsets(0),
        navigationIcon = {
            if (phase is Phase.Choose || !canStepBack) {
                WantedTopAppBarIconButton(painter = rememberVectorPainter(Icons.Outlined.Close), onClick = onClose)
            } else {
                WantedTopAppBarIconButton(painter = rememberVectorPainter(Icons.AutoMirrored.Outlined.ArrowBack), onClick = onBack)
            }
        },
        title = {
            when (phase) {
                is Phase.Choose -> Text("기사 가져오기", style = t.headline1Bold, color = c.foregroundNeutralPrimary)
                is Phase.Fetching, is Phase.Saving, is Phase.Failed -> {}
                is Phase.Browse -> {
                    val src = ctl.sourceForPage()
                    val host = hostOf(ctl.pageUrl ?: "") ?: ""
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (src != null) {
                            SourceIcon(src, size = 22.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Column {
                            Text(
                                src?.name ?: host.ifEmpty { "기사 가져오기" },
                                style = t.headline2Bold, color = c.foregroundNeutralPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (phase is Phase.Browse && host.isNotEmpty() && src == null) {
                                Text(host, style = t.caption1Regular, color = c.foregroundNeutralTertiary, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        actions = {
            if (phase is Phase.Browse) {
                WantedTopAppBarIconButton(painter = rememberVectorPainter(Icons.Outlined.Refresh), onClick = { ctl.reload() })
            }
        },
    )
}

/** 사이트 위 안내 띠. 웹 화면을 가리지 않게 한두 줄로만. */
@Composable
private fun Banner(reason: Reason, source: Source?, onLogin: (() -> Unit)?) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val (icon, title, body) = when (reason) {
        Reason.PAYWALL -> Triple(
            Icons.Outlined.Lock,
            if (onLogin != null) "구독 계정 로그인이 필요해요" else "로그인한 뒤 '본문 가져오기'를 눌러 주세요",
            source?.note,
        )
        Reason.NOT_ARTICLE -> Triple(Icons.Outlined.ErrorOutline, "기사를 연 뒤 '이 기사 읽기'를 눌러 주세요", null)
        Reason.SLOW -> Triple(Icons.Outlined.ErrorOutline, "기사가 다 보이면 '본문 가져오기'를 눌러 주세요", null)
        Reason.MANUAL -> Triple(Icons.Outlined.TouchApp, "읽고 싶은 기사를 열고 '이 기사 읽기'를 눌러 주세요", null)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (reason == Reason.PAYWALL) c.surfaceBrandSubtle else c.surfaceNeutralSecondary)
            .padding(start = 12.dp, end = if (onLogin != null && reason == Reason.PAYWALL) 8.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = if (reason == Reason.PAYWALL) c.foregroundBrandPrimary else c.foregroundNeutralSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = t.label1Bold, color = c.foregroundNeutralPrimary, maxLines = 2)
            if (body != null) Text(body, style = t.caption2Regular, color = c.foregroundNeutralSecondary, maxLines = 1)
        }
        if (onLogin != null && reason == Reason.PAYWALL) {
            Spacer(Modifier.width(8.dp))
            WantedButton(
                text = "로그인",
                type = ButtonType.PRIMARY,
                size = ButtonSize.SMALL,
                variant = ButtonVariant.SOLID,
                onClick = onLogin,
            )
        }
    }
}

@Composable
private fun BottomAction(ctl: LoadController, reason: Reason) {
    val c = DesignSystemTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.backgroundNeutralPrimary)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        WantedButton(
            text = if (reason == Reason.MANUAL || reason == Reason.NOT_ARTICLE) "이 기사 읽기" else "본문 가져오기",
            modifier = Modifier.fillMaxWidth(),
            type = ButtonType.PRIMARY,
            size = ButtonSize.LARGE,
            variant = ButtonVariant.SOLID,
            isLoading = ctl.extracting,
            enabled = !ctl.extracting,
            onClick = { ctl.extractNow() },
        )
    }
}

/** WebView를 가리는 불투명 덮개(아래 사이트가 눌리지 않게). */
@Composable
private fun Cover(content: @Composable () -> Unit) {
    val c = DesignSystemTheme.colors
    Box(
        Modifier
            .fillMaxSize()
            .background(c.backgroundNeutralPrimary)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) { content() }
}

/** 로딩: 읽기 화면 모양의 뼈대 + 아래 작은 안내. */
@Composable
private fun LoadingContent(source: Source?, caption: String) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (source != null) SourceIcon(source, size = 20.dp) else SourceIcon(SourceCatalog.WEB, size = 20.dp)
            Spacer(Modifier.width(8.dp))
            Text(source?.name ?: "웹 기사", style = t.label1Bold, color = c.foregroundNeutralSecondary)
        }
        Spacer(Modifier.height(16.dp))
        Bone(0.95f, 26.dp); Spacer(Modifier.height(8.dp)); Bone(0.7f, 26.dp)
        Spacer(Modifier.height(14.dp))
        Bone(0.35f, 14.dp)
        Spacer(Modifier.height(28.dp))
        repeat(3) { g ->
            listOf(1f, 0.97f, 1f, if (g == 1) 0.55f else 0.8f).forEach { w ->
                Bone(w, 15.dp); Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(14.dp))
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.fillMaxWidth().padding(bottom = 28.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WantedCircularProgressIndicator(Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(caption, style = t.label1Medium, color = c.foregroundNeutralSecondary)
        }
    }
}

@Composable
private fun Bone(fraction: Float, height: androidx.compose.ui.unit.Dp) {
    WantedSkeletonRectangle(Modifier.fillMaxWidth(fraction).height(height), shape = RoundedCornerShape(6.dp))
}

/** url 없이 열었을 때: 주소 붙여넣기 + 매체 홈에서 고르기. */
@Composable
private fun ChooseContent(ctl: LoadController) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val clipboard = LocalClipboardManager.current
    val selected = remember { runCatching { Graph.settings.selectedSources }.getOrDefault(emptySet()) }
    val ordered = remember(selected) { SourceCatalog.sources.sortedBy { if (it.id in selected) 0 else 1 } }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                WantedTextField(
                    text = ctl.urlInput,
                    placeholder = "기사 주소를 붙여넣어 주세요",
                    title = "주소로 열기",
                    trailingButton = if (ctl.urlInput.isBlank()) "붙여넣기" else "열기",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { ctl.open(ctl.urlInput) }),
                    onClickTrailingButton = {
                        if (ctl.urlInput.isBlank()) {
                            clipboard.getText()?.text?.trim()?.let { ctl.urlInput = it }
                        } else {
                            ctl.open(ctl.urlInput)
                        }
                    },
                    onValueChange = { ctl.urlInput = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "매체에서 고르기", style = t.headline2Bold, color = c.foregroundNeutralPrimary,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Text(
                "사이트에서 기사를 고르면 본문만 가져와 Gloss에서 읽어요.",
                style = t.label2Regular, color = c.foregroundNeutralTertiary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        items(ordered, key = { it.id }) { s ->
            WantedListCell(
                text = s.name,
                description = if (s.paid) "구독 필요" else "무료",
                chevrons = true,
                verticalAlignCenter = true,
                leadingContent = { SourceIcon(s, size = 36.dp) },
                onClick = { ctl.showPage(s.homepage) },
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
