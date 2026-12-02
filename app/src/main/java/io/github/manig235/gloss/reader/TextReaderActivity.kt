package io.github.manig235.gloss.reader

import android.content.Context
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
 * 다른 앱에서 보낸 긴 글(문장 이상)을 글 문서([TextDoc])로 저장하고 읽기 화면을 연다 — 문단 분석·단어 팝업·문장 해설·단어장 추가를 그대로 쓴다.
 * 앱 밖에서 바로 열리지 않는다(exported=false): 입구는 [QuickLookActivity]가 받아 짧은 글은 뜻 창, 긴 글은 여기로 넘긴다.
 * 그 작업(보던 앱의 작업 또는 퀵 패널로 연 작업) 위에 뜨고, 뒤로 가면 보던 앱으로 돌아간다. 고른 글을 바꾸지 않으므로 결과는 돌려주지 않는다.
 */
class TextReaderActivity : ComponentActivity() {

    private var articleId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 같은 글이면 같은 문서(화면을 돌려 다시 만들어져도 그대로).
        val text = intent.getStringExtra(EXTRA_TEXT)
        lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) { runCatching { TextDoc.save(text) }.getOrNull() }
            if (id != null) {
                articleId = id
            } else {
                Toast.makeText(this@TextReaderActivity, "분석할 글이 없어요", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        setContent {
            DesignSystemTheme {
                // 읽기 화면의 ViewModel은 문서 id로 나뉜다.
                articleId?.let { ReaderScreen(articleId = it, onBack = { finish() }) }
            }
        }
    }

    companion object {
        private const val EXTRA_TEXT = "io.github.manig235.gloss.extra.TEXT"

        /** 받은 글을 읽기 화면으로. 글 문서는 [TextDoc.MAX_CHARS]자까지만 쓰니 넘겨줄 때도 넉넉히 자른다. */
        fun intent(context: Context, text: String): Intent =
            Intent(context, TextReaderActivity::class.java).putExtra(EXTRA_TEXT, text.take(TextDoc.MAX_CHARS * 2))
    }
}
