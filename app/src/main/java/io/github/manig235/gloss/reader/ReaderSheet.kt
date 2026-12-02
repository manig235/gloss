package io.github.manig235.gloss.reader

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wanted.android.designsystem.R
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonSize
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.actions.chip.WantedChipContract.ChipSize
import com.wanted.android.wanted.design.actions.chip.WantedChipContract.ChipVariant
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeColor
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeSize
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeType
import com.wanted.android.wanted.design.contents.contentbadge.WantedContentBadge
import com.wanted.android.wanted.design.contents.contentbadge.WantedContentBadgeDefaults
import com.wanted.android.wanted.design.loading.loading.WantedCircularLoading
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.loading.skeleton.WantedSkeletonText
import com.wanted.android.wanted.design.presentation.modal.WantedModalContract.ModalType
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedBottomSheetDefaults
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedModalBottomSheet
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.data.WordInfo

/**
 * 단어/숙어/문장 팝업(Montage 바텀시트). 위: 단어 정보, 아래: "문장 해설"(짧은 해석 + 구조 해설).
 * 닫히는 애니메이션 동안에도 내용이 남아 있도록 마지막 팝업을 기억해 둔다.
 */
@Composable
fun ReaderSheet(popup: Popup?, vm: ReaderViewModel) {
    var last by remember { mutableStateOf<Popup?>(null) }
    if (popup != null) last = popup
    val shown = popup ?: last
    val type = remember { ModalType.FixedWrapContent() }
    WantedModalBottomSheet(
        isShow = popup != null,
        onDismissRequest = vm::closePopup,
        type = type,
        sheetDefault = WantedBottomSheetDefaults.getDefault(contentHorizontalPadding = 24.dp),
    ) {
        if (shown != null) SheetContent(shown, vm)
    }
}

