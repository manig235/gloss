package io.github.manig235.gloss.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 본문 위에 그리는 장식 색. */
@Immutable
data class ReaderDecor(
    val deckUnderline: Color,
    val highlight: Color,
    val sentenceHighlight: Color,
    val dragHighlight: Color,
    val marker: Color,
)

/**
 * 문단 글자 위치는 그대로 두고 덧입히는 꾸밈(성경 절 번호·시 들여쓰기 등). [text]는 문단 글과 **길이가 같아야** 한다 —
 * 누른 위치·밑줄·해설 범위가 모두 문단 글자 위치를 쓰기 때문. 글자를 끼워 넣지 말고 스타일(자간·들여쓰기)로 자리를 내고
 * [draw]로 그 자리에 그린다. 글자를 한 글자씩 바꾸는 것은 된다(시 줄바꿈 → 공백 + 줄마다 문단 스타일).
 */
@Immutable
class ParagraphDecoration(
    val text: androidx.compose.ui.text.AnnotatedString,
    /** 짧게 누름을 먼저 받는다(성경 각주 표시 등). true면 처리한 것 — 단어·문장 해설로 넘기지 않는다. */
    val tap: ((TextLayoutResult, Offset) -> Boolean)? = null,
    val draw: DrawScope.(TextLayoutResult) -> Unit = {},
)

/** 문단에서 일어난 동작을 화면으로 올린다. y는 누른 줄 아래쪽의 화면(root) 좌표. */
interface ParagraphActions {
    fun onWord(paragraph: Int, span: Span, bottomY: Float)
    fun onPhrase(paragraph: Int, span: Span, bottomY: Float)
    fun onSentenceGap(paragraph: Int, offset: Int, bottomY: Float)
    fun onMarker(paragraph: Int, sentence: Span, bottomY: Float)
}

/**
 * 문단 하나. 글자 배치는 BasicText가 한 번 하고, 밑줄·강조·문장 끝 표시는 drawBehind로만 그린다
 * (DB가 바뀌어도 글자 배치를 다시 하지 않는다).
 * 짧게 누르기 = 단어, 길게 누른 뒤 끌기 = 숙어 선택, 단어 아닌 곳 = 문장 해설.
 */
@Composable
fun ReaderParagraph(
    para: ParagraphUi,
    highlight: Span?,
    highlightIsSentence: Boolean,
    style: TextStyle,
    decor: ReaderDecor,
    actions: ParagraphActions,
    modifier: Modifier = Modifier,
    decoration: ParagraphDecoration? = null,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var drag by remember { mutableStateOf<Span?>(null) }
    val holder = remember { CoordsHolder() }
    val current by rememberUpdatedState(para)
    val currentActions by rememberUpdatedState(actions)
    val currentDecoration by rememberUpdatedState(decoration)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val fontPx = with(density) { style.fontSize.toPx() }
    val px = { dp: Float -> dp * density.density }

    val text = decoration?.text?.takeIf { it.length == para.text.length } ?: remember(para.text) { androidx.compose.ui.text.AnnotatedString(para.text) }
    val shown = text.text
    BasicText(
        text = text,
        style = style,
        onTextLayout = { layout = it },
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { holder.coords = it }
            .drawBehind {
                val l = layout ?: return@drawBehind
                if (l.layoutInput.text.text != shown) return@drawBehind
                decoration?.draw?.invoke(this, l)
                highlight?.let {
                    drawSpanBoxes(l, it, if (highlightIsSentence) decor.sentenceHighlight else decor.highlight, fontPx, px(4f), px(3f))
                }
                drag?.let { drawSpanBoxes(l, it, decor.dragHighlight, fontPx, px(4f), px(3f)) }
                for (s in para.deckSpans) drawUnderline(l, s, decor.deckUnderline, px(3.5f), px(1.3f))
                for (m in para.markers) {
                    val c = markerCenter(l, m, fontPx, px(3.5f)) ?: continue
                    drawCircle(decor.marker, radius = px(3f), center = c)
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val l = layout ?: return@awaitEachGesture
                    val p = current
                    if (l.layoutInput.text.length != p.text.length) return@awaitEachGesture
                    val slop = viewConfiguration.touchSlop
                    // 0 = 취소(스크롤 등), 1 = 짧게 누름, null = 길게 누름
                    val result: Int? = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var r = 0
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.size > 1) { r = 0; break }
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (ch.changedToUpIgnoreConsumed()) { r = if (ch.isConsumed) 0 else 1; break }
                            if (ch.isConsumed || (ch.position - down.position).getDistance() > slop) { r = 0; break }
                        }
                        r
                    }
                    when (result) {
                        1 -> if (currentDecoration?.tap?.invoke(l, down.position) != true) handleTap(l, p, down.position, fontPx, px(8f), holder, currentActions)
                        null -> {
                            val anchor = hitToken(l, p.tokens, down.position, px(10f)) ?: return@awaitEachGesture
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            down.consume()
                            var range = Span(anchor.start, anchor.end)
                            drag = range
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (ch.changedToUpIgnoreConsumed()) { ch.consume(); break }
                                if (ch.positionChanged()) {
                                    nearestToken(l, p.tokens, ch.position)?.let { t ->
                                        range = Span(min(anchor.start, t.start), max(anchor.end, t.end))
                                        drag = range
                                    }
                                }
                                ch.consume()
                            }
                            drag = null
                            val bottom = holder.rootY() + l.getLineBottom(l.getLineForOffset(range.end - 1))
                            if (range.start == anchor.start && range.end == anchor.end) currentActions.onWord(p.index, range, bottom)
                            else currentActions.onPhrase(p.index, range, bottom)
                        }
                        else -> Unit
                    }
                }
            },
    )
}

