package io.github.manig235.gloss.reader

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import io.github.manig235.gloss.R

/**
 * 퀵 패널(빠른 설정)의 "Gloss" 버튼: 복사해 둔 단어·짧은 구의 뜻 창([QuickLookActivity])을 보던 앱 위에 띄운다.
 * 누르면 패널을 접고 새 작업으로 연다(그 창은 taskAffinity=""라 Gloss의 다른 화면을 앞으로 끌어오지 않는다).
 * 잠금 화면에서는 먼저 잠금을 풀게 한다. 사용자가 패널 편집에서 넣거나, 설정의 "퀵 패널에 Gloss 버튼 넣기"([QuickTile.requestAdd])로 넣는다.
 */
class QuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        // 켜고 끄는 버튼이 아니라 누르면 여는 버튼이다.
        tile.state = Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = getString(R.string.quick_tile_subtitle)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { openQuickLook() } else openQuickLook()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openQuickLook() {
        val intent = QuickLookActivity.copiedIntent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** 설정 화면의 "퀵 패널에 Gloss 버튼 넣기". */
object QuickTile {
    /** 시스템에 버튼을 넣어 달라고 묻는다(안드로이드 13+). 결과 코드는 [resultMessage]로. */
    @RequiresApi(33)
    fun requestAdd(context: Context, onResult: (Int) -> Unit) {
        val bar = context.getSystemService(StatusBarManager::class.java)
        if (bar == null) {
            onResult(StatusBarManager.TILE_ADD_REQUEST_ERROR_NO_STATUS_BAR_SERVICE)
            return
        }
        bar.requestAddTileService(
            ComponentName(context, QuickTileService::class.java),
            context.getString(R.string.app_name),
            Icon.createWithResource(context, R.drawable.ic_tile_gloss),
            context.mainExecutor,
        ) { onResult(it) }
    }

    /** requestAddTileService 결과 → 알릴 말. 오류(1000번대)는 "넣지 못했어요". */
    fun resultMessage(code: Int): String = when (code) {
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "넣었어요"
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "이미 있어요"
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "안 넣었어요"
        else -> "넣지 못했어요"
    }

    /** 안드로이드 12 이하: 직접 넣는 방법. */
    const val HOW_TO_ADD = "화면 위에서 두 번 쓸어내려 퀵 패널을 다 연 뒤, 연필(편집) 버튼을 눌러 'Gloss' 버튼을 위쪽 칸으로 끌어 넣어 주세요."
}