@Composable
private fun SheetContent(p: Popup, vm: ReaderViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val explain by vm.explain.collectAsStateWithLifecycle()
    val paragraph = ui?.paragraph(p.paragraphIndex)?.text.orEmpty()
    val stored = ui?.sentences?.get(p.paragraphIndex)?.firstOrNull { it.span == p.sentence }
    val ex = explain[p.paragraphIndex to p.sentence]
    // 시트는 화면의 2/3까지만: 위쪽에 누른 단어(강조)가 계속 보이게 하고 나머지는 시트 안에서 스크롤.
    val maxH = (LocalConfiguration.current.screenHeightDp * SHEET_MAX_FRACTION).dp
    Column(
        Modifier
            .fillMaxWidth()
            .animateContentSize()
            .heightIn(max = maxH)
            .verticalScroll(rememberScrollState())
            .padding(top = 4.dp, bottom = 28.dp),
    ) {
        when (p) {
            is WordPopup -> {
                WordSection(p, paragraph, onAdd = vm::addToVocab, onRemove = vm::removeFromVocab, onRetry = vm::retryPopup)
                Spacer(Modifier.height(24.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(DesignSystemTheme.colors.lineNeutralSecondary))
                Spacer(Modifier.height(20.dp))
            }
            is SentencePopup -> Unit
        }
        SentenceSection(
            paragraph = paragraph,
            sentence = p.sentence,
            highlight = (p as? WordPopup)?.span,
            translation = stored?.translationKo,
            explanation = stored?.explanationKo ?: ex?.text,
            loading = stored?.explanationKo == null && ex?.loading == true,
            error = if (stored?.explanationKo == null) ex?.error else null,
            onRetry = vm::retryExplanation,
            prominent = p is SentencePopup,
        )
    }
}

@Composable
private fun WordSection(p: WordPopup, paragraph: String, onAdd: () -> Unit, onRemove: () -> Unit, onRetry: () -> Unit) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    val info = p.info
    val dictionary = io.github.manig235.gloss.dict.Dictionary

    // 표제어는 원형. 발음기호·형태는 폰 안 사전에서 바로(AI를 기다리지 않는다).
    // 숙어인데 AI 기본형이 단어 하나뿐이면(hastily convened → convene) 숙어 전체의 원형을 쓴다.
    val surfaceWords = p.surface.trim().split(Regex("\\s+")).size
    val lemma = when {
        info == null -> dictionary.lemmaOf(p.surface)
        surfaceWords > 1 && info.lemma.trim().split(Regex("\\s+")).size < surfaceWords -> dictionary.lemmaOf(p.surface)
        else -> info.lemma
    }
    val ipa = info?.ipa?.takeIf { it.isNotBlank() } ?: if (!lemma.contains(' ')) dictionary.ipa(lemma) else null
    val pos = info?.pos?.takeIf { it.isNotBlank() } ?: p.dict?.senses?.firstOrNull()?.pos
    val formLabel = remember(p.surface, lemma) {
        val before = paragraph.substring((p.span.start - 40).coerceAtLeast(0), p.span.start.coerceAtMost(paragraph.length))
        dictionary.formLabel(p.surface, lemma, before)
    }
    val showForm = !p.surface.equals(lemma, ignoreCase = true)

    WordHeader(
        headword = lemma,
        pos = pos,
        ipa = ipa,
        formLine = if (showForm) "기사에서: ${p.surface}" + (formLabel?.let { " · $it" } ?: "") else null,
        save = p.save,
    )

    Spacer(Modifier.height(16.dp))
    when {
        info != null -> WordDetails(info, p.detailsLoading, p.dict)
        p.dict != null -> {
            // 사전 뜻은 바로. 이 문장에서의 뜻은 AI가 이어서(실패하면 사전 뜻만 남는다).
            DictMeaning(p.dict.senses)
            Spacer(Modifier.height(12.dp))
            if (p.error != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.error, style = typo.caption1Regular, color = colors.foregroundNeutralTertiary, modifier = Modifier.weight(1f))
                    if (!p.needsLogin) WantedTextButton(text = "다시 시도", size = WantedTextButtonSize.SMALL, leadingDrawable = R.drawable.icon_normal_refresh, onClick = onRetry)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WantedCircularProgressIndicator(Modifier.size(12.dp), color = colors.foregroundNeutralQuaternary)
                    Spacer(Modifier.width(6.dp))
                    Text("이 문장에서의 뜻을 찾고 있어요", style = typo.caption1Regular, color = colors.foregroundNeutralTertiary)
                }
            }
        }
        p.error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.error, style = typo.body2Medium, color = colors.foregroundNegativePrimary, modifier = Modifier.weight(1f))
            if (!p.needsLogin) WantedTextButton(text = "다시 시도", size = WantedTextButtonSize.MEDIUM, leadingDrawable = R.drawable.icon_normal_refresh, onClick = onRetry)
        }
        else -> LookupLoading(if (p.isPhrase) "이 문장에서의 숙어 뜻을 찾고 있어요" else "이 문장에서의 뜻을 찾고 있어요")
    }

    // "단어장에 추가"는 AI 뜻을 기다리지 않고 바로 보인다(먼저 누르면 뜻이 오는 대로 저장).
    if (info != null || p.save != null || p.canAdd || p.addRequested) {
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when (p.save) {
                    SaveStatus.NotSaved -> "모르는 단어면 단어장에 추가하세요. 복습 때 이 문장으로 나와요."
                    SaveStatus.Created -> "단어장에 추가했어요. 복습 때 이 문장으로 나와요."
                    SaveStatus.Existing -> "이미 단어장에 있는 단어예요."
                    SaveStatus.Reencountered -> "다시 만난 단어예요. 복습을 앞당겼어요."
                    SaveStatus.Skipped -> "아주 흔한 단어라 단어장에는 넣지 않아요."
                    null -> when {
                        p.addRequested -> "뜻을 찾는 대로 단어장에 추가할게요."
                        p.canAdd -> "모르는 단어면 단어장에 추가하세요. 복습 때 이 문장으로 나와요."
                        else -> "단어장을 확인하는 중…"
                    }
                },
                style = typo.caption1Regular,
                color = colors.foregroundNeutralTertiary,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            when {
                p.canAdd -> WantedButton(
                    text = "단어장에 추가",
                    type = ButtonType.PRIMARY,
                    variant = ButtonVariant.SOLID,
                    size = ButtonSize.SMALL,
                    leadingDrawable = R.drawable.icon_normal_plus,
                    onClick = onAdd,
                )
                p.save == SaveStatus.Created || p.save == SaveStatus.Existing || p.save == SaveStatus.Reencountered -> WantedButton(
                    text = "단어장에서 빼기",
                    type = ButtonType.ASSISTIVE,
                    variant = ButtonVariant.OUTLINED,
                    size = ButtonSize.SMALL,
                    onClick = onRemove,
                )
                else -> {}
            }
        }
    }
}

