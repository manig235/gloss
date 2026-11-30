package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.codex.CodexRuntime
import org.json.JSONObject

/**
 * PC 백엔드 진입점. Electron 셸과 표준 입출력(줄마다 JSON 하나)으로만 이야기한다(네트워크 포트를 열지 않는다).
 * 셸이 -Dgloss.home(앱 폴더)과 -Dgloss.data(사용자 데이터 폴더)를 넘긴다.
 */
fun main() {
    System.setProperty("java.awt.headless", "true")
    val output = System.out.bufferedWriter(Charsets.UTF_8)
    // 다른 코드가 표준 출력에 쓰면 파이프가 깨지므로 System.out은 표준 오류로 돌린다.
    System.setOut(System.err)
    fun emit(value: JSONObject) = synchronized(output) { output.write(value.toString()); output.newLine(); output.flush() }

    val paths = try { AppPaths() } catch (e: Exception) {
        emit(JSONObject().put("type", "fatal").put("message", e.message ?: "사용자 폴더를 열지 못했어요")); return
    }
    val lock = try { paths.lock() } catch (e: Exception) {
        emit(JSONObject().put("type", "fatal").put("message", e.message ?: "Gloss가 이미 실행 중이에요")); return
    }
    val controller = try { Controller(paths, ::emit).also { it.start() } } catch (e: Exception) {
        emit(JSONObject().put("type", "fatal").put("message", e.message ?: "데이터를 열지 못했어요")); lock.close(); return
    }
    emit(JSONObject().put("type", "ready").put("state", controller.state()))
    val shutdown = Thread { stop(controller); runCatching { lock.close() } }
    Runtime.getRuntime().addShutdownHook(shutdown)
    try {
        // 한 줄 크기를 먼저 제한하고 파싱한다(잘못된 입력이 메모리를 끝없이 쓰지 못하게).
        val input = System.`in`.bufferedReader(Charsets.UTF_8)
        while (true) {
            val line = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return
                if (c == '\n'.code) break
                if (line.length >= MAX_LINE) return
                line.append(c.toChar())
            }
            val command = runCatching { JSONObject(line.toString()) }.getOrNull() ?: continue
            controller.handle(command)
        }
    } finally {
        stop(controller)
        runCatching { lock.close() }
        runCatching { Runtime.getRuntime().removeShutdownHook(shutdown) }
    }
}

/** 단어장 파일 가져오기(최대 수십 MB)를 한 줄로 받을 수 있게. */
private const val MAX_LINE = 64 * 1024 * 1024

private fun stop(controller: Controller) {
    controller.close()
    // Codex 자식 프로세스가 남지 않게 잠깐 기다린다(teardown은 비동기).
    val until = System.currentTimeMillis() + 3000
    while (CodexRuntime.isRunning && System.currentTimeMillis() < until) Thread.sleep(50)
}
