package io.github.manig235.gloss.books.bible

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.reader.ParagraphDecoration
import io.github.manig235.gloss.reader.ParagraphUi
import io.github.manig235.gloss.reader.ReaderStyle

/*
 * 성경 문단 꾸밈. 문단 글자에는 절 번호를 끼워 넣지 않는다(누른 위치·해설 범위가 글자 위치를 그대로 쓰므로).
 * 대신 자리만 낸다:
 *  - 절이 줄 중간에서 시작하면 앞 공백 한 글자에 자간을 더해 틈을 만들고,
 *  - 절이 문단/시 줄 맨 앞에서 시작하면 그 줄 첫 줄 들여쓰기를 더한다.
 * 그 틈에 작은 위첨자 숫자를 drawBehind로 그린다([ParagraphDecoration.draw]).
 * 각주 표시도 같은 방식: 각주 위치(o) 앞 글자에 자간을 더하고 그 틈에 작은 글자(a, b, c…)를 그린다.
 * 각주 표시를 누르면 [ParagraphDecoration.tap]이 받아 시트를 연다(단어 찾기로 넘어가지 않는다).
 */

private val VerseSize = 11.sp
private val NoteSize = 10.sp
/**
 * 각주 표시 틈(sp). 안드로이드는 자간을 글자 양옆에 반씩 준다. 그래서 틈은 표시가 붙는 글자(o-1)가 아니라 **다음 글자(o)**에 건다 —
 * o-1에 걸면 그 글자 앞에도 반이 생겨 "light, ”"처럼 벌어진다. 다음 글자가 공백이면 공백 자체 너비도 표시 자리로 쓰므로 조금만,
 * 글자(—, ” 등)면 왼쪽 반에 표시가 다 들어가게 넉넉히. 문단 끝·시 줄 끝은 오른쪽이 비어 있으니 틈 없이 그린다.
 */
private const val NOTE_GAP_SPACE = 6f
private const val NOTE_GAP_GLYPH = 14f
/** 문장 끝 점과 겹칠 때 각주 표시를 점 뒤로 미는 만큼(sp, 틈은 양옆 반씩이라 두 배로 더한다). */
private const val DOT_SHIFT = 7f
/** 시 줄 들여쓰기(in=2), 줄이 넘칠 때 이어지는 줄 들여쓰기. */
private val PoetryStep = 22.sp
private val PoetryHang = 40.sp

/** 절 번호가 들어갈 틈(sp): 자릿수에 비례. 줄 맨 앞(들여쓰기)용. */
private fun gapFor(verse: Int): TextUnit = (verse.toString().length * 6.4f + 5f).sp
/** 줄 중간: 공백 한 칸 너비가 이미 있으니 그만큼 덜 더한다. */
private fun midGapFor(verse: Int): TextUnit = (verse.toString().length * 6.4f + 1.5f).sp

private operator fun TextUnit.plus(o: TextUnit): TextUnit = (value + o.value).sp

@Composable
fun rememberBibleDecoration(p: ParagraphUi): ParagraphDecoration? {
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val density = LocalDensity.current
    val colors = DesignSystemTheme.colors
    val numColor = colors.foregroundNeutralTertiary
    val subColor = colors.foregroundNeutralSecondary
    val noteColor = colors.foregroundBrandPrimary
    val bodySize = ReaderStyle.body().fontSize
    val block = remember(p.extra) { BibleBlock.parse(p.extra) } ?: return null
    // 각주: 장 번호는 ord에서(장 첫 ord = 장 번호 × ORD_STRIDE), 블록 번호는 extra "b".
    val notesCtl = LocalBibleNotes.current
    val chapter = p.index / BibleText.ORD_STRIDE
    if (notesCtl != null) LaunchedEffect(notesCtl, chapter) { notesCtl.ensure(chapter) }
    val notes = notesCtl?.notesFor(chapter)?.get(block.block).orEmpty()
    // 문장 끝 표시(점)와 같은 자리의 각주는 점 뒤로 비켜 그린다. 겹치는 각주가 있을 때만 키가 바뀐다.
    val afterDot = remember(notes, p.markers) {
        if (notes.isEmpty()) emptySet() else p.markers.mapTo(HashSet()) { it.end }.let { ends -> notes.filter { it.offset in ends }.toSet() }
    }
    return remember(p.text, block, numColor, density, notes, afterDot) {
        val marks = notes.filter { it.offset in 1..p.text.length }.map { n ->
            val i = notesCtl!!.orderOf(chapter, n)
            NoteMark(n, ('a' + i % 26).toString(), n in afterDot)
        }
        build(p.text, block, measurer, density, numColor, subColor, bodySize, marks, noteColor) { notesCtl?.show(it) }
    }
}

