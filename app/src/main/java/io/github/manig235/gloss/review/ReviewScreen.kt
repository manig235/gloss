package io.github.manig235.gloss.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import com.wanted.android.wanted.design.input.framedstyle.WantedFramedStyleStatus
import com.wanted.android.wanted.design.input.framedstyle.framedStyle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonColor
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonSize
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeColor
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeSize
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeType
import com.wanted.android.wanted.design.contents.contentbadge.WantedContentBadge
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.navigations.progressindicator.WantedLinearProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBar
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.vocab.formLabel
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.review.AnswerCheck.Outcome
import io.github.manig235.gloss.review.ReviewSession.Phase
import com.wanted.android.designsystem.R as MR
import kotlinx.coroutines.launch

/**
 * 복습 퀴즈(말해보카식 빈칸, 직접 입력만). 기사 문장의 정답 자리를 글자 칸으로 비우고 문맥 뜻을 보여준다.
 * 채점은 [AnswerCheck], 다음 복습은 [Fsrs], 저장은 `Graph.vocab.applyReview`.
 */
@Composable
fun ReviewScreen(onBack: () -> Unit) {
    val session = remember { ReviewSession() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { session.load() }
    val c = DesignSystemTheme.colors
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    // "알아요": 단어장에서 빼고 다음 문제로. 잘못 눌렀으면 되돌린다.
    val onKnown: () -> Unit = {
        session.markKnown(scope)?.let { card ->
            scope.launch {
                val r = snackbar.showSnackbar(
                    com.wanted.android.wanted.design.feedback.snackbar.WantedSnackbarVisuals(
                        message = "‘${card.answer}’ — 아는 단어로 뺐어요", actionLabel = "되돌리기",
                    ),
                )
                if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) session.undoKnown(card)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary)) {
        val phase = session.phase
        val inQuiz = phase is Phase.Asking || phase is Phase.Feedback
        WantedTopAppBar(
            navigationIcon = {
                WantedTopAppBarIconButton(painter = painterResource(MR.drawable.icon_normal_close), onClick = onBack)
            },
            title = {
                if (inQuiz) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 16.dp)) {
                        WantedLinearProgressIndicator(currentProgress = session.progress, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "${session.done} / ${session.total}",
                            style = DesignSystemTheme.typography.label1Medium,
                            color = c.foregroundNeutralSecondary,
                        )
                    }
                } else if (phase !is Phase.Loading) {
                    Text("복습", style = DesignSystemTheme.typography.headline2Bold, color = c.foregroundNeutralPrimary)
                }
            },
        )
        when (phase) {
            Phase.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WantedCircularProgressIndicator() }
            is Phase.Empty -> EmptyState(phase, onBack)
            Phase.Asking, is Phase.Feedback -> session.current?.let { card ->
                Quiz(session, card, phase as? Phase.Feedback, onSubmit = { giveUp -> session.submit(scope, giveUp) }, onNext = { session.next(scope) }, onKnown = onKnown)
            } ?: (phase as? Phase.Feedback)?.let {
                // 마지막 문제의 피드백: current는 요약 준비 중 null일 수 있다.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WantedCircularProgressIndicator() }
            }
            is Phase.Summary -> Summary(phase, onBack)
        }
    }
        // WantedSnackBar의 modifier는 스낵바 본체에만 붙으므로 위치는 바깥 Box로 잡는다.
        // 다음 문제의 뜻·문장을 가리지 않게 입력칸·버튼 바로 위 빈 자리(키보드 위)에 띄운다.
        Box(Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 140.dp)) {
            com.wanted.android.wanted.design.feedback.snackbar.WantedSnackBar(snackbarHostState = snackbar)
        }
    }
}

