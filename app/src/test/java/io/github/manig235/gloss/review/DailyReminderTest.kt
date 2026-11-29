package io.github.manig235.gloss.review

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DailyReminderTest {
    private val kst = TimeZone.getTimeZone("Asia/Seoul")
    private val now = 1_764_374_400_000L // 2025-11-29 09:00 KST
    private val min = 60_000L

    @Test fun delayLaterToday() {
        assertEquals(30 * min, DailyReminder.delayUntil(9 * 60 + 30, now, Calendar.getInstance(kst)))
    }

    @Test fun delayRollsToTomorrowWhenPassed() {
        assertEquals((22 * 60 + 30) * min, DailyReminder.delayUntil(7 * 60 + 30, now, Calendar.getInstance(kst)))
        assertEquals(24 * 60 * min, DailyReminder.delayUntil(9 * 60, now, Calendar.getInstance(kst)))
    }

    @Test fun contentWithAndWithoutArticle() {
        assertEquals("오늘의 기사: Big News" to "복습할 단어 3개", DailyReminder.content("Big News", 3))
        assertEquals("오늘의 영어 기사를 읽어 볼까요?", DailyReminder.content(null, 0).first)
    }
}
