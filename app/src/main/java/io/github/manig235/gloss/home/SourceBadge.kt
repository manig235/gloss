package io.github.manig235.gloss.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.sources.SourceCatalog

/**
 * 매체 표시(글자 타일). 공식 로고는 번들하지 않는다(spec).
 *
 * 나중에 sources/ 담당이 파비콘을 그리는 `SourceIcon(source, size)`를 추가하면 이 함수 본문만 그걸로 바꾸고,
 * 파비콘을 못 받았을 때의 대체 표시로 아래 [LetterTile]을 남긴다. 부르는 쪽(온보딩·홈·설정)은 그대로 둔다.
 *
 * @param sourceId SourceCatalog의 id. 공유로 받은 기사("web")면 [fallbackName](예: 도메인)의 첫 글자를 쓴다.
 */
@Composable
internal fun SourceBadge(sourceId: String, size: Dp, modifier: Modifier = Modifier, fallbackName: String? = null) {
    // 목록에 있는 매체는 실행 시 받은 파비콘(sources/SourceIcon, 실패하면 자체 글자 타일).
    SourceCatalog.byId(sourceId)?.let { io.github.manig235.gloss.sources.SourceIcon(it, modifier, size); return }
    val name = fallbackName ?: sourceId
    LetterTile(monogram(sourceId, name), sourceId, size, modifier)
}

@Composable
private fun LetterTile(text: String, key: String, size: Dp, modifier: Modifier) {
    val (bg, fg) = tileColors(key)
    // 글자 수에 맞춰 크기를 줄인다(타일 폭 기준). 신문 제호처럼 세리프 굵은 글씨.
    val ratio = when (text.length) { 1 -> 0.52f; 2 -> 0.40f; else -> 0.30f }
    val fontSize = (size.value * ratio).sp
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.26f))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = fg,
            style = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = fontSize, lineHeight = fontSize),
            maxLines = 1,
        )
    }
}

/** 매체별 짧은 글자. 목록에 없으면 이름의 첫 글자("The " 제외). */
internal fun monogram(sourceId: String, name: String): String = when (sourceId) {
    "nyt" -> "T"
    "guardian" -> "G"
    "bbc" -> "BBC"
    "npr" -> "npr"
    "wsj" -> "WSJ"
    "economist" -> "E"
    "wapo" -> "WP"
    "ap" -> "AP"
    else -> name.removePrefix("The ").removePrefix("www.").trim().firstOrNull()?.uppercase() ?: "?"
}

/** id마다 고정된 강조색 한 쌍(배경, 글자). 테마(라이트/다크)를 따른다. */
@Composable
private fun tileColors(key: String): Pair<Color, Color> {
    val c = DesignSystemTheme.colors
    val palette = listOf(
        c.surfaceAccentLightBlue to c.foregroundAccentLightBlue,
        c.surfaceAccentViolet to c.foregroundAccentViolet,
        c.surfaceAccentCyan to c.foregroundAccentCyan,
        c.surfaceAccentPink to c.foregroundAccentPink,
        c.surfaceAccentLime to c.foregroundAccentLime,
        c.surfaceAccentPurple to c.foregroundAccentPurple,
    )
    val fixed = mapOf("nyt" to 0, "guardian" to 1, "bbc" to 2, "npr" to 3, "wsj" to 5, "economist" to 3, "wapo" to 0, "ap" to 4)
    val i = fixed[key] ?: Math.floorMod(key.hashCode(), palette.size)
    return palette[i]
}
