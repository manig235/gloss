package io.github.manig235.gloss.reader

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.AnalyzerException
import io.github.manig235.gloss.ai.WordFrequency
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Annotation
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.DocKey
import io.github.manig235.gloss.data.Sentence
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.dict.Stopwords
import io.github.manig235.gloss.review.Reencounter
import io.github.manig235.gloss.vocab.AutoPick
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

/** 문단 하나를 그리는 데 필요한 값. 값이 같으면 Compose가 문단을 다시 그리지 않는다. */
data class ParagraphUi(
    val index: Int,
    val text: String,
    val state: AnalysisState,
    val tokens: List<Token>,
    /** 단어장 단어(옅은 밑줄) 범위. */
    val deckSpans: List<Span>,
    /** 모르는 단어가 없는 문장의 끝 표시(눌러서 문장 해설). */
    val markers: List<Span>,
    /** 소제목(굵게, 미리 분석 안 함). */
    val heading: Boolean = false,
    /** 출처별 덧붙임(ReaderRow.extra 그대로, 성경: 절 위치 JSON). */
    val extra: String? = null,
)

/** 문단 안 문장 하나. storedIndex는 DB sentences 행 번호(분석 전이면 null, 간이 분리 결과). */
data class SentenceRef(val paragraphIndex: Int, val span: Span, val storedIndex: Int?, val translationKo: String?, val explanationKo: String?)

data class ReaderUi(
    val head: ReaderHead,
    val paragraphs: List<ParagraphUi>,
    /** 문단 번호(ord) → 문장들. 문단 그리기와 분리해 둬서 해설이 저장돼도 문단은 다시 그리지 않는다. */
    val sentences: Map<Int, List<SentenceRef>>,
    /** 문서 종류별 덧붙임(기사: Article, 책: BookUi). */
    val extra: Any? = null,
) {
    /** 기사 화면이면 그 기사. */
    val article: Article? get() = extra as? Article
    val sourceName: String get() = head.sourceName

    private val byIndex: Map<Int, ParagraphUi> by lazy { paragraphs.associateBy { it.index } }
    /** ord로 문단 찾기(책은 ord가 0부터가 아니다). */
    fun paragraph(index: Int): ParagraphUi? = byIndex[index]
}

/** NotSaved = 아직 단어장에 없음(사용자가 "단어장에 추가"를 눌러야 저장). */
enum class SaveStatus { NotSaved, Created, Existing, Reencountered, Skipped }

/** 아래 팝업 상태. */
sealed interface Popup {
    val key: Long
    val paragraphIndex: Int
    val sentence: Span
    /** 본문에서 강조할 범위. */
    val highlight: Span
}

data class WordPopup(
    override val key: Long,
    override val paragraphIndex: Int,
    val span: Span,
    val surface: String,
    val isPhrase: Boolean,
    override val sentence: Span,
    val info: WordInfo? = null,
    val preAnalyzed: Boolean = false,
    val error: String? = null,
    val needsLogin: Boolean = false,
    val save: SaveStatus? = null,
    /** "단어장에 추가"를 누르면 저장할 카드(아직 단어장에 없을 때). */
    val pendingCard: Card? = null,
    /** 폰 안 사전의 뜻(누르는 즉시). AI 문맥 뜻이 오기 전·실패했을 때 보여 준다. */
    val dict: io.github.manig235.gloss.dict.DictEntry? = null,
    /** 발음·유의어·반의어·예문을 불러오는 중. */
    val detailsLoading: Boolean = false,
    /** 뜻이 오기 전에 "단어장에 추가"를 눌러 둠 → 뜻이 오는 대로 저장한다. */
    val addRequested: Boolean = false,
    /** 뜻이 오기 전에도 추가 버튼을 보일 단어인지(기능어는 아님). */
    val addable: Boolean = true,
) : Popup {
    override val highlight: Span get() = span
    /** 뜻을 찾는 중(아직 단어장 확인 전)에도 "단어장에 추가"를 받을 수 있는 상태. */
    val canAddEarly: Boolean get() = save == null && error == null && addable && !addRequested
    /** "단어장에 추가" 버튼을 보일지: AI 뜻을 기다리지 않고 바로 보인다. */
    val canAdd: Boolean get() = (save == SaveStatus.NotSaved && pendingCard != null) || canAddEarly
}

