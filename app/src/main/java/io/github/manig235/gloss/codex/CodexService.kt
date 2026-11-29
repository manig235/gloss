package io.github.manig235.gloss.codex

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import io.github.manig235.gloss.R
import java.util.concurrent.atomic.AtomicInteger

/**
 * Codex 프로세스가 돌거나 ChatGPT 로그인이 진행되는 동안만 떠 있는 포그라운드 서비스(etl-android RunService).
 *
 * 앱이 백그라운드가 되면(예: 로그인하러 브라우저로 나감) 이 앱 UID의 DNS가 막혀 프록시·로그인 요청이 실패한다
 * (Galaxy, Android 15+ APP_BACKGROUND·삼성 앱 얼림). 포그라운드 서비스로 프로세스를 포그라운드 상태로 유지한다.
 */
class CodexService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "AI 실행 중", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("AI가 기사를 읽는 중")
            .setContentText("읽기 화면을 닫으면 잠시 뒤 저절로 꺼져요")
            .setSmallIcon(R.drawable.ic_stat_codex)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        // 붙잡은 쪽이 모두 놓은 뒤에 늦게 도착한 시작이면 바로 내린다.
        if (holds.get() <= 0) stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "codex_run"
        private const val NOTIF_ID = 7101

        private val holds = AtomicInteger(0)

        /** 포그라운드 서비스를 붙잡는다. 처음 붙잡을 때만 서비스를 띄운다. 백그라운드에서 시작이 막히면 로그만 남긴다. */
        fun acquire(context: Context) {
            if (holds.getAndIncrement() == 0) {
                try {
                    context.startForegroundService(Intent(context, CodexService::class.java))
                } catch (t: Throwable) {
                    CodexLog.line("[service] 포그라운드 서비스 시작 실패: ${t.javaClass.simpleName}")
                }
            }
        }

        /** 붙잡은 것을 놓는다. 모두 놓으면 서비스를 멈춘다. */
        fun release(context: Context) {
            if (holds.decrementAndGet() <= 0) {
                holds.set(0)
                context.stopService(Intent(context, CodexService::class.java))
            }
        }
    }
}
