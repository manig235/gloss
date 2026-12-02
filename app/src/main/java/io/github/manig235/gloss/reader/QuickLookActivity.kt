package io.github.manig235.gloss.reader

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.wanted.android.wanted.design.feedback.alert.WantedAlert
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.MainActivity
import io.github.manig235.gloss.app
import io.github.manig235.gloss.dict.Dictionary
import io.github.manig235.gloss.dict.warmUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 뜻 창 상태(플랫폼 독립 [QuickMeaningSession]을 ViewModel scope(메인)로 돌린다). 화면을 돌려도 남는다. */
class QuickLookViewModel : ViewModel() {
    val session = QuickMeaningSession(viewModelScope)

    init {
        // 퀵 패널에서 앱이 막 켜졌으면 사전이 아직일 수 있다(세션은 사전이 올 때까지 잠깐 기다린다).
        viewModelScope.launch(Dispatchers.IO) { Dictionary.warmUp(Graph.app) }
    }
}

/**
 * 다른 앱에서 Gloss로 보낸 글을 받는 입구. 반투명 창이라 보던 앱이 그대로 뒤에 보이고, 짧은 글은 그 위에 뜻 창([QuickSheet])을 띄운다.
 * 어디로 열지는 [QuickRoute]:
 * - 글 선택 메뉴 "Gloss로 분석"(PROCESS_TEXT)·공유(SEND, 공유 창 맨 윗줄 바로 공유 [ShareShortcut] 포함) = 보낸 글:
 *   링크면 메인 화면의 기사 가져오기, 짧은 글이면 뜻 창(AI를 바로 부른다), 긴 글이면 읽기 화면([TextReaderActivity]).
 * - 퀵 패널 버튼([QuickTileService])·앱 아이콘 길게 누르기(바로가기) = 복사한 글: 창에 포커스가 온 뒤 클립보드를 읽는다.
 *   짧으면 뜻 창(사전에 없는 말이면 그 안에서 AI로 보낼지 묻는다), 길면 "복사한 글을 분석할까요?"로 확인한 뒤 읽기 화면.
 * 뜻 창을 닫기·바깥 누르기·뒤로 가기는 모두 이 창을 닫아 보던 앱으로 돌아간다. 최근 앱 목록에 남지 않고(excludeFromRecents),
 * 퀵 패널에서 새 작업으로 열려도 Gloss의 다른 화면을 앞으로 끌어오지 않는다(taskAffinity="").
 */
class QuickLookActivity : ComponentActivity() {