data class SentencePopup(
    override val key: Long,
    override val paragraphIndex: Int,
    override val sentence: Span,
) : Popup {
    override val highlight: Span get() = sentence
}

/** 문장 구조 해설 생성 상태(세션 메모리). 저장된 해설이 있으면 그걸 우선한다. */
data class ExplainState(val text: String? = null, val loading: Boolean = false, val error: String? = null)

sealed interface ReaderEvent {
    data class Removed(val lemma: String, val card: Card?) : ReaderEvent
    /** 읽은 문단의 어려운 단어를 단어장에 자동으로 넣었다. [firstTime]이면 처음이라 안내를 보인다(설치 후 한 번). */
    data class AutoAdded(val lemmas: List<String>, val firstTime: Boolean) : ReaderEvent
}

/**
 * 읽기 화면 상태와 동작(플랫폼 독립). DB 버전(articlesVersion/cardsVersion)이 바뀌면 백그라운드에서 다시 읽고,
 * 바뀌지 않은 문단은 이전 [ParagraphUi] 인스턴스를 그대로 써서 다시 그리기를 줄인다.
 *
 * [scope]는 한 스레드에서 도는 범위여야 한다(내부 HashMap을 그 스레드에서만 만진다): 안드로이드는 [ReaderViewModel]의
 * scope(메인), PC는 desktop/의 단일 스레드 디스패처. 사전([io.github.manig235.gloss.dict.Dictionary])은 플랫폼이 미리 읽는다.
 */
class ReaderSession(val content: ReaderContent, private val scope: CoroutineScope) {

    private val store = Graph.analysis
    private val vocab = Graph.vocab

    /** ord → 원래 자리(문서 키·문단 번호). 백그라운드에서 다시 읽을 때 바꾼다. */
    @Volatile private var rows: Map<Int, ReaderRow> = emptyMap()

    private val _ui = MutableStateFlow<ReaderUi?>(null)
    val ui: StateFlow<ReaderUi?> = _ui

    private val _notFound = MutableStateFlow(false)
    val notFound: StateFlow<Boolean> = _notFound

    private val _popup = MutableStateFlow<Popup?>(null)
    val popup: StateFlow<Popup?> = _popup

    private val _explain = MutableStateFlow<Map<Pair<Int, Span>, ExplainState>>(emptyMap())
    val explain: StateFlow<Map<Pair<Int, Span>, ExplainState>> = _explain

    private val _events = MutableSharedFlow<ReaderEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ReaderEvent> = _events

    // 다시 읽을 때 쓰는 캐시(백그라운드 스레드에서만 갱신, 탭 처리에서는 읽기만).
    @Volatile private var annotations: Map<Int, List<Annotation>> = emptyMap()
    private val tokenCache = HashMap<Int, Pair<String, List<Token>>>()
    private var matcherLemmas: Set<String>? = null
    private var matcher = DeckMatcher(emptySet())

    private var nextKey = 1L
    private val lookups = HashMap<Pair<Int, Span>, Deferred<WordInfo>>()
    /** 뜻이 오기 전에 "단어장에 추가"를 눌러 둔 팝업(key). 뜻이 오면 saveCard가 저장하고 지운다. */
    private val wantAdd = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    /** 이번 화면에서 이미 "다시 만남"으로 기록한 카드(같은 단어를 여러 번 눌러도 한 번만). */
    private val reencountered: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val detailJobs = HashMap<Pair<Int, Span>, Deferred<WordInfo>>()

    private val reloadLock = kotlinx.coroutines.sync.Mutex()

    // 어려운 단어 자동 추가(vocab/AutoPick). 아래 값은 scope 스레드에서만 만진다.
    /** 읽은 문단(ord) → 그 문단의 단위. 스크롤이 멈춘 채 [AutoPick.dwellMs] 넘게 보인 문단. */
    private val readUnits = HashMap<Int, PickUnit>()
    /** 단위 키 → 이 화면에서 자동으로 넣은 수. */
    private val pickedHere = HashMap<String, Int>()
    private var dwellJob: Job? = null
    private var harvesting = false
    private var harvestAgain = false
    /** 마지막으로 고를 때의 (읽은 문단 수, 그중 분석이 끝난 문단 수). 바뀌었을 때만 다시 고른다. */
    private var harvestSig = -1L
    /** 자동으로 넣은 단어 중 발음·예문을 아직 못 채운 것. */
    private val prefetch = ArrayDeque<AutoAdd>()
    private var prefetchJob: Job? = null

