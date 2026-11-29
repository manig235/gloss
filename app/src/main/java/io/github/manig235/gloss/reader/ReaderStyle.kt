package io.github.manig235.gloss.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.theme.DesignSystemTheme

/**
 * 읽기 화면 글꼴·여백. 영어 본문은 Montage 글꼴(Pretendard, 한글 UI용) 대신 시스템 세리프로
 * 넉넉한 줄 간격을 준다. 색은 모두 Montage 토큰에서 가져온다(밝은/어두운 테마 자동).
 */
object ReaderStyle {
    val sideMargin = 24.dp
    val maxWidth = 680.dp
    /** 문단 사이 간격 = 문단 상태 줄 높이. */
    val paragraphGap = 26.dp

    @Composable
    fun body(): TextStyle {
        val color = DesignSystemTheme.colors.foregroundNeutralPrimary
        return remember(color) {
            TextStyle(
                fontFamily = FontFamily.Serif,
                fontSize = 18.sp,
                lineHeight = 31.sp,
                letterSpacing = 0.1.sp,
                color = color,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            )
        }
    }

    @Composable
    fun title(): TextStyle = remember {
        TextStyle(
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 27.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.2).sp,
        )
    }

    /** 팝업의 영어 표제어·문장(본문과 같은 세리프). */
    fun serif(size: Float, line: Float, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
    )

    @Composable
    fun decor(): ReaderDecor {
        val c = DesignSystemTheme.colors
        return remember(c) {
            ReaderDecor(
                deckUnderline = c.foregroundBrandPrimary.copy(alpha = 0.55f),
                highlight = c.foregroundBrandPrimary.copy(alpha = 0.16f),
                sentenceHighlight = c.foregroundBrandPrimary.copy(alpha = 0.11f),
                dragHighlight = c.foregroundBrandPrimary.copy(alpha = 0.24f),
                marker = c.foregroundBrandPrimary.copy(alpha = 0.6f),
            )
        }
    }
}
