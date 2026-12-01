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
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.flow.debounce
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
import io.github.manig235.gloss.data.AnalysisState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** 읽기 화면. 단어를 누르면 아래 팝업으로 뜻을 보여 준다. 단어장 저장은 팝업의 "단어장에 추가" 버튼으로. */
@Composable
fun ReaderScreen(articleId: Long, onBack: () -> Unit) {
    val vm: ReaderViewModel = viewModel(key = "reader-$articleId") { ReaderViewModel(articleId) }
    val listState = rememberLazyListState()
    ReaderFrame(vm, listState, onBack, notFoundText = "기사를 찾을 수 없어요.") { data, popup, actions, readingIndex ->
        ArticleBody(data, popup, listState, actions, onRetry = vm::retryParagraph, readingIndex = readingIndex)
    }
}

/** 화면에 보이는 문단 항목(키가 Int = ord)의 첫·끝 ord. 문단이 안 보이면 null. */
internal fun visibleOrds(state: LazyListState): Pair<Int, Int>? {
    val items = state.layoutInfo.visibleItemsInfo
    val first = items.firstOrNull { it.key is Int && it.offset + it.size > 0 }?.key as? Int ?: return null
    val last = items.lastOrNull { it.key is Int }?.key as? Int ?: first
    return first to last
}

/** ord 문단 항목의 목록 위치. */
internal fun itemIndexOf(state: LazyListState, ord: Int): Int? =
    state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == ord }?.index

/**
 * 읽기 화면 틀(기사·책 공통): 위 막대, 분석 켜고 끄기, 보이는 문단 알리기, 읽어 주기, 스낵바, 단어 팝업.
 * 본문 목록은 [body]가 그린다. 문단 항목의 key는 반드시 ord(Int)여야 한다(보이는 문단 계산).
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun ReaderFrame(
    vm: ReaderViewModel,
    listState: LazyListState,
    onBack: () -> Unit,
    notFoundText: String,
    /** 위 막대 둘째 줄. 둘째 인자 = 지금 맨 위에 보이는 문단 ord(책: 그 자리의 장 이름). */
    titleSub: (ReaderUi, Int?) -> String = { ui, _ -> ui.sourceName },
    /** 문단 앞 항목 수(머리글). 읽어 주기에서 문단으로 스크롤할 때 쓴다. */
    leadingItems: (ReaderUi) -> Int = { 1 },
    extraActions: @Composable () -> Unit = {},
    body: @Composable (data: ReaderUi, popup: Popup?, actions: ParagraphActions, readingIndex: Int?) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val notFound by vm.notFound.collectAsStateWithLifecycle()
    val popup by vm.popup.collectAsStateWithLifecycle()
    val colors = DesignSystemTheme.colors
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // 화면이 보일 때만 분석한다(Codex는 읽기 화면이 열려 있을 때만 돈다). 백그라운드로 가면 멈추고 돌아오면 이어서.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(vm, lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> vm.content.resume()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> vm.content.pause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.content.pause()
        }
    }
    // 보고 있는 문단을 알린다: 스크롤할 때마다(기사: 그 문단부터 분석, 책: 창 넓히기), 멈췄을 때(책: 보이는 문단만 분석·위치 저장).
    LaunchedEffect(listState, vm) {
        snapshotFlow { visibleOrds(listState) }
            .distinctUntilChanged()
            .collect { v -> v?.let { vm.onVisible(it.first, it.second) } }
    }
    LaunchedEffect(listState, vm) {
        snapshotFlow { visibleOrds(listState) to (vm.ui.value?.paragraphs?.size ?: 0) }
            .distinctUntilChanged()
            .debounce(700)
            .collect { (v, _) -> v?.let { vm.onSettled(it.first, it.second) } }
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
                // 자동 추가는 밑줄로만 보이고, 처음 한 번만 무슨 일인지 알려 준다.
                is ReaderEvent.AutoAdded -> if (e.firstTime) {
                    snackbar.showSnackbar(
                        // 스낵바는 한 줄이라 짧게. 빼는 법은 밑줄 단어를 누르면 팝업에 보인다.
                        WantedSnackbarVisuals(message = "밑줄 친 어려운 단어를 단어장에 넣었어요"),
                    )
                }
            }
        }
    }

    val headerGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val topOrd by remember { derivedStateOf { visibleOrds(listState)?.first } }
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

    // 읽어 주기(TTS): 지금 읽는 문단 ord. 화면을 떠나면 멈춘다.
    val context = androidx.compose.ui.platform.LocalContext.current
    val speakingId by io.github.manig235.gloss.tts.Speaker.speaking.collectAsStateWithLifecycle()
    val readingIndex = speakingId?.takeIf { it.startsWith("p") }?.drop(1)?.toIntOrNull()
    DisposableEffect(Unit) { onDispose { io.github.manig235.gloss.tts.Speaker.stop() } }
    LaunchedEffect(readingIndex) {
        // 읽는 문단을 화면 위쪽으로.
        val i = readingIndex ?: return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.key == i && it.offset >= 0 }) {
            val u = vm.ui.value ?: return@LaunchedEffect
            val pos = u.paragraphs.indexOfFirst { it.index == i }
            if (pos >= 0) listState.animateScrollToItem(pos + leadingItems(u))
        }
    }
    fun toggleReadAloud() {
        if (readingIndex != null) { io.github.manig235.gloss.tts.Speaker.stop(); return }
        val paras = ui?.paragraphs ?: return
        val first = visibleOrds(listState)?.first ?: paras.firstOrNull()?.index ?: return
        io.github.manig235.gloss.tts.Speaker.speakAll(context, paras.dropWhile { it.index < first }.map { "p${it.index}" to it.text })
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
                    extraActions()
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
                                    text = a.head.title,
                                    style = DesignSystemTheme.typography.body1Bold,
                                    color = colors.foregroundNeutralPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = titleSub(a, topOrd),
                                    style = DesignSystemTheme.typography.caption1Regular,
                                    color = colors.foregroundNeutralTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
            )
            val data = ui
            when {
                notFound -> CenterMessage(notFoundText)
                data == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WantedCircularLoading() }
                else -> body(data, popup, actions, readingIndex)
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
            ReaderParagraphItem(p, popup, actions, onRetry, readingIndex, style, decor)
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

