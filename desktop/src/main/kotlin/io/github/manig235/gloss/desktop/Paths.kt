package io.github.manig235.gloss.desktop

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** 실행 중인 OS. 경로·비밀 저장소·Codex 바이너리 고르기에만 쓴다. */
object Platform {
    private val name = System.getProperty("os.name").orEmpty()
    val windows = name.startsWith("Windows", ignoreCase = true)
    val mac = name.startsWith("Mac", ignoreCase = true) || name.startsWith("Darwin", ignoreCase = true)
    val linux = !windows && !mac
    /** "x64" 또는 "arm64"(그 밖은 그대로). */
    val arch: String = when (val a = System.getProperty("os.arch").orEmpty().lowercase()) {
        "amd64", "x86_64" -> "x64"
        "aarch64", "arm64" -> "arm64"
        else -> a
    }
}

/**
 * 사용자 데이터 폴더(기기마다 따로, 동기화 없음).
 * - Windows: %LOCALAPPDATA%\Gloss
 * - macOS: ~/Library/Application Support/Gloss
 * - Linux(개발용): $XDG_DATA_HOME/gloss 또는 ~/.local/share/gloss
 * 테스트·개발은 -Dgloss.data(=셸의 GLOSS_DATA_HOME)로 다른 폴더를 쓴다.
 */
class AppPaths(val root: File = defaultRoot()) {
    init { root.mkdirs() }
    val db: File get() = File(root, "gloss.db")
    val settings: File get() = File(root, "settings.json")
    val codexHome: File = File(root, "codex-home").apply { mkdirs() }
    val workspace: File = File(root, "workspace").apply { mkdirs() }
    val secrets: File = File(root, "secrets").apply { mkdirs() }
    val logs: File = File(root, "logs").apply { mkdirs() }
    /** 공식 Codex를 처음 실행 때 받아 두는 곳(배포본에 runtime/이 동봉돼 있으면 쓰지 않는다). */
    val runtime: File get() = File(root, "runtime")

    /** 두 프로세스가 같은 DB·로그인을 동시에 쓰지 않게 잠근다. */
    fun lock(): AutoCloseable {
        val channel = FileChannel.open(File(root, "app.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val lock = try { channel.tryLock() } catch (_: Exception) { null }
        if (lock == null) { channel.close(); throw IOException("Gloss가 이미 실행 중이에요. 열려 있는 창을 확인해 주세요.") }
        return AutoCloseable { lock.release(); channel.close() }
    }

    companion object {
        fun defaultRoot(): File {
            System.getProperty("gloss.data")?.takeIf { it.isNotBlank() }?.let { return File(it) }
            val home = System.getProperty("user.home")
            return when {
                Platform.windows -> File(System.getenv("LOCALAPPDATA") ?: throw IOException("Windows 사용자 폴더를 찾지 못했어요"), "Gloss")
                Platform.mac -> File(home, "Library/Application Support/Gloss")
                else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "gloss")
            }
        }
    }
}

/** 임시 파일에 쓰고 바꿔치기(쓰다가 꺼져도 옛 파일이 남는다). */
internal fun atomicWrite(file: File, bytes: ByteArray) {
    file.parentFile.mkdirs()
    val temp = Files.createTempFile(file.parentFile.toPath(), ".gloss-", ".tmp")
    try {
        Files.write(temp, bytes)
        try { Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: AtomicMoveNotSupportedException) { Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING) }
    } finally { Files.deleteIfExists(temp) }
}
