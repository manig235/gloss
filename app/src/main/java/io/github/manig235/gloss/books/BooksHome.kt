package io.github.manig235.gloss.books

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeColor
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeSize
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeType
import com.wanted.android.wanted.design.contents.contentbadge.WantedContentBadge
import com.wanted.android.wanted.design.navigations.progressindicator.WantedLinearProgressIndicator
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.home.GlossCard
import io.github.manig235.gloss.home.GlossIcon
import io.github.manig235.gloss.home.GlossIcons
import io.github.manig235.gloss.home.ScreenPadding
import io.github.manig235.gloss.home.SectionGap
import io.github.manig235.gloss.home.SectionTitle
import io.github.manig235.gloss.home.SmallButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 서재 한 줄: 카탈로그 책 + (받았으면) DB 책. */
data class ShelfItem(val entry: CatalogBook, val book: Book?)

/** 이어 읽기 카드에 보일 것. */
data class ContinueItem(val book: Book, val chapterTitle: String?)

data class BooksHomeState(val continueReading: ContinueItem?, val mine: List<ShelfItem>, val available: List<ShelfItem>)

/** 책 탭 데이터(책 DB가 바뀌거나 화면에 돌아오면 다시 읽는다). */
@Composable
fun rememberBooksHome(resumeTick: Int): State<BooksHomeState?> {
    val version by Graph.db.booksVersion.collectAsState()
    return produceState<BooksHomeState?>(null, version, resumeTick) {
        value = withContext(Dispatchers.IO) { runCatching { loadBooksHome() }.getOrNull() }
    }
}

private fun loadBooksHome(): BooksHomeState {
    val store = Graph.books
    val bySlug = store.all().associateBy { it.slug }
    val shelf = BookCatalog.launch.map { ShelfItem(it, bySlug[it.path]) }
    // 이어 읽기: 마지막에 연 책(소설·성경).
    val recent = store.recentlyOpened(5).firstOrNull { it.state != BookState.FAILED }
    val cont = recent?.let { b ->
        // 성경: "Genesis 창세기" + "3장"(시편은 "23편").
        val bb = io.github.manig235.gloss.books.bible.Bible.index().bySlug(b.slug)
        if (bb != null) return@let ContinueItem(b, "${b.posChapter + 1}${bb.chapterWord}")
        val ch = store.chapters(b.id).firstOrNull { it.index == b.posChapter }
        val part = ch?.partId?.let { pid -> store.parts(b.id).firstOrNull { it.id == pid } }
        ContinueItem(b, listOfNotNull(part?.title, ch?.title?.takeIf { part == null || it != part.title }).joinToString(" · ").ifBlank { null })
    }
    return BooksHomeState(
        continueReading = cont,
        mine = shelf.filter { it.book != null && it.book.state != BookState.NONE },
        available = shelf.filter { it.book == null || it.book.state == BookState.NONE },
    )
}

/** 홈 책 탭: 이어 읽기 → 소설 서재(내 책 · 받을 수 있는 책) → 성경. */
fun LazyListScope.booksTab(
    state: BooksHomeState?,
    onDetail: (String) -> Unit,
    onRead: (String) -> Unit,
    onBible: () -> Unit,
) {
    if (state == null) return
    state.continueReading?.let { c ->
        item("books-continue") {
            ContinueCard(c, Modifier.padding(horizontal = ScreenPadding)) { onRead(c.book.slug) }
            Spacer(Modifier.height(SectionGap))
        }
    }
    item("books-shelf-title") {
        SectionTitle("소설 서재", Modifier.padding(horizontal = ScreenPadding))
        Text(
            "Standard Ebooks의 무료 고전. 누르면 한 권을 받아 폰에 넣어요.",
            style = DesignSystemTheme.typography.caption1Regular,
            color = DesignSystemTheme.colors.foregroundNeutralSecondary,
            modifier = Modifier.padding(horizontal = ScreenPadding),
        )
        Spacer(Modifier.height(8.dp))
    }
    if (state.mine.isNotEmpty()) {
        item("books-mine-title") { SubTitle("내 책") }
        items(state.mine, key = { "mine-${it.entry.path}" }) { s ->
            // 받다가 실패·중단된 책은 카드에서 바로 다시 받기(한 번 누르기).
            val retry = if (s.book?.state == BookState.FAILED) ({ BookLibrary.download(s.entry) }) else null
            ShelfRow(s, onClick = { onDetail(s.entry.path) }, onDownload = retry, downloadLabel = "다시 받기")
        }
        item("books-avail-title") { Spacer(Modifier.height(12.dp)); SubTitle("받을 수 있는 책") }
    }
    items(state.available, key = { "avail-${it.entry.path}" }) { s ->
        ShelfRow(s, onClick = { onDetail(s.entry.path) }, onDownload = { BookLibrary.download(s.entry) })
    }
    item("books-bible") {
        Spacer(Modifier.height(SectionGap))
        SectionTitle("성경", Modifier.padding(horizontal = ScreenPadding))
        Spacer(Modifier.height(8.dp))
        BibleEntry(Modifier.padding(horizontal = ScreenPadding), onBible)
    }
}

