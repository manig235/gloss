package io.github.manig235.gloss.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.chip.WantedChipContract
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.input.input.control.CheckBoxState
import com.wanted.android.wanted.design.input.input.control.CheckBoxStyle
import com.wanted.android.wanted.design.input.input.control.WantedCheckBox
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.codex.CodexAuth
import io.github.manig235.gloss.home.Caption
import io.github.manig235.gloss.home.GlossCard
import io.github.manig235.gloss.home.GlossIcons
import io.github.manig235.gloss.home.HomeDebug
import io.github.manig235.gloss.ads.AdPrivacyRow
import io.github.manig235.gloss.ads.Ads
import io.github.manig235.gloss.home.NavRow
import io.github.manig235.gloss.home.ScreenPadding
import io.github.manig235.gloss.home.SectionGap
import io.github.manig235.gloss.home.SmallButton
import io.github.manig235.gloss.home.SourceBadge
import io.github.manig235.gloss.home.StatusBanner
import io.github.manig235.gloss.home.SwitchRow
import io.github.manig235.gloss.home.Tone
import io.github.manig235.gloss.onboarding.AccountBanner
import io.github.manig235.gloss.onboarding.LoginProgressCard
import io.github.manig235.gloss.onboarding.NotifyTimePicker
import io.github.manig235.gloss.onboarding.SourceGrid
import io.github.manig235.gloss.onboarding.TopicChips
import io.github.manig235.gloss.onboarding.rememberNotifyPermission
import io.github.manig235.gloss.reader.QuickTile
import io.github.manig235.gloss.review.DailyReminder
import io.github.manig235.gloss.sources.SourceCatalog
import io.github.manig235.gloss.update.UpdateChecker
import io.github.manig235.gloss.update.UpdateScheduler
import io.github.manig235.gloss.update.UpdateStore
import io.github.manig235.gloss.update.openDownload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Page(val title: String) { MAIN("설정"), SOURCES("매체"), TOPICS("주제") }

/** 설정: 읽을 기사(매체·주제) · 알림 · AI · 단어장 · 업데이트 · 앱 정보. 매체·주제는 같은 화면 안의 하위 페이지. */
@Composable
fun SettingsScreen(onBack: () -> Unit, onVocab: () -> Unit = {}) {
    var page by rememberSaveable { mutableStateOf(Page.MAIN) }
    val back = { if (page == Page.MAIN) onBack() else page = Page.MAIN }
    BackHandler(enabled = page != Page.MAIN) { page = Page.MAIN }
    val c = DesignSystemTheme.colors

    Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary).statusBarsPadding()) {
        TopBar(page.title, onBack = back)
        AnimatedContent(
            targetState = page,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
            modifier = Modifier.weight(1f),
            label = "settings-page",
        ) { p ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = ScreenPadding)
            ) {
                Spacer(Modifier.height(8.dp))
                when (p) {
                    Page.MAIN -> MainPage(onOpen = { page = it }, onVocab = onVocab)
                    Page.SOURCES -> SourcesPage()
                    Page.TOPICS -> TopicsPage()
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    val c = DesignSystemTheme.colors
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WantedTopAppBarIconButton(painter = painterResource(GlossIcons.arrowLeft), tint = c.foregroundNeutralPrimary, onClick = onBack)
        Spacer(Modifier.width(4.dp))
        Text(title, style = DesignSystemTheme.typography.headline1Bold, color = c.foregroundNeutralPrimary)
    }
}

