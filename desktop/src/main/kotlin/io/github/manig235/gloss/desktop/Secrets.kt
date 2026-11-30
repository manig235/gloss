package io.github.manig235.gloss.desktop

import com.sun.jna.platform.win32.Crypt32Util
import io.github.manig235.gloss.codex.ChatGptVault
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * 로그인 토큰 저장소(영민이와 같은 방식). 평문 파일로 두지 않는다.
 * - Windows: 현재 사용자 DPAPI로 암호화한 파일(secrets/chatgpt.dpapi). 따로 저장한 암호화 키 없음.
 * - macOS: 로그인 키체인(`security` 명령, 서비스 "Gloss"). ※ 이 Linux 개발 환경에서는 실측하지 못했다(Mac 담당이 확인).
 * - Linux(개발용): 메모리에만(앱을 끄면 다시 로그인). -Dgloss.secrets=file이면 0600 파일(개발 편의, 배포본은 쓰지 않음).
 */
class SecretVault(private val directory: File) {
    private val memory = mutableMapOf<String, String>()
    private val devFile = System.getProperty("gloss.secrets") == "file"

    private fun checkName(name: String) = require(name in NAMES)

    @Synchronized fun read(name: String): String? {
        checkName(name)
        return when {
            Platform.windows -> File(directory, "$name.dpapi").takeIf { it.exists() }?.let { f ->
                try { Crypt32Util.cryptUnprotectData(f.readBytes()).toString(Charsets.UTF_8) }
                catch (_: Exception) { throw IOException("저장된 로그인을 열지 못했어요. 로그아웃한 뒤 다시 로그인해 주세요.") }
            }
            Platform.mac -> Keychain.read(name)
            devFile -> File(directory, "$name.dev").takeIf { it.exists() }?.readText()
            else -> memory[name]
        }
    }

    @Synchronized fun write(name: String, value: String) {
        checkName(name)
        when {
            Platform.windows -> try {
                val protected = Crypt32Util.cryptProtectData(value.toByteArray(Charsets.UTF_8))
                // 암호문을 풀어 보고 나서 바꾼다(쓸 수 있는 로그인을 망가뜨리지 않게).
                check(Crypt32Util.cryptUnprotectData(protected).toString(Charsets.UTF_8) == value)
                atomicWrite(File(directory, "$name.dpapi"), protected)
            } catch (_: Exception) { throw IOException("로그인 정보를 Windows에 암호화해 저장하지 못했어요") }
            Platform.mac -> Keychain.write(name, value)
            devFile -> File(directory, "$name.dev").also { f ->
                atomicWrite(f, value.toByteArray(Charsets.UTF_8))
                runCatching { Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
            }
            else -> memory[name] = value
        }
    }

    @Synchronized fun clear(name: String) {
        checkName(name)
        memory.remove(name)
        Files.deleteIfExists(File(directory, "$name.dpapi").toPath())
        Files.deleteIfExists(File(directory, "$name.dev").toPath())
        if (Platform.mac) Keychain.delete(name)
    }

    /** CodexRuntime의 로그인 관리자([io.github.manig235.gloss.codex.ChatGptAuthManager])가 쓰는 창구. */
    internal fun chatGpt(): ChatGptVault = object : ChatGptVault {
        override fun load() = read(CHATGPT)
        override fun save(value: String) = write(CHATGPT, value)
        override fun clear() = clear(CHATGPT)
    }

    /** macOS 로그인 키체인. 값은 표준 입력이 아니라 인자로 넘어가므로 같은 사용자의 프로세스 목록에 잠깐 보일 수 있다 → Mac 담당이 Security.framework(JNA)로 바꾸는 것을 권장. */
    private object Keychain {
        private const val SERVICE = "Gloss"
        private fun run(vararg args: String): Pair<Int, String> {
            val p = ProcessBuilder(listOf("/usr/bin/security") + args).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(15, TimeUnit.SECONDS)) { p.destroyForcibly(); throw IOException("키체인 응답이 없어요") }
            return p.exitValue() to out
        }
        fun read(name: String): String? {
            val (code, out) = run("find-generic-password", "-s", SERVICE, "-a", name, "-w")
            return if (code == 0) out.trimEnd('\n') else null
        }
        fun write(name: String, value: String) {
            val (code, _) = run("add-generic-password", "-U", "-s", SERVICE, "-a", name, "-w", value)
            if (code != 0) throw IOException("로그인 정보를 키체인에 저장하지 못했어요")
        }
        fun delete(name: String) { runCatching { run("delete-generic-password", "-s", SERVICE, "-a", name) } }
    }

    companion object {
        const val CHATGPT = "chatgpt"
        private val NAMES = setOf(CHATGPT)
    }
}
