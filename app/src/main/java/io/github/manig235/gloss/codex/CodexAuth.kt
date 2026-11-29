package io.github.manig235.gloss.codex

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.concurrent.Executors

/**
 * ChatGPT 로그인 창구(온보딩·설정 화면이 쓴다). etl-android의 앱 소유 로그인 흐름을 옮겼다.
 *
 * - 기본은 브라우저 PKCE 로그인(127.0.0.1:1455 콜백을 앱이 직접 받는다). 포트를 못 열거나 브라우저가 없으면 기기 코드 방식으로 넘어간다.
 * - 받은 토큰은 Keystore AES-GCM 저장소에만 둔다. Codex에는 실행 중일 때 access token만 stdio로 넘긴다(auth.json 없음).
 * - 로그인 중에는 포그라운드 서비스를 붙잡는다(브라우저로 나간 동안 앱의 DNS가 막히지 않게).
 * - 로그인 상태는 Codex를 띄우지 않고 저장소만 보고 정한다([refresh]).
 */
object CodexAuth {

    sealed interface State {
        data object LoggedOut : State
        /** 브라우저 로그인 진행 중. 기기 코드 방식이면 userCode/url을 화면에 보여준다. */
        data class InProgress(val userCode: String? = null, val url: String? = null) : State
        data class LoggedIn(val email: String?, val plan: String?) : State
        data class Error(val message: String) : State
    }

    data class ModelOption(val id: String, val displayName: String, val isDefault: Boolean = false)

    private val _state = MutableStateFlow<State>(State.LoggedOut)
    val state: StateFlow<State> = _state

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newCachedThreadPool { r -> Thread(r, "gloss-login").apply { isDaemon = true } }
    private val lock = Any()
    @Volatile private var attempt: ChatGptOAuth.Attempt? = null
    private var serviceHeld = false

    @Volatile private var appCtx: Context? = null

    private fun ensureInit(context: Context) {
        CodexRuntime.init(context)
        if (appCtx == null) appCtx = context.applicationContext
    }

    /** 저장된 계정 상태를 다시 읽는다(Codex를 띄우지 않는다). */
    fun refresh(context: Context) {
        ensureInit(context)
        if (attempt != null) return
        worker.execute { _state.value = readStored() }
    }

    private fun readStored(): State = try {
        val raw = CodexRuntime.auth.stored()
        if (raw == null) State.LoggedOut else State.LoggedIn(raw.email, raw.plan)
    } catch (e: IOException) {
        State.Error(e.message ?: "저장된 로그인을 읽지 못했어요")
    }

    /** 저장된 ChatGPT 로그인이 있는가(빠른 확인, 네트워크 없음). */
    fun isLoggedIn(context: Context): Boolean {
        ensureInit(context)
        return runCatching { CodexRuntime.auth.stored() != null }.getOrDefault(false)
    }

    /** 로그인 시작(브라우저). 실패하면 기기 코드 방식으로 넘어간다. 결과는 [state]로. */
    fun startLogin(context: Context) = start(context, deviceCode = false)

    /** 기기 코드 방식으로 바로 로그인한다(브라우저 콜백이 막히는 환경용). */
    fun startDeviceCodeLogin(context: Context) = start(context, deviceCode = true)

    private fun start(context: Context, deviceCode: Boolean) {
        val app = context.applicationContext
        ensureInit(app)
        val a = CodexRuntime.auth.newLogin()
        synchronized(lock) {
            attempt = a
            if (!serviceHeld) { CodexService.acquire(app); serviceHeld = true }
        }
        _state.value = State.InProgress()
        worker.execute {
            try {
                val credentials = if (deviceCode) device(app, a) else try {
                    ChatGptOAuth.browser(a, prompt = { url, _ -> prompt(app, a, url, null) })
                } catch (e: IOException) {
                    a.check() // 취소·시간 초과면 그대로 끝낸다.
                    if (e.message == BROWSER_UNAVAILABLE || e.message?.contains("포트") == true) {
                        CodexLog.line("[auth] 브라우저 로그인 불가 → 기기 코드 방식")
                        device(app, a)
                    } else throw e
                }
                if (attempt !== a || !CodexRuntime.auth.finishLogin(a, credentials)) return@execute
                CodexRuntime.auth.confirmLogin(a)
                CodexRuntime.onCredentialsChanged(credentials)
                CodexLog.line("[auth] 로그인 완료")
                finish(a, State.LoggedIn(credentials.email, credentials.plan))
            } catch (e: Exception) {
                if (attempt !== a) return@execute
                runCatching { CodexRuntime.auth.rollbackLogin(a) }
                CodexLog.line("[auth] 로그인 실패: ${e.javaClass.simpleName}")
                finish(a, State.Error(e.message?.takeIf { it.isNotBlank() } ?: "로그인하지 못했어요. 다시 시도해 주세요."))
            }
        }
    }