/**
 * 단어 머리: 표제어(원형, 세리프) + 발음 듣기, 품사·발음기호, 형태 한 줄([formLine], 없으면 숨김), 오른쪽 단어장 배지.
 * 읽기 화면 팝업과 뜻 창([QuickSheet])이 같이 쓴다.
 */
@Composable
internal fun WordHeader(headword: String, pos: String?, ipa: String?, formLine: String?, save: SaveStatus?, speakable: Boolean = true) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(headword, style = ReaderStyle.serif(28f, 34f, FontWeight.Bold), color = colors.foregroundNeutralPrimary, modifier = Modifier.weight(1f, fill = false))
                if (speakable) SpeakButton(text = headword, id = "word")
            }
            if (pos != null || ipa != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pos?.let { WantedContentBadge(text = it, size = ContentBadgeSize.XSmall, type = ContentBadgeType.Outlined) }
                    ipa?.let { Text(it, style = typo.label1Regular, color = colors.foregroundNeutralTertiary) }
                }
            }
            if (formLine != null) {
                Spacer(Modifier.height(6.dp))
                Text(formLine, style = typo.caption1Regular, color = colors.foregroundNeutralTertiary)
            }
        }
        save?.takeIf { it != SaveStatus.NotSaved }?.let { SaveBadge(it, Modifier.padding(top = 6.dp, start = 8.dp)) }
    }
}

/** 폰 안 사전 뜻(품사별 한두 줄, 첫 뜻은 굵게). 읽기 화면은 3개, 뜻 창은 4개까지. */
@Composable
internal fun DictMeaning(senses: List<io.github.manig235.gloss.dict.DictSense>, max: Int = 3) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        senses.take(max).forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.Top) {
                s.pos?.let {
                    Text(it, style = typo.caption1Medium, color = colors.foregroundNeutralTertiary, modifier = Modifier.padding(top = 3.dp, end = 8.dp))
                }
                Text(
                    s.ko,
                    style = if (i == 0) typo.headline2Bold else typo.body2Regular,
                    color = if (i == 0) colors.foregroundNeutralPrimary else colors.foregroundNeutralSecondary,
                )
            }
        }
    }
}

@Composable
private fun WordDetails(info: WordInfo, detailsLoading: Boolean = false, dict: io.github.manig235.gloss.dict.DictEntry? = null) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    // 위: AI가 고른 이 문장에서의 뜻. 아래: 먼저 보였던 사전 뜻을 그대로 남긴다(덮어쓰지 않음).
    Text("이 문장에서", style = typo.caption1Medium, color = colors.foregroundBrandPrimary)
    Spacer(Modifier.height(2.dp))
    Text(info.meaningKo, style = typo.title3Bold, color = colors.foregroundNeutralPrimary)
    val senses = dict?.senses?.filter { it.ko.trim() != info.meaningKo.trim() }.orEmpty()
    if (senses.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Text("사전", style = typo.caption1Medium, color = colors.foregroundNeutralTertiary)
        Spacer(Modifier.height(4.dp))
        senses.take(3).forEach { s ->
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 1.dp)) {
                s.pos?.let { Text(it, style = typo.caption1Regular, color = colors.foregroundNeutralTertiary, modifier = Modifier.padding(top = 2.dp, end = 6.dp)) }
                Text(s.ko, style = typo.body2Regular, color = colors.foregroundNeutralSecondary)
            }
        }
    }

    WordExtras(info, detailsLoading)
}

