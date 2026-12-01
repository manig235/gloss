package io.github.manig235.gloss.home

import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.input.textinput.textfield.WantedTextField
import com.wanted.android.wanted.design.input.segmentedcontrol.WantedSegmentedControl
import com.wanted.android.wanted.design.input.segmentedcontrol.WantedSegmentedDefaults
import io.github.manig235.gloss.books.booksTab
import com.wanted.android.wanted.design.loading.pulltorefresh.WantedPullToRefreshBox
import com.wanted.android.wanted.design.loading.skeleton.WantedSkeletonRectangle
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ads.AdBanner
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.sources.FeedItem
import io.github.manig235.gloss.sources.Source
import io.github.manig235.gloss.sources.SourceCatalog
import io.github.manig235.gloss.sources.TodayPicks
import io.github.manig235.gloss.sources.TodayRepository
import io.github.manig235.gloss.update.UpdateChecker
import io.github.manig235.gloss.update.UpdatePrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime

/** 오늘의 기사 칸의 상태. */
private sealed interface TodayUi {
    data object Loading : TodayUi
    data object NoSources : TodayUi
    data class Ready(val picks: TodayPicks) : TodayUi
    /** 받아 왔지만 고를 기사가 없다(모두 읽었거나 피드가 비었다). */
    data object Empty : TodayUi
    data class Failed(val offline: Boolean) : TodayUi
}

/**
 * 홈: 인사 → 복습 → 오늘의 기사(대표 + 후보) → 최근 읽은 기사 → 직접 고르기(매체 홈·링크 붙여넣기).
 * 숫자(복습 수·최근 기사)는 DB 버전 흐름을 관찰해서 다시 읽는다.
 */
