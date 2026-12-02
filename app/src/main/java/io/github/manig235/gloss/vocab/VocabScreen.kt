package io.github.manig235.gloss.vocab

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.actions.button.textbutton.WantedTextButton
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.actions.chip.WantedChipContract
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeColor
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeSize
import com.wanted.android.wanted.design.contents.contentbadge.ContentBadgeType
import com.wanted.android.wanted.design.contents.contentbadge.WantedContentBadge
import com.wanted.android.wanted.design.contents.sectionheader.WantedSectionHeader
import com.wanted.android.wanted.design.feedback.alert.WantedAlert
import com.wanted.android.wanted.design.feedback.toast.WantedToast
import com.wanted.android.wanted.design.feedback.toast.WantedToastVariant
import com.wanted.android.wanted.design.feedback.toast.showToast
import com.wanted.android.wanted.design.input.search.WantedSearchField
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.navigations.topbar.WantedBackTopAppBar
import com.wanted.android.wanted.design.navigations.topbar.WantedTopAppBarIconButton
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ads.AdBanner
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardState
import io.github.manig235.gloss.review.DueFormat
import io.github.manig235.gloss.review.ReviewRepo
import io.github.manig235.gloss.review.highlighted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import com.wanted.android.designsystem.R as MR

private enum class Sort(val label: String) { RECENT("최근 저장"), DUE("복습 임박") }

/**
 * 단어장: 검색·정렬 목록 → 누르면 상세(같은 화면 안에서 전환, 뒤로 가기로 목록).
 * 위 오른쪽: 공유(카카오톡 등 공유 창), CSV 내보내기(SAF로 파일 위치 선택, UTF-8 BOM).
 */
