package io.github.manig235.gloss.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wanted.android.designsystem.R as MR
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonColor
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButtonSize
import com.wanted.android.wanted.design.input.input.control.CheckBoxState
import com.wanted.android.wanted.design.input.input.control.CheckBoxStyle
import com.wanted.android.wanted.design.input.input.control.WantedCheckBox
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant

/*
 * 온보딩·홈·설정이 같이 쓰는 작은 조각들. Montage 토큰(DesignSystemTheme)만 쓴다.
 * 카드 배경은 surfaceNeutralSecondary: surfaceNeutralPrimary는 배경과 같은 색이라 카드로 보이지 않는다(영민이와 같은 판단).
 */

/** Montage 아이콘 모음(라이브러리 drawable). */
internal object GlossIcons {
    @DrawableRes val setting = MR.drawable.icon_normal_setting
    @DrawableRes val book = MR.drawable.icon_normal_book
    @DrawableRes val refresh = MR.drawable.icon_normal_refresh
    @DrawableRes val link = MR.drawable.icon_normal_link
    @DrawableRes val globe = MR.drawable.icon_normal_globe
    @DrawableRes val bell = MR.drawable.icon_normal_bell
    @DrawableRes val clock = MR.drawable.icon_normal_clock
    @DrawableRes val check = MR.drawable.icon_normal_check
    @DrawableRes val checkThick = MR.drawable.icon_normal_check_thick
    @DrawableRes val circleCheckFill = MR.drawable.icon_normal_circle_check_fill
    @DrawableRes val circleExclamation = MR.drawable.icon_normal_circle_exclamation_fill
    @DrawableRes val circleInfo = MR.drawable.icon_normal_circle_info_fill
    @DrawableRes val sparkle = MR.drawable.icon_normal_sparkle_fill
    @DrawableRes val lock = MR.drawable.icon_normal_lock
    @DrawableRes val document = MR.drawable.icon_normal_document_text
    @DrawableRes val chevronRight = MR.drawable.icon_normal_chevron_right_small
    @DrawableRes val arrowLeft = MR.drawable.icon_normal_arrow_left
    @DrawableRes val externalLink = MR.drawable.icon_normal_external_link
    @DrawableRes val history = MR.drawable.icon_normal_history
    @DrawableRes val pencil = MR.drawable.icon_normal_pencil
    @DrawableRes val mobile = MR.drawable.icon_normal_mobile
    @DrawableRes val bulb = MR.drawable.icon_normal_bulb
    @DrawableRes val plus = MR.drawable.icon_normal_plus

    /** 주제별 아이콘(칩 앞에 붙는다). */
    @DrawableRes fun topic(id: String): Int = when (id) {
        "world" -> MR.drawable.icon_normal_globe
        "business" -> MR.drawable.icon_normal_coins
        "technology" -> MR.drawable.icon_normal_desktop
        "science" -> MR.drawable.icon_normal_telescope
        "opinion" -> MR.drawable.icon_normal_quote
        "culture" -> MR.drawable.icon_normal_palette
        else -> MR.drawable.icon_normal_hash_tag
    }
}

@Composable
internal fun GlossIcon(@DrawableRes res: Int, tint: Color, size: Dp = 24.dp, contentDescription: String? = null, modifier: Modifier = Modifier) {
    Icon(painterResource(res), contentDescription = contentDescription, tint = tint, modifier = modifier.size(size))
}

/** 회색 면 카드. [onClick]이 있으면 누를 수 있다. */
@Composable
internal fun GlossCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DesignSystemTheme.colors.surfaceNeutralSecondary)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** 섹션 제목 + 오른쪽 보조 동작(선택). */
@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = DesignSystemTheme.typography.headline1Bold,
            color = DesignSystemTheme.colors.foregroundNeutralPrimary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke(this)
    }
}

internal enum class Tone { POSITIVE, NEGATIVE, CAUTION, NEUTRAL }

