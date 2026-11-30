package io.github.manig235.gloss.codex

import java.io.File

/**
 * [CodexRuntime]이 쓰는 플랫폼 쪽 일. 안드로이드는 [AndroidCodexHost](nativeLibraryDir의 libcodex.so + 로컬 CONNECT 프록시 +
 * 포그라운드 서비스), PC는 desktop/의 구현(공식 Windows·macOS 바이너리를 그대로 실행)이 맡는다.
 */
interface CodexHost {
    /** 이 기기에서 Codex를 실행할 수 있는가(바이너리가 있음). */
    val available: Boolean

    /** 스레드 cwd(읽기 전용 샌드박스 안 작업 폴더). */
    val workspace: File

    /** initialize의 clientInfo.name(예: "gloss-android", "gloss-desktop"). */
    val clientName: String

    /** `codex app-server --listen stdio://` 프로세스를 띄운다(환경·설정 파일 준비 포함). 실패하면 IOException. */
    fun startProcess(): Process

    /** 프로세스가 도는 동안 붙잡을 것(안드로이드: 포그라운드 서비스). */
    fun hold() {}
    fun release() {}

    /** app-server가 계정 변경을 알렸을 때(로그인 화면 상태를 다시 읽게). */
    fun onAccountChanged() {}

    /** 프로세스 stderr를 어디로 보낼지. 기본은 [CodexLog]로(가린 뒤). */
    fun drainStderr(process: Process) {
        Thread({
            try {
                process.errorStream.bufferedReader(Charsets.UTF_8).forEachLine { CodexLog.line("[err] ${it.replace(ANSI, "")}") }
            } catch (_: java.io.IOException) {
            }
        }, "codex-err").apply { isDaemon = true }.start()
    }

    private companion object {
        val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    }
}