/** 문단 항목 하나(기사·책 공통). */
@Composable
internal fun ReaderParagraphItem(
    p: ParagraphUi,
    popup: Popup?,
    actions: ParagraphActions,
    onRetry: (Int) -> Unit,
    readingIndex: Int?,
    style: androidx.compose.ui.text.TextStyle,
    decor: ReaderDecor,
    top: (@Composable () -> Unit)? = null,
    decoration: ParagraphDecoration? = null,
) {
    val readingColor = DesignSystemTheme.colors.surfaceBrandSubtle
    Column(Modifier.widthIn(max = ReaderStyle.maxWidth).fillMaxWidth().padding(horizontal = ReaderStyle.sideMargin)) {
        top?.invoke()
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
            style = if (p.heading) style.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) else style,
            decor = decor,
            actions = actions,
            decoration = decoration,
        )
    }
}

@Composable
private fun ArticleHeader(data: ReaderUi, modifier: Modifier = Modifier) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    Column(modifier.padding(horizontal = ReaderStyle.sideMargin).padding(top = 12.dp)) {
        Text(data.sourceName, style = typo.label1Bold, color = colors.foregroundBrandPrimary)
        Spacer(Modifier.height(10.dp))
        Text(data.head.title, style = ReaderStyle.title(), color = colors.foregroundNeutralPrimary)
        Spacer(Modifier.height(14.dp))
        Text(data.head.meta.orEmpty(), style = typo.label1Regular, color = colors.foregroundNeutralTertiary)
        Spacer(Modifier.height(22.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.lineNeutralSecondary))
        Spacer(Modifier.height(10.dp))
        Text(
            if (data.head.autoAdd) "어려운 단어는 읽는 대로 단어장에 들어가요(밑줄). 누르면 뜻이 나오고, 길게 눌러 끌면 숙어를 고를 수 있어요."
            else "단어를 누르면 뜻이 나오고 단어장에 넣을 수 있어요. 길게 눌러 끌면 숙어를 고를 수 있어요.",
            style = typo.caption1Regular,
            color = colors.foregroundNeutralQuaternary,
        )
    }
}

/** 문단 위 고정 높이 줄: 분석 중/실패 표시. 높이가 늘 같아서 분석 결과가 와도 본문이 밀리지 않는다. */
@Composable
internal fun ParagraphStatus(state: AnalysisState, onRetry: () -> Unit) {
    val colors = DesignSystemTheme.colors
    Box(Modifier.fillMaxWidth().height(ReaderStyle.paragraphGap), contentAlignment = Alignment.CenterEnd) {
        when (state) {
            // 분석 중·실패는 사용자에게 보이지 않는다(눌러도 즉석 조회로 뜻이 나온다). 실패한 문단은 다시 열 때 자동으로 다시 분석.
            else -> Unit
        }
    }
}

@Composable
internal fun CenterMessage(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = DesignSystemTheme.typography.body1Medium, color = DesignSystemTheme.colors.foregroundNeutralTertiary)
    }
}

