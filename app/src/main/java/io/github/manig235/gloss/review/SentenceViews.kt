package io.github.manig235.gloss.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import kotlin.math.min

/**
 * 기사 문장 안 정답 자리를 글자 칸으로 보여준다(말해보카식 빈칸).
 * 칸 수 = 정답 글자 수(공백은 빈 간격). 단어별 입력칸([typedWords], 정답 단어 순서)의 글자가 그 단어 자리에 앞부터 채워지고,
 * 힌트를 쓰면 첫 칸에 첫 글자가 보인다.
 */
@Composable
fun ClozeSentence(
    sentence: String,
    start: Int,
    end: Int,
    typedWords: List<String>,
    focusedWord: Int,
    hintUsed: Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val c = DesignSystemTheme.colors
    val answer = sentence.substring(start, end)
    val n = answer.length
    // 긴 숙어도 한 줄을 넘지 않게 칸 폭을 줄인다(본문 글자 크기 기준 em).
    val slotEm = min(0.95f, 16f / n)
    val text = buildAnnotatedString {
        append(sentence.substring(0, start))
        appendInlineContent(BLANK, "[$n]")
        append(sentence.substring(end))
    }
    val inline = mapOf(
        BLANK to InlineTextContent(
            Placeholder(width = (n * slotEm + 0.2f).em, height = 1.45.em, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter),
        ) {
            val slotW = with(LocalDensity.current) { (style.fontSize * slotEm).toDp() }
            Row(Modifier.fillMaxSize().padding(horizontal = 1.dp), horizontalArrangement = Arrangement.Center) {
                var w = 0 // 단어 인덱스
                var k = 0 // 단어 안 글자 인덱스
                var first = true // 정답 전체의 첫 글자(힌트 자리)
                answer.forEachIndexed { i, ch ->
                    if (ch.isWhitespace()) {
                        if (k > 0) { w++; k = 0 }
                        Box(Modifier.width(slotW).fillMaxHeight())
                    } else {
                        val letters = typedWords.getOrNull(w).orEmpty()
                        val shown = letters.getOrNull(k)
                        val isHint = hintUsed && first
                        first = false
                        val isCursor = w == focusedWord && k == letters.length
                        val label = shown?.toString() ?: if (isHint) answer[i].toString() else ""
                        Box(
                            Modifier.width(slotW).fillMaxHeight().padding(horizontal = (slotW * 0.1f)),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Text(
                                label,
                                style = style.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                                color = when {
                                    shown != null -> c.foregroundBrandPrimary
                                    isHint -> c.foregroundNeutralTertiary
                                    else -> Color.Transparent
                                },
                                // 칸보다 넓은 글자(m, w)도 잘리지 않게 칸 밖으로 넘쳐 그린다.
                                modifier = Modifier.align(Alignment.Center).wrapContentWidth(unbounded = true),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Visible,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(if (isCursor) 2.5.dp else 2.dp).clip(RoundedCornerShape(1.dp))
                                    .background(if (isCursor || shown != null) c.lineBrandPrimary else c.lineNeutralPrimary),
                            )
                        }
                        k++
                    }
                }
            }
        },
    )
    Text(text, style = style, color = c.foregroundNeutralPrimary, inlineContent = inline, modifier = modifier)
}

/** 정답 부분을 강조한 문장(피드백·단어장 상세). */
fun highlighted(sentence: String, start: Int, end: Int, highlight: SpanStyle): AnnotatedString = buildAnnotatedString {
    val s = start.coerceIn(0, sentence.length)
    val e = end.coerceIn(s, sentence.length)
    append(sentence.substring(0, s))
    withStyle(highlight) { append(sentence.substring(s, e)) }
    append(sentence.substring(e))
}

private const val BLANK = "blank"