    // init은 모든 속성 선언 뒤에 둔다: PC는 이 생성자를 디스패처 밖 스레드에서 부르므로, 여기서 띄운 코루틴이
    // 생성자가 끝나기 전에 돌 수 있다. init 뒤에 선언한 속성은 그때 아직 null이다
    // (reloadLock이 그랬다 → 읽기 화면이 가끔 빈 채로 멈춤, CI BooksFlowTest 시간 초과).
    init {
        scope.launch(Dispatchers.IO) { content.onOpen() }
        scope.launch {
            combine(content.changes, Graph.db.cardsVersion) { a, c -> a to c }
                .conflate()
                .collect {
                    withContext(Dispatchers.IO) { reload() }
                    harvest() // 읽은 문단의 분석이 막 끝났을 수 있다
                }
        }
    }

    private suspend fun reload() = reloadLock.withLock { reloadLocked() }

    private suspend fun reloadLocked() {
        val snap = content.load()
        if (snap == null) { _notFound.value = true; return }
        val ordOf = HashMap<Pair<DocKey, Int>, Int>(snap.rows.size * 2)
        for (r in snap.rows) ordOf[r.doc to r.local] = r.ord
        val storedSentences = snap.sentences.groupBy { ordOf[it.doc to it.paragraphIndex] ?: -1 }
        val anns = snap.annotations.groupBy { ordOf[it.doc to it.paragraphIndex] ?: -1 }
        val lemmas = vocab.lemmas()
        if (lemmas != matcherLemmas) { matcher = DeckMatcher(lemmas); matcherLemmas = lemmas }

        val prev = _ui.value
        val outParas = ArrayList<ParagraphUi>(snap.rows.size)
        val outSentences = HashMap<Int, List<SentenceRef>>()
        for (p in snap.rows) {
            val tokens = tokenCache[p.ord]?.takeIf { it.first == p.text }?.second
                ?: ReaderText.tokenize(p.text).also { tokenCache[p.ord] = p.text to it }
            val pAnns = anns[p.ord].orEmpty()
            val deck = matcher.deckSpans(tokens, pAnns)
            val sents = sentencesFor(p.text, p.ord, storedSentences[p.ord].orEmpty())
            outSentences[p.ord] = sents
            // 모르는 단어(해설·단어장 단어)가 하나도 없는 분석된 문장에만 끝 표시를 단다.
            val markers = if (p.state != AnalysisState.DONE) emptyList() else sents.filter { s ->
                s.storedIndex != null &&
                    pAnns.none { Span(it.start, it.end).overlaps(s.span) } &&
                    deck.none { it.overlaps(s.span) }
            }.map { it.span }
            val ui = ParagraphUi(p.ord, p.text, p.state, tokens, deck, markers, p.heading, p.extra)
            val old = prev?.paragraph(p.ord)
            outParas += if (old == ui) old else ui
        }
        // 화면에서 내린 문단의 토큰 캐시는 지운다(책은 조각을 올렸다 내린다).
        if (tokenCache.size > outParas.size * 2 + 64) {
            val keep = snap.rows.mapTo(HashSet()) { it.ord }
            tokenCache.keys.retainAll(keep)
        }
        rows = snap.rows.associateBy { it.ord }
        annotations = anns
        _ui.value = ReaderUi(snap.head, outParas, outSentences, snap.extra)
    }

    /** 다시 읽기(책: 창을 옮긴 뒤). */
    fun refresh() { scope.launch(Dispatchers.IO) { reload() } }

    private fun sentencesFor(text: String, paragraphIndex: Int, stored: List<Sentence>): List<SentenceRef> {
        if (stored.isNotEmpty()) {
            return stored.mapNotNull { s ->
                ReaderText.trimmed(text, s.start, s.end)?.let { SentenceRef(paragraphIndex, it, s.index, s.translationKo, s.explanationKo) }
            }
        }
        return ReaderText.splitSentences(text).map { SentenceRef(paragraphIndex, it, null, null, null) }
    }

    // ── 문장 찾기 ──────────────────────────────────────────────

