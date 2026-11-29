package io.github.manig235.gloss.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.navigations.progressindicator.WantedLinearProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.codex.CodexAuth
import io.github.manig235.gloss.home.Caption
import io.github.manig235.gloss.home.GlossCard
import io.github.manig235.gloss.home.GlossIcon
import io.github.manig235.gloss.home.GlossIcons
import io.github.manig235.gloss.home.PrimaryButton
import io.github.manig235.gloss.home.QuietButton
import io.github.manig235.gloss.home.StatusBanner
import io.github.manig235.gloss.home.Tone
import io.github.manig235.gloss.review.DailyReminder
import androidx.compose.ui.res.painterResource

/**
 * 첫 실행 안내. 단계마다 고른 값은 바로 [Graph.settings]에 저장하므로(뒤로 가도, 앱을 다시 켜도 남는다)
 * 마지막에는 완료 표시·알림 예약만 한다.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val settings = Graph.settings
    var step by rememberSaveable { mutableStateOf(Step.WELCOME) }
    var sources by remember { mutableStateOf(settings.selectedSources) }
    var topics by remember { mutableStateOf(settings.topics) }
    var minute by remember { mutableIntStateOf(settings.notifyMinuteOfDay) }
    val auth by CodexAuth.state.collectAsState()

    LaunchedEffect(Unit) { CodexAuth.refresh(context) }

    fun goBack() {
        if (step == Step.LOGIN && auth is CodexAuth.State.InProgress) CodexAuth.cancelLogin(context)
        OnboardingLogic.previous(step)?.let { step = it }
    }
    fun goNext() { OnboardingLogic.next(step)?.let { step = it } }
    fun finish() {
        if (auth is CodexAuth.State.InProgress) CodexAuth.cancelLogin(context)
        settings.onboardingDone = true
        DailyReminder.schedule(context)
        onDone()
    }

    BackHandler(enabled = step != Step.WELCOME) { goBack() }

    Column(
        Modifier
            .fillMaxSize()
            .background(DesignSystemTheme.colors.backgroundNeutralPrimary)
            .systemBarsPadding()
    ) {
        TopProgress(step, onBack = ::goBack)
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(260)) { it / 6 * dir } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it / 6 * dir } + fadeOut(tween(120)))
            },
            modifier = Modifier.weight(1f),
            label = "onboarding-step",
        ) { s ->
            when (s) {
                Step.WELCOME -> WelcomeStep(onStart = ::goNext)
                Step.SOURCES -> SourcesStep(sources, onToggle = { id ->
                    sources = if (id in sources) sources - id else sources + id
                    settings.selectedSources = sources
                }, onNext = ::goNext)
                Step.TOPICS -> TopicsStep(topics, onToggle = { id ->
                    topics = if (id in topics) topics - id else topics + id
                    settings.topics = topics
                }, onNext = ::goNext)
                Step.NOTIFY -> NotifyStep(
                    minute = minute,
                    onMinute = { minute = it; settings.notifyMinuteOfDay = it },
                    onNext = { enabled -> settings.notifyEnabled = enabled; goNext() },
                )
                Step.LOGIN -> LoginStep(auth, onFinish = ::finish)
            }
        }
    }
}

@Composable
private fun TopProgress(step: Step, onBack: () -> Unit) {
    val c = DesignSystemTheme.colors
    // 환영 화면은 진행 막대 없이 여백만(뒤로 갈 곳도 없다).
    if (step == Step.WELCOME) {
        Spacer(Modifier.height(24.dp))
        return
    }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (step != Step.WELCOME) {
                WantedTopAppBarIconButton(
                    painter = painterResource(GlossIcons.arrowLeft),
                    tint = c.foregroundNeutralPrimary,
                    onClick = onBack,
                )
            }
        }
        Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            if (step != Step.WELCOME) {
                WantedLinearProgressIndicator(currentProgress = OnboardingLogic.progress(step), modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.width(48.dp))
    }
}

// ---- 공통 틀 ----------------------------------------------------------------

@Composable
private fun StepFrame(
    title: String,
    subtitle: String? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    bottom: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            header?.invoke(this)
            Text(title, style = t.title2Bold, color = c.foregroundNeutralPrimary)
            if (subtitle != null) {
                Spacer(Modifier.height(8.dp))
                Text(subtitle, style = t.body1ReadingRegular, color = c.foregroundNeutralSecondary)
            }
            Spacer(Modifier.height(28.dp))
            content()
            Spacer(Modifier.height(24.dp))
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = bottom,
        )
    }
}

// ---- 1. 환영 ----------------------------------------------------------------

@Composable
private fun WelcomeStep(onStart: () -> Unit) {
    val c = DesignSystemTheme.colors
    StepFrame(
        title = "영어 기사를 읽으며\n단어를 쌓아요",
        subtitle = "매일 아침 한 편, 모르는 단어는 눌러서 바로 확인하고 그 문장 그대로 복습해요.",
        header = {
            Text(
                "Gloss",
                style = DesignSystemTheme.typography.title1Bold.copy(fontFamily = FontFamily.Serif, fontSize = 40.sp, lineHeight = 44.sp),
                color = c.foregroundNeutralPrimary,
            )
            Spacer(Modifier.height(20.dp))
            DemoCard()
            Spacer(Modifier.height(32.dp))
        },
        bottom = { PrimaryButton("시작하기", onClick = onStart) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            FeatureRow(GlossIcons.document, "오늘의 기사", "고른 매체·주제에서 매일 한 편을 골라 드려요")
            FeatureRow(GlossIcons.sparkle, "눌러서 뜻 보기", "문맥에 맞는 뜻이 뜨고 단어장에 자동으로 쌓여요")
            FeatureRow(GlossIcons.history, "그 문장으로 복습", "잊을 때쯤, 처음 만난 기사 문장으로 다시 물어봐요")
        }
        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlossIcon(GlossIcons.lock, c.foregroundNeutralTertiary, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Caption("서버 없이 이 폰 안에서만 동작해요 · 오픈소스", color = c.foregroundNeutralTertiary)
        }
    }
}

/** 앱이 하는 일을 한눈에: 기사 문장 속 단어를 누르면 뜻이 뜨는 모습. */
@Composable
private fun DemoCard() {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val underline = c.lineBrandPrimary
    GlossCard(padding = 20.dp) {
        Text(
            buildAnnotatedString {
                append("New rules aim to ")
                withStyle(SpanStyle(color = c.foregroundBrandPrimary, fontWeight = FontWeight.SemiBold)) { append("curb") }
                append(" plastic waste in the city’s rivers.")
            },
            style = t.body1ReadingRegular.copy(fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 28.sp),
            color = c.foregroundNeutralPrimary,
        )
        Spacer(Modifier.height(14.dp))
        // 단어 팝업 모양(앱의 읽기 화면을 단순화)
        Column(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(c.backgroundNeutralPrimary)
                .drawBehind {
                    drawLine(underline, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 3.dp.toPx())
                }
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("curb", style = t.headline1Bold, color = c.foregroundNeutralPrimary)
                Spacer(Modifier.width(8.dp))
                Text("v.", style = t.caption1Regular.copy(fontStyle = FontStyle.Italic), color = c.foregroundNeutralTertiary, modifier = Modifier.offset(y = (-2).dp))
                Spacer(Modifier.width(6.dp))
                Text("/kɜːrb/", style = t.caption1Regular, color = c.foregroundNeutralTertiary, modifier = Modifier.offset(y = (-2).dp))
            }
            Spacer(Modifier.height(2.dp))
            Text("억제하다, 줄이다", style = t.body2Medium, color = c.foregroundNeutralPrimary)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlossIcon(GlossIcons.circleCheckFill, c.foregroundPositivePrimary, size = 14.dp)
                Spacer(Modifier.width(4.dp))
                Text("단어장에 저장됨", style = t.caption2Medium, color = c.foregroundNeutralSecondary)
            }
        }
    }
}