    private fun device(app: Context, a: ChatGptOAuth.Attempt): ChatGptCredentials =
        ChatGptOAuth.device(a, prompt = { url, code -> prompt(app, a, url, code) })

    private const val BROWSER_UNAVAILABLE = "브라우저를 열 수 없어요"

    /** 로그인 주소(와 기기 코드)를 화면에 알리고 브라우저로 연다. 주소에는 state·PKCE 값이 있어 로그에 남기지 않는다. */
    private fun prompt(app: Context, a: ChatGptOAuth.Attempt, url: String, code: String?) {
        a.check()
        if (attempt !== a) throw IOException("로그인을 취소했어요")
        _state.value = State.InProgress(userCode = code, url = url)
        if (code != null) copySensitive(app, code)
        val opened = java.util.concurrent.CompletableFuture<Boolean>()
        main.post {
            opened.complete(runCatching {
                app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess)
        }
        val ok = runCatching { opened.get(5, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)
        if (!ok && code == null) throw IOException(BROWSER_UNAVAILABLE)
    }

    private fun finish(a: ChatGptOAuth.Attempt, s: State) {
        val app = appCtx
        synchronized(lock) {
            if (attempt !== a) return
            attempt = null
            if (serviceHeld && app != null) { CodexService.release(app); serviceHeld = false }
        }
        _state.value = s
    }

    fun cancelLogin(context: Context) {
        ensureInit(context)
        val a = attempt
        CodexRuntime.auth.cancelLogin()
        synchronized(lock) {
            attempt = null
            if (serviceHeld) { CodexService.release(context.applicationContext); serviceHeld = false }
        }
        if (a != null) refresh(context)
    }

    fun logout(context: Context) {
        cancelLogin(context)
        worker.execute {
            val previous = try {
                CodexRuntime.auth.clear()
            } catch (e: Exception) {
                _state.value = State.Error("저장된 로그인을 지우지 못했어요. 다시 시도해 주세요.")
                return@execute
            }
            CodexRuntime.onLoggedOut()
            _state.value = State.LoggedOut
            if (previous != null) runCatching { ChatGptOAuth.revoke(previous) }
        }
    }

    /** 이 계정이 쓸 수 있는 모델 목록(설정의 모델 선택). Codex를 잠깐 띄운다. 실패하면 빈 목록. */
    suspend fun models(context: Context): List<ModelOption> {
        ensureInit(context)
        if (!CodexRuntime.isAvailable(context)) return emptyList()
        val list = try {
            CodexRuntime.listModels()
        } catch (e: IOException) {
            emptyList()
        }
        return list.map { ModelOption(it.model, it.displayName, it.isDefault) }
    }

    /** app-server가 계정 변경을 알렸을 때. 저장소 기준 상태를 다시 읽는다. */
    internal fun onServerAccountChanged() {
        if (attempt == null && CodexRuntime.isInitialized) worker.execute { _state.value = readStored() }
    }

    /** 일회용 코드를 클립보드에 넣는다(민감 정보 표시로 미리보기에서 가린다). */
    private fun copySensitive(app: Context, text: String) {
        main.post {
            runCatching {
                val cm = app.getSystemService(ClipboardManager::class.java)
                val clip = ClipData.newPlainText("code", text)
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                cm.setPrimaryClip(clip)
            }
        }
    }
}