@Composable
fun HomeScreen(
    onOpenArticle: (Long) -> Unit,
    onOpenUrl: (String) -> Unit,
    onReview: () -> Unit,
    onVocab: () -> Unit,
    onSettings: () -> Unit,
    onOpenBook: (String) -> Unit = {},
    onReadBook: (String) -> Unit = {},
    onBible: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = DesignSystemTheme.colors

    val settingsVersion by Graph.settings.version.collectAsState()
    val articlesVersion by Graph.db.articlesVersion.collectAsState()
    val cardsVersion by Graph.db.cardsVersion.collectAsState()
    // 앱으로 돌아올 때마다(시간이 지나 복습할 단어가 늘었을 수 있다) 다시 읽는다.
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumeTick++
        onPauseOrDispose { }
    }
    val fake = remember(resumeTick) { HomeDebug.enabled(context) }

    val selectedSources = remember(settingsVersion) {
        Graph.settings.selectedSources.mapNotNull { SourceCatalog.byId(it) }.sortedBy { SourceCatalog.sources.indexOf(it) }
    }
    val due by produceState(0, cardsVersion, resumeTick, fake) {
        value = if (fake) HomeDebug.FAKE_DUE else withContext(Dispatchers.IO) { runCatching { io.github.manig235.gloss.review.ReviewRepo.dueCount() }.getOrDefault(0) }
    }
    val recent by produceState(emptyList<Article>(), articlesVersion, fake) {
        value = if (fake) HomeDebug.recent() else withContext(Dispatchers.IO) { runCatching { Graph.articles.recent(5) }.getOrDefault(emptyList()) }
    }

    var today by remember { mutableStateOf<TodayUi>(TodayUi.Loading) }
    var refreshing by remember { mutableStateOf(false) }

    suspend fun load(refresh: Boolean) {
        if (fake) { today = TodayUi.Ready(HomeDebug.today()); return }
        if (selectedSources.isEmpty()) { today = TodayUi.NoSources; return }
        if (!refresh) TodayRepository.cached()?.takeIf { it.hasAny() }?.let { today = TodayUi.Ready(it) }
        val result = withContext(Dispatchers.IO) { runCatching { TodayRepository.today(refresh) } }
        today = result.fold(
            onSuccess = { if (it.hasAny()) TodayUi.Ready(it) else TodayUi.Empty },
            onFailure = { if (today is TodayUi.Ready && !refresh) today else TodayUi.Failed(offline = !isOnline(context)) },
        )
    }
    fun refresh() {
        if (refreshing) return
        scope.launch {
            refreshing = true
            try { load(refresh = true) } finally { refreshing = false }
        }
    }
    LaunchedEffect(selectedSources, fake) { load(refresh = false) }
    LaunchedEffect(Unit) { UpdateChecker.maybeCheckOnStart(context) }

    var pasteOpen by remember { mutableStateOf(false) }
    // 위 전환 탭 [기사 | 책]. 마지막 탭을 기억한다.
    var tab by remember { mutableIntStateOf(Graph.settings.homeTab) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val books by io.github.manig235.gloss.books.rememberBooksHome(resumeTick)
    val openArticle: (Article) -> Unit = { a -> if (a.id > 0) onOpenArticle(a.id) else onOpenUrl(a.url) }

    Column(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary)) {
        Box(Modifier.weight(1f)) {
            // 당겨서 새로 고침은 기사 탭에만(책 탭은 새로 고칠 것이 없어 표시도 띄우지 않는다).
            val list: @Composable () -> Unit = {
                val bars = WindowInsets.systemBars.asPaddingValues()
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(top = bars.calculateTopPadding(), bottom = bars.calculateBottomPadding() + 32.dp),
                ) {
                    item("header") { Header(onVocab = onVocab, onSettings = onSettings) }
                    item("tabs") {
                        WantedSegmentedControl(
                            listOf("기사", "책"),
                            tab,
                            Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
                            WantedSegmentedDefaults.SegmentedSize.Medium,
                            { tab = it; Graph.settings.homeTab = it },
                        )
                        Spacer(Modifier.height(20.dp))
                    }
                    if (tab == 1) {
                        item("review-books") {
                            if (due > 0) {
                                ReviewCard(due, onReview, Modifier.padding(horizontal = ScreenPadding))
                                Spacer(Modifier.height(SectionGap))
                            }
                        }
                        booksTab(books, onDetail = onOpenBook, onRead = onReadBook, onBible = onBible)
                        return@LazyColumn
                    }
                    item("review") {
                        ReviewCard(due, onReview, Modifier.padding(horizontal = ScreenPadding))
                        Spacer(Modifier.height(SectionGap))
                    }
                    item("today-title") {
                        TodayTitle(today, refreshing, onRefresh = ::refresh)
                    }
                    todaySection(today, onOpenUrl = onOpenUrl, onRetry = ::refresh, onPickSources = onSettings)
                    if (recent.isNotEmpty()) {
                        item("recent-title") {
                            Spacer(Modifier.height(SectionGap))
                            SectionTitle("최근 읽은 기사", Modifier.padding(horizontal = ScreenPadding))
                            Spacer(Modifier.height(4.dp))
                        }
                        items(recent, key = { "recent-${it.id}-${it.url}" }) { a -> RecentRow(a) { openArticle(a) } }
                    }
                    item("browse") {
                        Spacer(Modifier.height(SectionGap))
                        BrowseSection(
                            sources = selectedSources.ifEmpty { SourceCatalog.sources },
                            onOpenSource = { onOpenUrl(it.homepage) },
                            onPaste = { pasteOpen = true },
                        )
                    }
                }
            }
            if (tab == 0) WantedPullToRefreshBox(isRefreshing = refreshing, onRefresh = ::refresh, modifier = Modifier.fillMaxSize()) { list() }
            else Box(Modifier.fillMaxSize()) { list() }
            // 스크롤한 글이 상태 표시줄 글자와 겹치지 않게 그 높이만큼 배경색으로 덮는다.
            Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(c.backgroundNeutralPrimary))
        }
        // 광고 빌드만: 화면 아래 고정 배너(광고를 받았을 때만 자리를 차지한다).
        AdBanner()
    }

    if (pasteOpen) PasteUrlDialog(onDismiss = { pasteOpen = false }, onOpen = { pasteOpen = false; onOpenUrl(it) })
    UpdatePrompt()
}

private fun TodayPicks.hasAny() = featured != null || others.isNotEmpty()

private fun isOnline(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}.getOrDefault(true)

// ---- 머리 --------------------------------------------------------------------