@Composable
private fun FeatureRow(icon: Int, title: String, desc: String) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceBrandSubtle),
            contentAlignment = Alignment.Center,
        ) { GlossIcon(icon, c.foregroundBrandPrimary, size = 22.dp) }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = t.body1Bold, color = c.foregroundNeutralPrimary)
            Spacer(Modifier.height(2.dp))
            Text(desc, style = t.body2Regular, color = c.foregroundNeutralSecondary)
        }
    }
}

// ---- 2. 매체 ----------------------------------------------------------------

@Composable
private fun SourcesStep(selected: Set<String>, onToggle: (String) -> Unit, onNext: () -> Unit) {
    val ok = OnboardingLogic.canProceed(Step.SOURCES, selected, emptySet())
    StepFrame(
        title = "어떤 매체를 읽을까요?",
        subtitle = "여러 곳을 골라도 좋아요. 언제든 설정에서 바꿀 수 있어요.",
        bottom = {
            PrimaryButton(if (ok) "${selected.size}곳 선택 · 다음" else "다음", enabled = ok, onClick = onNext)
            if (!ok) Caption("한 곳 이상 골라 주세요", Modifier.padding(top = 6.dp))
        },
    ) {
        SourceGrid(selected, onToggle)
        Spacer(Modifier.height(16.dp))
        Caption("구독 매체는 기사를 처음 열 때 앱 안 브라우저에서 한 번 로그인해요.")
    }
}

// ---- 3. 주제 ----------------------------------------------------------------