/** 소제목 + 내용. */
@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, style = DesignSystemTheme.typography.label1Bold, color = DesignSystemTheme.colors.foregroundNeutralSecondary, modifier = Modifier.padding(start = 4.dp))
    Spacer(Modifier.height(10.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    Spacer(Modifier.height(SectionGap))
}

@Composable
private fun CardDivider() {
    HorizontalDivider(Modifier.padding(vertical = 4.dp), thickness = 1.dp, color = DesignSystemTheme.colors.lineNeutralTertiary)
}

// ---- 메인 ----------------------------------------------------------------------

@Composable
private fun MainPage(onOpen: (Page) -> Unit, onVocab: () -> Unit) {
    val settingsVersion by Graph.settings.version.collectAsState()
    val s = Graph.settings
    val selected = remember(settingsVersion) { s.selectedSources.mapNotNull { SourceCatalog.byId(it) }.sortedBy { SourceCatalog.sources.indexOf(it) } }
    val topics = remember(settingsVersion) { SourceCatalog.topics.filter { it.id in s.topics } }
    val overrides = remember(settingsVersion) { selected.count { s.hasTopicsOverride(it.id) } }

    Section("읽을 기사") {
        GlossCard(padding = 16.dp) {
            NavRow(
                title = "매체",
                value = if (selected.isEmpty()) "없음" else "${selected.size}곳",
                desc = selected.joinToString(", ") { it.name.removePrefix("The ") }.ifEmpty { "고른 매체가 없어요" },
            ) { onOpen(Page.SOURCES) }
            CardDivider()
            NavRow(
                title = "주제",
                value = if (topics.isEmpty()) "없음" else "${topics.size}개",
                desc = topics.joinToString(", ") { it.nameKo }.ifEmpty { "고른 주제가 없어요" } +
                    if (overrides > 0) " · 매체별 설정 ${overrides}곳" else "",
            ) { onOpen(Page.TOPICS) }
        }
    }
    NotifySection(settingsVersion)
    AiSection(settingsVersion)
    Section("단어장") {
        GlossCard {
            SwitchRow(
                "어려운 단어 자동 추가",
                "읽은 문단의 어려운 단어를 글(책은 장)마다 최대 10개 넣어요. 뺀 단어는 다시 넣지 않아요",
                remember(settingsVersion) { s.autoAdd },
            ) { s.autoAdd = it }
            CardDivider()
            NewPerDayRow(remember(settingsVersion) { s.newPerDay }) { s.newPerDay = it }
            CardDivider()
            NavRow(
                title = "단어장 열기",
                desc = "오른쪽 위에서 엑셀용 CSV로 내보내거나 카카오톡 등으로 공유할 수 있어요.",
                onClick = onVocab,
            )
        }
    }
    QuickTileSection()
    Section("책") {
        GlossCard {
            SwitchRow("성경 각주 표시", "본문에 작은 글자(a, b…)로 표시하고, 누르면 각주를 보여 줘요", remember(settingsVersion) { s.showBibleNotes }) {
                s.showBibleNotes = it
            }
        }
    }
    UpdateSection()
    AboutSection()
    DebugSection()
}

/** 복습에 하루 새로 나오는 단어 수(0 = 제한 없음). */
@Composable
private fun NewPerDayRow(value: Int, onChange: (Int) -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text("하루 새 단어", style = t.body1Medium, color = c.foregroundNeutralPrimary)
        Spacer(Modifier.height(2.dp))
        Caption("복습에 처음 나오는 단어 수예요. 나머지는 다음 날로 넘어가요.")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((n, label) in listOf(10 to "10개", 20 to "20개", 30 to "30개", 0 to "제한 없음")) {
                com.wanted.android.wanted.design.actions.chip.WantedChip(
                    text = label,
                    size = WantedChipContract.ChipSize.Medium,
                    variant = WantedChipContract.ChipVariant.Solid,
                    isActive = value == n,
                    onClick = { onChange(n) },
                )
            }
        }
    }
}

// ---- 다른 앱에서 ----------------------------------------------------------------------