    /** 범위를 포함하는(없으면 시작 위치가 든) 문장. 문장 정보가 없으면 문단 전체. */
    fun sentenceFor(paragraphIndex: Int, span: Span): SentenceRef {
        val ui = _ui.value
        val list = ui?.sentences?.get(paragraphIndex).orEmpty()
        list.firstOrNull { it.span.start <= span.start && it.span.end >= span.end }?.let { return it }
        list.firstOrNull { span.start in it.span || span.start < it.span.start }?.let { first ->
            // 선택이 문장 경계를 넘으면 걸친 문장들을 합친다.
            val last = list.lastOrNull { it.span.start < span.end } ?: first
            return if (last === first) first else SentenceRef(paragraphIndex, Span(first.span.start, last.span.end), null, null, null)
        }
        val text = paragraphText(paragraphIndex)
        return SentenceRef(paragraphIndex, ReaderText.trimmed(text, 0, text.length) ?: Span(0, text.length), null, null, null)
    }

    /** 최신 DB 값 기준 문장(해석·해설 표시용). */
    fun sentenceView(paragraphIndex: Int, span: Span): SentenceRef? =
        _ui.value?.sentences?.get(paragraphIndex)?.firstOrNull { it.span == span }

    fun paragraphText(index: Int): String = _ui.value?.paragraph(index)?.text.orEmpty()

    private fun rowOf(index: Int): ReaderRow? = rows[index]

    // ── 사용자 동작 ────────────────────────────────────────────

    /** 스크롤할 때마다: 보이는 첫·끝 문단 ord. */
    fun onVisible(firstOrd: Int, lastOrd: Int) = content.onScroll(firstOrd, lastOrd)

    /** 스크롤이 멈췄을 때: 보이는 문단 + 뒤 문단 몇 개를 내용 쪽에 넘긴다(책: 보이는 문단만 분석, 읽던 위치 저장). */
    fun onSettled(firstOrd: Int, lastOrd: Int, after: Int = 2) {
        val list = _ui.value?.paragraphs ?: return
        val from = list.indexOfFirst { it.index >= firstOrd }.takeIf { it >= 0 } ?: return
        val to = list.indexOfLast { it.index <= lastOrd }.coerceAtLeast(from)
        val visible = list.subList(from, to + 1).mapNotNull { rows[it.index] }
        val next = list.subList((to + 1).coerceAtMost(list.size), (to + 1 + after).coerceAtMost(list.size)).mapNotNull { rows[it.index] }
        content.onSettled(visible, next)
        // 자동 추가: 스크롤이 멈춘 채 잠시 머문 문단만 "읽음"으로 센다(빨리 지나친 문단·잠깐 연 글은 넣지 않는다).
        val shown = visible.filter { !it.heading && it.text.isNotBlank() }
        dwellJob?.cancel()
        if (shown.isNotEmpty() && Graph.settings.autoAdd) dwellJob = scope.launch {
            delay(AutoPick.dwellMs)
            var changed = false
            for (r in shown) {
                if (r.ord in readUnits) continue
                readUnits[r.ord] = content.unitOf(r) ?: continue
                changed = true
            }
            if (changed) harvest()
        }
    }

    fun retryParagraph(index: Int) {
        val row = rowOf(index) ?: return
        scope.launch(Dispatchers.IO) { content.retry(row) }
    }

    /** 짧게 누른 단어(isPhrase=false) 또는 길게 눌러 끈 숙어(isPhrase=true). */
    fun openWord(paragraphIndex: Int, selection: Span, isPhrase: Boolean) {
        val para = _ui.value?.paragraph(paragraphIndex) ?: return
        val row = rowOf(paragraphIndex) ?: return
        val anns = annotations[paragraphIndex].orEmpty()
        val ann = if (isPhrase) ReaderText.exactAnnotation(anns, selection.start, selection.end)
        else ReaderText.coveringAnnotation(anns, selection.start, selection.end)
        val span = ann?.let { Span(it.start, it.end) } ?: selection
        val surface = para.text.substring(span.start, span.end)
        val sentence = sentenceFor(paragraphIndex, span)
        val wasDeck = para.deckSpans.any { it.overlaps(span) }
        val key = nextKey++
        _popup.value = WordPopup(
            key = key, paragraphIndex = paragraphIndex, span = span, surface = surface,
            isPhrase = isPhrase || ann?.info?.isPhrase == true, sentence = sentence.span,
            info = ann?.info, preAnalyzed = ann != null,
            dict = io.github.manig235.gloss.dict.Dictionary.lookup(surface),
            addable = isPhrase || ann?.info?.isPhrase == true || !io.github.manig235.gloss.dict.Stopwords.contains(surface),
        )
        requestExplanation(sentence)
        if (ann != null) {
            if (!ann.info.hasDetails) fetchDetails(key, paragraphIndex, span, ann.info, sentence.span)
            scope.launch {
                withContext(Dispatchers.IO) { store.logTap(ann.info.lemma, null, true, row.doc) }
                saveCard(key, ann.info, paragraphIndex, span, sentence.span, wasDeck)
            }
        } else {
            lookup(key, paragraphIndex, span, surface, isPhrase, sentence.span, wasDeck)
        }
    }