@Composable
private fun TopicsStep(selected: Set<String>, onToggle: (String) -> Unit, onNext: () -> Unit) {
    val ok = OnboardingLogic.canProceed(Step.TOPICS, emptySet(), selected)
    StepFrame(
        title = "관심 있는 주제를\n골라 주세요",
        subtitle = "고른 매체의 이 주제 기사 중에서 매일 골라 드려요. 매체마다 다르게 하고 싶으면 설정에서 바꿀 수 있어요.",
        bottom = {
            PrimaryButton("다음", enabled = ok, onClick = onNext)
            if (!ok) Caption("하나 이상 골라 주세요", Modifier.padding(top = 6.dp))
        },
    ) {
        TopicChips(selected, onToggle)
        Spacer(Modifier.height(20.dp))
        Caption("처음에는 두세 개를 추천해요. 많이 고를수록 고를 기사가 늘어나요.")
    }
}

// ---- 4. 알림 ----------------------------------------------------------------

@Composable
private fun NotifyStep(minute: Int, onMinute: (Int) -> Unit, onNext: (enabled: Boolean) -> Unit) {
    // "다음"을 눌렀을 때 권한이 없으면 한 번 묻고, 결과와 상관없이 넘어간다(거절해도 설정에서 다시 켤 수 있다).
    var asking by remember { mutableStateOf(false) }
    val permission = rememberNotifyPermission { if (asking) { asking = false; onNext(true) } }
    StepFrame(
        title = "언제 알려 드릴까요?",
        subtitle = "매일 이 시간에 오늘의 기사와 복습할 단어 수를 알려 드려요.",
        bottom = {
            PrimaryButton("다음", onClick = {
                if (permission.granted) onNext(true) else { asking = true; permission.request() }
            })
            QuietButton("알림 없이 할게요", onClick = { onNext(false) })
        },
    ) {
        NotifyTimePicker(minute, onMinute)
        Spacer(Modifier.height(20.dp))
        if (permission.granted) {
            StatusBanner("알림이 허용돼 있어요", Tone.POSITIVE)
        } else {
            StatusBanner("다음을 누르면 알림 권한을 물어봐요", Tone.NEUTRAL)
        }
    }
}

// ---- 5. ChatGPT 로그인 -----------------------------------------------------------

@Composable
private fun LoginStep(auth: CodexAuth.State, onFinish: () -> Unit) {
    val context = LocalContext.current
    val c = DesignSystemTheme.colors
    StepFrame(
        title = "ChatGPT 계정을\n연결해요",
        subtitle = "단어 뜻과 문장 해설은 AI가 만들어요. AI는 이 폰에서 내 ChatGPT 계정으로 실행돼요.",
        bottom = {
            when (auth) {
                is CodexAuth.State.LoggedIn -> PrimaryButton("시작하기", onClick = onFinish)
                is CodexAuth.State.InProgress -> {
                    QuietButton("취소", onClick = { CodexAuth.cancelLogin(context) })
                }
                else -> {
                    PrimaryButton("ChatGPT로 로그인", onClick = { CodexAuth.startLogin(context) })
                    QuietButton("나중에 할게요", onClick = onFinish)
                }
            }
        },
    ) {
        when (auth) {
            is CodexAuth.State.InProgress -> LoginProgressCard(auth)
            is CodexAuth.State.LoggedIn -> {
                AccountBanner(auth)
                Spacer(Modifier.height(12.dp))
                Caption("이제 오늘의 기사를 골라 드릴게요.")
            }
            else -> {
                GlossCard(padding = 20.dp) {
                    Bullet(GlossIcons.mobile, "서버 없이 폰에서", "개발자 서버를 거치지 않아요. 기사 문단만 OpenAI로 보내 해설을 받아요.")
                    Spacer(Modifier.height(16.dp))
                    Bullet(GlossIcons.sparkle, "추가 요금 없음", "별도 API 요금 없이 내 ChatGPT 플랜 사용량 안에서 써요.")
                    Spacer(Modifier.height(16.dp))
                    Bullet(GlossIcons.lock, "로그인 정보는 이 폰에만", "암호화해서 저장하고, 설정에서 언제든 로그아웃할 수 있어요.")
                }
                if (auth is CodexAuth.State.Error) {
                    Spacer(Modifier.height(12.dp))
                    AccountBanner(auth)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "로그인하지 않아도 기사는 읽을 수 있어요. 단어 해설은 로그인한 뒤부터 보여요.",
                    style = DesignSystemTheme.typography.caption1Regular,
                    color = c.foregroundNeutralTertiary,
                    textAlign = TextAlign.Start,
                )
            }
        }
    }
}

@Composable
private fun Bullet(icon: Int, title: String, desc: String) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(verticalAlignment = Alignment.Top) {
        GlossIcon(icon, c.foregroundBrandPrimary, size = 20.dp, modifier = Modifier.padding(top = 1.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = t.body2Bold, color = c.foregroundNeutralPrimary)
            Spacer(Modifier.height(2.dp))
            Text(desc, style = t.body2Regular, color = c.foregroundNeutralSecondary)
        }
    }
}
