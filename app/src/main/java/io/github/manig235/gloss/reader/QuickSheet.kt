package io.github.manig235.gloss.reader

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.wanted.android.designsystem.R
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonSize
import com.wanted.android.wanted.design.presentation.modal.WantedModalContract.ModalType
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedBottomSheetDefaults
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedModalBottomSheet
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.dict.OfflineWord

/** 뜻 창에서 누르는 것들(화면 = [QuickLookActivity]가 세션·이동으로 잇는다). */
internal class QuickActions(
    val onAdd: () -> Unit,
    val onRemove: () -> Unit,
    val onAskAi: () -> Unit,
    val onRetry: () -> Unit,
    val onLogin: () -> Unit,
    val onClose: () -> Unit,
)

/**
 * 다른 앱에서 보낸 단어·짧은 구의 뜻 창(Montage 바텀시트). 읽기 화면 팝업([ReaderSheet])과 같은 조각을 쓴다:
 * 표제어·발음·품사·형태 한 줄 → 사전 뜻(최대 4개) 또는 AI 뜻 → 유의어·예문(오기 전에는 스켈레톤) → 단어장 줄 → 닫기.
 * 닫히는 애니메이션 동안에도 내용이 남아 있도록 마지막 상태를 기억해 둔다.
 */
@Composable
internal fun QuickSheet(ui: QuickMeaningUi?, visible: Boolean, actions: QuickActions) {
    var last by remember { mutableStateOf<QuickMeaningUi?>(null) }
    if (ui != null) last = ui
    val shown = ui ?: last
    val type = remember { ModalType.FixedWrapContent() }
    WantedModalBottomSheet(
        isShow = visible && shown != null,
        onDismissRequest = actions.onClose,
        type = type,
        sheetDefault = WantedBottomSheetDefaults.getDefault(contentHorizontalPadding = 24.dp),
    ) {
        if (shown != null) QuickContent(shown, actions)
    }
}

@Composable
private fun QuickContent(ui: QuickMeaningUi, a: QuickActions) {
    // 가로 화면·큰 글꼴에서도 다 보이게: 화면 높이의 90%까지, 넘으면 시트 안에서 스크롤.
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.9f).dp
    // 사전 뜻도 AI 뜻도 아직 없으면(복사한 글을 묻는 중 등) 발음 듣기·품사를 보이지 않는다.
    val meaningKnown = ui.inDictionary || ui.info != null
    Column(
        Modifier
            .fillMaxWidth()
            .animateContentSize()
            .heightIn(max = maxH)
            .verticalScroll(rememberScrollState())
            .padding(top = 4.dp, bottom = 20.dp),
    ) {
        WordHeader(
            headword = ui.headword,
            pos = if (meaningKnown) ui.pos else null,
            ipa = ui.ipa,
            formLine = if (ui.inflected) "보낸 형태: ${ui.text}" + (ui.formLabel?.let { " · $it" } ?: "") else null,
            save = ui.save,
            speakable = meaningKnown,
        )
        Spacer(Modifier.height(16.dp))
        Body(ui, a)
        VocabLine(ui, a)
        Spacer(Modifier.height(24.dp))
        WantedButton(
            text = "닫기",
            modifier = Modifier.fillMaxWidth(),
            type = ButtonType.ASSISTIVE,
            size = ButtonSize.MEDIUM,
            variant = ButtonVariant.OUTLINED,
            onClick = a.onClose,
        )
    }
}

/** 뜻: 사전에 있으면 사전 뜻, 없으면 AI 뜻(묻기·찾는 중·로그인 필요·실패). 뜻 아래에 AI 유의어·예문. */
@Composable
private fun Body(ui: QuickMeaningUi, a: QuickActions) {
    val info = ui.info
    when {
        !ui.ready -> LookupLoading("사전을 찾아보는 중이에요")
        ui.inDictionary -> {
            DictMeaning(ui.senses, max = OfflineWord.MAX_SENSES)
            AiExtras(ui, a)
        }
        info != null -> {
            val colors = DesignSystemTheme.colors
            Text("AI 뜻", style = DesignSystemTheme.typography.caption1Medium, color = colors.foregroundBrandPrimary)
            Spacer(Modifier.height(2.dp))
            Text(info.meaningKo, style = DesignSystemTheme.typography.title3Bold, color = colors.foregroundNeutralPrimary)
            AiExtras(ui, a)
        }
        ui.ai == QuickAi.ASK -> AskAi(a.onAskAi)
        ui.ai == QuickAi.NEEDS_LOGIN -> LoginNote("ChatGPT에 로그인하면 사전에 없는 말도 찾아 줘요", a.onLogin)
        ui.ai == QuickAi.FAILED -> ErrorNote(ui.error ?: "뜻을 가져오지 못했어요.", a.onRetry)
        else -> LookupLoading(if (ui.isPhrase) "AI가 이 표현의 뜻을 찾고 있어요" else "AI가 뜻을 찾고 있어요")
    }
}