/** 퀵 패널에 Gloss 버튼(reader/QuickTileService) 넣기: 안드로이드 13+는 시스템에 묻고, 그 아래는 직접 넣는 방법을 보여 준다. */
@Composable
private fun QuickTileSection() {
    val context = LocalContext.current
    var result by remember { mutableStateOf<String?>(null) }
    var howTo by remember { mutableStateOf(false) }
    Section("다른 앱에서") {
        GlossCard {
            NavRow(
                title = "퀵 패널에 Gloss 버튼 넣기",
                value = result,
                desc = "영어 단어를 복사하고 이 버튼을 누르면 보던 화면 위에 뜻이 떠요.",
            ) {
                if (Build.VERSION.SDK_INT >= 33) {
                    QuickTile.requestAdd(context) { code ->
                        val msg = QuickTile.resultMessage(code)
                        result = msg
                        Toast.makeText(context, "퀵 패널에 $msg", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    howTo = true
                }
            }
        }
    }
    if (howTo) {
        InfoDialog("퀵 패널에 버튼 넣기", onDismiss = { howTo = false }) {
            Text(QuickTile.HOW_TO_ADD, style = DesignSystemTheme.typography.body2Regular, color = DesignSystemTheme.colors.foregroundNeutralSecondary)
        }
    }
}

// ---- 알림 ----------------------------------------------------------------------

@Composable
private fun NotifySection(settingsVersion: Long) {
    val context = LocalContext.current
    val s = Graph.settings
    val enabled = remember(settingsVersion) { s.notifyEnabled }
    val minute = remember(settingsVersion) { s.notifyMinuteOfDay }
    val permission = rememberNotifyPermission()
    Section("알림") {
        GlossCard {
            SwitchRow("매일 알림", "오늘의 기사와 복습할 단어 수를 알려 드려요", enabled) {
                s.notifyEnabled = it
                DailyReminder.schedule(context)
                if (it && !permission.granted) permission.request()
            }
            CardDivider()
            NotifyTimePicker(minute, onChange = { s.notifyMinuteOfDay = it; DailyReminder.schedule(context) }, enabled = enabled, showPresets = false, compact = true)
            if (enabled && !permission.granted) {
                Spacer(Modifier.height(12.dp))
                StatusBanner("알림 권한이 꺼져 있어서 알림이 오지 않아요", Tone.CAUTION)
                Spacer(Modifier.height(10.dp))
                SmallButton("알림 허용하기", onClick = permission.request)
            }
        }
    }
}

// ---- AI ----------------------------------------------------------------------

@Composable
private fun AiSection(settingsVersion: Long) {
    val context = LocalContext.current
    val auth by CodexAuth.state.collectAsState()
    val model = remember(settingsVersion) { Graph.settings.model }
    var models by remember { mutableStateOf<List<CodexAuth.ModelOption>>(emptyList()) }
    var loadingModels by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { CodexAuth.refresh(context) }
    LaunchedEffect(auth is CodexAuth.State.LoggedIn) {
        if (auth is CodexAuth.State.LoggedIn) {
            loadingModels = true
            models = runCatching { CodexAuth.models(context) }.getOrDefault(emptyList())
            loadingModels = false
        }
    }
    Section("AI") {
        GlossCard {
            Text("ChatGPT 계정", style = DesignSystemTheme.typography.body1Medium, color = DesignSystemTheme.colors.foregroundNeutralPrimary)
            Spacer(Modifier.height(2.dp))
            Caption("단어 해설은 이 폰에서 내 ChatGPT 계정으로 실행돼요. 기사 문단만 OpenAI로 보내요.")
            Spacer(Modifier.height(12.dp))
            when (val a = auth) {
                is CodexAuth.State.InProgress -> {
                    LoginProgressCard(a, onCard = false)
                    Spacer(Modifier.height(10.dp))
                    SmallButton("취소") { CodexAuth.cancelLogin(context) }
                }
                is CodexAuth.State.LoggedIn -> {
                    AccountBanner(a)
                    Spacer(Modifier.height(10.dp))
                    SmallButton("로그아웃") { CodexAuth.logout(context) }
                }
                else -> {
                    AccountBanner(a, onCard = true)
                    Spacer(Modifier.height(10.dp))
                    SmallButton("ChatGPT로 로그인", primary = true) { CodexAuth.startLogin(context) }
                }
            }
        }
        GlossCard {
            Text("모델", style = DesignSystemTheme.typography.body1Medium, color = DesignSystemTheme.colors.foregroundNeutralPrimary)
            Spacer(Modifier.height(2.dp))
            Caption("다음 분석부터 적용돼요. 잘 모르겠으면 자동을 쓰세요.")
            Spacer(Modifier.height(8.dp))
            ModelOptionRow("자동 (가장 빠른 모델)", "쓸 수 있는 모델 중 가장 빠른 것을 낮은 추론 강도로 써요", model == null) {
                Graph.settings.model = null
            }
            when {
                loadingModels -> Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    WantedCircularProgressIndicator(Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Caption("모델 목록을 불러오는 중이에요…")
                }
                models.isEmpty() -> Caption(
                    if (auth is CodexAuth.State.LoggedIn) "고를 수 있는 다른 모델이 아직 없어요." else "로그인하면 다른 모델도 고를 수 있어요.",
                    Modifier.padding(top = 6.dp, start = 36.dp),
                )
                else -> for (m in models) {
                    ModelOptionRow(m.displayName, if (m.isDefault) "계정 기본 모델" else null, model == m.id) { Graph.settings.model = m.id }
                }
            }
            if (model != null && models.isNotEmpty() && models.none { it.id == model }) {
                ModelOptionRow(model, "지금은 쓸 수 없는 모델이에요", true) {}
            }
        }
    }
}

@Composable
private fun ModelOptionRow(title: String, desc: String?, selected: Boolean, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WantedCheckBox(
            onCheckedChange = { onClick() },
            style = CheckBoxStyle.Radio,
            checkState = if (selected) CheckBoxState.Checked else CheckBoxState.Unchecked,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = t.body2Bold, color = c.foregroundNeutralPrimary)
            if (desc != null) Text(desc, style = t.caption1Regular, color = c.foregroundNeutralSecondary)
        }
    }
}

