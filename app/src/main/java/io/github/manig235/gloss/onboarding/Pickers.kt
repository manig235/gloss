package io.github.manig235.gloss.onboarding

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.actions.chip.WantedChipContract
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeColor
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeSize
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeType
import com.wanted.android.wanted.design.contents.contentbadge.WantedContentBadge
import com.wanted.android.wanted.design.input.input.control.CheckBoxState
import com.wanted.android.wanted.design.input.input.control.CheckBoxStyle
import com.wanted.android.wanted.design.input.input.control.WantedCheckBox
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.home.GlossIcon
import io.github.manig235.gloss.home.GlossIcons
import io.github.manig235.gloss.home.NavRow
import io.github.manig235.gloss.home.SourceBadge
import io.github.manig235.gloss.sources.Source
import io.github.manig235.gloss.sources.SourceCatalog
import io.github.manig235.gloss.sources.Topic

/*
 * 첫 실행과 설정이 같이 쓰는 선택 조각: 매체 격자, 주제 칩, 알림 시각, 알림 권한.
 */

/** 매체 격자(3열). 누르면 선택/해제. 유료 매체는 "구독 필요", 고른 매체에 안내(note)가 있으면 격자 아래에 보인다. */
@Composable
internal fun SourceGrid(selected: Set<String>, onToggle: (String) -> Unit, sources: List<Source> = SourceCatalog.sources) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in sources.chunked(COLUMNS)) {
            // 한 줄의 타일 높이를 가장 큰 것에 맞춘다(구독 필요 표시 유무와 상관없이 고르게).
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (s in row) {
                    SourceTile(s, s.id in selected, Modifier.weight(1f).fillMaxHeight()) { onToggle(s.id) }
                }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        for (s in sources) {
            val note = s.note ?: continue
            AnimatedVisibility(
                visible = s.id in selected,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                SourceNote(s.name, note)
            }
        }
    }
}

@Composable
private fun SourceTile(s: Source, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (isSelected) c.surfaceBrandSubtle else c.surfaceNeutralSecondary)
            .then(if (isSelected) Modifier.border(BorderStroke(1.5.dp, c.lineBrandPrimary), shape) else Modifier)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { selected = isSelected },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SourceBadge(s.id, 52.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                tileName(s),
                style = t.label1Bold,
                color = c.foregroundNeutralPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            if (s.paid) {
                Spacer(Modifier.height(6.dp))
                WantedContentBadge(
                    text = "구독 필요",
                    type = ContentBadgeType.Outlined,
                    size = ContentBadgeSize.XSmall,
                    color = ContentBadgeColor.Neutral,
                )
            }
        }
        // 선택 표시: 오른쪽 위 둥근 체크(선택 안 됐을 때는 숨겨 차분하게).
        if (isSelected) {
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                WantedCheckBox(
                    onCheckedChange = { onClick() },
                    style = CheckBoxStyle.RoundCheckBox,
                    checkState = CheckBoxState.Checked,
                )
            }
        }
    }
}

private const val COLUMNS = 3

@Composable
private fun SourceNote(name: String, note: String) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.surfaceNeutralSecondary)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        GlossIcon(GlossIcons.bulb, c.foregroundBrandPrimary, size = 18.dp, modifier = Modifier.padding(top = 1.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(name.removePrefix("The "), style = t.caption1Bold, color = c.foregroundNeutralSecondary)
            Spacer(Modifier.height(2.dp))
            Text(note, style = t.body2Medium, color = c.foregroundNeutralPrimary)
        }
    }
}

/** 주제 칩(여러 개 선택). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TopicChips(
    selected: Set<String>,
    onToggle: (String) -> Unit,
    topics: List<Topic> = SourceCatalog.topics,
    size: WantedChipContract.ChipSize = WantedChipContract.ChipSize.Large,
    enabled: Boolean = true,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (topic in topics) {
            val active = topic.id in selected
            WantedChip(
                text = topic.nameKo,
                size = size,
                variant = WantedChipContract.ChipVariant.Solid,
                isActive = active,
                isEnable = enabled,
                leadingContent = GlossIcons.topic(topic.id),
                onClick = { onToggle(topic.id) },
            )
        }
    }
}

/** 알림 시각: 큰 시각 카드(누르면 휠 선택 창) + 빠른 선택 칩. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotifyTimePicker(minuteOfDay: Int, onChange: (Int) -> Unit, enabled: Boolean = true, showPresets: Boolean = true, onCard: Boolean = false, compact: Boolean = false) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    var open by remember { mutableStateOf(false) }
    Column {
        // 설정 화면용: 카드 안 한 줄("알림 시각 · 오전 7:30 >")
        if (compact) NavRow(
            title = "알림 시각",
            value = OnboardingLogic.formatTime(minuteOfDay),
            enabled = enabled,
        ) { open = true } else Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (onCard) c.backgroundNeutralPrimary else c.surfaceNeutralSecondary)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = "알림 시각 바꾸기") { open = true }
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceBrandSubtle),
                contentAlignment = Alignment.Center,
            ) { GlossIcon(GlossIcons.clock, c.foregroundBrandPrimary, size = 24.dp) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("매일", style = t.caption1Medium, color = c.foregroundNeutralSecondary)
                Text(
                    OnboardingLogic.formatTime(minuteOfDay),
                    style = t.title2Bold,
                    color = if (enabled) c.foregroundNeutralPrimary else c.foregroundDisablePrimary,
                )
            }
            Text("바꾸기", style = t.label1Medium, color = if (enabled) c.foregroundBrandPrimary else c.foregroundDisablePrimary)
        }
        if (showPresets) {
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in OnboardingLogic.presetMinutes) {
                    WantedChip(
                        text = OnboardingLogic.formatTime(m),
                        size = WantedChipContract.ChipSize.Medium,
                        variant = WantedChipContract.ChipVariant.Outlined,
                        isActive = m == minuteOfDay,
                        isEnable = enabled,
                        onClick = { onChange(m) },
                    )
                }
            }
        }
    }
    if (open) {
        val (isAm, h, m) = OnboardingLogic.toTwelveHour(minuteOfDay)
        TimeWheelDialog(
            isAm = isAm, hour12 = h, minute = m,
            onSelected = { am, hour, minute ->
                onChange(OnboardingLogic.fromTwelveHour(am, hour, minute))
                open = false
            },
            onDismiss = { open = false },
        )
    }
}

/** 알림 권한 상태와 요청 함수. Android 13 미만은 항상 허용으로 본다(앱 알림이 꺼져 있으면 false). */
internal class NotifyPermission(val granted: Boolean, val request: () -> Unit)