    /** 단어가 아닌 곳(문장 뒤 공백·구두점)을 누름 → 그 자리 앞의 문장 해설. */
    fun openSentence(paragraphIndex: Int, offset: Int) {
        val list = _ui.value?.sentences?.get(paragraphIndex).orEmpty()
        val s = list.lastOrNull { it.span.start <= offset } ?: list.firstOrNull() ?: return
        _popup.value = SentencePopup(nextKey++, paragraphIndex, s.span)
        requestExplanation(s)
    }

    fun openSentenceSpan(paragraphIndex: Int, span: Span) {
        val s = sentenceView(paragraphIndex, span) ?: sentenceFor(paragraphIndex, span)
        _popup.value = SentencePopup(nextKey++, paragraphIndex, s.span)
        requestExplanation(s)
    }

    fun retryPopup() {
        val p = _popup.value as? WordPopup ?: return
        _popup.value = null
        openWord(p.paragraphIndex, p.span, p.isPhrase)
    }

    fun retryExplanation() {
        val p = _popup.value ?: return
        val ref = sentenceView(p.paragraphIndex, p.sentence) ?: sentenceFor(p.paragraphIndex, p.sentence)
        _explain.update { it - (p.paragraphIndex to p.sentence) }
        requestExplanation(ref)
    }

    fun closePopup() { _popup.value = null }

    /** "단어장에 추가": 누른 단어를 이 문장과 함께 카드로 저장한다. */
    fun addToVocab() {
        val p = _popup.value as? WordPopup ?: return
        val card = p.pendingCard
        if (card == null) {
            // 뜻이 아직 안 왔다: 눌러 둔 것만 기억하고, 뜻이 오면 saveCard가 저장한다(그 사이 팝업을 닫아도 저장).
            if (p.canAddEarly) {
                wantAdd += p.key
                updateWord(p.key) { it.copy(addRequested = true) }
            }
            return
        }
        scope.launch {
            withContext(Dispatchers.IO) { vocab.addFromTap(card) }
            updateWord(p.key) { it.copy(save = SaveStatus.Created) }
        }
    }

    /** "단어장에서 빼기": 카드를 지우고 팝업은 그대로 둔다(다시 추가할 수 있게 카드를 들고 있음). */
    fun removeFromVocab() {
        val p = _popup.value as? WordPopup ?: return
        // 사전 뜻으로 저장한 경우 팝업의 info가 비어 있으니 들고 있는 카드의 표제어를 쓴다.
        val lemma = p.pendingCard?.info?.lemma ?: p.info?.lemma ?: return
        scope.launch {
            // 뺀 단어는 "아는 단어"로 기억해 다시 자동으로 넣지 않는다(다시 "단어장에 추가"를 누르면 풀린다).
            val old = withContext(Dispatchers.IO) { vocab.markKnown(lemma) }
            updateWord(p.key) { it.copy(save = SaveStatus.NotSaved, pendingCard = it.pendingCard ?: old?.copy(id = 0)) }
        }
    }

    fun undoRemove(card: Card) {
        scope.launch(Dispatchers.IO) { vocab.addFromTap(card.copy(id = 0)) }
    }

    // ── 어려운 단어 자동 추가 ────────────────────────────────────

    /** 단위 하나에서 이번에 고를 재료: 읽은 문단 수와 그 문단들의 해설(분석이 끝난 문단만). */
    private class UnitWork(val unit: PickUnit) {
        var read = 0
        val candidates = ArrayList<AutoPick.Candidate>()
    }

