package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.codex.ChatGptOAuth
import io.github.manig235.gloss.codex.CodexLog
import io.github.manig235.gloss.codex.CodexRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.concurrent.Executors

/**
 * PC의 ChatGPT 로그인(안드로이드 codex/CodexAuth와 같은 흐름).
 * - 기본은 브라우저 PKCE 로그인: 127.0.0.1:1455 콜백을 앱이 직접 받는다. 주소는 [openUrl]로 셸에 넘겨 기본 브라우저로 연다.
 * - 포트를 못 열면 기기 코드 방식으로 넘어간다(코드를 화면에 보여 준다).
 * - 토큰은 [SecretVault](DPAPI/키체인)에만. Codex에는 실행 중일 때 access token만 stdio로 넘긴다(auth.json 없음).
 */
class DesktopAuth(private val openUrl: (String) -> Unit) {

    sealed interface State {
        data object LoggedOut : State
        data class InProgress(val url: String? = null, val userCode: String? = null) : State
        data class LoggedIn(val email: String?, val plan: String?) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.LoggedOut)
    val state: StateFlow<State> = _state

    private val worker = Executors.newCachedThreadPool { r -> Thread(r, "gloss-login").apply { isDaemon = true } }
    @Volatile private var attempt: ChatGptOAuth.Attempt? = null

    fun isLoggedIn(): Boolean = runCatching { CodexRuntime.auth.stored() != null }.getOrDefault(false)

    /** 저장된 계정 상태를 다시 읽는다(Codex를 띄우지 않는다). */
    fun refresh() {
        if (attempt != null) return
        worker.execute { _state.value = readStored() }
    }

    private fun readStored(): State = try {
        val raw = CodexRuntime.auth.stored()
        if (raw == null) State.LoggedOut else State.LoggedIn(raw.email, raw.plan)
    } catch (e: IOException) {
        State.Error(e.message ?: "저장된 로그인을 읽지 못했어요")
    }

    fun login(deviceCode: Boolean) {
        val a = CodexRuntime.auth.newLogin()
        attempt = a
        _state.value = State.InProgress()
        worker.execute {
            try {
                val credentials = if (deviceCode) device(a) else try {
                    ChatGptOAuth.browser(a, prompt = { url, _ -> prompt(a, url, null) })
                } catch (e: IOException) {
                    a.check()
                    if (e.message?.contains("포트") == true) {
                        CodexLog.line("[auth] 브라우저 로그인 불가 → 기기 코드 방식")
                        device(a)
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

    private fun device(a: ChatGptOAuth.Attempt) = ChatGptOAuth.device(a, prompt = { url, code -> prompt(a, url, code) })

    /** 로그인 주소(와 기기 코드)를 화면에 알리고 브라우저로 연다. 주소에는 state·PKCE 값이 있어 로그에 남기지 않는다. */
    private fun prompt(a: ChatGptOAuth.Attempt, url: String, code: String?) {
        a.check()
        if (attempt !== a) throw IOException("로그인을 취소했어요")
        _state.value = State.InProgress(url = url, userCode = code)
        openUrl(url)
    }

    /** 브라우저를 다시 연다(사용자가 창을 닫았을 때). */
    fun reopen() {
        (state.value as? State.InProgress)?.url?.let(openUrl)
    }

    private fun finish(a: ChatGptOAuth.Attempt, s: State) {
        if (attempt !== a) return
        attempt = null
        _state.value = s
    }

    fun cancel() {
        val a = attempt
        CodexRuntime.auth.cancelLogin()
        attempt = null
        if (a != null) refresh()
    }

    fun logout() {
        cancel()
        worker.execute {
            val previous = try {
                CodexRuntime.auth.clear()
            } catch (_: Exception) {
                _state.value = State.Error("저장된 로그인을 지우지 못했어요. 다시 시도해 주세요.")
                return@execute
            }
            CodexRuntime.onLoggedOut()
            _state.value = State.LoggedOut
            if (previous != null) runCatching { ChatGptOAuth.revoke(previous) }
        }
    }

    fun close() { cancel(); worker.shutdownNow() }
}