private class CoordsHolder {
    var coords: LayoutCoordinates? = null
    fun rootY(): Float = coords?.takeIf { it.isAttached }?.positionInRoot()?.y ?: 0f
}

private fun handleTap(
    l: TextLayoutResult, p: ParagraphUi, pos: Offset, fontPx: Float, slopPx: Float,
    holder: CoordsHolder, actions: ParagraphActions,
) {
    val line = l.getLineForVerticalPosition(pos.y)
    val bottom = holder.rootY() + l.getLineBottom(line)
    // 문장 끝 표시(작은 점) 근처면 문장 해설
    for (m in p.markers) {
        val c = markerCenter(l, m, fontPx, slopPx * 3.5f / 8f) ?: continue
        if (abs(pos.x - c.x) < slopPx * 2.2f && abs(pos.y - c.y) < fontPx * 1.1f) {
            actions.onMarker(p.index, m, bottom); return
        }
    }
    val t = hitToken(l, p.tokens, pos, slopPx)
    if (t != null) { actions.onWord(p.index, Span(t.start, t.end), bottom); return }
    // 단어가 아닌 곳: 줄 끝 바깥이면 그 줄 마지막 글자 기준
    val off = if (pos.x > l.getLineRight(line)) max(l.getLineStart(line), l.getLineEnd(line, visibleEnd = true) - 1)
    else l.getOffsetForPosition(pos)
    actions.onSentenceGap(p.index, off.coerceIn(0, max(0, p.text.length - 1)), bottom)
}

/** 누른 자리의 단어. 같은 줄에서 좌우 slop 안이면 인정(단어 사이 공백을 눌러도 가까운 단어). */
private fun hitToken(l: TextLayoutResult, tokens: List<Token>, pos: Offset, slopPx: Float): Token? {
    if (tokens.isEmpty()) return null
    val line = l.getLineForVerticalPosition(pos.y)
    if (pos.y < l.getLineTop(line) - slopPx || pos.y > l.getLineBottom(line) + slopPx) return null
    val off = l.getOffsetForPosition(pos)
    val candidates = listOfNotNull(ReaderText.tokenAt(tokens, off), ReaderText.tokenAt(tokens, off - 1), ReaderText.tokenAt(tokens, off + 1)).distinct()
    var best: Token? = null
    var bestDist = Float.MAX_VALUE
    for (t in candidates) {
        val s = max(t.start, l.getLineStart(line))
        val e = min(t.end, l.getLineEnd(line, visibleEnd = true))
        if (e <= s) continue
        val left = l.getBoundingBox(s).left
        val right = l.getBoundingBox(e - 1).right
        val d = when {
            pos.x < left -> left - pos.x
            pos.x > right -> pos.x - right
            else -> 0f
        }
        if (d <= slopPx && d < bestDist) { best = t; bestDist = d }
    }
    return best
}

/** 드래그 중 손가락에서 가장 가까운 단어(없으면 앞/뒤 단어). */
private fun nearestToken(l: TextLayoutResult, tokens: List<Token>, pos: Offset): Token? {
    if (tokens.isEmpty()) return null
    val off = l.getOffsetForPosition(pos)
    ReaderText.tokenAt(tokens, off)?.let { return it }
    ReaderText.tokenAt(tokens, off - 1)?.let { return it }
    val next = tokens.firstOrNull { it.start >= off }
    val prev = tokens.lastOrNull { it.end <= off }
    return prev ?: next
}

/** 범위를 줄마다 나눠 (줄, 왼쪽, 오른쪽)으로 돌려준다. */
private inline fun forEachLineSegment(l: TextLayoutResult, s: Span, f: (line: Int, left: Float, right: Float) -> Unit) {
    val len = l.layoutInput.text.length
    if (s.start >= len || s.end <= s.start) return
    val end = min(s.end, len)
    val first = l.getLineForOffset(s.start)
    val last = l.getLineForOffset(end - 1)
    for (line in first..last) {
        var a = max(s.start, l.getLineStart(line))
        var b = min(end, l.getLineEnd(line, visibleEnd = true))
        val text = l.layoutInput.text.text
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        if (b <= a) continue
        f(line, l.getBoundingBox(a).left, l.getBoundingBox(b - 1).right)
    }
}

private fun DrawScope.drawSpanBoxes(l: TextLayoutResult, s: Span, color: Color, fontPx: Float, padX: Float, radius: Float) {
    forEachLineSegment(l, s) { line, left, right ->
        val base = l.getLineBaseline(line)
        val top = base - fontPx * 0.98f
        val bottom = base + fontPx * 0.34f
        drawRoundRect(color, Offset(left - padX, top), Size(right - left + padX * 2, bottom - top), CornerRadius(radius, radius))
    }
}

private fun DrawScope.drawUnderline(l: TextLayoutResult, s: Span, color: Color, offsetY: Float, stroke: Float) {
    forEachLineSegment(l, s) { line, left, right ->
        val y = l.getLineBaseline(line) + offsetY
        drawRoundRect(color, Offset(left, y), Size(right - left, stroke), CornerRadius(stroke / 2, stroke / 2))
    }
}

/** 문장 끝 표시 위치: 마지막 글자 오른쪽 위(각주 표시처럼). */
private fun markerCenter(l: TextLayoutResult, sentence: Span, fontPx: Float, gapPx: Float): Offset? {
    val len = l.layoutInput.text.length
    val last = min(sentence.end, len) - 1
    if (last < 0) return null
    val box = l.getBoundingBox(last)
    val line = l.getLineForOffset(last)
    return Offset(box.right + gapPx, l.getLineBaseline(line) - fontPx * 0.98f)
}
