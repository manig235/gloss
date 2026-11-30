package io.github.manig235.gloss.books.bible

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.presentation.modal.WantedModalContract.ModalType
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedBottomSheetDefaults
import com.wanted.android.wanted.design.presentation.modal.bottomsheet.WantedModalBottomSheet
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 성경 읽기 화면 하나의 각주 상태. 장마다 각주를 자산에서 한 번 읽어 두고(블록 번호 → 각주),
 * 문단 꾸밈([rememberBibleDecoration])이 표시를 그리고, 누르면 [show]로 시트를 연다.
 */
@Stable
class BibleNotesController internal constructor(
    val book: BibleBook,
    private val scope: CoroutineScope,
    private val navigate: (slug: String, chapter: Int, paragraph: Int?) -> Unit,
) {
    private val chapters = mutableStateMapOf<Int, Map<Int, List<BibleNote>>>()
    private val orders = HashMap<Int, Map<BibleNote, Int>>()
    private val loading = HashSet<Int>()
    internal var open by mutableStateOf<BibleNote?>(null)
    internal var enabled by mutableStateOf(true)

    /** [chapter]장(1부터) 각주(블록 번호 → 각주들). 아직 안 읽었거나 끄면 null. 다 읽으면 다시 그려진다. */
    fun notesFor(chapter: Int): Map<Int, List<BibleNote>>? = if (enabled) chapters[chapter] else null

    /** [chapter]장 각주를 자산에서 읽어 둔다(한 번만). 문단 꾸밈의 LaunchedEffect에서 부른다. */
    suspend fun ensure(chapter: Int) {
        if (!loading.add(chapter)) return
        val notes = try {
            withContext(Dispatchers.IO) { BibleNotes.load(Graph.app, book.id, chapter) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            loading.remove(chapter)  // 문단이 화면에서 빠져 취소되면 다음에 다시
            throw e
        }
        orders[chapter] = notes.withIndex().associate { (i, n) -> n to i }
        chapters[chapter] = notes.groupBy { it.block }
    }

    /** 장 안에서 이 각주의 차례(0부터) — 표시 글자 a, b, c…에 쓴다. */
    fun orderOf(chapter: Int, note: BibleNote): Int = orders[chapter]?.get(note) ?: 0

    fun show(note: BibleNote) { open = note }

    /** 각주 안 다른 구절 열기(그 권이 처음이면 책 행·장 자리를 만들고, 절이 든 문단으로). */
    internal fun openRef(ref: BibleRef) {
        open = null
        scope.launch {
            val target = withContext(Dispatchers.IO) {
                val bb = Bible.index().book(ref.book) ?: return@withContext null
                Bible.openBook(bb)
                val para = ref.verse?.let { v -> BibleNotes.paragraphForVerse(Bible.loadChapter(Graph.app, bb.id, ref.chapter), v) }
                Triple(bb.slug, ref.chapter - 1, para)
            } ?: return@launch
            navigate(target.first, target.second, target.third)
        }
    }
}

/** 성경 읽기 화면 안에서만 값이 있다(소설·기사는 null). */
val LocalBibleNotes = staticCompositionLocalOf<BibleNotesController?> { null }

/**
 * 책 읽기 화면을 감싼다. 성경이면 각주 상태를 내려 주고 각주 시트를 띄운다. 소설이면 그냥 [content].
 * [onOpen]은 각주의 다른 구절을 열 때(slug, 장 번호 0부터, 문단).
 */
@Composable
fun BibleReaderScope(slug: String, onOpen: (slug: String, chapter: Int, paragraph: Int?) -> Unit, content: @Composable () -> Unit) {
    val book = remember(slug) { if (slug.startsWith(BibleText.SLUG_PREFIX)) runCatching { Bible.index().bySlug(slug) }.getOrNull() else null }
    if (book == null) { content(); return }
    val scope = rememberCoroutineScope()
    val nav by rememberUpdatedState(onOpen)
    val controller = remember(book) { BibleNotesController(book, scope) { s, c, p -> nav(s, c, p) } }
    val settingsVersion by Graph.settings.version.collectAsState()
    controller.enabled = remember(settingsVersion) { Graph.settings.showBibleNotes }

    CompositionLocalProvider(LocalBibleNotes provides controller) { content() }
    NoteSheet(controller)
}

@Composable
private fun NoteSheet(c: BibleNotesController) {
    var last by remember { mutableStateOf<BibleNote?>(null) }
    val note = c.open
    if (note != null) last = note
    val shown = note ?: last
    val type = remember { ModalType.FixedWrapContent() }
    WantedModalBottomSheet(
        isShow = note != null,
        onDismissRequest = { c.open = null },
        type = type,
        sheetDefault = WantedBottomSheetDefaults.getDefault(contentHorizontalPadding = 24.dp),
    ) {
        if (shown != null) NoteContent(c.book, shown, onRef = c::openRef)
    }
}

@Composable
private fun NoteContent(book: BibleBook, note: BibleNote, onRef: (BibleRef) -> Unit) {
    val colors = DesignSystemTheme.colors
    val typo = DesignSystemTheme.typography
    val linkStyle = TextLinkStyles(SpanStyle(color = colors.foregroundBrandPrimary, fontWeight = FontWeight.Medium))
    val body = remember(note, colors) {
        buildAnnotatedString {
            for (s in note.segs) when (s.kind) {
                "fqa" -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.text) }
                "fv" -> withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.foregroundNeutralTertiary)) { append(s.text) }
                "ref" -> {
                    val ref = s.ref?.let { r -> BibleNotes.parseRef(r) { code -> Bible.index().book(code)?.chapters } }
                    if (ref == null) append(s.text)
                    else withLink(LinkAnnotation.Clickable("ref:${s.ref}", linkStyle) { onRef(ref) }) { append(s.text) }
                }
                else -> append(s.text)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 32.dp)) {
        Text("${book.cite} ${note.fr} 각주", style = typo.headline2Bold, color = colors.foregroundNeutralPrimary)
        Spacer(Modifier.height(12.dp))
        Text(body, style = typo.body1Medium.copy(lineHeight = 26.sp), color = colors.foregroundNeutralSecondary)
    }
}