/** 유의어·반의어·예문(불러오는 동안은 스켈레톤 자리만). 뜻 아래에 붙는다 — 읽기 화면 팝업과 뜻 창이 같이 쓴다. */
@Composable
internal fun WordExtras(info: WordInfo, detailsLoading: Boolean) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    // 뜻은 먼저, 유의어·반의어·예문은 이어서(불러오는 동안 자리만). 뜻 창의 사전 뜻에는 발음기호가 먼저 있어 hasDetails로 보지 않는다.
    if (detailsLoading && info.synonyms.isEmpty() && info.antonyms.isEmpty() && info.exampleEn.isNullOrBlank()) {
        Spacer(Modifier.height(16.dp))
        WantedSkeletonText(widthRadio = 0.55f, modifier = Modifier.height(14.dp))
        Spacer(Modifier.height(10.dp))
        WantedSkeletonText(widthRadio = 0.85f, modifier = Modifier.height(14.dp))
        Spacer(Modifier.height(8.dp))
        WantedSkeletonText(widthRadio = 0.6f, modifier = Modifier.height(14.dp))
        return
    }

    if (info.synonyms.isNotEmpty() || info.antonyms.isNotEmpty()) Spacer(Modifier.height(16.dp))
    if (info.synonyms.isNotEmpty()) WordChips("유의어", info.synonyms)
    if (info.synonyms.isNotEmpty() && info.antonyms.isNotEmpty()) Spacer(Modifier.height(8.dp))
    if (info.antonyms.isNotEmpty()) WordChips("반의어", info.antonyms)

    if (!info.exampleEn.isNullOrBlank()) {
        Spacer(Modifier.height(18.dp))
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .padding(vertical = 3.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.lineNeutralPrimary),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    info.exampleEn,
                    style = ReaderStyle.serif(16f, 24f).copy(fontStyle = FontStyle.Italic),
                    color = colors.foregroundNeutralSecondary,
                )
                if (!info.exampleKo.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(info.exampleKo, style = typo.label1Regular, color = colors.foregroundNeutralTertiary)
                }
            }
        }
    }
}

@Composable
internal fun WordChips(label: String, words: List<String>) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = DesignSystemTheme.typography.label2Bold,
            color = DesignSystemTheme.colors.foregroundNeutralTertiary,
            modifier = Modifier.width(44.dp).padding(top = 6.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            words.forEach { WantedChip(text = it, size = ChipSize.Small, variant = ChipVariant.Outlined) }
        }
    }
}

@Composable
internal fun SaveBadge(s: SaveStatus, modifier: Modifier = Modifier) {
    val brand = DesignSystemTheme.colors.foregroundBrandPrimary
    WantedContentBadge(
        text = when (s) {
            SaveStatus.Created -> "저장됨"
            SaveStatus.Existing -> "단어장"
            SaveStatus.Reencountered -> "다시 만남"
            SaveStatus.Skipped -> "기본 단어"
            SaveStatus.NotSaved -> ""
        },
        modifier = modifier,
        size = ContentBadgeSize.Small,
        color = ContentBadgeColor.Accent,
        accentDefault = WantedContentBadgeDefaults.getAccentDefault(contentColor = brand),
        leadingDrawable = if (s == SaveStatus.Reencountered) R.drawable.icon_normal_refresh else R.drawable.icon_normal_check,
    )
}

/** 뜻을 찾는 동안의 자리(스켈레톤 + 한 줄 안내). */
@Composable
internal fun LookupLoading(message: String) {
    Column {
        WantedSkeletonText(widthRadio = 0.62f, modifier = Modifier.height(26.dp))
        Spacer(Modifier.height(12.dp))
        WantedSkeletonText(widthRadio = 0.9f, modifier = Modifier.height(14.dp))
        Spacer(Modifier.height(8.dp))
        WantedSkeletonText(widthRadio = 0.7f, modifier = Modifier.height(14.dp))
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            WantedCircularProgressIndicator(Modifier.size(14.dp), color = DesignSystemTheme.colors.foregroundNeutralQuaternary)
            Spacer(Modifier.width(8.dp))
            Text(
                message,
                style = DesignSystemTheme.typography.caption1Regular,
                color = DesignSystemTheme.colors.foregroundNeutralTertiary,
            )
        }
    }
}