@Composable
fun VocabScreen(
    onBack: () -> Unit,
    /** 책 카드의 출처 열기: 받은 책이면 그 장·문단, 지운 책이면 상세(다시 받기). */
    onOpenBookAt: (slug: String, chapter: Int, paragraph: Int) -> Unit = { _, _, _ -> },
    onOpenBookDetail: (slug: String) -> Unit = {},
) {
    val c = DesignSystemTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toast = remember { SnackbarHostState() }
    val version by Graph.db.cardsVersion.collectAsState()
    var cards by remember { mutableStateOf<List<Card>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.RECENT) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(version) { cards = withContext(Dispatchers.IO) { Graph.vocab.all() } }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val all = Graph.vocab.all()
                    context.contentResolver.openOutputStream(uri)!!.bufferedWriter(Charsets.UTF_8).use { VocabCsv.write(all, it) }
                    all.size
                }
            }
            result.fold(
                onSuccess = { toast.showToast(scope, "단어 ${it}개를 CSV로 저장했어요", WantedToastVariant.Positive) },
                onFailure = { toast.showToast(scope, "저장하지 못했어요: ${it.message ?: "알 수 없는 오류"}", WantedToastVariant.Negative) },
            )
        }
    }
    val share: () -> Unit = {
        scope.launch {
            val text = withContext(Dispatchers.IO) { shareText(context) }
            if (!shareVocab(context, text)) toast.showToast(scope, "공유할 단어가 없어요", WantedToastVariant.Normal)
        }
    }

    val selected = selectedId?.let { id -> cards?.firstOrNull { it.id == id } }
    BackHandler(enabled = selectedId != null) { selectedId = null }

    Box(Modifier.fillMaxSize().background(c.backgroundNeutralPrimary)) {
        if (selected != null) {
            CardDetail(
                card = selected,
                onBack = { selectedId = null },
                onOpenSource = { src ->
                    scope.launch {
                        val ready = withContext(Dispatchers.IO) {
                            Graph.books.bySlug(src.book)?.let { b -> Graph.books.chapters(b.id).any { it.index == src.chapter && it.ready } } == true
                        }
                        // 지운 소설이면 상세(다시 받기). 그 밖(받은 책, 성경처럼 처음 열 때 만드는 장)은 그 자리를 연다.
                        if (!ready && io.github.manig235.gloss.books.BookCatalog.byPath(src.book) != null) onOpenBookDetail(src.book)
                        else onOpenBookAt(src.book, src.chapter, src.paragraph)
                    }
                },
                onDelete = {
                    val id = selected.id
                    selectedId = null
                    scope.launch {
                        // 지운 단어는 "아는 단어"로 기억해 다시 자동으로 넣지 않는다.
                        withContext(Dispatchers.IO) { Graph.vocab.markKnown(selected.info.lemma) }
                        toast.showToast(scope, "‘${selected.info.lemma}’ — 단어장에서 뺐어요", WantedToastVariant.Normal)
                    }
                },
            )
        } else {
            Column(Modifier.fillMaxSize()) {
                WantedBackTopAppBar(
                    title = "단어장",
                    onClickBack = onBack,
                    actions = {
                        WantedTopAppBarIconButton(painter = painterResource(MR.drawable.icon_normal_share), onClick = share)
                        WantedTopAppBarIconButton(
                            painter = painterResource(MR.drawable.icon_normal_download),
                            onClick = { export.launch(VocabCsv.fileName()) },
                        )
                    },
                )
                VocabList(
                    cards = cards,
                    query = query, onQuery = { query = it },
                    sort = sort, onSort = { sort = it },
                    onOpen = { selectedId = it.id },
                    modifier = Modifier.weight(1f),
                )
                // 광고 빌드만: 목록 아래 고정 배너(단어 상세에는 두지 않는다).
                AdBanner()
            }
        }
        WantedToast(snackbarHostState = toast, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
private fun VocabList(
    cards: List<Card>?,
    query: String, onQuery: (String) -> Unit,
    sort: Sort, onSort: (Sort) -> Unit,
    onOpen: (Card) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val now = remember(cards) { System.currentTimeMillis() }
    val shown = remember(cards, query, sort) {
        val q = query.trim().lowercase(Locale.ROOT)
        (cards ?: emptyList())
            .filter { q.isEmpty() || it.matches(q) }
            .let { list -> if (sort == Sort.DUE) list.sortedBy { it.due } else list.sortedByDescending { it.createdAt } }
    }
    // 새 단어는 하루 상한만큼씩 나오므로 "지금 복습"에는 이미 배우기 시작한 카드만 센다.
    val dueNow = remember(cards) { cards?.count { it.due <= now && it.state != io.github.manig235.gloss.data.CardState.NEW } ?: 0 }

    Column(modifier.fillMaxSize()) {
        WantedSearchField(
            text = query,
            placeholder = "단어나 뜻으로 찾기",
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Sort.entries.forEach { s ->
                WantedChip(
                    text = s.label,
                    size = WantedChipContract.ChipSize.Medium,
                    variant = WantedChipContract.ChipVariant.Solid,
                    isActive = sort == s,
                    onClick = { onSort(s) },
                )
            }
            Spacer(Modifier.weight(1f))
            if (cards != null) {
                Text(
                    when {
                        query.isNotBlank() -> "${shown.size}개 찾음"
                        dueNow > 0 -> "${cards.size}개 · 복습 ${dueNow}개"
                        else -> "${cards.size}개"
                    },
                    style = t.label1Medium, color = c.foregroundNeutralTertiary,
                )
            }
        }
        when {
            cards == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { WantedCircularProgressIndicator() }
            cards.isEmpty() -> EmptyList("아직 모은 단어가 없어요", "글을 읽으면 어려운 단어가 여기에 저절로 모여요. 모르는 단어를 눌러 직접 넣을 수도 있어요.")
            shown.isEmpty() -> EmptyList("'$query' 검색 결과가 없어요", "철자를 확인하거나 한국어 뜻으로 찾아보세요.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(shown, key = { it.id }) { card -> VocabRow(card, now, onClick = { onOpen(card) }) }
                item { Spacer(Modifier.navigationBarsPadding()) }
            }
        }
    }
}

private fun Card.matches(q: String): Boolean =
    info.lemma.lowercase(Locale.ROOT).contains(q) || answer.lowercase(Locale.ROOT).contains(q) || info.meaningKo.contains(q)

@Composable
private fun VocabRow(card: Card, now: Long, onClick: () -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(card.info.lemma, style = t.headline2Bold, color = c.foregroundNeutralPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                card.info.pos?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.width(6.dp))
                    Text(it, style = t.caption1Medium, color = c.foregroundNeutralTertiary, modifier = Modifier.padding(bottom = 2.dp))
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(card.info.meaningKo, style = t.body2Regular, color = c.foregroundNeutralSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val dictReady by io.github.manig235.gloss.dict.Dictionary.ready.collectAsStateWithLifecycle()
            val formLine = remember(card.id, card.answer, dictReady) { card.formLine() }
            formLine?.let { Text(it, style = t.caption2Regular, color = c.foregroundNeutralTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.width(12.dp))
        DueBadge(card, now)
    }
}

@Composable
private fun DueBadge(card: Card, now: Long) {
    if (card.state == io.github.manig235.gloss.data.CardState.NEW) {
        // 새 단어는 하루 상한(설정)만큼씩 복습에 나온다.
        WantedContentBadge(text = "새 단어", size = ContentBadgeSize.Small, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Accent)
    } else if (card.due <= now) {
        WantedContentBadge(text = "지금 복습", size = ContentBadgeSize.Small, type = ContentBadgeType.Solid, color = ContentBadgeColor.Accent)
    } else {
        WantedContentBadge(text = DueFormat.relative(card.due, now), size = ContentBadgeSize.Small, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Neutral)
    }
}

@Composable
private fun EmptyList(title: String, body: String) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(96.dp))
        Box(Modifier.size(72.dp).clip(CircleShape).background(c.backgroundNeutralSecondary), contentAlignment = Alignment.Center) {
            Icon(painterResource(MR.drawable.icon_normal_book), contentDescription = null, tint = c.foregroundNeutralTertiary, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = t.headline1Bold, color = c.foregroundNeutralPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = t.body2Regular, color = c.foregroundNeutralSecondary, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardDetail(card: Card, onBack: () -> Unit, onDelete: () -> Unit, onOpenSource: (io.github.manig235.gloss.data.CardSource) -> Unit) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var stats by remember(card.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(card.id, card.reps) {
        stats = withContext(Dispatchers.IO) {
            ReviewRepo.reviewCount(card.id, ReviewRepo.KIND_QUIZ) to ReviewRepo.reviewCount(card.id, ReviewRepo.KIND_REENCOUNTER)
        }
    }
    val now = System.currentTimeMillis()
    val info = card.info

    Column(Modifier.fillMaxSize()) {
        WantedBackTopAppBar(
            title = "",
            onClickBack = onBack,
            actions = {
                WantedTopAppBarIconButton(painter = painterResource(MR.drawable.icon_normal_trash), onClick = { confirmDelete = true })
            },
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(4.dp))
            Text(info.lemma, style = t.title1Bold, color = c.foregroundNeutralPrimary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                info.ipa?.takeIf { it.isNotBlank() }?.let { Text(it, style = t.body1Regular, color = c.foregroundNeutralSecondary) }
                info.pos?.takeIf { it.isNotBlank() }?.let {
                    WantedContentBadge(text = it, size = ContentBadgeSize.Small, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Neutral)
                }
                if (info.isPhrase) WantedContentBadge(text = "숙어", size = ContentBadgeSize.Small, type = ContentBadgeType.Solid, color = ContentBadgeColor.Accent)
                // 다른 앱에서 단어만 보내 넣은 카드: 출처(기사·책) 자리 대신(PC 단어장과 같은 말).
                if (card.wordOnly) WantedContentBadge(text = "보낸 단어", size = ContentBadgeSize.Small, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Neutral)
            }
            Spacer(Modifier.height(14.dp))
            Text(info.meaningKo, style = t.heading2Bold, color = c.foregroundBrandPrimary)
            card.formNote()?.let {
                Text(it, style = t.label1Regular, color = c.foregroundNeutralTertiary, modifier = Modifier.padding(top = 4.dp))
            }

            // 다른 앱에서 단어만 보내 넣은 카드는 문장이 단어 그 자체라 문장 칸을 숨긴다(위에 "보낸 단어"·"보낸 형태").
            card.sentenceTitle()?.let { title ->
                Section(title)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.backgroundNeutralSecondary).padding(18.dp)) {
                    Text(
                        highlighted(card.sentence, card.answerStart, card.answerEnd, SpanStyle(color = c.foregroundBrandPrimary, fontWeight = FontWeight.Bold)),
                        style = t.body1ReadingRegular, color = c.foregroundNeutralPrimary,
                    )
                    val src = card.source
                    if (src != null) {
                        // 책 카드: "Alice · 3장", 누르면 앱 안 읽기 화면에서 그 자리.
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                src.label,
                                style = t.caption1Medium, color = c.foregroundNeutralTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            WantedTextButton(text = "책에서 보기", onClick = { onOpenSource(src) })
                        }
                    } else if (!card.articleTitle.isNullOrBlank() || !card.articleUrl.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                card.articleTitle ?: card.articleUrl.orEmpty(),
                                style = t.caption1Medium, color = c.foregroundNeutralTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            card.articleUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                WantedTextButton(text = "기사 열기", onClick = {
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    } catch (_: ActivityNotFoundException) {
                                    }
                                })
                            }
                        }
                    }
                }
            }

            if (!info.exampleEn.isNullOrBlank()) {
                Section("예문")
                Text(info.exampleEn, style = t.body1ReadingRegular, color = c.foregroundNeutralPrimary)
                info.exampleKo?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = t.body2Regular, color = c.foregroundNeutralSecondary)
                }
            }
            if (info.synonyms.isNotEmpty() || info.antonyms.isNotEmpty()) {
                Section("유의어 · 반의어")
                if (info.synonyms.isNotEmpty()) WordChips("유의어", info.synonyms)
                if (info.antonyms.isNotEmpty()) {
                    if (info.synonyms.isNotEmpty()) Spacer(Modifier.height(8.dp))
                    WordChips("반의어", info.antonyms)
                }
            }

            Section("복습")
            InfoRow("다음 복습", if (card.due <= now) "지금 복습할 때예요" else "${DueFormat.absolute(card.due, now)} (${DueFormat.relative(card.due, now)})")
            InfoRow("상태", stateLabel(card.state))
            InfoRow("퀴즈", stats?.let { "${it.first}회" + if (card.lapses > 0) " · 잊음 ${card.lapses}회" else "" } ?: "…")
            if ((stats?.second ?: 0) > 0) InfoRow("기사에서 다시 만남", "${stats!!.second}회")
            InfoRow("저장한 날", DueFormat.date(card.createdAt))
            Spacer(Modifier.height(28.dp))
            WantedButton(
                text = "단어장에서 지우기", type = ButtonType.ASSISTIVE, variant = ButtonVariant.OUTLINED, size = ButtonSize.MEDIUM,
                onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }

    if (confirmDelete) {
        WantedAlert(
            title = "'${info.lemma}'을(를) 지울까요?",
            message = "복습 기록도 함께 지워져요.",
            confirm = "지우기",
            isNegative = true,
            cancel = "취소",
            onClickConfirm = { confirmDelete = false; onDelete() },
            onClickCancel = { confirmDelete = false },
            onDismissRequest = { confirmDelete = false },
        )
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(24.dp))
    WantedSectionHeader(title = title, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(4.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordChips(label: String, words: List<String>) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(verticalAlignment = Alignment.Top) {
        Text(label, style = t.label1Medium, color = c.foregroundNeutralTertiary, modifier = Modifier.width(52.dp).padding(top = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            words.forEach { WantedContentBadge(text = it, size = ContentBadgeSize.Medium, type = ContentBadgeType.Outlined, color = ContentBadgeColor.Neutral) }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val c = DesignSystemTheme.colors
    val t = DesignSystemTheme.typography
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = t.body2Regular, color = c.foregroundNeutralTertiary, modifier = Modifier.width(120.dp))
        Text(value, style = t.body2Medium, color = c.foregroundNeutralPrimary, modifier = Modifier.weight(1f))
    }
}

private fun stateLabel(s: CardState) = when (s) {
    CardState.NEW -> "새 단어"
    CardState.LEARNING -> "익히는 중"
    CardState.REVIEW -> "복습 중"
    CardState.RELEARNING -> "다시 익히는 중"
}
