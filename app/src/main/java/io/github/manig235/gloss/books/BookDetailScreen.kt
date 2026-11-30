package io.github.manig235.gloss.books

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.feedback.alert.WantedAlert
import com.wanted.android.wanted.design.input.search.WantedSearchField
import com.wanted.android.wanted.design.navigations.progressindicator.WantedLinearProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedBackTopAppBar
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.home.GlossIcon
import io.github.manig235.gloss.home.GlossIcons
import io.github.manig235.gloss.home.PrimaryButton
import io.github.manig235.gloss.home.ScreenPadding
import io.github.manig235.gloss.home.SecondaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 상세 화면 데이터. */
private data class Detail(val book: Book?, val parts: List<BookPart>, val chapters: List<BookChapter>)

/** 목차 한 줄: 편(접고 펴기) 또는 장. */
private sealed interface TocRow {
    val key: String
    data class Part(val part: BookPart, val chapters: List<BookChapter>) : TocRow { override val key = "part-${part.id}" }
    data class Chapter(val chapter: BookChapter, val indent: Boolean) : TocRow { override val key = "ch-${chapter.id}" }
}

/**
 * 책 상세·목차. 받기 / 읽기(이어 읽기) / 삭제(본문·분석만, 카드는 남음).
 * 편이 있으면 편 목록(많으면 검색), 편을 누르면 장이 하나뿐이면 바로 읽기, 여럿이면 펼친다.
 */