@Composable
private fun SentenceSection(
    paragraph: String,
    sentence: Span,
    highlight: Span?,
    translation: String?,
    explanation: String?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    prominent: Boolean,
) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(R.drawable.icon_normal_sparkle_fill),
            contentDescription = null,
            tint = colors.foregroundBrandPrimary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text("문장 해설", style = typo.label1Bold, color = colors.foregroundNeutralSecondary, modifier = Modifier.weight(1f))
        if (sentence.end <= paragraph.length) SpeakButton(text = paragraph.substring(sentence.start, sentence.end), id = "sentence", label = "문장 듣기")
    }
    Spacer(Modifier.height(12.dp))

    // 원문 문장(누른 단어는 굵게)
    if (sentence.end <= paragraph.length) {
        val text = buildAnnotatedString {
            val s = paragraph.substring(sentence.start, sentence.end)
            val h = highlight?.takeIf { it.start >= sentence.start && it.end <= sentence.end }
            if (h == null) append(s) else {
                append(s.substring(0, h.start - sentence.start))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.foregroundNeutralPrimary)) {
                    append(s.substring(h.start - sentence.start, h.end - sentence.start))
                }
                append(s.substring(h.end - sentence.start))
            }
        }
        Text(
            text,
            style = if (prominent) ReaderStyle.serif(18f, 28f) else ReaderStyle.serif(15f, 23f),
            color = if (prominent) colors.foregroundNeutralPrimary else colors.foregroundNeutralSecondary,
        )
        Spacer(Modifier.height(14.dp))
    }

    // 짧은 해석(미리 분석)
    if (translation != null) {
        Text(translation, style = if (prominent) typo.body1ReadingMedium else typo.body2ReadingMedium, color = colors.foregroundNeutralPrimary)
    } else {
        Text("짧은 해석은 이 문단 분석이 끝나면 보여요.", style = typo.caption1Regular, color = colors.foregroundNeutralQuaternary)
    }
    Spacer(Modifier.height(14.dp))

    // 구조 해설(누를 때 생성)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceNeutralSecondary)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text("구조", style = typo.caption1Bold, color = colors.foregroundNeutralTertiary)
        Spacer(Modifier.height(6.dp))
        when {
            explanation != null -> Text(explanation, style = typo.body2ReadingRegular, color = colors.foregroundNeutralSecondary)
            error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, style = typo.label1Regular, color = colors.foregroundNegativePrimary, modifier = Modifier.weight(1f))
                WantedTextButton(text = "다시 시도", size = WantedTextButtonSize.SMALL, onClick = onRetry)
            }
            loading -> Column {
                WantedSkeletonText(widthRadio = 0.95f, modifier = Modifier.height(13.dp), color = colors.surfaceNeutralTertiary)
                Spacer(Modifier.height(8.dp))
                WantedSkeletonText(widthRadio = 0.8f, modifier = Modifier.height(13.dp), color = colors.surfaceNeutralTertiary)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WantedCircularProgressIndicator(Modifier.size(12.dp), color = DesignSystemTheme.colors.foregroundNeutralQuaternary)
                    Spacer(Modifier.width(6.dp))
                    Text("문장 구조를 풀어 보는 중", style = typo.caption1Regular, color = colors.foregroundNeutralTertiary)
                }
            }
            else -> Text("—", style = typo.label1Regular, color = colors.foregroundNeutralQuaternary)
        }
    }
}

/** 시트 최대 높이(화면 비율). 읽기 화면은 누른 줄을 이 위로 올린다. */
const val SHEET_MAX_FRACTION = 0.64f

/** 영어 읽어 주기 버튼(TTS). 읽는 중에 누르면 멈춘다. Montage에 스피커 아이콘이 없어 Material 아이콘을 쓴다. */
@Composable
internal fun SpeakButton(text: String, id: String, label: String? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val speaking by io.github.manig235.gloss.tts.Speaker.speaking.collectAsStateWithLifecycle()
    val active = speaking == id
    val colors = DesignSystemTheme.colors
    Row(
        Modifier
            .padding(start = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (active) io.github.manig235.gloss.tts.Speaker.stop()
                else io.github.manig235.gloss.tts.Speaker.speak(context, text, id)
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Outlined.VolumeUp,
            contentDescription = label ?: "발음 듣기",
            tint = if (active) colors.foregroundBrandPrimary else colors.foregroundNeutralTertiary,
            modifier = Modifier.size(22.dp),
        )
        if (label != null) {
            Spacer(Modifier.width(4.dp))
            Text(label, style = DesignSystemTheme.typography.caption1Medium, color = if (active) colors.foregroundBrandPrimary else colors.foregroundNeutralTertiary)
        }
    }
}
