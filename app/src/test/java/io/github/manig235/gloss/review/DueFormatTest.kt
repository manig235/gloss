package io.github.manig235.gloss.review

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class DueFormatTest {
    private val kst = TimeZone.getTimeZone("Asia/Seoul")
    private val now = 1_764_374_400_000L // 2025-11-29 09:00 KST (토)
    private val min = 60_000L
    private val hour = 60 * min
    private val day = 24 * hour

    @Test fun relative() {
        assertEquals("지금", DueFormat.relative(now - 1, now, kst))
        assertEquals("1분 뒤", DueFormat.relative(now + 10_000, now, kst))
        assertEquals("10분 뒤", DueFormat.relative(now + 10 * min, now, kst))
        assertEquals("3시간 뒤", DueFormat.relative(now + 3 * hour, now, kst))
        assertEquals("내일", DueFormat.relative(now + 16 * hour, now, kst)) // 다음날 01:00
        assertEquals("3일 뒤", DueFormat.relative(now + 3 * day, now, kst))
        assertEquals("2주 뒤", DueFormat.relative(now + 20 * day, now, kst))
        assertEquals("3개월 뒤", DueFormat.relative(now + 95 * day, now, kst))
    }

    @Test fun absolute() {
        assertEquals("오늘 오후 3:05", DueFormat.absolute(now + 6 * hour + 5 * min, now, kst))
        assertEquals("내일 오전 7:30", DueFormat.absolute(now + 22 * hour + 30 * min, now, kst))
        assertEquals("12월 2일 (화) 오후 12:00", DueFormat.absolute(now + 3 * day + 3 * hour, now, kst))
    }
}
