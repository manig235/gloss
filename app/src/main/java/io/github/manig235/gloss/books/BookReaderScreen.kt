package io.github.manig235.gloss.books

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wanted.android.designsystem.R
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.contents.listcell.WantedListCell
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.presentation.modal.WantedModalContract.ModalType
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedBottomSheetDefaults
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedModalBottomSheet
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.reader.ParagraphActions
import io.github.manig235.gloss.reader.Popup
import io.github.manig235.gloss.reader.ReaderFrame
import io.github.manig235.gloss.reader.ReaderParagraphItem
import io.github.manig235.gloss.reader.ReaderStyle
import io.github.manig235.gloss.reader.ReaderUi
import io.github.manig235.gloss.reader.ReaderViewModel

/**
 * 책 읽기 화면. 기사 읽기 화면(reader/)을 그대로 쓰고, 본문 목록·모드 메뉴만 책용이다.
 * chapter/paragraph를 주면 그 자리에서 연다(단어 카드에서 열 때), 없으면 읽던 위치.
 */
@Composable
fun BookReaderScreen(slug: String, chapter: Int?, paragraph: Int?, onBack: () -> Unit, onToc: (String) -> Unit) {
    val vm: ReaderViewModel = viewModel(key = "book-$slug-$chapter-$paragraph") { ReaderViewModel(BookReaderContent(slug, chapter, paragraph)) }
    val book = vm.content as BookReaderContent
    val listState = rememberLazyListState()
    var menu by remember { mutableStateOf(false) }

    // 모드 전환·장 이동·처음 열기: 요청한 문단이 목록에 들어오면 그 자리로.
    val scrollReq by book.scroll.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(scrollReq, ui) {
        val req = scrollReq ?: return@LaunchedEffect
        val paras = ui?.paragraphs ?: return@LaunchedEffect
        val pos = paras.indexOfFirst { it.index == req.ord }
        if (pos < 0) return@LaunchedEffect
        // 머리글이 있으면(창이 맨 앞) 항목 번호가 하나 밀린다. 장 첫 문단이면 장 제목이 보이게 머리글까지.
        val header = if ((ui?.extra as? BookUi)?.atStart == true) 1 else 0
        listState.scrollToItem(if (pos == 0) 0 else pos + header)
        book.consumeScroll(req.seq)
    }

    ReaderFrame(
        vm = vm,
        listState = listState,
        onBack = onBack,
        notFoundText = "책을 찾을 수 없어요.",
        titleSub = { u, ord -> (u.extra as? BookUi)?.let { b -> ord?.let(b::labelAt) ?: b.chapterLabel } ?: u.sourceName },
        leadingItems = { if ((it.extra as? BookUi)?.atStart == false) 0 else 1 },
        extraActions = {
            WantedTopAppBarIconButton(painter = painterResource(R.drawable.icon_normal_list), onClick = { menu = true })
        },
    ) { data, popup, actions, readingIndex ->
        BookBody(data, popup, listState, actions, onRetry = vm::retryParagraph, readingIndex = readingIndex, onChapter = book::goChapter)
    }

    val bookUi = ui?.extra as? BookUi
    ModeSheet(
        show = menu,
        mode = bookUi?.mode ?: ReadMode.CHAPTER,
        onDismiss = { menu = false },
        onMode = { menu = false; book.setMode(it) },
        onToc = { menu = false; onToc(slug) },
    )
}

