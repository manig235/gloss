package io.github.manig235.gloss.codex

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * ChatGPT 로그인 창구(온보딩·설정 화면이 쓴다).
 * 지금은 자리표시 구현이다. codex/ 담당 작업이 etl-android의 로그인 흐름(브라우저 PKCE 기본, 기기 코드 폴백,
 * Keystore 저장)으로 교체한다. 공개 시그니처는 유지한다.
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

    /** 저장된 계정 상태를 다시 읽는다. */
    fun refresh(context: Context) {}

    /** 로그인 시작(브라우저). 실패하면 기기 코드 방식으로 넘어간다. 결과는 [state]로. */
    fun startLogin(context: Context) {
        _state.value = State.LoggedIn(email = "fake@example.com", plan = "plus")
    }

    fun cancelLogin(context: Context) { _state.value = State.LoggedOut }

    fun logout(context: Context) { _state.value = State.LoggedOut }

    /** 이 계정이 쓸 수 있는 모델 목록(설정의 모델 선택). */
    suspend fun models(context: Context): List<ModelOption> = emptyList()
}
