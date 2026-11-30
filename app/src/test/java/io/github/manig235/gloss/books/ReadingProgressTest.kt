package io.github.manig235.gloss.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingProgressTest {

    @Test fun gate_savesOnlyWhenPositionMoves() {
        val g = PositionGate()
        assertTrue(g.settle(2, 0))       // 처음 멈춤은 저장
        assertFalse(g.settle(2, 0))      // 같은 자리(뒤로 가기 스택에서 복원) — 덮어쓰지 않음
        assertTrue(g.settle(2, 5))       // 사용자가 스크롤함
        assertTrue(g.settle(3, 0))
    }

    @Test fun gate_staleReaderBackStack() {
        // 3장 읽기 화면(A) → 목차 → 7장 화면(B)에서 읽고 → 뒤로: A가 다시 보이며 같은 자리로 멈춤을 알린다.
        val a = PositionGate()
        assertTrue(a.settle(3, 10))
        val b = PositionGate()
        assertTrue(b.settle(7, 4))
        assertFalse(a.settle(3, 10))     // 7장 위치가 남는다
        assertTrue(a.settle(3, 12))      // A에서 다시 실제로 읽으면 그때는 저장
    }

    @Test fun gate_movedSuppressesDuplicate() {
        val g = PositionGate()
        g.moved(4, 0)                    // "다음 장" 버튼이 이미 저장
        assertFalse(g.settle(4, 0))
    }

    private fun ch(idx: Int, first: Int, count: Int, ready: Boolean = true, read: Boolean = false) =
        BookChapter(idx.toLong() + 1, 1, null, idx, "C$idx", first, count, 100, ready, read)

    @Test fun marks_lastParagraphSeen() {
        val chs = listOf(ch(0, 0, 10), ch(1, 10, 5), ch(2, 15, 8))
        // 0장의 끝(9)과 1장 처음이 보임 → 0장만 읽음.
        assertEquals(listOf(0), ReadMarks.finished(chs, listOf(8, 9, 10, 11)).map { it.index })
        // 1장 전체가 한 화면에 → 1장 읽음.
        assertEquals(listOf(1), ReadMarks.finished(chs, (10..14).toList()).map { it.index })
        assertTrue(ReadMarks.finished(chs, emptyList()).isEmpty())
    }

    @Test fun marks_ignoreNotReadyEmptyAndAlreadyRead() {
        // 성경: 장 번호 × 10,000 ord, 빈 자리(ready=false)와 한번에 읽기로 채워졌지만 안 본 장.
        val chs = listOf(ch(0, 0, 3, read = true), ch(1, 10_000, 0, ready = false), ch(2, 20_000, 4))
        assertTrue(ReadMarks.finished(chs, listOf(2, 10_000)).isEmpty())
        assertTrue(ReadMarks.finished(chs, listOf(20_000, 20_001)).isEmpty())   // 채워졌어도 끝을 안 봤으면 아님
        assertEquals(listOf(2), ReadMarks.finished(chs, listOf(20_002, 20_003)).map { it.index })
    }
}