@Composable
private fun BookBody(
    data: ReaderUi,
    popup: Popup?,
    listState: LazyListState,
    actions: ParagraphActions,
    onRetry: (Int) -> Unit,
    readingIndex: Int?,
    onChapter: (Int) -> Unit,
) {
    val b = data.extra as? BookUi ?: return
    val style = ReaderStyle.body()
    val decor = ReaderStyle.decor()
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    val decorate = remember(b.book.source) { BookSources.of(b.book.source).decorate }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (b.atStart) item(key = "header", contentType = "header") {
            Column(Modifier.widthIn(max = ReaderStyle.maxWidth).fillMaxWidth().padding(horizontal = ReaderStyle.sideMargin).padding(top = 8.dp)) {
                Text(b.book.title, style = typo.label1Bold, color = colors.foregroundBrandPrimary)
                b.book.author?.let { Text(it, style = typo.caption1Regular, color = colors.foregroundNeutralTertiary) }
                b.attribution?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = typo.caption2Regular, color = colors.foregroundNeutralQuaternary)
                }
            }
        }
        items(data.paragraphs, key = { it.index }, contentType = { "p" }) { p ->
            val head = b.heads[p.index]
            ReaderParagraphItem(p, popup, actions, onRetry, readingIndex, style, decor, top = head?.let { h -> { ChapterHeadView(h) } },
                decoration = decorate?.invoke(p))
        }
        if (data.paragraphs.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().padding(vertical = 64.dp), contentAlignment = Alignment.Center) {
                    if (b.waiting) WaitingRow("이 장은 아직 넣는 중이에요") else WantedCircularProgressIndicator(Modifier.size(28.dp))
                }
            }
        }
        item(key = "footer", contentType = "footer") {
            Column(Modifier.widthIn(max = ReaderStyle.maxWidth).fillMaxWidth().padding(horizontal = ReaderStyle.sideMargin)) {
                when {
                    b.moreBelow -> Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        WantedCircularProgressIndicator(Modifier.size(24.dp))
                    }
                    b.waiting && data.paragraphs.isNotEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 32.dp)) { WaitingRow("다음 장을 넣는 중이에요") }
                    b.mode == ReadMode.CHAPTER -> {
                        Spacer(Modifier.height(36.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.lineNeutralSecondary))
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            b.prev?.let { prev ->
                                WantedButton(
                                    text = "이전 장", type = ButtonType.ASSISTIVE, variant = ButtonVariant.OUTLINED, size = ButtonSize.MEDIUM,
                                    onClick = { onChapter(prev.index) }, modifier = Modifier.weight(1f),
                                )
                            }
                            b.next?.let { next ->
                                WantedButton(
                                    text = "다음 장", type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, size = ButtonSize.MEDIUM,
                                    enabled = next.ready || b.book.source != StandardEbooksSource.SOURCE,
                                    onClick = { onChapter(next.index) }, modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (b.next == null) {
                            Spacer(Modifier.height(16.dp))
                            Text("끝까지 읽었어요", style = typo.label1Medium, color = colors.foregroundNeutralQuaternary)
                        }
                    }
                    else -> {
                        Spacer(Modifier.height(36.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.lineNeutralSecondary))
                        Spacer(Modifier.height(16.dp))
                        Text("끝까지 읽었어요", style = typo.label1Medium, color = colors.foregroundNeutralQuaternary)
                    }
                }
                Spacer(Modifier.height(40.dp))
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

/** 장 첫 문단 위: 편 이름(편의 첫 장일 때)과 장 제목. */
@Composable
private fun ChapterHeadView(h: ChapterHead) {
    val colors = DesignSystemTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 2.dp)) {
        h.partTitle?.let {
            Text(it, style = ReaderStyle.title(), color = colors.foregroundNeutralPrimary)
            Spacer(Modifier.height(if (h.chapterTitle != null) 14.dp else 4.dp))
        }
        h.chapterTitle?.let {
            Text(
                it,
                style = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 29.sp),
                color = colors.foregroundNeutralPrimary,
            )
        }
    }
}

@Composable
private fun WaitingRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
        WantedCircularProgressIndicator(Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(text, style = DesignSystemTheme.typography.label1Medium, color = DesignSystemTheme.colors.foregroundNeutralTertiary)
    }
}

/** 읽기 모드 메뉴: 장 단위 / 한번에 읽기 / 목차. */
@Composable
private fun ModeSheet(show: Boolean, mode: ReadMode, onDismiss: () -> Unit, onMode: (ReadMode) -> Unit, onToc: () -> Unit) {
    val type = remember { ModalType.FixedWrapContent() }
    val colors = DesignSystemTheme.colors
    WantedModalBottomSheet(
        isShow = show,
        onDismissRequest = onDismiss,
        type = type,
        sheetDefault = WantedBottomSheetDefaults.getDefault(contentHorizontalPadding = 24.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            ModeRow("장 단위로 읽기", "한 장씩 읽고 끝에서 다음 장으로", mode == ReadMode.CHAPTER) { onMode(ReadMode.CHAPTER) }
            ModeRow("한번에 읽기", "장을 이어 붙여 끝까지 스크롤", mode == ReadMode.CONTINUOUS) { onMode(ReadMode.CONTINUOUS) }
            Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(1.dp).background(colors.lineNeutralSecondary))
            WantedListCell(text = "목차", chevrons = true, verticalAlignCenter = true, onClick = onToc)
        }
    }
}

@Composable
private fun ModeRow(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
    WantedListCell(
        text = title,
        description = desc,
        verticalAlignCenter = true,
        trailingContent = {
            if (selected) androidx.compose.material3.Icon(
                painterResource(R.drawable.icon_normal_check), contentDescription = "선택됨",
                tint = DesignSystemTheme.colors.foregroundBrandPrimary, modifier = Modifier.size(22.dp),
            )
        },
        onClick = onClick,
    )
}
