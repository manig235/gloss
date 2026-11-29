package io.github.manig235.gloss.review

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.MainActivity
import io.github.manig235.gloss.sources.TodayRepository
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 하루 한 번 알림 예약(WorkManager, AI 없음). 시각은 GlossSettings.notifyMinuteOfDay.
 * 온보딩 끝·설정에서 시각/켜기 변경 시 [schedule]을 부른다. AppInit도 앱 시작마다 부른다.
 *
 * 한 번짜리 작업을 다음 알림 시각까지의 지연으로 넣고, 작업이 끝날 때 다음 날 것을 다시 넣는다
 * (주기 작업은 시각이 밀리기 때문). 알림 권한이 없으면 조용히 건너뛰고 예약만 이어간다.
 */
object DailyReminder {
    private const val WORK = "gloss-daily-reminder"
    private const val CHANNEL = "daily"
    private const val NOTIFICATION_ID = 1001
    private const val KEY_ONE_SHOT = "one_shot"

    /** 설정에 맞춰 다음 알림을 (다시) 예약한다. 꺼져 있으면 예약을 지운다. */
    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!Graph.settings.notifyEnabled) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val delay = delayUntil(Graph.settings.notifyMinuteOfDay, System.currentTimeMillis())
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .addTag(WORK)
            .build()
        wm.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
    }

    /** 디버그/확인용: 지금 바로 작업을 한 번 돌린다(다음 예약은 건드리지 않는다). */
    fun runNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<ReminderWorker>().setInputData(workDataOf(KEY_ONE_SHOT to true)).build()
        WorkManager.getInstance(context.applicationContext).enqueue(req)
    }

    /** 지금부터 다음 [minuteOfDay](로컬 시각)까지 남은 ms. 이미 지났으면 내일 같은 시각. */
    fun delayUntil(minuteOfDay: Int, now: Long, cal: Calendar = Calendar.getInstance()): Long {
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        cal.set(Calendar.MINUTE, minuteOfDay % 60)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis - now
    }

    /** 알림 문구(제목, 본문). 오늘의 기사는 없을 수 있다. */
    fun content(featuredTitle: String?, dueCount: Int): Pair<String, String> {
        val title = if (featuredTitle.isNullOrBlank()) "오늘의 영어 기사를 읽어 볼까요?" else "오늘의 기사: $featuredTitle"
        val text = if (dueCount > 0) "복습할 단어 ${dueCount}개" else "복습할 단어는 없어요. 새 기사에서 단어를 모아 보세요."
        return title to text
    }

    /** 알림 권한이 있고 켜져 있을 때만 게시. 게시했으면 true. */
    fun post(context: Context): Boolean {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val nm = NotificationManagerCompat.from(app)
        if (!nm.areNotificationsEnabled()) return false
        ensureChannel(app)
        val (title, text) = content(TodayRepository.cached()?.featured?.title, Graph.vocab.dueCount())
        val open = PendingIntent.getActivity(
            app, 0,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(com.wanted.android.designsystem.R.drawable.icon_normal_book)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            nm.notify(NOTIFICATION_ID, n)
            true
        } catch (e: SecurityException) {
            Log.w("DailyReminder", "알림 권한 없음", e)
            false
        }
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "매일 알림", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "하루 한 번 오늘의 기사와 복습할 단어 수를 알려줘요."
            }
        )
    }

    class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val oneShot = inputData.getBoolean(KEY_ONE_SHOT, false)
            try {
                if (Graph.settings.notifyEnabled || oneShot) post(applicationContext)
            } catch (e: Exception) {
                Log.w("DailyReminder", "알림 실패", e)
            }
            // 다음 날 알림. 실행 중인 자신을 REPLACE하지만 알림은 이미 끝났으므로 상관없다.
            if (!oneShot) schedule(applicationContext)
            return Result.success()
        }
    }
}
