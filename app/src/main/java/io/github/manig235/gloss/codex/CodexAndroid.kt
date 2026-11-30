package io.github.manig235.gloss.codex

import android.content.Context
import java.io.File
import java.io.IOException

/** [CodexHost]의 안드로이드 구현: APK의 libcodex.so를 [CodexProcess]로 준비해 실행하고, 도는 동안 [CodexService]를 붙잡는다. */
internal class AndroidCodexHost(private val app: Context) : CodexHost {
    override val available: Boolean get() = CodexProcess.binary(app).exists()
    override val workspace: File get() = File(app.filesDir, "workspace")
    override val clientName: String = "gloss-android"
    override fun startProcess(): Process = CodexProcess.prepare(app, CodexProcess.appServerArgs()).start()
    override fun hold() = CodexService.acquire(app)
    override fun release() = CodexService.release(app)
    override fun onAccountChanged() = CodexAuth.onServerAccountChanged()
    override fun drainStderr(process: Process) = CodexProcess.pump(process.errorStream, "err")
}

/** Keystore AES-GCM 저장소([ChatGptSecretStore])를 쓰는 로그인 관리자. */
internal fun androidAuthManager(context: Context): ChatGptAuthManager = ChatGptAuthManager(object : ChatGptVault {
    private val store = ChatGptSecretStore(context)
    override fun load() = synchronized(ChatGptAuthStorage.lock) {
        store.load().also { if (it == null && store.has()) throw IOException("암호화한 ChatGPT 로그인을 읽지 못했어요. 로그아웃 후 다시 로그인해 주세요.") }
    }
    override fun save(value: String) = synchronized(ChatGptAuthStorage.lock) { store.save(value) }
    override fun clear() = ChatGptAuthStorage.clear(context)
})

/** 안드로이드 초기화(한 번만): 로그 파일, 실행 환경, Keystore 로그인 저장소. */
fun CodexRuntime.init(context: Context) {
    if (isInitialized) return
    synchronized(CodexRuntime) {
        if (isInitialized) return
        val app = context.applicationContext
        CodexLog.init(app.filesDir)
        install(AndroidCodexHost(app), androidAuthManager(app))
        // 남은 평문 auth.json이 있으면 암호화 저장소로 옮기고 지운다(실패해도 앱 시작은 막지 않는다; 실행 직전에 다시 한다).
        Thread({ runCatching { ChatGptAuthStorage.prepare(app) }.onFailure { CodexLog.line("[auth] 로그인 정보 보호 실패: ${it.javaClass.simpleName}") } },
            "gloss-auth-migration").apply { isDaemon = true }.start()
    }
}

/** 이 APK에 Codex 바이너리가 들어 있는가. */
fun CodexRuntime.isAvailable(context: Context): Boolean {
    init(context)
    return isAvailable()
}
