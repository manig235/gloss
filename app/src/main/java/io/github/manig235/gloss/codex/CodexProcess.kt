package io.github.manig235.gloss.codex

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * 공식 Codex 바이너리(`nativeLibraryDir/libcodex.so`, 정적 musl ELF) 실행 준비(etl-android CodexRunner.prepare).
 *
 * - HOME/CODEX_HOME/작업 폴더는 앱 내부 저장소.
 * - musl 정적 바이너리는 DNS를 못 하므로 앱의 localhost CONNECT 프록시([LocalConnectProxy])를 HTTPS_PROXY 등으로 넘긴다.
 *   프록시는 앱 프로세스마다 새 Basic 자격 증명을 요구한다.
 * - CA 번들은 assets의 cacert.pem을 복사해 SSL_CERT_FILE로 넘긴다.
 * - 이미 환경에 있던 API 키·프록시·인증서 변수는 지운다.
 */
internal object CodexProcess {

    private val PROXY_VARS = listOf("HTTPS_PROXY", "HTTP_PROXY", "https_proxy", "http_proxy", "ALL_PROXY", "all_proxy", "NO_PROXY", "no_proxy")
    private var proxy: LocalConnectProxy? = null

    fun binary(context: Context): File = File(context.applicationInfo.nativeLibraryDir, "libcodex.so")

    fun bundledVersion(context: Context): String = try {
        context.assets.open("codex-version.txt").bufferedReader().use { it.readText().trim() }
    } catch (_: IOException) {
        "(codex-version.txt 없음)"
    }

    /** 기본 provider가 sibling libcodex-modehost.so를 grpc+stdio 파이프로 직접 실행한다(TCP 포트 없음). */
    fun appServerArgs(): List<String> = listOf("app-server", "--listen", "stdio://", "--enable", "code_mode_host")

    /** 시작 직전의 [ProcessBuilder]. 바이너리가 없으면 [IOException]. */
    fun prepare(context: Context, args: List<String>): ProcessBuilder {
        val app = context.applicationContext
        // 평문 auth.json이 남아 있으면 먼저 암호화 저장소로 옮기고 지운다(실패하면 시작하지 않는다).
        ChatGptAuthStorage.prepare(app)
        CodexLog.line("[app] device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        CodexLog.line("[app] bundled codex: ${bundledVersion(app)}")
        val bin = binary(app)
        CodexLog.line("[app] binary exists=${bin.exists()} size=${if (bin.exists()) bin.length() else -1}")
        if (!bin.exists()) throw IOException("Codex 실행 파일이 없어요(scripts/fetch-codex.sh 후 다시 빌드)")

        val files = app.filesDir
        val home = File(files, "home").apply { mkdirs() }
        val codexHome = File(files, "codex-home").apply { mkdirs() }
        val workspace = File(files, "workspace").apply { mkdirs() }
        CodexConfig.write(codexHome)

        val full = CodexConfig.secureArgs(args)
        val pb = ProcessBuilder(listOf(bin.path) + full).directory(workspace)
        val env = pb.environment()
        PROXY_VARS.forEach { env.remove(it) }
        listOf("SSL_CERT_FILE", "SSL_CERT_DIR", "OPENAI_API_KEY", "CODEX_API_KEY").forEach { env.remove(it) }
        val set = LinkedHashMap<String, String>()
        set["HOME"] = home.path
        set["CODEX_HOME"] = codexHome.path
        set["TMPDIR"] = app.cacheDir.path
        set["SHELL"] = "/system/bin/sh"
        val inherited = env["PATH"].orEmpty()
        set["PATH"] = if (inherited.split(':').contains("/system/bin")) inherited
        else listOf("/system/bin", inherited).filter { it.isNotEmpty() }.joinToString(":")
        set["RUST_BACKTRACE"] = "1"
        set["NO_COLOR"] = "1"

        val p = ensureProxy() ?: throw IOException("로컬 프록시를 시작하지 못했어요")
        val url = p.url
        for (k in listOf("HTTPS_PROXY", "HTTP_PROXY", "https_proxy", "http_proxy", "ALL_PROXY")) set[k] = url
        set["NO_PROXY"] = "localhost,127.0.0.1"

        val pem = File(files, "cacert.pem")
        try {
            app.assets.open("cacert.pem").use { input -> pem.outputStream().use { input.copyTo(it) } }
            set["SSL_CERT_FILE"] = pem.path
        } catch (e: IOException) {
            CodexLog.line("[app] cacert.pem 복사 실패: ${e.message}")
        }
        env.putAll(set)
        CodexLog.line("[app] cmd: libcodex.so ${full.joinToString(" ")}")
        set.forEach { (k, v) -> CodexLog.line("[app] env $k=${if (k in PROXY_VARS) v.replace(Regex("//[^@/]*@"), "//***@") else v}") }
        return pb
    }

    /** stderr 같은 스트림을 로그로 흘려보낸다(가린 뒤). */
    fun pump(stream: InputStream, tag: String) {
        Thread({
            try {
                stream.bufferedReader(Charsets.UTF_8).forEachLine { CodexLog.line("[$tag] ${it.replace(ANSI, "")}") }
            } catch (_: IOException) {
            }
        }, "codex-$tag").apply { isDaemon = true }.start()
    }

    private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")

    /**
     * 점검용: Codex가 쓰는 것과 같은 방식(Basic 자격 증명)으로 로컬 프록시에 `CONNECT host:443`을 보내 응답 줄을 돌려준다.
     * 블로킹(네트워크). 성공이면 "HTTP/1.1 200 Connection established".
     */
    fun proxyProbe(host: String = "chatgpt.com"): String {
        val p = ensureProxy() ?: return "프록시 시작 실패"
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress("127.0.0.1", p.port), 5000)
            s.soTimeout = 20_000
            val auth = java.util.Base64.getEncoder().encodeToString("${p.user}:${p.password}".toByteArray())
            s.getOutputStream().write("CONNECT $host:443 HTTP/1.1\r\nHost: $host:443\r\nProxy-Authorization: Basic $auth\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            return s.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine() ?: "(응답 없음)"
        }
    }

    @Synchronized
    private fun ensureProxy(): LocalConnectProxy? {
        proxy?.let { return it }
        return try {
            LocalConnectProxy({ CodexLog.line(it) }).start().also { proxy = it }
        } catch (e: IOException) {
            CodexLog.line("[proxy] start 실패: ${e.message}")
            null
        }
    }
}
