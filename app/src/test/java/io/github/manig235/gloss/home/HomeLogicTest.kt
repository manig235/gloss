package io.github.manig235.gloss.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class HomeLogicTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun greeting() {
        assertEquals("좋은 아침이에요", HomeLogic.greeting(7))
        assertEquals("좋은 오후예요", HomeLogic.greeting(13))
        assertEquals("좋은 저녁이에요", HomeLogic.greeting(19))
        assertEquals("오늘도 수고했어요", HomeLogic.greeting(23))
        assertEquals("오늘도 수고했어요", HomeLogic.greeting(2))
    }

    @Test fun dateLabel() {
        assertEquals("11월 29일 일요일", HomeLogic.dateLabel(LocalDate.of(2026, 11, 29)))
    }

    @Test fun relativeTime() {
        val now = at(2026, 11, 29, 9)
        assertEquals("방금", HomeLogic.relativeTime(now - 10_000, now, zone))
        assertEquals("12분 전", HomeLogic.relativeTime(now - 12 * 60_000, now, zone))
        assertEquals("3시간 전", HomeLogic.relativeTime(at(2026, 11, 29, 6), now, zone))
        assertEquals("어제", HomeLogic.relativeTime(at(2026, 11, 28, 23), now, zone))
        assertEquals("4일 전", HomeLogic.relativeTime(at(2026, 11, 25, 9), now, zone))
        assertEquals("11월 2일", HomeLogic.relativeTime(at(2026, 11, 2, 9), now, zone))
        assertEquals("2025년 3월 1일", HomeLogic.relativeTime(at(2025, 3, 1, 9), now, zone))
    }

    @Test fun reviewSubtitle() {
        assertEquals("1분이면 끝나요", HomeLogic.reviewSubtitle(1))
        assertEquals("3분이면 끝나요", HomeLogic.reviewSubtitle(12))
        assertEquals("읽은 글의 어려운 단어가 여기에 쌓여요", HomeLogic.reviewSubtitle(0))
    }

    @Test fun articleLinkInSentText() {
        // 공유: "제목 + 링크"면 기사로.
        assertEquals("https://www.bbc.com/news/x-1", HomeLogic.articleLinkIn("Big story https://www.bbc.com/news/x-1", anyUrl = true))
        // 고른 글·복사한 글: 링크 하나뿐일 때만 기사, 링크가 든 문단은 글 그대로.
        assertEquals("https://www.bbc.com/news/x-1", HomeLogic.articleLinkIn("  https://www.bbc.com/news/x-1\n", anyUrl = false))
        assertEquals(null, HomeLogic.articleLinkIn("Read the report at https://www.bbc.com/news/x-1 for details.", anyUrl = false))
        assertEquals(null, HomeLogic.articleLinkIn("No link here.", anyUrl = true))
        assertEquals(null, HomeLogic.articleLinkIn(null, anyUrl = true))
    }

    @Test fun extractUrl() {
        assertEquals("https://www.bbc.com/news/x-1", HomeLogic.extractUrl("읽어 봐 https://www.bbc.com/news/x-1."))
        assertEquals("http://ft.com/a?b=1", HomeLogic.extractUrl("http://ft.com/a?b=1"))
        assertNull(HomeLogic.extractUrl("no link here"))
        assertNull(HomeLogic.extractUrl("ftp://x.com/a"))
        assertNull(HomeLogic.extractUrl("https://localhost/a"))
        assertNull(HomeLogic.extractUrl(null))
    }

    @Test fun hostOf() {
        assertEquals("ft.com", HomeLogic.hostOf("https://www.ft.com/content/1"))
        assertEquals("apnews.com", HomeLogic.hostOf("https://apnews.com?x=1"))
    }
}