// ---- 업데이트 ----------------------------------------------------------------------

@Composable
private fun UpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { UpdateStore(context) }
    var alerts by remember { mutableStateOf(store.enabled) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val tick = UpdateChecker.checkedTick.intValue
    val current = remember { UpdateChecker.currentVersion(context) ?: "?" }
    val available = remember(tick, checking) {
        store.latest?.takeIf { io.github.manig235.gloss.update.UpdateLogic.isNewer(it.tag, current) && it.downloadUrl != null }
    }
    Section("업데이트") {
        GlossCard {
            SwitchRow("업데이트 알림", "새 버전이 나오면 알려 드려요. GitHub에 최신 버전만 물어봐요.", alerts) {
                alerts = it
                store.enabled = it
                UpdateScheduler.apply(context)
            }
            CardDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("현재 버전 $current", style = DesignSystemTheme.typography.body1Medium, color = DesignSystemTheme.colors.foregroundNeutralPrimary)
                    val line = when {
                        available != null -> "새 버전 ${available.version}을 받을 수 있어요"
                        else -> result
                    }
                    if (line != null) Caption(line)
                }
                if (available != null) {
                    SmallButton("받기", primary = true) { openDownload(context, available.downloadUrl!!) }
                } else {
                    SmallButton(if (checking) "확인 중…" else "확인", enabled = !checking) {
                        checking = true
                        result = null
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) { UpdateChecker.check(context, notify = false) }
                            result = when (outcome) {
                                is UpdateChecker.Outcome.Available -> null
                                is UpdateChecker.Outcome.UpToDate -> "최신 버전이에요"
                                is UpdateChecker.Outcome.Failed -> "확인하지 못했어요 · ${outcome.reason}"
                            }
                            checking = false
                        }
                    }
                }
            }
        }
    }
}

// ---- 앱 정보 ----------------------------------------------------------------------

@Composable
private fun AboutSection() {
    val context = LocalContext.current
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    var dialog by remember { mutableStateOf<String?>(null) }
    val version = remember { UpdateChecker.currentVersion(context) ?: "?" }
    Section("앱 정보") {
        GlossCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge("gloss", 40.dp, fallbackName = "Gloss")
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Gloss", style = t.body1Bold, color = c.foregroundNeutralPrimary)
                    Caption("버전 $version")
                }
            }
            Spacer(Modifier.height(10.dp))
            Caption("영문 기사로 단어를 공부하는 무료 오픈소스 앱이에요. 개발자 서버가 없고, 단어장과 기사는 이 폰에만 저장돼요.")
            if (Ads.ENABLED) Caption("홈과 단어장 아래에 Google 광고(AdMob)가 나와요. 광고는 기사·단어장 내용을 받지 않아요.")
            Spacer(Modifier.height(6.dp))
            NavRow("오픈소스 라이선스", value = Licenses.APP_LICENSE) { dialog = "license" }
            CardDivider()
            NavRow("제3자 고지") { dialog = "notices" }
            CardDivider()
            NavRow("소스 코드", value = "GitHub") {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Licenses.REPO_URL))) }
            }
            AdPrivacyRow(divider = { CardDivider() })
        }
    }
    when (dialog) {
        "license" -> InfoDialog("오픈소스 라이선스", onDismiss = { dialog = null }) {
            Text(Licenses.APP_LICENSE_TEXT, style = t.body2Regular, color = c.foregroundNeutralSecondary)
        }
        "notices" -> InfoDialog("제3자 고지", onDismiss = { dialog = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (n in Licenses.thirdParty + Ads.notices) {
                    Column {
                        Text(n.name, style = t.body2Bold, color = c.foregroundNeutralPrimary)
                        Text("${n.owner} · ${n.license}", style = t.caption1Regular, color = c.foregroundNeutralSecondary)
                    }
                }
                Caption("전체 고지문은 저장소의 docs/THIRD_PARTY.md에 있어요.")
            }
        }
    }
}