@Composable
private fun Quiz(
    session: ReviewSession,
    card: Card,
    feedback: Phase.Feedback?,
    onSubmit: (giveUp: Boolean) -> Unit,
    onNext: () -> Unit,
    onKnown: () -> Unit,
) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val keyboard = LocalSoftwareKeyboardController.current
    // 문제마다 칸별 포커스 요청자. 세션의 focusedSlot을 따라 포커스를 옮긴다(맞히면 다음 칸, 빈 칸 지우기는 앞 칸).
    val requesters = remember(session.askSeq) { List(session.slots.size) { FocusRequester() } }
    LaunchedEffect(session.askSeq, session.focusedSlot, feedback == null) {
        if (feedback == null) {
            runCatching { requesters.getOrNull(session.focusedSlot)?.requestFocus() }
            keyboard?.show()
        }
    }

    Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            if (feedback == null) {
                Prompt(card)
                Spacer(Modifier.height(20.dp))
                SentenceCard {
                    ClozeSentence(
                        sentence = card.sentence, start = card.answerStart, end = card.answerEnd,
                        typedWords = session.slots.map { it.text }, focusedWord = session.focusedSlot, hintUsed = session.hintUsed,
                        style = t.body1ReadingMedium.copy(fontSize = t.headline2Medium.fontSize, lineHeight = t.headline2Medium.lineHeight * 1.25f),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WantedContentBadge(
                            text = letterCountLabel(card.answer), size = ContentBadgeSize.XSmall,
                            type = ContentBadgeType.Solid, color = ContentBadgeColor.Neutral,
                        )
                        if (session.hintUsed) {
                            Text("${card.answer.first()}(으)로 시작해요", style = t.caption1Medium, color = c.foregroundNeutralTertiary)
                        }
                        Spacer(Modifier.weight(1f))
                        WantedTextButton(
                            text = "알아요", color = WantedTextButtonColor.ASSISTIVE,
                            size = WantedTextButtonSize.SMALL, onClick = onKnown,
                        )
                        WantedTextButton(
                            text = "모르겠어요", color = WantedTextButtonColor.ASSISTIVE,
                            size = WantedTextButtonSize.SMALL, onClick = { onSubmit(true) },
                        )
                    }
                }
            } else {
                FeedbackBody(feedback.attempt)
            }
            Spacer(Modifier.height(16.dp))
        }

        // 입력칸 + 버튼: 키보드 바로 위에 붙는다.
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 12.dp)) {
            WordInputs(
                session = session,
                requesters = requesters,
                verdict = feedback?.attempt?.verdict,
                onDone = { if (feedback == null) onSubmit(false) else onNext() },
            )
            Spacer(Modifier.height(12.dp))
            if (feedback == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WantedButton(
                        text = if (session.hintUsed) "힌트 사용" else "힌트",
                        type = ButtonType.ASSISTIVE, variant = ButtonVariant.OUTLINED, size = ButtonSize.LARGE,
                        enabled = !session.hintUsed,
                        onClick = { session.useHint() },
                    )
                    WantedButton(
                        text = "확인",
                        type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, size = ButtonSize.LARGE,
                        enabled = session.input.isNotBlank(),
                        onClick = { onSubmit(false) },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                WantedButton(
                    text = "다음",
                    type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, size = ButtonSize.LARGE,
                    onClick = onNext,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * 단어별 입력칸(말해보카식). 칸 폭은 그 단어 글자 수만큼(더 길게 치면 늘어난다), 띄어쓰기는 치지 않는다.
 * Montage에 작은 칸 입력이 없어 BasicTextField에 Montage `framedStyle` 테두리·토큰을 입혔다.
 * 피드백 중에는 입력을 받지 않고 단어마다 맞음/틀림 색을 보여 준다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordInputs(
    session: ReviewSession,
    requesters: List<FocusRequester>,
    verdict: AnswerCheck.Verdict?,
    onDone: () -> Unit,
) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val style = t.headline1Medium.copy(textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // 글자 하나 폭의 근사(숫자 0 기준). 칸 = 글자 수 + 1칸 여유 + 좌우 안쪽 여백.
    val charW = remember(style, density) { with(density) { measurer.measure("0000000000", style).size.width.toDp() / 10 } }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        session.slots.forEachIndexed { i, value ->
            val target = session.targets.getOrElse(i) { "" }
            val typedW = if (value.text.isEmpty()) 0.dp else with(density) { measurer.measure(value.text, style).size.width.toDp() }
            val width = maxOf(charW * (target.length + 1), typedW + charW) + 24.dp
            val wordOk = WordSlots.isWordCorrect(value.text, target)
            val wrong = verdict != null && !wordOk && verdict.outcome != Outcome.CORRECT
            val textColor = when {
                verdict == null -> c.foregroundNeutralPrimary
                wordOk -> c.foregroundPositivePrimary
                verdict.outcome == Outcome.TYPO -> c.foregroundCautionaryPrimary
                else -> c.foregroundNegativePrimary
            }
            var focused by remember { mutableStateOf(false) }
            BasicTextField(
                value = value,
                onValueChange = { session.onSlotChange(i, it) },
                singleLine = true,
                textStyle = style.copy(color = textColor),
                cursorBrush = SolidColor(if (verdict == null) c.foregroundBrandPrimary else Color.Transparent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    // 비밀번호 유형: 자동 완성·추천 단어가 정답을 알려주지 않도록(대부분 키보드가 영문 자판으로 바뀐다).
                    keyboardType = KeyboardType.Password,
                    imeAction = if (verdict == null) ImeAction.Done else ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(onDone = { onDone() }, onNext = { onDone() }),
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .width(width)
                    .height(48.dp)
                    .then(requesters.getOrNull(i)?.let { Modifier.focusRequester(it) } ?: Modifier)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) session.onSlotFocused(i)
                    }
                    .onPreviewKeyEvent {
                        it.type == KeyEventType.KeyDown && it.key == Key.Backspace && session.onBackspace(i)
                    }
                    .framedStyle(
                        status = if (wrong) WantedFramedStyleStatus.Negative else WantedFramedStyleStatus.Normal,
                        shape = RoundedCornerShape(12.dp),
                        enabled = true,
                        focused = focused && verdict == null,
                    ),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { inner() }
                },
            )
        }
    }
}

/** 문제: 품사 + 문맥 뜻. */
@Composable
private fun Prompt(card: Card) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("문맥 뜻", style = t.label1Medium, color = c.foregroundNeutralTertiary)
        card.info.pos?.takeIf { it.isNotBlank() && !(card.info.isPhrase && it.startsWith("phr")) }?.let {
            WantedContentBadge(text = it, size = ContentBadgeSize.XSmall, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Neutral)
        }
        if (card.info.isPhrase) {
            WantedContentBadge(text = "숙어", size = ContentBadgeSize.XSmall, type = ContentBadgeType.Solid, color = ContentBadgeColor.Accent)
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(card.info.meaningKo, style = t.title3Bold, color = c.foregroundNeutralPrimary)
    // 말해보카처럼: 문장에 맞는 형태로 써야 하면 알려 준다(원형은 답을 낸 뒤 보여 준다).
    val dictReady by io.github.manig235.gloss.dict.Dictionary.ready.collectAsStateWithLifecycle()
    val label = remember(card.id, dictReady) { card.formLabel() }
    if (label != null) {
        Spacer(Modifier.height(6.dp))
        Text("${label}로 써야 해요", style = t.label1Medium, color = c.foregroundBrandPrimary)
    }
}

@Composable
private fun SentenceCard(content: @Composable ColumnScope.() -> Unit) {
    val c = DesignSystemTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.backgroundNeutralSecondary).padding(horizontal = 18.dp, vertical = 20.dp),
        content = content,
    )
}

