package io.github.manig235.gloss.books.bible

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.input.segmentedcontrol.WantedSegmentedControl
import com.wanted.android.wanted.design.input.segmentedcontrol.WantedSegmentedDefaults
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedBackTopAppBar
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.books.Book
import io.github.manig235.gloss.books.BookChapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Gutter = 20.dp

// ── 성경 첫 화면: 구약/신약 → 권 격자 ──────────────────────────

private data class BibleHomeState(val index: BibleIndex, val opened: Map<String, Book>, val last: Book?)

/** 성경 첫 화면(Routes.BIBLE). 권을 누르면 장 격자로. */
@Composable
fun BibleHomeScreen(onBack: () -> Unit, onOpenBook: (String) -> Unit, onContinue: (String) -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val version by Graph.db.booksVersion.collectAsState()
    val state by produceState<BibleHomeState?>(null, version) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val idx = Bible.index()
                val mine = Graph.books.all().filter { it.source == BibleText.SOURCE }
                BibleHomeState(idx, mine.associateBy { it.slug }, mine.filter { it.openedAt != null }.maxByOrNull { it.openedAt!! })
            }.getOrNull()
        }
    }
    // 처음 탭: 마지막에 읽은 권의 쪽(없으면 구약).
    var tab by rememberSaveable { mutableIntStateOf(-1) }
    val s = state
    if (tab < 0 && s != null) tab = if (s.last?.let { s.index.bySlug(it.slug)?.oldTestament } == false) 1 else 0

    Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary)) {
        WantedBackTopAppBar(title = "성경", onClickBack = onBack)
        if (s == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WantedCircularProgressIndicator(Modifier.size(28.dp)) }
            return@Column
        }
        val books = s.index.books.filter { it.oldTestament == (tab != 1) }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
                Column {
                    Text("Berean Standard Bible", style = t.headline2Bold.copy(fontFamily = FontFamily.Serif), color = c.foregroundNeutralPrimary)
                    Text("단어를 누르며 읽는 영어 성경. 장마다 열어 읽어요.", style = t.caption1Regular, color = c.foregroundNeutralSecondary)
                    s.last?.let { last ->
                        val bb = s.index.bySlug(last.slug)
                        if (bb != null) {
                            Spacer(Modifier.height(14.dp))
                            WantedButton(
                                text = "이어 읽기 · ${bb.en} ${bb.ko} ${last.posChapter + 1}${bb.chapterWord}",
                                type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, size = ButtonSize.MEDIUM,
                                onClick = { onContinue(last.slug) }, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    WantedSegmentedControl(
                        listOf("구약 39권", "신약 27권"),
                        tab.coerceAtLeast(0),
                        Modifier.fillMaxWidth(),
                        WantedSegmentedDefaults.SegmentedSize.Medium,
                        { tab = it },
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
            items(books, key = { it.id }) { b -> BookCell(b, s.opened[b.slug]) { onOpenBook(b.id) } }
            item(span = { GridItemSpan(maxLineSpan) }, key = "attr") {
                Text(
                    s.index.attribution,
                    style = t.caption2Regular, color = c.foregroundNeutralQuaternary,
                    modifier = Modifier.padding(top = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun BookCell(b: BibleBook, opened: Book?, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val started = opened?.openedAt != null
    Column(
        Modifier
            .fillMaxWidth()
            .height(78.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (started) c.surfaceBrandSubtle else c.surfaceNeutralSecondary)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        // 영어 이름: 가장 긴 낱말이 한 줄에 들어가는 크기로(Deuteronomy·Thessalonians가 낱말 중간에서 끊기지 않게).
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val measurer = rememberTextMeasurer()
            val base = t.label1Bold.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 18.sp)
            val width = constraints.maxWidth
            // "1 Corinthians"의 숫자는 이름과 붙여 둔다(줄바꿈 안 되는 공백).
            val name = remember(b.en) { b.en.replace(Regex("^(\\d) "), "$1\u00A0") }
            val style = remember(name, width, base) {
                val longest = name.split(' ').maxBy { it.length }
                generateSequence(15f) { it - 0.5f }.takeWhile { it >= 11f }
                    .map { base.copy(fontSize = it.sp, lineHeight = (it + 3).sp) }
                    .firstOrNull { measurer.measure(longest, it, maxLines = 1).size.width <= width }
                    ?: base.copy(fontSize = 11.sp, lineHeight = 14.sp)
            }
            Text(name, style = style, color = c.foregroundNeutralPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.ko, style = t.caption1Regular, color = c.foregroundNeutralSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (started) {
                Spacer(Modifier.width(4.dp))
                Text("${opened!!.posChapter + 1}${b.chapterWord}", style = t.caption1Bold, color = c.foregroundBrandPrimary, maxLines = 1)
            }
        }
    }
}

// ── 권 화면: 장 번호 격자 ─────────────────────────────────

private data class BibleBookState(val book: Book, val chapters: List<BookChapter>)

/** 권 하나의 장 격자(Routes.BIBLE_BOOK). 처음 열면 책 행과 장 자리를 만든다. */
@Composable
fun BibleBookScreen(code: String, onBack: () -> Unit, onRead: (slug: String, chapter: Int?) -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val bb = Bible.index().book(code)
    val version by Graph.db.booksVersion.collectAsState()
    val state by produceState<BibleBookState?>(null, version) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val id = Bible.openBook(bb ?: return@runCatching null)
                BibleBookState(Graph.books.get(id)!!, Graph.books.chapters(id))
            }.getOrNull()
        }
    }
    Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary)) {
        WantedBackTopAppBar(title = bb?.ko ?: "성경", onClickBack = onBack)
        val s = state
        if (bb == null || s == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (bb == null) Text("권을 찾을 수 없어요.", style = t.body1Medium, color = c.foregroundNeutralTertiary)
                else WantedCircularProgressIndicator(Modifier.size(28.dp))
            }
            return@Column
        }
        val started = s.book.openedAt != null
        LazyVerticalGrid(
            columns = GridCells.Adaptive(52.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
                Column {
                    Text(bb.en, style = t.title3Bold.copy(fontFamily = FontFamily.Serif), color = c.foregroundNeutralPrimary)
                    Text("${bb.ko} · ${bb.chapters}${bb.chapterWord}", style = t.label1Regular, color = c.foregroundNeutralSecondary)
                    Spacer(Modifier.height(16.dp))
                    WantedButton(
                        text = if (started) "이어 읽기 · ${s.book.posChapter + 1}${bb.chapterWord}" else "1${bb.chapterWord}부터 읽기",
                        type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, size = ButtonSize.MEDIUM,
                        onClick = { onRead(bb.slug, if (started) null else 0) }, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "읽기 화면 메뉴에서 '한번에 읽기'를 고르면 한 권을 이어서 읽을 수 있어요.",
                        style = t.caption1Regular, color = c.foregroundNeutralTertiary,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
            items(s.chapters, key = { it.id }) { ch ->
                ChapterCell(ch.index + 1, current = started && ch.index == s.book.posChapter, read = ch.read) { onRead(bb.slug, ch.index) }
            }
        }
    }
}

/** 장 칸. read = 끝까지 읽은 장(본문이 만들어졌다는 ready와 다르다 — 한번에 읽기로 미리 채워진 장은 읽음이 아니다). */
@Composable
private fun ChapterCell(n: Int, current: Boolean, read: Boolean, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(
                when {
                    current -> c.surfaceBrandPrimary
                    read -> c.surfaceBrandSubtle
                    else -> c.surfaceNeutralSecondary
                },
            )
            .then(if (read && !current) Modifier.border(1.dp, c.lineBrandPrimary.copy(alpha = 0.25f), shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$n",
            style = t.body1Bold,
            color = when {
                current -> c.staticWhite // 파란 칸 위 흰 글자(foregroundBrandInverse는 파란색이라 안 보였다)
                read -> c.foregroundBrandPrimary
                else -> c.foregroundNeutralPrimary
            },
            textAlign = TextAlign.Center,
        )
    }
}
