package io.github.manig235.gloss.desktop

import com.sun.jna.platform.win32.Crypt32Util
import io.github.manig235.gloss.codex.ChatGptVault
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * 로그인 토큰 저장소(영민이와 같은 방식). 평문 파일로 두지 않는다.
 * - Windows: 현재 사용자 DPAPI로 암호화한 파일(secrets/chatgpt.dpapi). 따로 저장한 암호화 키 없음.
 * - macOS: 로그인 키체인(서비스 "Gloss", [MacKeychain] = Security.framework를 JNA로 직접 호출, 값이 프로세스 인자에 실리지 않음).
 *   ※ 이 Linux 개발 환경에서는 가짜 API로만 시험했다(실제 Mac 키체인은 미확인).
 * - Linux(개발용): 메모리에만(앱을 끄면 다시 로그인). -Dgloss.secrets=file이면 0600 파일(개발 편의, 배포본은 쓰지 않음).
 */
class SecretVault internal constructor(private val directory: File, keychain: (() -> MacKeychain)?) {
    constructor(directory: File) : this(directory, null)

    /** macOS 키체인(테스트는 가짜를 넘긴다). 처음 쓸 때 Security.framework를 불러온다. */
    private val keychainSource = keychain ?: if (Platform.mac) { { MacKeychain.system() } } else null
    private val mac: MacKeychain? by lazy {
        keychainSource?.let { source -> try { source() } catch (e: Throwable) { throw IOException("macOS 키체인을 열지 못했어요", e) } }
    }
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
            keychainSource != null -> mac!!.read(name)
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
            keychainSource != null -> mac!!.write(name, value)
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
        if (keychainSource != null) mac!!.delete(name)
    }

    /** CodexRuntime의 로그인 관리자([io.github.manig235.gloss.codex.ChatGptAuthManager])가 쓰는 창구. */
    internal fun chatGpt(): ChatGptVault = object : ChatGptVault {
        override fun load() = read(CHATGPT)
        override fun save(value: String) = write(CHATGPT, value)
        override fun clear() = clear(CHATGPT)
    }

    companion object {
        const val CHATGPT = "chatgpt"
        private val NAMES = setOf(CHATGPT)
    }
}
