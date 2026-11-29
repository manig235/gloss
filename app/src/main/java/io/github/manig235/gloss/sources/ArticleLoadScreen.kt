package io.github.manig235.gloss.sources

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** 자리표시 화면. sources/ 담당 작업이 실제 화면으로 교체한다(시그니처는 MainActivity와 맞춘다). */
@Composable
fun ArticleLoadScreen(url: String?, onLoaded: (Long) -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("기사 가져오기") }
}
