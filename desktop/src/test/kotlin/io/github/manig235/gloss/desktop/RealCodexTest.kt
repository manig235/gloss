package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.codex.ChatGptAuthManager
import io.github.manig235.gloss.codex.CodexRuntime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 실제 공식 Codex app-server를 이 PC에서 띄워 본다(desktop/runtime/<플랫폼>/codex가 있을 때만; fetch_codex.py로 받는다).
 * 로그인 없이: initialize → account/read(로그인 안 됨) → 종료. 실제 ChatGPT 호출은 하지 않는다.
 */
class RealCodexTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun appServerStartsLoggedOut() {
        val home = System.getProperty("gloss.test.home") ?: return
        assumeTrue(File(home, "runtime/${DesktopRuntime.platformDir}/${DesktopRuntime.codexName}").isFile)
        System.setProperty("gloss.home", home)
        val paths = AppPaths(tmp.root)
        CodexRuntime.install(DesktopCodexHost(paths), ChatGptAuthManager(SecretVault(paths.secrets).chatGpt()))
        assertTrue(CodexRuntime.isAvailable())
        runBlocking {
            val account = CodexRuntime.readAccount()
            assertFalse(account.loggedIn)
        }
        assertTrue(CodexRuntime.isRunning)
        assertTrue(File(paths.codexHome, "config.toml").readText().contains("shell_tool = false"))
        CodexRuntime.stop()
        val until = System.currentTimeMillis() + 5000
        while (CodexRuntime.isRunning && System.currentTimeMillis() < until) Thread.sleep(50)
        assertFalse(CodexRuntime.isRunning)
    }
}
