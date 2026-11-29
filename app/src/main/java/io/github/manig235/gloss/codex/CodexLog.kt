package io.github.manig235.gloss.codex

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Codex 실행 로그. 모든 줄을 [LogRedact]로 가린 뒤 앱 내부 파일(`files/codex.log`, 1MB에서 `.1`로 한 번 회전)과
 * 메모리(최근 [TAIL_LINES]줄, 디버그 화면용)에 남긴다. `adb shell run-as <패키지> cat files/codex.log`로 읽는다.
 */
object CodexLog {
    private const val MAX_FILE_BYTES = 1_000_000L
    private const val TAIL_LINES = 300

    private val lock = Any()
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var file: File? = null
    private var fileBytes = 0L
    private val tail = ArrayDeque<String>()

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    /** 최근 로그(가린 뒤). */
    val lines: StateFlow<List<String>> = _lines

    fun init(dir: File) = synchronized(lock) {
        val f = File(dir, "codex.log")
        file = f
        fileBytes = f.length()
        if (fileBytes > MAX_FILE_BYTES) rotate()
    }

    fun line(raw: String) {
        val msg = LogRedact.redact(raw)
        val stamped = synchronized(timeFmt) { timeFmt.format(Date()) } + " " + msg
        synchronized(lock) {
            file?.let { f ->
                try {
                    val bytes = (stamped + "\n").toByteArray(Charsets.UTF_8)
                    if (fileBytes + bytes.size > MAX_FILE_BYTES) rotate()
                    FileOutputStream(f, true).use { it.write(bytes) }
                    fileBytes += bytes.size
                } catch (_: IOException) {
                }
            }
            tail.addLast(stamped)
            while (tail.size > TAIL_LINES) tail.removeFirst()
            _lines.value = tail.toList()
        }
    }

    /** [lock]을 잡고 부른다. */
    private fun rotate() {
        val f = file ?: return
        val old = File(f.path + ".1")
        old.delete()
        if (!f.renameTo(old)) f.delete()
        fileBytes = 0L
    }
}
