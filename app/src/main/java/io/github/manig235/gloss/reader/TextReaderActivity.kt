package io.github.manig235.gloss.reader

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
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.sources.TextDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 다른 앱에서 글을 고르고 선택 메뉴의 "Gloss로 분석"을 누르면 열린다(ACTION_PROCESS_TEXT).
 * 고른 글을 글 문서([TextDoc])로 저장하고 읽기 화면을 연다 — 문단 분석·단어 팝업·문장 해설·단어장 추가를 그대로 쓴다.
 * 그 앱 위에 뜨고(launchMode 기본값), 뒤로 가면 그 앱으로 돌아간다. 고른 글을 바꾸지 않으므로 결과는 돌려주지 않는다.
 */
class TextReaderActivity : ComponentActivity() {

    private var articleId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        open(intent)
        setContent {
            DesignSystemTheme {
                // 읽기 화면의 ViewModel은 문서 id로 나뉘어, 새 글이 오면 새 화면이 된다.
                articleId?.let { ReaderScreen(articleId = it, onBack = { finish() }) }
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
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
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
