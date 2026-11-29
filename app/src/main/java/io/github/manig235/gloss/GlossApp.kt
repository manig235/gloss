package io.github.manig235.gloss

import android.app.Application

class GlossApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        // 기능별 초기화(알림 채널, WorkManager 예약, Codex 런타임 준비 등)는 각 패키지의 init 함수를 여기서 부른다.
        AppInit.run(this)
    }
}