/** 뜻 아래: 유의어·반의어·예문(오기 전 스켈레톤). 로그인이 필요하거나 실패하면 그 안내. */
@Composable
private fun AiExtras(ui: QuickMeaningUi, a: QuickActions) {
    val info = ui.info ?: return
    when (ui.ai) {
        QuickAi.NEEDS_LOGIN -> {
            Spacer(Modifier.height(18.dp))
            LoginNote("ChatGPT에 로그인하면 예문·유의어도 보여요", a.onLogin)
        }
        QuickAi.FAILED -> {
            Spacer(Modifier.height(16.dp))
            ErrorNote(ui.error ?: "예문을 가져오지 못했어요.", a.onRetry)
        }
        // 사전에 있는 단어는 열리자마자(IDLE) 예문을 부르러 간다 → 그때부터 자리를 잡아 둔다.
        else -> WordExtras(info, detailsLoading = ui.ai != QuickAi.DONE)
    }
}

/** 복사한 글이 사전에 없을 때: 누르기 전에는 AI로 보내지 않는다(비밀번호 등이 복사돼 있을 수 있다). */
@Composable
private fun AskAi(onAskAi: () -> Unit) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    Text("사전에 없는 말이에요", style = typo.headline2Bold, color = colors.foregroundNeutralPrimary)
    Spacer(Modifier.height(4.dp))
    Text("AI로 찾으면 복사한 글을 내 ChatGPT 계정으로 보내요.", style = typo.label1Regular, color = colors.foregroundNeutralTertiary)
    Spacer(Modifier.height(14.dp))
    WantedButton(
        text = "AI로 뜻 찾기",
        modifier = Modifier.fillMaxWidth(),
        type = ButtonType.PRIMARY,
        size = ButtonSize.MEDIUM,
        variant = ButtonVariant.SOLID,
        leadingDrawable = R.drawable.icon_normal_sparkle_fill,
        onClick = onAskAi,
    )
}

/** 로그인 안내 + [로그인](Gloss 설정의 ChatGPT 로그인으로). */
@Composable
private fun LoginNote(text: String, onLogin: () -> Unit) {
    val colors = DesignSystemTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceNeutralSecondary)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = DesignSystemTheme.typography.label1Regular,
            color = colors.foregroundNeutralSecondary,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        WantedButton(
            text = "로그인",
            type = ButtonType.PRIMARY,
            size = ButtonSize.SMALL,
            variant = ButtonVariant.OUTLINED,
            onClick = onLogin,
        )
    }
}

/** 실패 한 줄 + 다시 시도. */
@Composable
private fun ErrorNote(text: String, onRetry: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = DesignSystemTheme.typography.label1Regular,
            color = DesignSystemTheme.colors.foregroundNegativePrimary,
            modifier = Modifier.weight(1f),
        )
        WantedTextButton(text = "다시 시도", size = WantedTextButtonSize.SMALL, leadingDrawable = R.drawable.icon_normal_refresh, onClick = onRetry)
    }
}

/** 단어장 줄: 넣기 / "단어장에 있어요 · 빼기" / 기능어는 안내만(버튼 없음). 확인 중·묻는 중·뜻이 없을 때는 숨긴다. */
@Composable
private fun VocabLine(ui: QuickMeaningUi, a: QuickActions) {
    val text = when {
        ui.save == SaveStatus.Skipped -> "아주 흔한 단어라 단어장에는 넣지 않아요."
        ui.addRequested -> "뜻을 찾는 대로 단어장에 넣을게요."
        ui.save == SaveStatus.Existing -> "단어장에 있어요"
        ui.save == SaveStatus.Created -> "단어장에 넣었어요"
        ui.canAdd -> "모르는 단어면 단어장에 넣어 두세요."
        else -> return
    }
    Spacer(Modifier.height(22.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = DesignSystemTheme.typography.caption1Regular,
            color = DesignSystemTheme.colors.foregroundNeutralTertiary,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        when {
            ui.canAdd -> WantedButton(
                text = "단어장에 추가",
                type = ButtonType.PRIMARY,
                size = ButtonSize.SMALL,
                variant = ButtonVariant.SOLID,
                leadingDrawable = R.drawable.icon_normal_plus,
                onClick = a.onAdd,
            )
            ui.canRemove -> WantedButton(
                text = "빼기",
                type = ButtonType.ASSISTIVE,
                size = ButtonSize.SMALL,
                variant = ButtonVariant.OUTLINED,
                onClick = a.onRemove,
            )
            else -> {}
        }
    }
}