@Composable
private fun SubTitle(text: String) {
    Text(
        text,
        style = DesignSystemTheme.typography.label1Bold,
        color = DesignSystemTheme.colors.foregroundNeutralTertiary,
        modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp),
    )
}

@Composable
private fun ContinueCard(c: ContinueItem, modifier: Modifier, onClick: () -> Unit) {
    val colors = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceBrandSubtle)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("이어 읽기", style = t.label1Bold, color = colors.foregroundBrandPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                c.book.title,
                style = t.headline1Bold.copy(fontFamily = FontFamily.Serif),
                color = colors.foregroundNeutralPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            c.chapterTitle?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, style = t.caption1Regular, color = colors.foregroundNeutralSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        GlossIcon(GlossIcons.chevronRight, colors.foregroundBrandPrimary, size = 24.dp)
    }
}

/** 난이도 배지. */
@Composable
internal fun LevelBadge(level: BookLevel?) {
    level ?: return
    when (level) {
        BookLevel.EASY -> WantedContentBadge(text = level.label, size = ContentBadgeSize.Small, type = ContentBadgeType.Solid, color = ContentBadgeColor.Accent)
        BookLevel.MEDIUM -> WantedContentBadge(text = level.label, size = ContentBadgeSize.Small, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Accent)
        BookLevel.HARD -> WantedContentBadge(text = level.label, size = ContentBadgeSize.Small, type = ContentBadgeType.Solid, color = ContentBadgeColor.Neutral)
    }
}

/** 받기 상태 한 줄(받는 중 / 넣는 중 / 실패 / 단어 수). */
internal fun statusText(b: Book?): String? = when (b?.state) {
    null, BookState.NONE -> null
    BookState.DOWNLOADING -> "받는 중 ${(b.progress * 100).toInt()}%"
    BookState.IMPORTING -> "넣는 중 ${(b.progress * 100).toInt()}% · 들어간 장부터 읽을 수 있어요"
    BookState.READY -> if (b.wordCount > 0) "%,d단어".format(b.wordCount) else "받음"
    BookState.FAILED -> "받지 못했어요" + (b.error?.let { " ($it)" } ?: "")
}

@Composable
private fun ShelfRow(s: ShelfItem, onClick: () -> Unit, onDownload: (() -> Unit)? = null, downloadLabel: String = "받기") {
    val colors = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val b = s.book
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ScreenPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                s.entry.title,
                style = t.body1Bold.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp),
                color = colors.foregroundNeutralPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LevelBadge(s.entry.level)
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(s.entry.author, statusText(b)).joinToString(" · "),
                    style = t.caption1Regular,
                    color = if (b?.state == BookState.FAILED) colors.foregroundNegativePrimary else colors.foregroundNeutralSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (b != null && (b.state == BookState.DOWNLOADING || b.state == BookState.IMPORTING)) {
                Spacer(Modifier.height(8.dp))
                WantedLinearProgressIndicator(currentProgress = b.progress.coerceIn(0.02f, 1f), modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.width(12.dp))
        if (onDownload != null) SmallButton(downloadLabel, onClick = onDownload)
        else GlossIcon(GlossIcons.chevronRight, colors.foregroundNeutralTertiary, size = 20.dp)
    }
}

/** 성경 입구(books/bible/ 성경 첫 화면으로). */
@Composable
private fun BibleEntry(modifier: Modifier, onClick: () -> Unit) {
    val colors = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    GlossCard(modifier, onClick = onClick, padding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlossIcon(GlossIcons.book, colors.foregroundBrandPrimary, size = 24.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Berean Standard Bible", style = t.body1Bold, color = colors.foregroundNeutralPrimary)
                Text("구약·신약 66권 · 장마다 열어 읽기", style = t.caption1Regular, color = colors.foregroundNeutralSecondary)
            }
            GlossIcon(GlossIcons.chevronRight, colors.foregroundNeutralTertiary, size = 20.dp)
        }
    }
}
