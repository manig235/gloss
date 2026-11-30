package io.github.manig235.gloss.books

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.navigations.topbar.WantedBackTopAppBar
import com.wanted.android.wanted.design.theme.DesignSystemTheme

/** 성경 화면 자리(Routes.BIBLE). books/bible/의 실제 화면이 생기면 MainActivity에서 바꿔 끼운다. */
@Composable
fun BiblePlaceholderScreen(onBack: () -> Unit) {
    val c = DesignSystemTheme.colors
    Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary)) {
        WantedBackTopAppBar(title = "성경", onClickBack = onBack)
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("준비 중이에요", style = DesignSystemTheme.typography.headline1Bold, color = c.foregroundNeutralPrimary)
                Spacer(Modifier.height(6.dp))
                Text("Berean Standard Bible을 곧 읽을 수 있어요.", style = DesignSystemTheme.typography.body2Regular,
                    color = c.foregroundNeutralSecondary, textAlign = TextAlign.Center)
            }
        }
    }
}
