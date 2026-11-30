package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.codex.ChatGptAuthManager
import io.github.manig235.gloss.codex.CodexRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * ChatGPT 로그인 시작 → 셸에 열 주소(auth.openai.com, PKCE·state 포함)가 나오고 화면 상태가 "진행 중" → 취소하면 로그아웃 상태.
 * 실제 계정·네트워크는 쓰지 않는다(브라우저를 열지 않고 주소만 확인).
 */
class AuthFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun browserLoginOpensOpenAiAuthAndCancels() {
        val paths = AppPaths(tmp.root)
        CodexRuntime.install(DesktopCodexHost(paths), ChatGptAuthManager(SecretVault(paths.secrets).chatGpt()))
        val urls = LinkedBlockingQueue<String>()
        val auth = DesktopAuth(openUrl = { urls.put(it) })
        auth.login(deviceCode = false)
        val url = URI(urls.poll(10, TimeUnit.SECONDS) ?: error("로그인 주소가 나오지 않았어요"))
        assertEquals("auth.openai.com", url.host)
        assertTrue(url.rawQuery.contains("code_challenge="))
        assertTrue(url.rawQuery.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A1455"))
        assertTrue(auth.state.value is DesktopAuth.State.InProgress)
        auth.cancel()
        val until = System.currentTimeMillis() + 5000
        while (auth.state.value !is DesktopAuth.State.LoggedOut && System.currentTimeMillis() < until) Thread.sleep(50)
        assertTrue(auth.state.value is DesktopAuth.State.LoggedOut)
        assertTrue(!auth.isLoggedIn())
        auth.close()
    }
}
