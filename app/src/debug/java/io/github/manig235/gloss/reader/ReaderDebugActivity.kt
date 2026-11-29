package io.github.manig235.gloss.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * debug 빌드 전용: 샘플 기사(직접 쓴 글)를 DB에 넣고 읽기 화면을 바로 연다.
 * 온보딩·홈을 거치지 않고 adb 한 줄로 읽기 화면을 시험하려는 용도.
 */
class ReaderDebugActivity : ComponentActivity() {

    private var articleId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val reset = intent.getBooleanExtra("reset", false)
        val fail = intent.getBooleanExtra("fail", false)
        if (intent.getStringExtra("analyzer") != "app") {
            Graph.analyzer = SampleAnalyzer(failParagraphOnce = if (fail) SampleArticle.paragraphs[4] else null)
        }
        lifecycleScope.launch {
            articleId = withContext(Dispatchers.IO) { SampleArticle.seed(reset) }
        }
        setContent {
            DesignSystemTheme {
                articleId?.let { ReaderScreen(articleId = it, onBack = { finish() }) }
            }
        }
    }
}