/** 한 줄 상태 표시(로그인됨, 권한 없음 등). */
@Composable
internal fun StatusBanner(text: String, tone: Tone, modifier: Modifier = Modifier, loading: Boolean = false, onCard: Boolean = false) {
    val c = DesignSystemTheme.colors
    val bg = when (tone) {
        Tone.POSITIVE -> c.surfacePositivePrimary
        Tone.NEGATIVE -> c.surfaceNegativePrimary
        Tone.CAUTION -> c.surfaceCautionaryPrimary
        Tone.NEUTRAL -> if (onCard) c.backgroundNeutralPrimary else c.surfaceNeutralSecondary
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            WantedCircularProgressIndicator(Modifier.size(20.dp))
        } else {
            val (icon, tint) = when (tone) {
                Tone.POSITIVE -> GlossIcons.circleCheckFill to c.foregroundPositivePrimary
                Tone.NEGATIVE -> GlossIcons.circleExclamation to c.foregroundNegativePrimary
                Tone.CAUTION -> GlossIcons.circleExclamation to c.foregroundCautionaryPrimary
                Tone.NEUTRAL -> GlossIcons.circleInfo to c.foregroundNeutralTertiary
            }
            GlossIcon(icon, tint, size = 20.dp)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = DesignSystemTheme.typography.body2Medium, color = c.foregroundNeutralPrimary, modifier = Modifier.weight(1f))
    }
}

/** 왼쪽 제목+설명, 오른쪽 스위치. */
@Composable
internal fun SwitchRow(title: String, desc: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = t.body1Medium, color = c.foregroundNeutralPrimary)
            if (desc != null) {
                Spacer(Modifier.height(2.dp))
                Text(desc, style = t.caption1Regular, color = c.foregroundNeutralSecondary)
            }
        }
        Spacer(Modifier.width(12.dp))
        WantedCheckBox(
            onCheckedChange = onChange,
            style = CheckBoxStyle.Switch,
            checkState = if (checked) CheckBoxState.Checked else CheckBoxState.Unchecked,
            enabled = enabled,
        )
    }
}

/** 눌러서 다른 화면·창으로 가는 줄: 제목 + 값(오른쪽, 선택) + 꺾쇠. */
@Composable
internal fun NavRow(title: String, value: String? = null, desc: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = t.body1Medium, color = if (enabled) c.foregroundNeutralPrimary else c.foregroundDisablePrimary)
            if (desc != null) {
                Spacer(Modifier.height(2.dp))
                Text(desc, style = t.caption1Regular, color = c.foregroundNeutralSecondary)
            }
        }
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(value, style = t.body2Medium, color = c.foregroundNeutralSecondary, maxLines = 1)
        }
        Spacer(Modifier.width(4.dp))
        GlossIcon(GlossIcons.chevronRight, c.foregroundNeutralTertiary, size = 20.dp)
    }
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, color: Color = DesignSystemTheme.colors.foregroundNeutralSecondary) {
    Text(text, style = DesignSystemTheme.typography.caption1Regular, color = color, modifier = modifier)
}

@Composable
internal fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, size: ButtonSize = ButtonSize.LARGE, onClick: () -> Unit) {
    WantedButton(
        text = text,
        modifier = modifier.fillMaxWidth(),
        type = ButtonType.PRIMARY,
        size = size,
        variant = ButtonVariant.SOLID,
        enabled = enabled,
        isLoading = loading,
        onClick = onClick,
    )
}

@Composable
internal fun SecondaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, size: ButtonSize = ButtonSize.LARGE, onClick: () -> Unit) {
    WantedButton(
        text = text,
        modifier = modifier.fillMaxWidth(),
        type = ButtonType.ASSISTIVE,
        size = size,
        variant = ButtonVariant.OUTLINED,
        enabled = enabled,
        onClick = onClick,
    )
}

/** 카드 안 작은 버튼(내용 폭). */
@Composable
internal fun SmallButton(text: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    WantedButton(
        text = text,
        type = if (primary) ButtonType.PRIMARY else ButtonType.ASSISTIVE,
        size = ButtonSize.SMALL,
        variant = if (primary) ButtonVariant.SOLID else ButtonVariant.OUTLINED,
        enabled = enabled,
        onClick = onClick,
    )
}

/** 주 버튼 아래의 조용한 글자 버튼("나중에 할게요" 등). */
@Composable
internal fun QuietButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    WantedTextButton(
        text = text,
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
        color = WantedTextButtonColor.ASSISTIVE,
        size = WantedTextButtonSize.MEDIUM,
        onClick = onClick,
    )
}

/** 세로로 쌓는 카드 묶음 간격. */
internal val SectionGap = 32.dp
internal val ScreenPadding = 20.dp

@Composable
internal fun VerticalGap(height: Dp) = Spacer(Modifier.height(height))

@Suppress("unused")
internal val CardArrangement = Arrangement.spacedBy(12.dp)
