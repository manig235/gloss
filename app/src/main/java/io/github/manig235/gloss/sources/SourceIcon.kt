package io.github.manig235.gloss.sources

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import kotlin.math.abs

/**
 * 매체 아이콘: 실행 시 받아 온 파비콘, 못 받았거나 받는 중이면 매체 이름 첫 글자 타일.
 * 온보딩(매체 격자)·설정·홈 카드에서 같이 쓴다.
 */
@Composable
fun SourceIcon(source: Source, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val preview = LocalInspectionMode.current
    val icon by produceState<ImageBitmap?>(initialValue = FaviconLoader.peek(source.id), source.id) {
        if (!preview && value == null) value = FaviconLoader.load(source)
    }
    val c = DesignSystemTheme.colors
    val shape = RoundedCornerShape(size * 0.24f)
    val bmp = icon
    if (bmp != null) {
        Box(
            modifier
                .size(size)
                .clip(shape)
                .background(Color.White)
                .border(1.dp, c.lineNeutralSecondary, shape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = bmp,
                contentDescription = source.name,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize().padding(size * 0.14f),
            )
        }
    } else {
        LetterTile(source.initial, source.id, source.name, modifier, size)
    }
}

/** 매체 id로 그리기. 목록에 없는 매체("web")는 지구 아이콘. */
@Composable
fun SourceIcon(sourceId: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val src = SourceCatalog.byId(sourceId)
    if (src != null) {
        SourceIcon(src, modifier, size)
    } else {
        val c = DesignSystemTheme.colors
        Box(
            modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(c.surfaceNeutralSecondary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Public, contentDescription = "웹", tint = c.foregroundNeutralSecondary, modifier = Modifier.size(size * 0.55f))
        }
    }
}

@Composable
private fun LetterTile(letter: String, key: String, name: String, modifier: Modifier, size: Dp) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    // 매체마다 고정된 강조색(id 해시). Montage 강조 토큰만 쓴다.
    val palette = listOf(
        c.surfaceAccentLightBlue to c.foregroundAccentLightBlue,
        c.surfaceAccentViolet to c.foregroundAccentViolet,
        c.surfaceAccentCyan to c.foregroundAccentCyan,
        c.surfaceAccentPink to c.foregroundAccentPink,
        c.surfaceAccentLime to c.foregroundAccentLime,
        c.surfaceAccentPurple to c.foregroundAccentPurple,
    )
    val (bg, fg) = palette[abs(key.hashCode()) % palette.size]
    val fontSize = with(LocalDensity.current) { (size * 0.46f).toSp() }
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter,
            style = t.headline1Bold.copy(fontSize = fontSize, lineHeight = fontSize, fontWeight = FontWeight.Bold),
            color = fg,
        )
    }
}