    /** 자동으로 넣은 단어 하나(발음·예문 채우기용). */
    private class AutoAdd(val ord: Int, val span: Span, val info: WordInfo, val sentence: String)

    /** 읽은 문단의 어려운 단어를 단위마다 정해진 수까지 단어장에 넣는다(scope 스레드). */
    private fun harvest() {
        if (readUnits.isEmpty() || !Graph.settings.autoAdd) return
        if (harvesting) { harvestAgain = true; return }
        val rowsNow = rows
        val annsNow = annotations
        val groups = LinkedHashMap<String, UnitWork>()
        var analyzed = 0
        for ((ord, unit) in readUnits) {
            val g = groups.getOrPut(unit.key) { UnitWork(unit) }
            g.read++
            val row = rowsNow[ord] ?: continue
            if (row.state != AnalysisState.DONE) continue
            analyzed++
            annsNow[ord]?.forEach { a -> g.candidates += AutoPick.Candidate(ord, a.start, a.end, a.info) }
        }
        val sig = (readUnits.size.toLong() shl 32) or analyzed.toLong()
        if (sig == harvestSig) return
        harvestSig = sig
        val here = HashMap(pickedHere)
        harvesting = true
        scope.launch {
            try {
                val added = withContext(Dispatchers.IO) { pickAndAdd(groups.values, here) }
                if (added.isNotEmpty()) {
                    for ((key, _) in added) pickedHere[key] = (pickedHere[key] ?: 0) + 1
                    val first = !Graph.settings.autoAddTipShown
                    if (first) Graph.settings.autoAddTipShown = true
                    _events.tryEmit(ReaderEvent.AutoAdded(added.map { it.second.info.lemma }, first))
                    for ((_, a) in added) if (!a.info.hasDetails) prefetch.addLast(a)
                    prefetchDetails()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                harvestSig = -1L // 다음 스크롤·분석 때 다시 고른다
            } finally {
                harvesting = false
                if (harvestAgain && scope.isActive) { harvestAgain = false; harvest() }
            }
        }
    }

    /** (IO) 단위마다 남은 수만큼 어려운 순으로 골라 넣는다. 넣은 것(단위 키, 단어)을 돌려준다. */
    private fun pickAndAdd(groups: Collection<UnitWork>, here: Map<String, Int>): List<Pair<String, AutoAdd>> {
        val skipTopN = Graph.settings.skipTopN
        val taken = HashSet<String>()
        vocab.lemmas().mapTo(taken) { it.lowercase() }
        vocab.knownLemmas().mapTo(taken) { it.lowercase() }
        val out = ArrayList<Pair<String, AutoAdd>>()
        for (g in groups) {
            if (g.candidates.isEmpty()) continue
            val picked = vocab.autoPicked(g.unit.key)
            val budget = minOf(
                AutoPick.allowed(g.unit.size, g.read) - (here[g.unit.key] ?: 0),
                AutoPick.cap(g.unit.size) - picked.size,
            )
            if (budget <= 0) continue
            val exclude = taken + picked.map { it.lowercase() }
            for (c in AutoPick.choose(g.candidates, budget, exclude, skipTopN, WordFrequency::rank, Stopwords::contains)) {
                val (card, sentence) = autoCard(c) ?: continue
                if (vocab.addAuto(card, g.unit.key)) {
                    taken += c.info.lemma.lowercase()
                    out += g.unit.key to AutoAdd(c.ord, Span(c.start, c.end), card.info, sentence)
                }
            }
        }
        return out
    }

    /** 자동 카드: 그 단어가 든 문장과 함께("단어장에 추가"와 같은 모양). 문장 원문도 돌려준다(발음·예문 요청용). */
    private fun autoCard(c: AutoPick.Candidate): Pair<Card, String>? {
        val row = rows[c.ord] ?: return null
        val text = row.text
        if (c.start < 0 || c.end > text.length || c.start >= c.end) return null
        val span = Span(c.start, c.end)
        val sentence = sentenceFor(c.ord, span).span
        val origin = content.origin(row, c.start)
        val (sentText, aStart, aEnd) = ReaderText.cardSpan(text, sentence.start, sentence.end, span.start, span.end)
        val card = Card(
            info = c.info.copy(surface = text.substring(span.start, span.end)),
            sentence = sentText, answerStart = aStart, answerEnd = aEnd,
            articleId = origin.articleId, articleTitle = origin.title, articleUrl = origin.url,
            source = origin.source, auto = true,
        )
        return card to text.substring(sentence.start.coerceAtLeast(0), sentence.end.coerceAtMost(text.length))
    }

    /** 자동으로 넣은 단어의 발음·유의어·예문을 하나씩 채운다(팝업과 같은 작업을 같이 쓴다 — 누르면 기다렸다 받는다). */
    private fun prefetchDetails() {
        if (prefetchJob?.isActive == true) return
        prefetchJob = scope.launch {
            while (true) {
                val a = prefetch.removeFirstOrNull() ?: break
                val k = a.ord to a.span
                val row = rows[a.ord] ?: continue
                val job = detailJobs[k]?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
                    val full = Graph.analyzer.details(a.info, a.sentence)
                    store.updateAnnotationInfo(row.doc, row.local, a.span.start, a.span.end, full)
                    vocab.updateDetails(full.lemma, full)
                    full
                }.also { detailJobs[k] = it }
                try {
                    job.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    detailJobs.remove(k)
                    // 로그인이 풀렸으면 남은 것도 못 한다 — 누를 때 다시 받는다.
                    if ((e as? AnalyzerException)?.needsLogin == true) prefetch.clear()
                }
            }
        }
    }

