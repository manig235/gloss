package io.github.manig235.gloss.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.actions.chip.WantedChipContract
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.codex.CodexAuth
import io.github.manig235.gloss.home.GlossCard
import io.github.manig235.gloss.home.GlossIcons
import io.github.manig235.gloss.home.StatusBanner
import io.github.manig235.gloss.home.Tone

/** 로그인 진행 중 안내: 브라우저 승인 대기, 기기 코드 방식이면 코드와 주소. (첫 실행·설정 공용) */
@Composable
internal fun LoginProgressCard(state: CodexAuth.State.InProgress, onCard: Boolean = false) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val context = LocalContext.current
    val body: @Composable () -> Unit = {
        if (state.userCode != null) {
            Text("브라우저에서 아래 코드를 입력해 주세요", style = t.body2Regular, color = c.foregroundNeutralSecondary)
            Spacer(Modifier.height(10.dp))
            Text(state.userCode, style = t.title1Bold.copy(fontFamily = FontFamily.Monospace), color = c.foregroundNeutralPrimary)
            Spacer(Modifier.height(12.dp))
            Row {
                WantedChip(
                    text = "코드 복사",
                    size = WantedChipContract.ChipSize.Small,
                    leadingContent = com.wanted.android.designsystem.R.drawable.icon_normal_copy,
                    onClick = { copy(context, state.userCode) },
                )
                if (state.url != null) {
                    Spacer(Modifier.width(8.dp))
                    WantedChip(
                        text = "로그인 페이지 열기",
                        size = WantedChipContract.ChipSize.Small,
                        leadingContent = GlossIcons.externalLink,
                        onClick = { open(context, state.url) },
                    )
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WantedCircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text("브라우저에서 로그인을 마쳐 주세요", style = t.body1Medium, color = c.foregroundNeutralPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text("승인하면 이 화면이 자동으로 이어져요.", style = t.caption1Regular, color = c.foregroundNeutralSecondary)
            if (state.url != null) {
                Spacer(Modifier.height(12.dp))
                WantedChip(
                    text = "로그인 페이지 다시 열기",
                    size = WantedChipContract.ChipSize.Small,
                    leadingContent = GlossIcons.externalLink,
                    onClick = { open(context, state.url) },
                )
            }
        }
    }
    if (onCard) Column { body() } else GlossCard { body() }
}

/** 로그인 상태 한 줄(진행 중이 아닐 때). */
@Composable
internal fun AccountBanner(state: CodexAuth.State, onCard: Boolean = false) {
    when (state) {
        is CodexAuth.State.LoggedIn -> StatusBanner(
            "로그인됐어요" + listOfNotNull(state.email, state.plan?.let { planLabel(it) }).joinToString(" · ").let { if (it.isEmpty()) "" else " · $it" },
            Tone.POSITIVE,
        )
        is CodexAuth.State.Error -> StatusBanner(state.message, Tone.NEGATIVE)
        CodexAuth.State.LoggedOut -> StatusBanner("로그인하지 않았어요", Tone.NEUTRAL, onCard = onCard)
        is CodexAuth.State.InProgress -> StatusBanner("로그인하는 중이에요", Tone.NEUTRAL, loading = true, onCard = onCard)
    }
}

internal fun planLabel(plan: String): String = when (plan.lowercase()) {
    "plus" -> "Plus"
    "pro" -> "Pro"
    "team" -> "Team"
    "free" -> "Free"
    else -> plan
}

private fun copy(context: Context, text: String) {
    runCatching {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("code", text))
        Toast.makeText(context, "코드를 복사했어요", Toast.LENGTH_SHORT).show()
    }
}

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
