package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.codex.CodexConfig
import io.github.manig235.gloss.codex.CodexHost
import io.github.manig235.gloss.codex.CodexLog
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * PC에서 공식 Codex(rust-v0.170.0)를 찾는다. 바이너리는 저장소에 넣지 않고 desktop/scripts/fetch-codex.sh가 받는다.
 *
 * 찾는 순서:
 * 1. 개발용 환경 변수 GLOSS_CODEX(codex 실행 파일 경로; code-mode host는 같은 폴더).
 * 2. 앱 폴더(-Dgloss.home)의 runtime/<os>-<arch>/codex[.exe] — 배포본(패키징 스크립트가 넣음)과 개발 실행(fetch-codex.sh가 넣음) 공통.
 * 없으면 [binary]가 null → 분석은 FakeAnalyzer로 돈다(로그인 화면은 "이 PC에는 AI 실행 파일이 없어요").
 *
 * 무결성: Windows·macOS 실행 파일은 공식 릴리스에서 꺼낸 SHA-256으로 고정해 실행 전에 확인한다([PINNED]).
 * Linux(개발용)는 확인하지 않는다(압축 파일은 fetch_codex.py가 확인).
 */
object DesktopRuntime {
    const val VERSION = "rust-v0.170.0"

    /** "windows-x64", "mac-arm64", "mac-x64", "linux-x64"(개발용). */
    val platformDir: String = when {
        Platform.windows -> "windows-${Platform.arch}"
        Platform.mac -> "mac-${Platform.arch}"
        else -> "linux-${Platform.arch}"
    }
    private val exe = if (Platform.windows) ".exe" else ""
    val codexName = "codex$exe"
    val hostName = "codex-code-mode-host$exe"

    /** 플랫폼 폴더 → (파일 이름 → 공식 SHA-256). 여기 있는 것만 실행 전에 확인한다. */
    private val PINNED = mapOf(
        "windows-x64" to mapOf(
            "codex.exe" to "8d06dc231dba649c7d48d3eecab239c452a1ac498c41dd6492a6f301b90a22ce",
            "codex-code-mode-host.exe" to "4dd22666894cbad119023ed64c973105050146f59847bacb8094dfe456efbb62",
        ),
        // 공식 tar.gz에서 꺼낸 그대로(OpenAI 서명 포함). 앱 번들 서명 때 다시 서명하면 이 값을 새로 고친다.
        "mac-arm64" to mapOf(
            "codex" to "9248cfeebec9b4cc3034d5114caab10fbf426cbfa79dba410c5fa1b72762abd6",
            "codex-code-mode-host" to "7007fd77fcc428d80542dc272013a187691f5aab3014b0c7a4f11fad3b47c40e",
        ),
        "mac-x64" to mapOf(
            "codex" to "7803e86b50e10c2c7d992c11aa6640e854ac57746274944a801528cbbfcf23dc",
            "codex-code-mode-host" to "1711f3ed1f02f4d92782e8686d47d8f7f1692239e0f6a645f1bc07a1580f81a4",
        ),
    )

    /** 앱 폴더(배포본: 실행 파일 옆, 개발: desktop/). */
    val home: File? get() = System.getProperty("gloss.home")?.takeIf { it.isNotBlank() }?.let(::File)

    /** 실행할 codex. 없으면 null. 고정 해시가 있는데 다르면 IOException(다시 받아야 함). */
    fun binary(): File? {
        System.getenv("GLOSS_CODEX")?.takeIf { it.isNotBlank() }?.let { path ->
            return File(path).canonicalFile.takeIf { it.isFile }
        }
        val dir = home?.let { File(it, "runtime/$platformDir") } ?: return null
        val bin = File(dir, codexName).takeIf { it.isFile } ?: return null
        verify(dir)
        return bin
    }

    private val verified = HashSet<String>()

    @Synchronized
    private fun verify(dir: File) {
        val pins = PINNED[platformDir] ?: return
        for ((name, hash) in pins) {
            val f = File(dir, name)
            val key = f.path + ":" + f.length() + ":" + f.lastModified()
            if (key in verified) continue
            if (!f.isFile || sha256(f) != hash) throw IOException("AI 실행 파일($name)의 무결성을 확인하지 못했어요. 앱을 다시 받아 주세요.")
            verified += key
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * [CodexHost]의 PC 구현. 공식 바이너리를 그대로 실행한다(안드로이드의 ELF 패치·CONNECT 프록시 불필요).
 * 설정은 안드로이드와 같은 [CodexConfig](셸·웹 검색·커넥터·MCP 끔, 인증정보는 메모리에만).
 * 환경 변수는 비우고 필요한 것만 넘긴다(API 키·사용자 Codex 설정이 섞이지 않게).
 */
class DesktopCodexHost(private val paths: AppPaths, private val accountChanged: () -> Unit = {}) : CodexHost {
    override val available: Boolean get() = runCatching { DesktopRuntime.binary() != null }.getOrDefault(false)
    override val workspace: File get() = paths.workspace
    override val clientName: String = "gloss-desktop"

    override fun startProcess(): Process {
        val bin = DesktopRuntime.binary() ?: throw IOException("이 PC에는 AI 실행 파일(Codex)이 없어요")
        CodexConfig.write(paths.codexHome)
        val args = CodexConfig.secureArgs(listOf("app-server", "--listen", "stdio://", "--enable", "code_mode_host"))
        val pb = ProcessBuilder(listOf(bin.path) + args).directory(paths.workspace)
        val inherited = pb.environment().toMap()
        pb.environment().clear()
        inherited.filterKeys { it in PERMITTED }.forEach { (k, v) -> pb.environment()[k] = v }
        pb.environment()["CODEX_HOME"] = paths.codexHome.path
        pb.environment()["NO_COLOR"] = "1"
        if (!Platform.windows) pb.environment().putIfAbsent("HOME", System.getProperty("user.home"))
        // code-mode host는 PATH에서 찾는다: 이 실행 파일 폴더를 맨 앞에(사용자가 따로 깐 Codex와 섞이지 않게).
        pb.environment()["PATH"] = bin.parent + File.pathSeparator + (pb.environment()["PATH"] ?: "")
        CodexLog.line("[desktop] codex ${DesktopRuntime.VERSION} ${DesktopRuntime.platformDir} 시작")
        return pb.start()
    }

    override fun onAccountChanged() = accountChanged()

    private companion object {
        val PERMITTED = setOf(
            "PATH", "SystemRoot", "SYSTEMROOT", "WINDIR", "COMSPEC", "TEMP", "TMP", "USERPROFILE", "LOCALAPPDATA", "APPDATA",
            "HOME", "USER", "LOGNAME", "TMPDIR", "LANG", "LC_ALL",
            "SSL_CERT_FILE", "SSL_CERT_DIR", "HTTPS_PROXY", "HTTP_PROXY", "NO_PROXY", "https_proxy", "http_proxy", "no_proxy",
        )
    }
}