@Composable
private fun InfoDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val c = DesignSystemTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.backgroundNeutralPrimary,
        title = { Text(title, style = DesignSystemTheme.typography.headline2Bold, color = c.foregroundNeutralPrimary) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { WantedTextButton(text = "닫기", onClick = onDismiss) },
    )
}

// ---- 개발자(디버그 빌드만) ------------------------------------------------------------

@Composable
private fun DebugSection() {
    val context = LocalContext.current
    if (!remember { HomeDebug.isDebuggable(context) }) return
    var fake by remember { mutableStateOf(HomeDebug.enabled(context)) }
    Section("개발자") {
        GlossCard {
            SwitchRow("가짜 데이터로 홈 보기", "디버그 빌드에서만 보여요. 오늘의 기사·최근 기사·복습 수를 예시로 채워요.", fake) {
                fake = it
                HomeDebug.setEnabled(context, it)
            }
        }
    }
}

// ---- 매체 페이지 ----------------------------------------------------------------------

@Composable
private fun SourcesPage() {
    val context = LocalContext.current
    val s = Graph.settings
    var selected by remember { mutableStateOf(s.selectedSources) }
    Caption("오늘의 기사를 고를 매체예요. 구독 매체는 기사를 처음 열 때 앱 안에서 한 번 로그인해요.", Modifier.padding(horizontal = 4.dp))
    Spacer(Modifier.height(16.dp))
    SourceGrid(selected, onToggle = { id ->
        val next = if (id in selected) selected - id else selected + id
        if (next.isEmpty()) {
            Toast.makeText(context, "한 곳 이상은 남겨 주세요", Toast.LENGTH_SHORT).show()
        } else {
            selected = next
            s.selectedSources = next
        }
    })
}

// ---- 주제 페이지 ----------------------------------------------------------------------

@Composable
private fun TopicsPage() {
    val context = LocalContext.current
    val s = Graph.settings
    val settingsVersion by s.version.collectAsState()
    val common = remember(settingsVersion) { s.topics }
    val sources = remember(settingsVersion) { s.selectedSources.mapNotNull { SourceCatalog.byId(it) }.sortedBy { SourceCatalog.sources.indexOf(it) } }
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography

    Section("공통 주제") {
        Caption("모든 매체에 쓰는 주제예요.", Modifier.padding(horizontal = 4.dp))
        TopicChips(common, onToggle = { id ->
            val next = if (id in common) common - id else common + id
            if (next.isEmpty()) Toast.makeText(context, "하나 이상은 남겨 주세요", Toast.LENGTH_SHORT).show() else s.topics = next
        })
    }
    if (sources.isEmpty()) return
    Section("매체별 주제") {
        Caption("매체마다 다른 주제를 받고 싶을 때만 바꿔요.", Modifier.padding(horizontal = 4.dp))
        for (src in sources) {
            val custom = s.hasTopicsOverride(src.id)
            val own = s.topicsFor(src.id)
            // 피드가 있는 주제만 보인다(아직 피드가 정해지지 않은 매체는 전부).
            val available = SourceCatalog.topics.filter { src.feeds.isEmpty() || it.id in src.feeds }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.surfaceNeutralSecondary)
                    .then(if (custom) Modifier.border(BorderStroke(1.dp, c.lineNeutralSecondary), RoundedCornerShape(16.dp)) else Modifier)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceBadge(src.id, 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(src.name.removePrefix("The "), style = t.body1Bold, color = c.foregroundNeutralPrimary)
                        Text(
                            if (custom) "이 매체만의 주제를 써요" else "공통 주제를 따라요 · 켜면 따로 골라요",
                            style = t.caption1Regular,
                            color = c.foregroundNeutralSecondary,
                        )
                    }
                    WantedCheckBox(
                        onCheckedChange = { on -> s.setTopicsFor(src.id, if (on) (common.intersect(available.map { it.id }.toSet()).ifEmpty { common }) else null) },
                        style = CheckBoxStyle.Switch,
                        checkState = if (custom) CheckBoxState.Checked else CheckBoxState.Unchecked,
                    )
                }
                if (custom) {
                    Spacer(Modifier.height(12.dp))
                    TopicChips(
                        own,
                        topics = available,
                        size = WantedChipContract.ChipSize.Medium,
                        onToggle = { id ->
                            val next = if (id in own) own - id else own + id
                            if (next.isEmpty()) Toast.makeText(context, "하나 이상은 남겨 주세요", Toast.LENGTH_SHORT).show()
                            else s.setTopicsFor(src.id, next)
                        },
                    )
                }
            }
        }
    }
}
