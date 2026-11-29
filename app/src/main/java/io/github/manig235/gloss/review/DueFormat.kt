package io.github.manig235.gloss.review

import java.util.Calendar
import java.util.TimeZone

/** 복습 시각을 한국어로 보여주는 도우미(단어장·복습·알림이 같이 쓴다). */
object DueFormat {
    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    private const val DAY = 24 * HOUR

    /** "지금", "12분 뒤", "3시간 뒤", "내일", "3일 뒤", "2주 뒤", "3개월 뒤", "1년 뒤". */
    fun relative(due: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val diff = due - now
        if (diff <= 0) return "지금"
        if (diff < HOUR) return "${(diff + MIN - 1) / MIN}분 뒤"
        val days = calendarDaysBetween(now, due, tz)
        if (days == 0) return "${diff / HOUR}시간 뒤"
        if (days == 1) return "내일"
        if (days < 14) return "${days}일 뒤"
        if (days < 60) return "${days / 7}주 뒤"
        if (days < 365) return "${days / 30}개월 뒤"
        return "${days / 365}년 뒤"
    }

    /** "오늘 오후 3:05", "내일 오전 7:30", "12월 3일 (수) 오전 7:30". */
    fun absolute(time: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = time }
        val h = c.get(Calendar.HOUR_OF_DAY)
        val clock = "${if (h < 12) "오전" else "오후"} ${if (h % 12 == 0) 12 else h % 12}:${"%02d".format(c.get(Calendar.MINUTE))}"
        return when (calendarDaysBetween(now, time, tz)) {
            0 -> "오늘 $clock"
            1 -> "내일 $clock"
            else -> "${date(time, tz, now)} $clock"
        }
    }

    /** "12월 3일 (수)". 올해가 아니면 "2027년 1월 5일 (화)". */
    fun date(time: Long, tz: TimeZone = TimeZone.getDefault(), now: Long = System.currentTimeMillis()): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = time }
        val year = c.get(Calendar.YEAR)
        val thisYear = Calendar.getInstance(tz).apply { timeInMillis = now }.get(Calendar.YEAR)
        val dow = "일월화수목금토"[c.get(Calendar.DAY_OF_WEEK) - 1]
        val md = "${c.get(Calendar.MONTH) + 1}월 ${c.get(Calendar.DAY_OF_MONTH)}일 ($dow)"
        return if (year == thisYear) md else "${year}년 $md"
    }

    /** 달력 날짜 차이(시간대 기준 0시 경계). */
    fun calendarDaysBetween(from: Long, to: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        fun dayIndex(t: Long): Long = Math.floorDiv(t + tz.getOffset(t), DAY)
        return (dayIndex(to) - dayIndex(from)).toInt()
    }
}