    // ── 내부 ──────────────────────────────────────────────────

    private fun lookup(key: Long, paragraphIndex: Int, span: Span, surface: String, isPhrase: Boolean, sentence: Span, wasDeck: Boolean) {
        val sentenceText = paragraphText(paragraphIndex).substring(sentence.start, sentence.end)
        val lookupKey = paragraphIndex to span
        val row = rowOf(paragraphIndex) ?: return
        val deferred = lookups[lookupKey]?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
            // 뜻만 먼저(빠름). 발음·유의어 등은 fetchDetails가 이어서 채운다.
            val raw = Graph.analyzer.quickLookup(surface, sentenceText)
            val info = raw.copy(surface = surface, isPhrase = isPhrase || raw.isPhrase)
            store.addAnnotation(Annotation(doc = row.doc, paragraphIndex = row.local, start = span.start, end = span.end, info = info))
            store.logTap(info.lemma, null, false, row.doc)
            info
        }.also { lookups[lookupKey] = it }
        scope.launch {
            try {
                val info = deferred.await()
                updateWord(key) { it.copy(info = info, error = null) }
                if (!info.hasDetails) fetchDetails(key, paragraphIndex, span, info, sentence)
                saveCard(key, info, paragraphIndex, span, sentence, wasDeck)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lookups.remove(lookupKey)
                updateWord(key) {
                    it.copy(
                        error = if ((e as? AnalyzerException)?.needsLogin == true) "ChatGPT 로그인이 필요해요." else "뜻을 가져오지 못했어요.",
                        needsLogin = (e as? AnalyzerException)?.needsLogin == true,
                    )
                }
                // AI 뜻을 못 받아도 폰 안 사전 뜻이 있으면 그 뜻으로 단어장에 추가할 수 있게 한다.
                val d = (_popup.value as? WordPopup)?.takeIf { it.key == key }?.dict
                val first = d?.senses?.firstOrNull()
                if (d != null && first != null) {
                    val fallback = WordInfo(surface = surface, lemma = d.headword, isPhrase = isPhrase, meaningKo = first.ko, pos = first.pos)
                    saveCard(key, fallback, paragraphIndex, span, sentence, wasDeck)
                } else {
                    // 넣을 뜻이 없다: 눌러 둔 추가는 없던 일로.
                    wantAdd -= key
                    updateWord(key) { it.copy(addRequested = false) }
                }
            }
        }
    }

    /** 발음·유의어·반의어·예문을 불러와 팝업·해설·단어장 카드에 채운다. 실패해도 뜻은 그대로 둔다. */
    private fun fetchDetails(key: Long, paragraphIndex: Int, span: Span, info: WordInfo, sentence: Span) {
        val sentenceText = paragraphText(paragraphIndex).substring(sentence.start, sentence.end)
        val k = paragraphIndex to span
        val row = rowOf(paragraphIndex) ?: return
        updateWord(key) { it.copy(detailsLoading = true) }
        val job = detailJobs[k]?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) {
            val full = Graph.analyzer.details(info, sentenceText)
            store.updateAnnotationInfo(row.doc, row.local, span.start, span.end, full)
            vocab.updateDetails(full.lemma, full)
            full
        }.also { detailJobs[k] = it }
        scope.launch {
            try {
                val full = job.await()
                updateWord(key) { it.copy(info = full.copy(surface = it.info?.surface ?: full.surface), detailsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                detailJobs.remove(k)
                updateWord(key) { it.copy(detailsLoading = false) }
            }
        }
    }

    private suspend fun saveCard(key: Long, info: WordInfo, paragraphIndex: Int, span: Span, sentence: Span, wasDeck: Boolean) {
        val row = rowOf(paragraphIndex) ?: return
        val origin = content.origin(row, span.start)
        val text = paragraphText(paragraphIndex)
        val (sentText, aStart, aEnd) = ReaderText.cardSpan(text, sentence.start, sentence.end, span.start, span.end)
        val card = Card(
            info = info.copy(surface = text.substring(span.start, span.end)),
            sentence = sentText, answerStart = aStart, answerEnd = aEnd,
            articleId = origin.articleId, articleTitle = origin.title, articleUrl = origin.url,
            source = origin.source,
        )
        // 기능어(the, of …)는 뜻만 보여 주고 단어장에 넣지 않는다.
        if (!info.isPhrase && (io.github.manig235.gloss.dict.Stopwords.contains(info.lemma) || io.github.manig235.gloss.dict.Stopwords.contains(text.substring(span.start, span.end)))) {
            wantAdd -= key
            updateWord(key) { it.copy(save = SaveStatus.Skipped, addRequested = false) }
            return
        }
        // 자동 저장하지 않는다: 단어장에 없으면 "단어장에 추가" 버튼을 띄우고 카드를 들고 있는다.
        var status = withContext(Dispatchers.IO) {
            val existing = vocab.byLemma(info.lemma) ?: return@withContext SaveStatus.NotSaved
            val (id, created) = vocab.addFromTap(card)
            when {
                created -> SaveStatus.Created
                id in reencountered -> SaveStatus.Reencountered
                // 다른 기사에서 저장한 단어장 단어(밑줄)를 다시 누름 = 기억 안 남 → 복습 앞당김.
                wasDeck && existing != null && !content.isSameOrigin(existing) -> {
                    Reencounter.record(id)
                    reencountered += id
                    SaveStatus.Reencountered
                }
                else -> SaveStatus.Existing
            }
        }
        // 뜻이 오기 전에 "단어장에 추가"를 눌러 뒀으면 지금 저장한다.
        if (wantAdd.remove(key) && status == SaveStatus.NotSaved) {
            withContext(Dispatchers.IO) { vocab.addFromTap(card) }
            status = SaveStatus.Created
        }
        updateWord(key) { it.copy(save = status, pendingCard = card, addRequested = false) }
    }

    private fun updateWord(key: Long, f: (WordPopup) -> WordPopup) {
        _popup.update { p -> if (p is WordPopup && p.key == key) f(p) else p }
    }

    private fun requestExplanation(ref: SentenceRef) {
        if (ref.explanationKo != null) return
        val k = ref.paragraphIndex to ref.span
        val row = rowOf(ref.paragraphIndex) ?: return
        val cur = _explain.value[k]
        if (cur != null && (cur.loading || cur.text != null)) return
        _explain.update { it + (k to ExplainState(loading = true)) }
        val paragraph = paragraphText(ref.paragraphIndex)
        val sentenceText = paragraph.substring(ref.span.start, ref.span.end)
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val t = Graph.analyzer.explainSentence(sentenceText, paragraph)
                    // 분석이 그 사이에 끝났을 수도 있으니 저장 직전에 문장 행을 다시 찾는다.
                    val idx = ref.storedIndex ?: sentenceView(ref.paragraphIndex, ref.span)?.storedIndex
                    if (idx != null) store.setSentenceExplanation(row.doc, row.local, idx, t)
                    t
                }
                _explain.update { it + (k to ExplainState(text = text)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _explain.update { it + (k to ExplainState(error = "해설을 만들지 못했어요.")) }
            }
        }
    }
}