@Composable
private fun Header(onVocab: () -> Unit, onSettings: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val now = remember { LocalDate.now() to LocalTime.now().hour }
    Row(
        Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 12.dp, top = 12.dp, bottom = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(HomeLogic.dateLabel(now.first), style = t.label1Medium, color = c.foregroundNeutralSecondary)
            Spacer(Modifier.height(2.dp))
            Text(HomeLogic.greeting(now.second), style = t.title2Bold, color = c.foregroundNeutralPrimary)
        }
        HeaderIcon(GlossIcons.book, "단어장", onVocab)
        HeaderIcon(GlossIcons.setting, "설정", onSettings)
    }
}

/** 머리 오른쪽 아이콘 버튼(48dp 터치 영역, 아이콘 24dp). */
@Composable
private fun HeaderIcon(icon: Int, label: String, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlossIcon(icon, c.foregroundNeutralPrimary, size = 24.dp, contentDescription = label)
    }
}

/** 작은 칸에 들어갈 매체 이름. */
internal fun shortName(s: Source): String = when (s.id) {
    "nyt" -> "NYT"
    "wsj" -> "WSJ"
    "wapo" -> "WaPo"
    "bbc" -> "BBC"
    "ap" -> "AP"
    else -> s.name.removePrefix("The ")
}

// ---- 복습 --------------------------------------------------------------------

@Composable
private fun ReviewCard(due: Int, onReview: () -> Unit, modifier: Modifier = Modifier) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val active = due > 0
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (active) c.surfaceBrandSubtle else c.surfaceNeutralSecondary)
            .then(if (active) Modifier.clickable(role = Role.Button, onClick = onReview) else Modifier)
            .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("복습", style = t.label1Bold, color = if (active) c.foregroundBrandPrimary else c.foregroundNeutralSecondary)
            Spacer(Modifier.height(4.dp))
            Text(
                if (active) "오늘 복습할 단어 ${due}개" else "오늘 복습할 단어가 없어요",
                style = t.headline1Bold,
                color = c.foregroundNeutralPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(HomeLogic.reviewSubtitle(due), style = t.caption1Regular, color = c.foregroundNeutralSecondary)
        }
        if (active) {
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(96.dp)) { PrimaryButton("시작", size = ButtonSize.MEDIUM, onClick = onReview) }
        }
    }
}

// ---- 오늘의 기사 ------------------------------------------------------------------

