package io.github.manig235.gloss.review

import android.content.Context

/**
 * 하루 한 번 알림 예약(WorkManager, AI 없음). 시각은 GlossSettings.notifyMinuteOfDay.
 * 온보딩 끝·설정에서 시각/켜기 변경 시 [schedule]을 부른다. 자리표시 구현. review/ 담당 작업이 채운다.
 */
object DailyReminder {
    fun schedule(context: Context) {}
}
