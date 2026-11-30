package io.github.manig235.gloss.books.bible

import androidx.compose.runtime.Composable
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
 * 각주 표시(나중 작업)도 같은 방식으로 여기 draw에 더하면 된다 — 블록 번호는 [BibleBlock.block].
 */

private val VerseSize = 11.sp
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
    val bodySize = ReaderStyle.body().fontSize
    return remember(p.text, p.extra, numColor, density) {
        val block = BibleBlock.parse(p.extra) ?: return@remember null
        build(p.text, block, measurer, density, numColor, subColor, bodySize)
    }
}

private fun build(
    text: String, block: BibleBlock, measurer: TextMeasurer, density: Density,
    numColor: Color, subColor: Color, bodySize: TextUnit,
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
    // 줄 중간에서 시작하는 절: 앞 공백에 자간을 더해 틈.
    for (m in block.verses) {
        if (m.offset <= 0 || m.offset >= len || text[m.offset - 1] == '\n') continue
        b.addStyle(SpanStyle(letterSpacing = midGapFor(m.verse)), m.offset - 1, m.offset)
    }

    val numStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = VerseSize, color = numColor)
    val nums = block.verses.filter { it.offset < len }.map { it to measurer.measure(it.verse.toString(), numStyle, density = density) }
    val bodyPx = with(density) { bodySize.toPx() }
    val pad = with(density) { 2.5.sp.toPx() }
    return ParagraphDecoration(b.toAnnotatedString()) { l -> drawVerses(l, text, nums, bodyPx, pad) }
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