/** 채점 결과: 배너 + 정답 강조 문장 + 단어 정보 + 다음 복습. */
@Composable
private fun FeedbackBody(a: ReviewSession.Attempt) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val card = a.card
    val label = remember(card.id) { card.formLabel() }
    // 원형으로 답함(문장 형태가 아님): 오답이지만 원형은 맞았다고 알려 준다.
    val lemmaOnly = a.typed.trim().equals(card.info.lemma, ignoreCase = true) && !card.answer.equals(card.info.lemma, ignoreCase = true)
    val (tint, surface, icon, title) = when {
        a.verdict.outcome == Outcome.WRONG && lemmaOnly -> Quad(c.foregroundCautionaryPrimary, c.surfaceCautionaryPrimary, MR.drawable.icon_normal_triangle_exclamation_fill, "원형은 맞았어요!")
        a.verdict.outcome == Outcome.WRONG -> Quad(c.foregroundNegativePrimary, c.surfaceNegativePrimary, MR.drawable.icon_normal_circle_close_fill, if (a.typed.isBlank()) "정답을 확인해요" else "아쉬워요")
        a.verdict.outcome == Outcome.TYPO -> Quad(c.foregroundCautionaryPrimary, c.surfaceCautionaryPrimary, MR.drawable.icon_normal_triangle_exclamation_fill, "오타가 있지만 정답!")
        a.hintUsed -> Quad(c.foregroundPositivePrimary, c.surfacePositivePrimary, MR.drawable.icon_normal_circle_check_fill, "힌트 보고 정답!")
        else -> Quad(c.foregroundPositivePrimary, c.surfacePositivePrimary, MR.drawable.icon_normal_circle_check_fill, if (a.verdict.rating == io.github.manig235.gloss.data.Rating.EASY) "완벽해요!" else "정답!")
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(surface).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = t.headline2Bold, color = tint)
            if (lemmaOnly) {
                Text("여기선 ${label ?: "문장에 맞는 형태"} '${card.answer}'로 써야 해요", style = t.label1Regular, color = c.foregroundNeutralSecondary)
            } else if (a.verdict.outcome != Outcome.CORRECT && a.typed.isNotBlank()) {
                Text(
                    "내 답: ${a.typed.trim()}",
                    style = t.label1Regular,
                    color = c.foregroundNeutralSecondary,
                    textDecoration = if (a.verdict.outcome == Outcome.WRONG) TextDecoration.LineThrough else null,
                )
            }
        }
    }
    Spacer(Modifier.height(20.dp))

    // 단어 정보
    Row(verticalAlignment = Alignment.Bottom) {
        Text(card.answer, style = t.title2Bold, color = c.foregroundNeutralPrimary)
        if (!card.answer.equals(card.info.lemma, ignoreCase = true)) {
            Spacer(Modifier.width(8.dp))
            Text("원형 ${card.info.lemma}" + (label?.let { " · $it" } ?: ""), style = t.body2Medium, color = c.foregroundNeutralTertiary, modifier = Modifier.padding(bottom = 4.dp))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
        card.info.ipa?.takeIf { it.isNotBlank() }?.let { Text(it, style = t.body2Regular, color = c.foregroundNeutralSecondary) }
        card.info.pos?.takeIf { it.isNotBlank() }?.let {
            WantedContentBadge(text = it, size = ContentBadgeSize.XSmall, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Neutral)
        }
        Text(card.info.meaningKo, style = t.body1Medium, color = c.foregroundNeutralPrimary)
    }
    Spacer(Modifier.height(16.dp))

    SentenceCard {
        Text(
            highlighted(card.sentence, card.answerStart, card.answerEnd, SpanStyle(color = tint, fontWeight = FontWeight.Bold, background = surface)),
            style = t.body1ReadingRegular, color = c.foregroundNeutralPrimary,
        )
        card.sourceLabel?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, style = t.caption1Medium, color = c.foregroundNeutralTertiary, maxLines = 2)
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(MR.drawable.icon_normal_clock), contentDescription = null, tint = c.foregroundNeutralTertiary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        val now = a.updated.lastReview ?: System.currentTimeMillis()
        val rel = DueFormat.relative(a.updated.due, now)
        Text(
            if (a.updated.due - now < ReviewSession.LEARN_AHEAD_MS) "이번 복습에서 한 번 더 나와요" else "다음 복습: $rel",
            style = t.label1Medium, color = c.foregroundNeutralSecondary,
        )
    }
}