    private val vm: QuickLookViewModel by viewModels()
    /** 확인을 기다리는 복사한 긴 글. */
    private var confirmCopied by mutableStateOf<String?>(null)
    /** 닫는 중(시트가 내려가는 애니메이션 뒤 finish). */
    private var closing by mutableStateOf(false)
    /** 복사한 글은 창에 포커스가 온 뒤에 읽을 수 있다(안드로이드 10+). */
    private var waitingClipboard = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // 보던 앱 위에 뜨므로 시스템 바를 칠하지 않는다(내비게이션 바 가림막도 투명).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            receive(intent)
        } else {
            // 화면을 돌려 다시 만들어짐: 뜻 창은 ViewModel에 있고, 확인 창·클립보드 대기만 되살린다.
            confirmCopied = savedInstanceState.getString(KEY_CONFIRM)
            waitingClipboard = savedInstanceState.getBoolean(KEY_WAITING)
        }
        setContent {
            DesignSystemTheme {
                val ui by vm.session.ui.collectAsStateWithLifecycle()
                QuickSheet(
                    ui = ui,
                    visible = !closing,
                    actions = QuickActions(
                        onAdd = vm.session::add,
                        onRemove = vm.session::remove,
                        onAskAi = vm.session::askAi,
                        onRetry = vm.session::retry,
                        onLogin = ::openLogin,
                        onClose = { closing = true },
                    ),
                )
                confirmCopied?.let { text ->
                    // 이 창은 보던 앱이 그대로 보이도록 뒤를 어둡게 하지 않는 반투명 창이라(테마 backgroundDimEnabled=false가 확인 창에도 간다)
                    // 확인 창 뒤는 직접 어둡게 한다.
                    Box(Modifier.fillMaxSize().background(DesignSystemTheme.colors.effectDimmerPrimary))
                    WantedAlert(
                        title = "복사한 글을 분석할까요?",
                        message = if (text.length > 300) text.take(300) + "…" else text,
                        confirm = "분석",
                        cancel = "취소",
                        onClickConfirm = {
                            confirmCopied = null
                            go(QuickRoute.afterConfirm(text))
                        },
                        onClickCancel = { finish() },
                        onDismissRequest = { finish() },
                    )
                }
                LaunchedEffect(closing) {
                    if (closing) {
                        delay(CLOSE_ANIMATION_MS)
                        vm.session.close()
                        finish()
                    }
                }
            }
        }
    }

    /** 이 창이 떠 있는 채로 새 글이 오면(같은 작업에서 다시 보냄) 그 글로 바꾼다. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CONFIRM, confirmCopied)
        outState.putBoolean(KEY_WAITING, waitingClipboard)
    }

    private fun receive(intent: Intent) {
        closing = false
        confirmCopied = null
        waitingClipboard = false
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT ->
                go(QuickRoute.forSent(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(), anyUrl = false))
            Intent.ACTION_SEND -> {
                ShareShortcut.reportUsed(this)
                go(QuickRoute.forSent(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(), anyUrl = true))
            }
            // 퀵 패널 버튼(ACTION_LOOK_UP_COPIED)·앱 아이콘 메뉴의 바로가기(ACTION_VIEW): 복사한 글.
            // 이미 창에 포커스가 있으면(떠 있는 창에 다시 옴) 바로 읽고, 아니면 포커스가 올 때 읽는다.
            else -> if (hasWindowFocus()) readClipboard() else waitingClipboard = true
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !waitingClipboard) return
        waitingClipboard = false
        readClipboard()
    }

    private fun readClipboard() {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        go(QuickRoute.forCopied(clip))
    }

    private fun go(route: QuickRoute) {
        when (route) {
            is QuickRoute.Article -> {
                // 기사는 "공유 → Gloss"와 같은 길: 메인 화면이 앱 안 브라우저로 본문을 가져온다.
                startActivity(
                    Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, route.url),
                )
                finish()
            }
            is QuickRoute.Meaning -> vm.session.open(route.text, route.source)
            is QuickRoute.Reader -> {
                // 이 작업(보던 앱의 작업 또는 퀵 패널로 연 작업) 위에 읽기 화면을 열고 빠진다 — 뒤로 가면 보던 앱.
                startActivity(TextReaderActivity.intent(this, route.text))
                finish()
            }
            is QuickRoute.ConfirmCopied -> confirmCopied = route.text
            is QuickRoute.Empty -> {
                Toast.makeText(this, if (route.copied) "먼저 영어 단어나 글을 복사해 주세요" else "분석할 글이 없어요", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    /** 로그인은 Gloss 설정 화면에서(진행 상황을 거기서 보여 준다). */
    private fun openLogin() {
        startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_LOGIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        /** 퀵 패널 버튼: 복사한 글의 뜻 보기. */
        const val ACTION_LOOK_UP_COPIED = "io.github.manig235.gloss.action.LOOK_UP_COPIED"
        private const val KEY_CONFIRM = "confirmCopied"
        private const val KEY_WAITING = "waitingClipboard"
        /** 시트가 내려가는 시간(Montage 바텀시트) 뒤에 창을 닫는다. */
        private const val CLOSE_ANIMATION_MS = 280L

        /** 복사한 글의 뜻 창(퀵 패널 버튼). 새 작업으로 열 때는 FLAG_ACTIVITY_NEW_TASK를 더한다. */
        fun copiedIntent(context: Context): Intent =
            Intent(context, QuickLookActivity::class.java).setAction(ACTION_LOOK_UP_COPIED)
    }
}