@Composable
private fun TodayTitle(today: TodayUi, refreshing: Boolean, onRefresh: () -> Unit) {
    val c = DesignSystemTheme.colors
    val fetched = (today as? TodayUi.Ready)?.picks?.fetchedAt
    SectionTitle("오늘의 기사", Modifier.padding(start = ScreenPadding, end = 12.dp)) {
        if (fetched != null) {
            Text(
                HomeLogic.relativeTime(fetched, System.currentTimeMillis()).let { if (it == "방금") "방금 받음" else "$it 받음" },
                style = DesignSystemTheme.typography.caption1Regular,
                color = c.foregroundNeutralTertiary,
            )
        }
        Spacer(Modifier.width(4.dp))
        if (today !is TodayUi.NoSources) {
            WantedTopAppBarIconButton(
                painter = painterResource(GlossIcons.refresh),
                tint = c.foregroundNeutralSecondary,
                enabled = !refreshing,
                onClick = onRefresh,
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

private fun androidx.compose.foundation.lazy.LazyListScope.todaySection(
    today: TodayUi,
    onOpenUrl: (String) -> Unit,
    onRetry: () -> Unit,
    onPickSources: () -> Unit,
) {
    val pad = Modifier.padding(horizontal = ScreenPadding)
    when (today) {
        TodayUi.Loading -> item("today-loading") { TodaySkeleton(pad) }
        TodayUi.NoSources -> item("today-nosrc") {
            EmptyCard("아직 고른 매체가 없어요", "읽을 매체를 고르면 매일 아침 기사를 골라 드려요.", "매체 고르기", onPickSources, pad)
        }
        TodayUi.Empty -> item("today-empty") {
            EmptyCard("새 기사를 찾지 못했어요", "고른 기사를 모두 읽었거나 피드가 비어 있어요. 아래에서 매체 홈을 직접 둘러볼 수 있어요.", "다시 찾기", onRetry, pad)
        }
        is TodayUi.Failed -> item("today-failed") {
            if (today.offline) EmptyCard("인터넷에 연결되지 않았어요", "연결을 확인한 뒤 다시 시도해 주세요. 저장해 둔 기사는 아래에서 열 수 있어요.", "다시 시도", onRetry, pad)
            else EmptyCard("기사를 가져오지 못했어요", "잠시 뒤 다시 시도해 주세요.", "다시 시도", onRetry, pad)
        }
        is TodayUi.Ready -> {
            today.picks.featured?.let { f ->
                item("today-featured") { FeaturedCard(f, pad) { onOpenUrl(f.url) } }
            }
            val others = today.picks.others.take(4)
            if (others.isNotEmpty()) {
                item("today-more") { Spacer(Modifier.height(8.dp)) }
                items(others, key = { "pick-${it.url}" }) { item -> CandidateRow(item) { onOpenUrl(item.url) } }
            }
        }
    }
}

private fun topicName(id: String?): String? = SourceCatalog.topics.firstOrNull { it.id == id }?.nameKo

private fun sourceName(id: String, url: String? = null): String =
    if (id == io.github.manig235.gloss.sources.TextDoc.SOURCE_ID) io.github.manig235.gloss.sources.TextDoc.DISPLAY_NAME
    else SourceCatalog.byId(id)?.name?.removePrefix("The ") ?: url?.let { HomeLogic.hostOf(it) } ?: id

@Composable
private fun FeaturedCard(item: FeedItem, modifier: Modifier, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    GlossCard(modifier, onClick = onClick, padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SourceBadge(item.sourceId, 24.dp, fallbackName = HomeLogic.hostOf(item.url))
            Spacer(Modifier.width(8.dp))
            Text(sourceName(item.sourceId, item.url), style = t.label1Bold, color = c.foregroundNeutralPrimary)
            topicName(item.topicId)?.let {
                Text("  ·  $it", style = t.label1Medium, color = c.foregroundNeutralSecondary)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            item.title,
            style = t.title3Bold.copy(fontFamily = FontFamily.Serif, fontSize = 22.sp, lineHeight = 30.sp),
            color = c.foregroundNeutralPrimary,
        )
        item.summary?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = t.body2ReadingRegular, color = c.foregroundNeutralSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("읽으러 가기", style = t.label1Bold, color = c.foregroundBrandPrimary)
            Spacer(Modifier.width(2.dp))
            GlossIcon(GlossIcons.chevronRight, c.foregroundBrandPrimary, size = 18.dp)
            Spacer(Modifier.weight(1f))
            item.publishedAt?.let {
                Text(HomeLogic.relativeTime(it, System.currentTimeMillis()), style = t.caption1Regular, color = c.foregroundNeutralTertiary)
            }
        }
    }
}

@Composable
private fun CandidateRow(item: FeedItem, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        SourceBadge(item.sourceId, 40.dp, fallbackName = HomeLogic.hostOf(item.url))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = t.body1Bold.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp),
                color = c.foregroundNeutralPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(sourceName(item.sourceId, item.url), topicName(item.topicId)).joinToString(" · "),
                style = t.caption1Regular,
                color = c.foregroundNeutralSecondary,
            )
        }
    }
}

