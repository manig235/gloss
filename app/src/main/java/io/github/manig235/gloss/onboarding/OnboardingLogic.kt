package io.github.manig235.gloss.onboarding

/** 첫 실행 단계(spec 순서: 환영 → 매체 → 주제 → 알림 시간 → ChatGPT 로그인 → 오늘의 기사). */
enum class Step { WELCOME, SOURCES, TOPICS, NOTIFY, LOGIN }

/** 첫 실행의 순수 로직(안드로이드 없음, 단위 테스트 대상). */
object OnboardingLogic {

    fun next(step: Step): Step? = Step.entries.getOrNull(step.ordinal + 1)
    fun previous(step: Step): Step? = Step.entries.getOrNull(step.ordinal - 1)

    /** 위쪽 진행 막대 값(0..1). 환영 화면도 한 칸으로 친다. */
    fun progress(step: Step): Float = (step.ordinal + 1).toFloat() / Step.entries.size

    /** 다음으로 넘어갈 수 있는가(매체·주제는 하나 이상). */
    fun canProceed(step: Step, sources: Set<String>, topics: Set<String>): Boolean = when (step) {
        Step.SOURCES -> sources.isNotEmpty()
        Step.TOPICS -> topics.isNotEmpty()
        else -> true
    }

    /** 알림 시각 빠른 선택(분). */
    val presetMinutes = listOf(6 * 60 + 30, 7 * 60, 7 * 60 + 30, 8 * 60, 9 * 60)

    /** 0..1439분 → "오전 7:30" / "오후 12:05" / "오전 12:00"(자정). */
    fun formatTime(minuteOfDay: Int): String {
        val m = Math.floorMod(minuteOfDay, 24 * 60)
        val h = m / 60
        val ampm = if (h < 12) "오전" else "오후"
        val h12 = when (val x = h % 12) { 0 -> 12; else -> x }
        return "$ampm $h12:${(m % 60).toString().padStart(2, '0')}"
    }

    /** 12시간제 선택값(오전 여부, 1..12시, 분) → 하루 중 분. 오전 12시 = 0시, 오후 12시 = 12시. */
    fun fromTwelveHour(isAm: Boolean, hour12: Int, minute: Int): Int {
        val h = hour12.coerceIn(1, 12) % 12 + if (isAm) 0 else 12
        return h * 60 + minute.coerceIn(0, 59)
    }

    /** 하루 중 분 → (오전 여부, 1..12시, 분). */
    fun toTwelveHour(minuteOfDay: Int): Triple<Boolean, Int, Int> {
        val m = Math.floorMod(minuteOfDay, 24 * 60)
        val h = m / 60
        return Triple(h < 12, if (h % 12 == 0) 12 else h % 12, m % 60)
    }
}
