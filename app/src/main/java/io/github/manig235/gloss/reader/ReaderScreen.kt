package io.github.manig235.gloss.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wanted.android.designsystem.R
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonColor
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonSize
import com.wanted.android.wanted.design.feedback.snackbar.WantedSnackBar
import com.wanted.android.wanted.design.feedback.snackbar.WantedSnackbarVisuals
import com.wanted.android.wanted.design.loading.loading.WantedCircularLoading
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBar
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.ai.AnalysisQueue
import io.github.manig235.gloss.data.AnalysisState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 읽기 화면. 단어를 누르면 아래 팝업으로 뜻을 보여 주고 단어장에 자동 저장한다. */
@Composable
fun ReaderScreen(articleId: Long, onBack: () -> Unit) {
    val vm: ReaderViewModel = viewModel(key = "reader-$articleId") { ReaderViewModel(articleId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val notFound by vm.notFound.collectAsStateWithLifecycle()
    val popup by vm.popup.collectAsStateWithLifecycle()
    val colors = DesignSystemTheme.colors
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // 화면이 보일 때만 분석한다(Codex는 읽기 화면이 열려 있을 때만 돈다). 백그라운드로 가면 멈추고 돌아오면 이어서.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(articleId, lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> AnalysisQueue.start(articleId)
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> AnalysisQueue.stop(articleId)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            AnalysisQueue.stop(articleId)
        }
    }
    // 보고 있는 문단부터 분석하도록 앞당긴다(0번 항목은 머리글).
    LaunchedEffect(listState) {
        snapshotFlow { (listState.firstVisibleItemIndex - 1).coerceAtLeast(0) }
            .distinctUntilChanged()
            .collect { vm.onFirstVisibleParagraph(it) }
    }
    LaunchedEffect(vm) {
        vm.events.collect { e ->
            when (e) {
                is ReaderEvent.Removed -> {
                    val r = snackbar.showSnackbar(
                        WantedSnackbarVisuals(message = "‘${e.lemma}’ — 단어장에서 뺐어요", actionLabel = if (e.card != null) "되돌리기" else null),
                    )
                    if (r == SnackbarResult.ActionPerformed) e.card?.let(vm::undoRemove)
                }
            }
        }
    }

    val headerGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val screenH = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    // 팝업이 단어를 가리지 않도록, 누른 줄이 화면 아래쪽이면 위로 올린다.
    fun reveal(bottomY: Float) {
        val sheetTop = screenH * (1f - SHEET_MAX_FRACTION)
        val target = sheetTop - screenH * 0.06f
        if (bottomY > target) scope.launch { listState.animateScrollBy(bottomY - target) }
    }
    val actions = remember(vm) {
        object : ParagraphActions {
            override fun onWord(paragraph: Int, span: Span, bottomY: Float) { reveal(bottomY); vm.openWord(paragraph, span, isPhrase = false) }
            override fun onPhrase(paragraph: Int, span: Span, bottomY: Float) { reveal(bottomY); vm.openWord(paragraph, span, isPhrase = true) }
            override fun onSentenceGap(paragraph: Int, offset: Int, bottomY: Float) { reveal(bottomY); vm.openSentence(paragraph, offset) }
            override fun onMarker(paragraph: Int, sentence: Span, bottomY: Float) { reveal(bottomY); vm.openSentenceSpan(paragraph, sentence) }
        }
    }

    // 기사 읽어 주기(TTS): 지금 읽는 문단 번호. 화면을 떠나면 멈춘다.
    val context = androidx.compose.ui.platform.LocalContext.current
    val speakingId by io.github.manig235.gloss.tts.Speaker.speaking.collectAsStateWithLifecycle()
    val readingIndex = speakingId?.takeIf { it.startsWith("p") }?.drop(1)?.toIntOrNull()
    DisposableEffect(Unit) { onDispose { io.github.manig235.gloss.tts.Speaker.stop() } }
    LaunchedEffect(readingIndex) {
        // 읽는 문단을 화면 위쪽으로(0번 항목은 머리글).
        readingIndex?.let { i -> if (listState.layoutInfo.visibleItemsInfo.none { it.index == i + 1 && it.offset >= 0 }) listState.animateScrollToItem(i + 1) }
    }
    fun toggleReadAloud() {
        if (readingIndex != null) { io.github.manig235.gloss.tts.Speaker.stop(); return }
        val paras = ui?.paragraphs ?: return
        val from = (listState.firstVisibleItemIndex - 1).coerceIn(0, (paras.size - 1).coerceAtLeast(0))
        io.github.manig235.gloss.tts.Speaker.speakAll(context, paras.drop(from).map { "p${it.index}" to it.text })
    }

    Box(Modifier.fillMaxSize().background(colors.backgroundNeutralPrimary)) {
        Column(Modifier.fillMaxSize()) {
            WantedTopAppBar(
                scrollableState = listState,
                actions = {
                    WantedTopAppBarIconButton(
                        painter = painterResource(if (readingIndex != null) R.drawable.icon_normal_pause else R.drawable.icon_normal_play),
                        onClick = { toggleReadAloud() },
                    )
                },
                navigationIcon = {
                    WantedTopAppBarIconButton(painter = painterResource(R.drawable.icon_normal_arrow_left), onClick = onBack)
                },
                title = {
                    val a = ui
                    // 머리글(매체·제목)이 보이는 동안은 비워 두고, 스크롤해 가려지면 제목 + 매체를 올린다.
                    if (a != null) {
                        AnimatedVisibility(visible = headerGone, enter = fadeIn(), exit = fadeOut()) {
                            Column {
                                Text(
                                    text = a.article.title,
                                    style = DesignSystemTheme.typography.body1Bold,
                                    color = colors.foregroundNeutralPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = a.sourceName,
                                    style = DesignSystemTheme.typography.caption1Regular,
                                    color = colors.foregroundNeutralTertiary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                },
            )
            val data = ui
            when {
                notFound -> CenterMessage("기사를 찾을 수 없어요.")
                data == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WantedCircularLoading() }
                else -> ArticleBody(data, popup, listState, actions, onRetry = vm::retryParagraph, readingIndex = readingIndex)
            }
        }
        // WantedSnackBar의 modifier는 스낵바 본체에만 붙으므로 위치는 바깥 Box로 잡는다.
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 16.dp)) {
            WantedSnackBar(snackbarHostState = snackbar)
        }
    }

    ReaderSheet(popup = popup, vm = vm)
}

@Composable
private fun ArticleBody(
    data: ReaderUi,
    popup: Popup?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    actions: ParagraphActions,
    onRetry: (Int) -> Unit,
    readingIndex: Int? = null,
) {
    val style = ReaderStyle.body()
    val readingColor = DesignSystemTheme.colors.surfaceBrandSubtle
    val decor = ReaderStyle.decor()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "header", contentType = "header") {
            ArticleHeader(data, Modifier.widthIn(max = ReaderStyle.maxWidth).fillMaxWidth())
        }
        items(data.paragraphs, key = { it.index }, contentType = { "p" }) { p ->
            Column(Modifier.widthIn(max = ReaderStyle.maxWidth).fillMaxWidth().padding(horizontal = ReaderStyle.sideMargin)) {
                ParagraphStatus(p.state, onRetry = { onRetry(p.index) })
                val reading = readingIndex == p.index
                val hl = popup?.takeIf { it.paragraphIndex == p.index }
                ReaderParagraph(
                    modifier = if (reading) Modifier.drawBehind {
                        val pad = 8.dp.toPx()
                        drawRoundRect(readingColor, topLeft = androidx.compose.ui.geometry.Offset(-pad, -pad / 2),
                            size = androidx.compose.ui.geometry.Size(size.width + pad * 2, size.height + pad),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(pad))
                    } else Modifier,
                    para = p,
                    highlight = hl?.highlight,
                    highlightIsSentence = hl is SentencePopup,
                    style = style,
                    decor = decor,
                    actions = actions,
                )
            }
        }
        item(key = "footer", contentType = "footer") {
            Column(Modifier.widthIn(max = ReaderStyle.maxWidth).fillMaxWidth().padding(horizontal = ReaderStyle.sideMargin)) {
                Spacer(Modifier.height(36.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(DesignSystemTheme.colors.lineNeutralSecondary))
                Spacer(Modifier.height(16.dp))
                Text(
                    "끝까지 읽었어요",
                    style = DesignSystemTheme.typography.label1Medium,
                    color = DesignSystemTheme.colors.foregroundNeutralQuaternary,
                )
                Spacer(Modifier.height(40.dp))
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

@Composable
private fun ArticleHeader(data: ReaderUi, modifier: Modifier = Modifier) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    val a = data.article
    Column(modifier.padding(horizontal = ReaderStyle.sideMargin).padding(top = 12.dp)) {
        Text(data.sourceName, style = typo.label1Bold, color = colors.foregroundBrandPrimary)
        Spacer(Modifier.height(10.dp))
        Text(a.title, style = ReaderStyle.title(), color = colors.foregroundNeutralPrimary)
        Spacer(Modifier.height(14.dp))
        val meta = listOfNotNull(a.byline?.takeIf { it.isNotBlank() }, formatDate(a.publishedAt ?: a.fetchedAt)).joinToString("  ·  ")
        Text(meta, style = typo.label1Regular, color = colors.foregroundNeutralTertiary)
        Spacer(Modifier.height(22.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.lineNeutralSecondary))
        Spacer(Modifier.height(10.dp))
        Text(
            "단어를 누르면 뜻이 나오고 단어장에 저장돼요. 길게 눌러 끌면 숙어를 고를 수 있어요.",
            style = typo.caption1Regular,
            color = colors.foregroundNeutralQuaternary,
        )
    }
}

/** 문단 위 고정 높이 줄: 분석 중/실패 표시. 높이가 늘 같아서 분석 결과가 와도 본문이 밀리지 않는다. */
@Composable
private fun ParagraphStatus(state: AnalysisState, onRetry: () -> Unit) {
    val colors = DesignSystemTheme.colors
    Box(Modifier.fillMaxWidth().height(ReaderStyle.paragraphGap), contentAlignment = Alignment.CenterEnd) {
        when (state) {
            // 분석 중·실패는 사용자에게 보이지 않는다(눌러도 즉석 조회로 뜻이 나온다). 실패한 문단은 다시 열 때 자동으로 다시 분석.
            else -> Unit
        }
    }
}

@Composable
private fun CenterMessage(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = DesignSystemTheme.typography.body1Medium, color = DesignSystemTheme.colors.foregroundNeutralTertiary)
    }
}

private val DATE = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
private fun formatDate(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DATE)