@Composable
private fun TodaySkeleton(modifier: Modifier) {
    Column(modifier) {
        WantedSkeletonRectangle(Modifier.fillMaxWidth().height(200.dp), shape = RoundedCornerShape(16.dp))
        repeat(3) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                WantedSkeletonRectangle(Modifier.size(40.dp), shape = RoundedCornerShape(10.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    WantedSkeletonRectangle(Modifier.fillMaxWidth().height(16.dp), shape = RoundedCornerShape(4.dp))
                    Spacer(Modifier.height(6.dp))
                    WantedSkeletonRectangle(Modifier.fillMaxWidth(0.4f).height(12.dp), shape = RoundedCornerShape(4.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyCard(title: String, desc: String, action: String, onAction: () -> Unit, modifier: Modifier) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    GlossCard(modifier, padding = 20.dp) {
        Text(title, style = t.headline2Bold, color = c.foregroundNeutralPrimary)
        Spacer(Modifier.height(4.dp))
        Text(desc, style = t.body2Regular, color = c.foregroundNeutralSecondary)
        Spacer(Modifier.height(14.dp))
        SmallButton(action, onClick = onAction)
    }
}

// ---- 최근 읽은 기사 ----------------------------------------------------------------

@Composable
private fun RecentRow(a: Article, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ScreenPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 다른 앱에서 보낸 글(sources/TextDoc)은 내부 주소라 "글" 글자 타일.
        SourceBadge(a.sourceId, 32.dp, fallbackName = if (a.sourceId == io.github.manig235.gloss.sources.TextDoc.SOURCE_ID) "글" else HomeLogic.hostOf(a.url))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title, style = t.body1Medium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold), color = c.foregroundNeutralPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                "${sourceName(a.sourceId, a.url)} · ${HomeLogic.relativeTime(a.readAt ?: a.fetchedAt, System.currentTimeMillis())}",
                style = t.caption1Regular,
                color = c.foregroundNeutralSecondary,
            )
        }
        GlossIcon(GlossIcons.chevronRight, c.foregroundNeutralTertiary, size = 20.dp)
    }
}

// ---- 직접 고르기 ---------------------------------------------------------------------

@Composable
private fun BrowseSection(sources: List<Source>, onOpenSource: (Source) -> Unit, onPaste: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Column {
        SectionTitle("직접 골라 읽기", Modifier.padding(horizontal = ScreenPadding))
        Spacer(Modifier.height(2.dp))
        Text(
            "매체 홈에서 기사를 고르거나, 다른 곳에서 본 기사 링크를 붙여 넣어요.",
            style = t.caption1Regular,
            color = c.foregroundNeutralSecondary,
            modifier = Modifier.padding(horizontal = ScreenPadding),
        )
        Spacer(Modifier.height(14.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(sources, key = { it.id }) { s ->
                Column(
                    Modifier
                        .width(68.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClickLabel = "${s.name} 홈 열기") { onOpenSource(s) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SourceBadge(s.id, 52.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        shortName(s),
                        style = t.caption2Medium,
                        color = c.foregroundNeutralSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .padding(horizontal = ScreenPadding)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(c.surfaceNeutralSecondary)
                .clickable(role = Role.Button, onClick = onPaste)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlossIcon(GlossIcons.link, c.foregroundNeutralSecondary, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Text("기사 링크 붙여넣기", style = t.body2Medium, color = c.foregroundNeutralPrimary, modifier = Modifier.weight(1f))
            GlossIcon(GlossIcons.chevronRight, c.foregroundNeutralTertiary, size = 20.dp)
        }
    }
}

@Composable
private fun PasteUrlDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    // 클립보드에 링크가 있으면 미리 채운다.
    var text by remember { mutableStateOf(HomeLogic.extractUrl(readClipboard(context)) ?: "") }
    val url = HomeLogic.extractUrl(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.backgroundNeutralPrimary,
        title = { Text("기사 링크 열기", style = t.headline2Bold, color = c.foregroundNeutralPrimary) },
        text = {
            Column {
                Text("영문 기사 주소를 붙여 넣으면 본문을 가져와 읽기 화면으로 열어요.", style = t.body2Regular, color = c.foregroundNeutralSecondary)
                Spacer(Modifier.height(14.dp))
                WantedTextField(
                    text = text,
                    placeholder = "https://",
                    trailingButton = "붙여넣기",
                    background = c.backgroundNeutralPrimary,
                    onClickTrailingButton = { readClipboard(context)?.let { text = HomeLogic.extractUrl(it) ?: it } },
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (text.isNotBlank() && url == null) {
                    Spacer(Modifier.height(6.dp))
                    Text("http:// 또는 https://로 시작하는 주소를 넣어 주세요", style = t.caption1Regular, color = c.foregroundNegativePrimary)
                }
            }
        },
        confirmButton = { WantedTextButton(text = "열기", enabled = url != null, onClick = { url?.let(onOpen) }) },
        dismissButton = { WantedTextButton(text = "취소", onClick = onDismiss) },
    )
}

private fun readClipboard(context: Context): String? = runCatching {
    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
    if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else null
}.getOrNull()
