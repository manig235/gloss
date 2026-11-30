package io.github.manig235.gloss.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Codex 고정 해시: 공식 해시는 늘 통과, 패키징 때 다시 서명한 해시(jar 자원)는 공식 목록의 파일에만 더해진다. */
class CodexPinsTest {
    private val official = "9248cfeebec9b4cc3034d5114caab10fbf426cbfa79dba410c5fa1b72762abd6"
    private val signed = "a".repeat(64)

    @Test fun officialOnly() {
        val pins = DesktopRuntime.allowedHashes("mac-arm64", null)
        assertEquals(setOf(official), pins["codex"])
        assertEquals(setOf("codex", "codex-code-mode-host"), pins.keys)
        assertTrue(DesktopRuntime.allowedHashes("linux-x64", null).isEmpty(), "Linux 개발용은 확인하지 않는다")
    }

    @Test fun resignedPinsAreAddedNotReplaced() {
        val extra = """{"mac-arm64":{"codex":"$signed","evil":"${"b".repeat(64)}","codex-code-mode-host":"not-a-hash"},"mac-x64":{"codex":"${"c".repeat(64)}"}}"""
        val pins = DesktopRuntime.allowedHashes("mac-arm64", extra)
        assertEquals(setOf(official, signed), pins["codex"])
        assertEquals(1, pins.getValue("codex-code-mode-host").size, "해시 모양이 아니면 무시")
        assertTrue("evil" !in pins, "공식 목록에 없는 파일은 더하지 않는다")
        assertEquals(1, DesktopRuntime.allowedHashes("mac-arm64", "{broken").getValue("codex").size)
    }
}