@Composable
internal fun rememberNotifyPermission(onResult: (Boolean) -> Unit = {}): NotifyPermission {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        granted = notificationsAllowed(context)
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = notificationsAllowed(context)
        // 두 번 거절했거나 시스템이 창을 띄우지 않은 경우: 앱 알림 설정으로 안내한다.
        val activity = context.findActivity()
        if (!ok && Build.VERSION.SDK_INT >= 33 && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) openNotificationSettings(context)
        onResult(granted)
    }
    return NotifyPermission(granted) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!notificationsAllowed(context)) {
            openNotificationSettings(context) // 권한은 있는데 앱 알림이 꺼져 있는 경우
        } else {
            onResult(true)
        }
    }
}

internal fun notificationsAllowed(context: Context): Boolean {
    val permitted = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
}

private fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}


/**
 * 알림 시각 고르기. Montage의 시간 휠은 분을 "0", "1"로 보여 주고 오전/오후를 영어로만 써서,
 * 같은 Montage 문자열 휠(WantedStringPicker)로 "오전/오후 · 시 · 00분" 휠을 직접 짠다.
 */
@androidx.compose.runtime.Composable
private fun TimeWheelDialog(isAm: Boolean, hour12: Int, minute: Int, onSelected: (Boolean, Int, Int) -> Unit, onDismiss: () -> Unit) {
    val c = com.wanted.android.wanted.design.theme.DesignSystemTheme.colors
    val t = com.wanted.android.wanted.design.theme.DesignSystemTheme.typography
    val ampm = listOf("오전", "오후")
    val hours = (1..12).map { it.toString() }
    val minutes = (0..59).map { it.toString().padStart(2, '0') }
    var am by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(isAm) }
    var h by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(hour12.coerceIn(1, 12)) }
    var m by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(minute.coerceIn(0, 59)) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                .background(c.backgroundNeutralPrimary)
                .padding(horizontal = 20.dp, vertical = 24.dp),
        ) {
            Text("알림 시각", style = t.headline1Bold, color = c.foregroundNeutralPrimary)
            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(16.dp))
            androidx.compose.foundation.layout.Row(
                androidx.compose.ui.Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                com.wanted.android.wanted.design.input.picker.numberpicker.WantedStringPicker(
                    itemList = ampm, modifier = androidx.compose.ui.Modifier.weight(1f), selectedIndex = if (am) 0 else 1,
                    onSelect = { i, _ -> am = i == 0 },
                )
                com.wanted.android.wanted.design.input.picker.numberpicker.WantedStringPicker(
                    itemList = hours, modifier = androidx.compose.ui.Modifier.weight(1f), selectedIndex = h - 1,
                    onSelect = { i, _ -> h = i + 1 },
                )
                Text(":", style = t.title3Bold, color = c.foregroundNeutralPrimary)
                com.wanted.android.wanted.design.input.picker.numberpicker.WantedStringPicker(
                    itemList = minutes, modifier = androidx.compose.ui.Modifier.weight(1f), selectedIndex = m,
                    onSelect = { i, _ -> m = i },
                )
            }
            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(20.dp))
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                WantedButton(text = "취소", modifier = androidx.compose.ui.Modifier.weight(1f), type = ButtonType.ASSISTIVE, variant = ButtonVariant.OUTLINED, onClick = onDismiss)
                WantedButton(text = "확인", modifier = androidx.compose.ui.Modifier.weight(1f), type = ButtonType.PRIMARY, variant = ButtonVariant.SOLID, onClick = { onSelected(am, h, m) })
            }
        }
    }
}


/** 격자 칸에서 한 줄로 보이게 긴 매체 이름은 흔히 쓰는 약칭으로. */
internal fun tileName(s: io.github.manig235.gloss.sources.Source): String = when (s.id) {
    "nyt" -> "NYT"
    "wsj" -> "WSJ"
    "wapo" -> "WaPo"
    "ft" -> "FT"
    else -> s.name.removePrefix("The ").removeSuffix(" News").let { if (s.id == "bbc") "BBC" else it }
}
