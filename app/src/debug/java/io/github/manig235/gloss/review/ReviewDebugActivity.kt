package io.github.manig235.gloss.review

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.vocab.VocabScreen

/**
 * 디버그 빌드 전용 adb 진입점(홈 화면이 아직 없어도 복습·단어장을 바로 연다).
 *   adb shell am start -n <pkg>/io.github.manig235.gloss.review.ReviewDebugActivity --es cmd <명령>
 * 명령: seed(예시 카드 넣고 복습 화면), review, vocab, due(전부 지금 복습으로), clear(전부 삭제), notify(알림 작업 즉시 실행).
 */
class ReviewDebugActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val cmd = intent.getStringExtra("cmd") ?: "review"
        Log.i(TAG, "cmd=$cmd")
        when (cmd) {
            "seed" -> Log.i(TAG, "seeded ${DebugSeed.seed()}")
            "due" -> DebugSeed.makeAllDue()
            "clear" -> DebugSeed.clear()
            "notify" -> { DailyReminder.runNow(this); finish(); return }
            "schedule" -> { DailyReminder.schedule(this); finish(); return }
        }
        val screen = if (cmd == "vocab") "vocab" else "review"
        setContent {
            DesignSystemTheme {
                if (screen == "vocab") VocabScreen(onBack = { finish() }) else ReviewScreen(onBack = { finish() })
            }
        }
    }

    private companion object { const val TAG = "GlossReviewDebug" }
}
