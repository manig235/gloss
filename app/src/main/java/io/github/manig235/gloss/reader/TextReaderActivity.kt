package io.github.manig235.gloss.reader

import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.wanted.android.wanted.design.feedback.alert.WantedAlert
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.MainActivity
import io.github.manig235.gloss.home.HomeLogic
import io.github.manig235.gloss.sources.TextDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 다른 앱에서 고른 글을 글 문서([TextDoc])로 저장하고 읽기 화면을 연다 — 문단 분석·단어 팝업·문장 해설·단어장 추가를 그대로 쓴다.
 * 그 앱 위에 뜨고(launchMode 기본값), 뒤로 가면 그 앱으로 돌아간다. 고른 글을 바꾸지 않으므로 결과는 돌려주지 않는다.
 * 들어오는 길:
 * - 글 선택 메뉴의 "Gloss로 분석"(ACTION_PROCESS_TEXT)
 * - "공유 → Gloss"와 공유 창 맨 윗줄의 "Gloss로 분석"(바로 공유 [ShareShortcut]), ACTION_SEND. 기사 링크면 기사 가져오기(메인 화면)로 넘긴다.
 * - 앱 아이콘을 길게 눌러 "Gloss로 분석"(같은 바로가기): 복사해 둔 글을 보여 주고, "분석"을 눌러야 연다
 *   (복사한 것이 비밀번호·개인 글일 수도 있으니 묻지 않고 보내지 않는다).
 */
class TextReaderActivity : ComponentActivity() {

    private var articleId by mutableStateOf<Long?>(null)
    /** 앱 아이콘 메뉴로 열었을 때 확인을 기다리는 복사한 글. */
    private var copied by mutableStateOf<String?>(null)
    /** 복사한 글은 창에 포커스가 온 뒤에 읽을 수 있다(안드로이드 10+). */
    private var waitingClipboard = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        open(intent)
        setContent {
            DesignSystemTheme {
                // 읽기 화면의 ViewModel은 문서 id로 나뉘어, 새 글이 오면 새 화면이 된다.
                articleId?.let { ReaderScreen(articleId = it, onBack = { finish() }) }
                copied?.let { text ->
                    WantedAlert(
                        title = "복사한 글을 분석할까요?",
                        message = if (text.length > 300) text.take(300) + "…" else text,
                        confirm = "분석",
                        cancel = "취소",
                        onClickConfirm = { copied = null; route(text, anyUrl = false) },
                        onClickCancel = { finish() },
                        onDismissRequest = { finish() },
                    )
                }
            }
        }
    }

    /** 이 화면이 맨 위에 있는 채로 새 글이 오면(같은 작업에서 다시 보냄) 그 글로 바꾼다. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> route(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(), anyUrl = false)
            Intent.ACTION_SEND -> {
                ShareShortcut.reportUsed(this)
                route(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(), anyUrl = true)
            }
            else -> waitingClipboard = true
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !waitingClipboard) return
        waitingClipboard = false
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        if (clip.isNullOrEmpty() || clip.none { it.isLetter() }) {
            Toast.makeText(this, "먼저 영어 글을 복사해 주세요", Toast.LENGTH_SHORT).show()
            finish()
        } else {
            copied = clip
        }
    }

    /**
     * 기사 링크는 "공유 → Gloss"와 같은 길(메인 화면이 앱 안 브라우저로 본문을 가져온다), 그 밖의 글은 글 문서로 이 화면에서.
     * [anyUrl]: 공유는 글 속 아무 링크나 기사로 본다("제목 + 링크"로 오니까). 고른 글은 글 전체가 링크 하나일 때만.
     */
    private fun route(text: String?, anyUrl: Boolean) {
        val url = HomeLogic.articleLinkIn(text, anyUrl)
        if (url != null) {
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url))
            finish()
            return
        }
        lifecycleScope.launch {
            // 같은 글이면 같은 문서(화면을 돌려 다시 만들어져도 그대로).
            val id = withContext(Dispatchers.IO) { runCatching { TextDoc.save(text) }.getOrNull() }
            when {
                id != null -> articleId = id
                articleId == null -> {
                    Toast.makeText(this@TextReaderActivity, "분석할 글이 없어요", Toast.LENGTH_SHORT).show()
                    finish()
                }
                else -> Toast.makeText(this@TextReaderActivity, "분석할 글이 없어요", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