@Composable
fun BookDetailScreen(slug: String, onBack: () -> Unit, onRead: (slug: String, chapter: Int?) -> Unit) {
    val colors = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val entry = remember(slug) { BookCatalog.byPath(slug) }
    val version by Graph.db.booksVersion.collectAsState()
    val detail by produceState<Detail?>(null, version) {
        value = withContext(Dispatchers.IO) {
            val b = Graph.books.bySlug(slug)
            Detail(b, b?.let { Graph.books.parts(it.id) }.orEmpty(), b?.let { Graph.books.chapters(it.id) }.orEmpty())
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }

    val d = detail
    val book = d?.book
    val title = book?.title ?: entry?.title ?: slug

    Column(Modifier.fillMaxSize().background(colors.backgroundNeutralPrimary)) {
        WantedBackTopAppBar(title = "", onClickBack = onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("head") {
                Column(Modifier.padding(horizontal = ScreenPadding)) {
                    Text(title, style = t.title2Bold.copy(fontFamily = FontFamily.Serif, fontSize = 26.sp, lineHeight = 34.sp), color = colors.foregroundNeutralPrimary)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LevelBadge(entry?.level ?: BookLevel.of(book?.level))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            listOfNotNull(book?.author ?: entry?.author, statusText(book)).joinToString(" · "),
                            style = t.label1Regular,
                            color = if (book?.state == BookState.FAILED) colors.foregroundNegativePrimary else colors.foregroundNeutralSecondary,
                        )
                    }
                    if (book != null && (book.state == BookState.DOWNLOADING || book.state == BookState.IMPORTING)) {
                        Spacer(Modifier.height(12.dp))
                        WantedLinearProgressIndicator(currentProgress = book.progress.coerceIn(0.02f, 1f), modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(20.dp))
                    val readable = d?.chapters?.any { it.ready } == true
                    when {
                        d == null -> Unit
                        book == null || book.state == BookState.NONE || book.state == BookState.FAILED -> {
                            if (entry != null) PrimaryButton(if (book?.state == BookState.FAILED) "다시 받기" else "받기") { BookLibrary.download(entry) }
                            Spacer(Modifier.height(6.dp))
                            Text("Standard Ebooks(CC0)에서 이 책 한 권만 받아요.", style = t.caption1Regular, color = colors.foregroundNeutralTertiary)
                        }
                        readable -> PrimaryButton(if (book.openedAt != null) "이어 읽기" else "처음부터 읽기") { onRead(slug, null) }
                        else -> PrimaryButton("받는 중…", enabled = false) {}
                    }
                    if (book != null && book.state != BookState.NONE) {
                        Spacer(Modifier.height(8.dp))
                        SecondaryButton(if (book.state == BookState.DOWNLOADING || book.state == BookState.IMPORTING) "받기 취소" else "삭제") { confirmDelete = true }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            if (d != null && d.chapters.isNotEmpty()) {
                val rows = tocRows(d, query, expanded)
                item("toc-title") {
                    Column(Modifier.padding(horizontal = ScreenPadding)) {
                        Text(if (d.parts.isNotEmpty()) "목차 · ${d.parts.size}편" else "목차 · ${d.chapters.size}장", style = t.headline2Bold, color = colors.foregroundNeutralPrimary)
                        if (d.parts.size >= 8) {
                            Spacer(Modifier.height(8.dp))
                            WantedSearchField(text = query, placeholder = "편 제목으로 찾기", onValueChange = { query = it }, modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
                items(rows, key = { it.key }) { r ->
                    when (r) {
                        is TocRow.Part -> {
                            val single = r.chapters.size == 1
                            TocLine(
                                title = r.part.title,
                                sub = when {
                                    r.chapters.all { it.read } -> "읽음"
                                    single -> null
                                    else -> "${r.chapters.size}장"
                                },
                                enabled = r.chapters.any { it.ready },
                                bold = true,
                                chevron = if (single) GlossIcons.chevronRight else null,
                            ) {
                                if (single) onRead(slug, r.chapters[0].index)
                                else expanded = if (r.part.id in expanded) expanded - r.part.id else expanded + r.part.id
                            }
                        }
                        is TocRow.Chapter -> TocLine(
                            title = r.chapter.title,
                            sub = when {
                                !r.chapter.ready -> "넣는 중"
                                r.chapter.read -> "읽음"
                                else -> null
                            },
                            enabled = r.chapter.ready,
                            indent = r.indent,
                            chevron = GlossIcons.chevronRight,
                        ) { onRead(slug, r.chapter.index) }
                    }
                }
            }
            item("bottom") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }

    if (confirmDelete && book != null) {
        WantedAlert(
            title = "'${book.title}'을(를) 지울까요?",
            message = "책 본문과 분석 결과를 지워요. 단어장에 저장한 단어는 그대로 남아요.",
            confirm = "지우기",
            isNegative = true,
            cancel = "취소",
            onClickConfirm = { confirmDelete = false; BookLibrary.delete(book.id) },
            onClickCancel = { confirmDelete = false },
            onDismissRequest = { confirmDelete = false },
        )
    }
}

private fun tocRows(d: Detail, query: String, expanded: Set<Long>): List<TocRow> {
    if (d.parts.isEmpty()) return d.chapters.map { TocRow.Chapter(it, indent = false) }
    val byPart = d.chapters.groupBy { it.partId }
    val q = query.trim()
    val out = ArrayList<TocRow>()
    // 편 없는 장(서문 등)은 맨 앞에.
    byPart[null].orEmpty().forEach { if (q.isEmpty() || it.title.contains(q, true)) out += TocRow.Chapter(it, indent = false) }
    for (p in d.parts) {
        val chs = byPart[p.id].orEmpty()
        if (chs.isEmpty()) continue
        if (q.isNotEmpty() && !p.title.contains(q, true) && chs.none { it.title.contains(q, true) }) continue
        out += TocRow.Part(p, chs)
        if (chs.size > 1 && (p.id in expanded || q.isNotEmpty())) chs.forEach { out += TocRow.Chapter(it, indent = true) }
    }
    return out
}

@Composable
private fun TocLine(
    title: String,
    sub: String?,
    enabled: Boolean,
    bold: Boolean = false,
    indent: Boolean = false,
    chevron: Int? = null,
    onClick: () -> Unit,
) {
    val colors = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = if (indent) ScreenPadding + 16.dp else ScreenPadding, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = (if (bold) t.body1Bold else t.body1Regular).copy(fontFamily = FontFamily.Serif),
            color = if (enabled) colors.foregroundNeutralPrimary else colors.foregroundNeutralQuaternary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        sub?.let { Text(it, style = t.caption1Regular, color = colors.foregroundNeutralTertiary, modifier = Modifier.padding(start = 8.dp)) }
        chevron?.let { GlossIcon(it, colors.foregroundNeutralTertiary, size = 20.dp) }
    }
}
