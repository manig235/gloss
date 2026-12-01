package io.github.manig235.gloss.home

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** 홈 화면 문구의 순수 로직(단위 테스트 대상). */
internal object HomeLogic {

    /** 시각(0..23)에 맞춘 인사. */
    fun greeting(hour: Int): String = when (hour) {
        in 5..10 -> "좋은 아침이에요"
        in 11..16 -> "좋은 오후예요"
        in 17..21 -> "좋은 저녁이에요"
        else -> "오늘도 수고했어요"
    }

    /** "11월 29일 일요일". */
    fun dateLabel(date: LocalDate): String =
        "${date.monthValue}월 ${date.dayOfMonth}일 ${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)}"

    /** 지난 시각을 짧게: 방금 / 12분 전 / 3시간 전 / 어제 / 4일 전 / 11월 2일 / 2025년 3월 1일. */
    fun relativeTime(thenMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val diff = nowMs - thenMs
        if (diff < 60_000L) return "방금"
        if (diff < 60 * 60_000L) return "${diff / 60_000L}분 전"
        val then = Instant.ofEpochMilli(thenMs).atZone(zone).toLocalDate()
        val now = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(then, now)
        return when {
            days <= 0L -> "${diff / (60 * 60_000L)}시간 전"
            days == 1L -> "어제"
            days < 7L -> "${days}일 전"
            then.year == now.year -> "${then.monthValue}월 ${then.dayOfMonth}일"
            else -> "${then.year}년 ${then.monthValue}월 ${then.dayOfMonth}일"
        }
    }

    /** 복습 카드 문구. 대략 단어당 15초로 걸리는 시간을 덧붙인다. */
    fun reviewSubtitle(due: Int): String {
        if (due <= 0) return "읽은 글의 어려운 단어가 여기에 쌓여요"
        val minutes = ((due * 15) + 59) / 60
        return "${minutes}분이면 끝나요"
    }

    /** 붙여 넣은 글에서 기사 주소 하나를 찾는다(http/https만). 없으면 null. */
    fun extractUrl(text: String?): String? {
        val m = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE).find(text ?: return null) ?: return null
        val url = m.value.trimEnd('.', ',', ')', ']', '”', '’')
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?')
        return url.takeIf { host.contains('.') && !host.startsWith('.') }
    }

    /**
     * 다른 앱에서 받은 글이 기사 링크인가(그러면 앱 안 브라우저로 기사를 가져오고, 아니면 글 자체를 읽기 화면으로).
     * [anyUrl]: 공유는 "제목 + 링크"로 오니 글 속 아무 링크나 기사로 본다. 고른 글·복사한 글은 글 전체가 링크 하나일 때만.
     */
    fun articleLinkIn(text: String?, anyUrl: Boolean): String? {
        val url = extractUrl(text) ?: return null
        return url.takeIf { anyUrl || text!!.trim().none { it.isWhitespace() } }
    }

    /** 공유 기사(web) 등에서 보일 도메인: "https://www.ft.com/x" → "ft.com". */
    fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")
}