private data class Quad(val tint: Color, val surface: Color, val icon: Int, val title: String)

private fun letterCountLabel(answer: String): String {
    val words = answer.trim().split(Regex("\\s+"))
    val letters = answer.count { !it.isWhitespace() }
    return if (words.size > 1) "${words.size}단어 · ${letters}글자" else "${letters}글자"
}

@Composable
private fun EmptyState(e: Phase.Empty, onBack: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Column(
        Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(88.dp).clip(CircleShape).background(c.surfaceBrandSubtle), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(if (e.hasCards) MR.drawable.icon_normal_circle_check_fill else MR.drawable.icon_normal_book),
                contentDescription = null, tint = c.foregroundBrandPrimary, modifier = Modifier.size(44.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            if (e.hasCards) "오늘 복습 끝!" else "아직 모은 단어가 없어요",
            style = t.title3Bold, color = c.foregroundNeutralPrimary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        val now = System.currentTimeMillis()
        Text(
            when {
                !e.hasCards -> "글을 읽으면 어려운 단어가 단어장에 모이고, 여기에서 그 문장으로 복습해요."
                e.nextDue != null -> {
                    val day = when (DueFormat.calendarDaysBetween(now, e.nextDue)) { 0 -> "오늘"; 1 -> "내일"; else -> "그날" }
                    val head = if (e.newWaiting > 0) "오늘 볼 새 단어는 다 봤어요. " else ""
                    "${head}다음 복습은 ${DueFormat.absolute(e.nextDue, now)}이에요. $day 복습할 단어는 ${e.nextDueCount}개예요."
                }
                else -> "잊을 때쯤 다시 불러올게요."
            },
            style = t.body1Regular, color = c.foregroundNeutralSecondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.weight(1.3f))
        WantedButton(
            text = "돌아가기", type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, size = ButtonSize.LARGE,
            onClick = onBack, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        )
    }
}

@Composable
private fun Summary(s: Phase.Summary, onBack: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val accuracy = if (s.reviewed == 0) 0 else (s.firstTryCorrect * 100 + s.reviewed / 2) / s.reviewed
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.size(64.dp).clip(CircleShape).background(c.surfaceBrandSubtle), contentAlignment = Alignment.Center) {
                Icon(painterResource(MR.drawable.icon_normal_trophy_fill), contentDescription = null, tint = c.foregroundBrandPrimary, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text("복습 완료!", style = t.title2Bold, color = c.foregroundNeutralPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                if (accuracy >= 80) "잘하고 있어요. 이 기세로 내일도 만나요." else "틀린 단어는 곧 다시 나와요.",
                style = t.body1Regular, color = c.foregroundNeutralSecondary,
            )
            if (s.known > 0) {
                Spacer(Modifier.height(4.dp))
                Text("아는 단어 ${s.known}개는 단어장에서 뺐어요. 다시 자동으로 넣지 않아요.", style = t.label1Regular, color = c.foregroundNeutralTertiary)
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("복습한 단어", "${s.reviewed}개", Modifier.weight(1f))
                Stat("정답률", "$accuracy%", Modifier.weight(1f))
                Stat("다음 복습", s.nextDue?.let { DueFormat.relative(it, System.currentTimeMillis()) } ?: "-", Modifier.weight(1f))
            }
            Spacer(Modifier.height(28.dp))
            Text("이번에 푼 단어", style = t.headline2Bold, color = c.foregroundNeutralPrimary)
            Spacer(Modifier.height(4.dp))
            // 카드별 첫 시도 결과
            s.attempts.filter { it.firstTry }.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.card.answer, style = t.body1Bold, color = c.foregroundNeutralPrimary)
                        Text(a.card.info.meaningKo, style = t.label1Regular, color = c.foregroundNeutralSecondary, maxLines = 1)
                    }
                    val (label, color) = when {
                        a.verdict.outcome == Outcome.WRONG -> "오답" to ContentBadgeColor.Neutral
                        a.verdict.outcome == Outcome.TYPO -> "오타" to ContentBadgeColor.Neutral
                        a.hintUsed -> "힌트" to ContentBadgeColor.Neutral
                        else -> "정답" to ContentBadgeColor.Accent
                    }
                    WantedContentBadge(
                        text = label, size = ContentBadgeSize.Small,
                        type = if (color == ContentBadgeColor.Accent) ContentBadgeType.Solid else ContentBadgeType.Outlined,
                        color = color,
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.lineNeutralTertiary))
            }
            Spacer(Modifier.height(16.dp))
        }
        WantedButton(
            text = "완료", type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, size = ButtonSize.LARGE,
            onClick = onBack, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(c.backgroundNeutralSecondary).padding(horizontal = 14.dp, vertical = 14.dp)) {
        Text(label, style = t.caption1Medium, color = c.foregroundNeutralTertiary)
        Spacer(Modifier.height(4.dp))
        Text(value, style = t.headline1Bold, color = c.foregroundNeutralPrimary, maxLines = 1)
    }
}