/** 문단 안 각주 표시 하나. [label]은 장 안 차례 글자. */
private class NoteMark(val note: BibleNote, val label: String, val afterDot: Boolean)

private fun build(
    text: String, block: BibleBlock, measurer: TextMeasurer, density: Density,
    numColor: Color, subColor: Color, bodySize: TextUnit,
    notes: List<NoteMark> = emptyList(), noteColor: Color = numColor, onNote: (BibleNote) -> Unit = {},
): ParagraphDecoration {
    // 시·목록은 줄마다 문단 스타일을 준다. 줄바꿈 글자를 남겨 두면 문단 경계 + 줄바꿈으로 빈 줄이 하나 더 생기므로
    // 같은 자리를 공백으로 바꾼다(글자 위치는 그대로).
    val poetry = block.kind == "q" || block.kind == "li"
    val b = AnnotatedString.Builder(if (poetry) text.replace('\n', ' ') else text)
    val len = text.length
    val atStart = block.verses.filter { it.offset == 0 || (it.offset < len && text[it.offset - 1] == '\n') }.associateBy { it.offset }

    when (block.kind) {
        BibleBlock.HEADING -> when (block.level) {
            // \ms(BOOK I)·\qa(ALEPH): 가운데, 작게 띄어.
            0, 3 -> {
                b.addStyle(ParagraphStyle(textAlign = TextAlign.Center), 0, len)
                b.addStyle(SpanStyle(fontSize = 14.sp, letterSpacing = 1.5.sp, color = subColor), 0, len)
            }
            2 -> b.addStyle(SpanStyle(fontSize = 16.sp, fontStyle = FontStyle.Italic), 0, len)
            else -> Unit
        }
        "q", "li" -> {
            // 줄마다 문단 스타일(들여쓰기). 범위는 (공백으로 바꾼) 줄바꿈 자리까지 넣는다.
            var start = 0
            var i = 0
            while (start <= len) {
                val nl = text.indexOf('\n', start).let { if (it < 0) len else it }
                val lvl = block.indents.getOrNull(i) ?: 1
                val base = if (lvl == 2) PoetryStep else 0.sp
                val verseGap = atStart[start]?.let { gapFor(it.verse) } ?: 0.sp
                val style = if (lvl == 3) ParagraphStyle(textAlign = TextAlign.End)
                else ParagraphStyle(textIndent = TextIndent(firstLine = base + verseGap, restLine = PoetryHang))
                val end = if (nl < len) nl + 1 else len
                if (end > start) b.addStyle(style, start, end)
                if (nl >= len) break
                start = nl + 1
                i++
            }
        }
        else -> {
            val first = atStart[0]?.let { gapFor(it.verse) }
            val align = if (block.kind == "pc") TextAlign.Center else null
            if (first != null || align != null) {
                b.addStyle(ParagraphStyle(textAlign = align ?: TextAlign.Unspecified, textIndent = first?.let { TextIndent(firstLine = it) }), 0, len)
            }
            if (block.kind == "d") b.addStyle(SpanStyle(fontStyle = FontStyle.Italic, color = subColor), 0, len)
        }
    }
    // 자간으로 낼 틈(글자 위치 → sp). 같은 글자에 절 틈과 각주 틈이 겹치면 더한다(스타일을 두 번 걸면 뒤엣것만 남음).
    val gaps = HashMap<Int, Float>()
    // 줄 중간에서 시작하는 절: 앞 공백에 자간을 더해 틈.
    for (m in block.verses) {
        if (m.offset <= 0 || m.offset >= len || text[m.offset - 1] == '\n') continue
        gaps[m.offset - 1] = (gaps[m.offset - 1] ?: 0f) + midGapFor(m.verse).value
    }
    // 각주: 표시가 붙는 글자(o-1) 뒤 = 다음 글자(o)에 틈.
    val shownNotes = notes.filter { text[it.note.offset - 1] != '\n' }
    for (n in shownNotes) {
        val o = n.note.offset
        if (o >= len || text[o] == '\n') continue
        gaps[o] = (gaps[o] ?: 0f) + (if (text[o] == ' ') NOTE_GAP_SPACE else NOTE_GAP_GLYPH) + (if (n.afterDot) DOT_SHIFT * 2 else 0f)
    }
    for ((i, g) in gaps) b.addStyle(SpanStyle(letterSpacing = g.sp), i, i + 1)

    val numStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = VerseSize, color = numColor)
    val nums = block.verses.filter { it.offset < len }.map { it to measurer.measure(it.verse.toString(), numStyle, density = density) }
    val bodyPx = with(density) { bodySize.toPx() }
    val pad = with(density) { 2.5.sp.toPx() }
    val noteStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = NoteSize, color = noteColor)
    val labels = shownNotes.map { it to measurer.measure(it.label, noteStyle, density = density) }
    val notePad = with(density) { 1.sp.toPx() }
    // 문장 끝 점(ReaderParagraph.markerCenter: 글자 오른쪽 3.5dp, 반지름 3dp) 오른쪽 끝.
    val dotRight = with(density) { 6.5.dp.toPx() }
    val slop = with(density) { 14.sp.toPx() }
    // 각주 표시 자리(왼쪽 위): 표시가 붙는 글자 상자 바로 오른쪽.
    fun noteBoxes(l: TextLayoutResult) = labels.mapNotNull { (n, lab) ->
        val i = n.note.offset - 1
        if (i >= l.layoutInput.text.length) return@mapNotNull null
        val line = l.getLineForOffset(i)
        val box = l.getBoundingBox(i)
        val x = box.right + notePad + if (n.afterDot) dotRight else 0f
        val y = l.getLineBaseline(line) - bodyPx * 0.36f - lab.firstBaseline
        Triple(n, lab, Offset(x, y))
    }
    val tap: (TextLayoutResult, Offset) -> Boolean = tap@{ l, pos ->
        if (labels.isEmpty()) return@tap false
        // 손가락은 크니 표시 둘레를 넉넉히. 겹치면 가장 가까운 것.
        val hit = noteBoxes(l).minByOrNull { (_, lab, at) ->
            val cx = at.x + lab.size.width / 2f
            val cy = at.y + lab.size.height / 2f
            val dx = kotlin.math.abs(pos.x - cx); val dy = kotlin.math.abs(pos.y - cy)
            if (dx <= slop && dy <= slop * 1.2f) dx + dy else Float.MAX_VALUE
        }?.takeIf { (_, lab, at) ->
            kotlin.math.abs(pos.x - (at.x + lab.size.width / 2f)) <= slop && kotlin.math.abs(pos.y - (at.y + lab.size.height / 2f)) <= slop * 1.2f
        }
        // 점 위를 누르면 문장 해설(점)에게 양보.
        if (hit != null && hit.first.afterDot && pos.x < hit.third.x) return@tap false
        if (hit != null) onNote(hit.first.note)
        hit != null
    }
    return ParagraphDecoration(b.toAnnotatedString(), tap = if (labels.isEmpty()) null else tap) { l ->
        drawVerses(l, text, nums, bodyPx, pad)
        for ((_, lab, at) in noteBoxes(l)) drawText(lab, topLeft = at)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawVerses(
    l: TextLayoutResult, text: String, nums: List<Pair<VerseMark, TextLayoutResult>>, bodyPx: Float, pad: Float,
) {
    for ((m, num) in nums) {
        val o = m.offset
        if (o >= l.layoutInput.text.length) continue
        val line = l.getLineForOffset(o)
        val lineStart = o == 0 || text[o - 1] == '\n'
        val (x, useLine) = if (lineStart || l.getLineForOffset(o - 1) == line) {
            // 그 절 첫 글자 바로 왼쪽(틈 안)에 오른쪽 맞춤.
            (l.getBoundingBox(o).left - pad - num.size.width) to line
        } else {
            // 앞 공백에서 줄이 넘어갔다: 윗줄 끝(공백 자리)에.
            (l.getBoundingBox(o - 1).left + pad) to l.getLineForOffset(o - 1)
        }
        // 위첨자: 숫자 기준선을 본문 기준선보다 조금 올린다.
        val y = l.getLineBaseline(useLine) - bodyPx * 0.34f - num.firstBaseline
        drawText(num, topLeft = Offset(x, y))
    }
}
