package io.github.manig235.gloss

import android.app.Application

/**
 * 기능별 초기화 훅. 병렬 개발 중 GlossApp 충돌을 줄이려고 따로 둔다.
 * 각 기능은 여기에 한 줄씩 추가한다.
 */
object AppInit {
    fun run(app: Application) {
        io.github.manig235.gloss.ai.AiInit.run(app) // Codex 런타임·분석기·로그인 상태
        io.github.manig235.gloss.update.UpdateScheduler.apply(app) // 하루 한 번 새 버전 확인(update/)
        io.github.manig235.gloss.review.DailyReminder.schedule(app) // 하루 한 번 알림 예약(review/)
    }
}
