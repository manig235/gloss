package io.github.manig235.gloss.books

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.AnalysisQueue
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.DocKey
import io.github.manig235.gloss.data.DocKind
import io.github.manig235.gloss.reader.CardOrigin
import io.github.manig235.gloss.reader.ContentSnapshot
import io.github.manig235.gloss.reader.PickUnit
import io.github.manig235.gloss.reader.ReaderContent
import io.github.manig235.gloss.reader.ReaderHead
import io.github.manig235.gloss.reader.ReaderRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** 문단 위에 붙일 장 머리(편 이름·장 제목). */
data class ChapterHead(val partTitle: String?, val chapterTitle: String?)

/** 책 읽기 화면에 필요한 덧붙임(ReaderUi.extra). */
data class BookUi(
    val book: Book,
    val mode: ReadMode,
    /** 장 단위 모드의 지금 장(한번에 읽기에서는 보고 있는 장). */
    val chapter: BookChapter?,
    val chapterLabel: String?,
    val prev: BookChapter?,
    val next: BookChapter?,
    /** ord → 그 문단 위에 보일 머리. */
    val heads: Map<Int, ChapterHead>,
    /** 아래에 더 읽어 올 것이 있다(창 끝이 아직 경계가 아님). */
    val moreBelow: Boolean,
    /**
     * 창이 경계(책/장)의 맨 앞에서 시작한다. 아니면 머리글 항목을 빼야 한다 — 맨 위 항목이 머리글이면
     * 위에 조각을 붙일 때 목록이 머리글에 붙어 있어 화면이 위로 끌려 올라간다(문단 key로 자리를 지켜야 한다).
     */
    val atStart: Boolean,
    /** 다음 장 본문이 아직 들어오는 중(큰 책 받는 중). */
    val waiting: Boolean,
    val attribution: String?,
    /** (장 첫 ord, 장 이름) — ord 순. 위 막대에 지금 읽는 장 이름을 보일 때. */
    val labels: List<Pair<Int, String>> = emptyList(),
) {
    fun labelAt(ord: Int): String? = labels.lastOrNull { it.first <= ord }?.second
}

/** 스크롤 요청(ord 문단을 화면 맨 위로). seq가 바뀌면 새 요청. */
data class ScrollRequest(val ord: Int, val seq: Int)

/**
 * 책 한 권 읽기. 화면에 올리는 것은 "창" — 이어진 조각 몇 개(보통 2~6개)다. 스크롤이 창 끝에 가까워지면 다음 조각을
 * 붙이고 먼 쪽 조각은 내린다. 조각은 보이지 않는 단위라 화면에서는 끊김 없이 이어진다.
 *
 * - 장 단위(기본): 창이 지금 장 안으로 묶인다. 끝에 "다음 장" 버튼.
 * - 한번에 읽기: 창이 장 경계를 넘어 이어진다(장 제목은 문단 위 머리로).
 * - 읽던 위치(장 + 장 안 문단)는 두 모드 공통, 스크롤이 멈추고 자리가 바뀌었으면 저장([PositionGate]). 모드는 책마다 기억.
 * - 장의 마지막 문단이 화면에 보이면 그 장을 읽음으로 표시([ReadMarks]).
 * - 분석: 스크롤이 멈추면 보이는 문단 + 뒤 2개만 큐에 넣는다([AnalysisQueue.want]).
 */
class BookReaderContent(
    private val slug: String,
    private val startChapter: Int?,
    private val startParagraph: Int?,
) : ReaderContent {
    private val store = Graph.books
    private val owner = "book:$slug:${System.identityHashCode(this)}"
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val trigger = MutableStateFlow(0)

    override val changes: Flow<Any> = combine(Graph.db.booksVersion, trigger) { a, b -> a to b }

    private val _scroll = MutableStateFlow<ScrollRequest?>(null)
    val scroll: StateFlow<ScrollRequest?> = _scroll
    private var scrollSeq = 0

    // 아래 값은 lock 안에서만 바꾼다.
    @Volatile private var book: Book? = null
    private var chapters: List<BookChapter> = emptyList()
    private var segments: List<BookSegment> = emptyList()
    private var parts: Map<Long, BookPart> = emptyMap()
    private var partSizes: Map<Long, Int> = emptyMap()
    private var mode = ReadMode.CHAPTER
    private var current = 0          // 장 단위 모드의 장 idx
    private var winFrom = 0          // 창 [winFrom, winTo) — ord
    private var winTo = 0
    private var initialized = false
    private var lastFirst = -1
    /** 다음에 load할 때 본문을 만들어야 할 장(성경처럼 처음 열 때 만드는 장). */
    private var pendingEnsure: Int? = null
    @Volatile private var lastTasks: List<AnalysisQueue.Task> = emptyList()
    @Volatile private var resumed = false
    /** 읽던 위치 저장 규칙(lock 안에서). */
    private val gate = PositionGate()

    val bookId: Long? get() = book?.id

    override suspend fun load(): ContentSnapshot? {
        val b = store.bySlug(slug) ?: return null
        refreshMeta(b)
        val adapter = BookSources.of(b.source)
        val ensure = synchronized(lock) {
            if (!initialized) {
                mode = b.readMode
                val chIdx = (startChapter ?: b.posChapter).coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
                current = chIdx
                pendingEnsure = chIdx
            }
            pendingEnsure.also { pendingEnsure = null }
        }
        if (ensure != null) {
            chapters.firstOrNull { it.index == ensure }?.takeIf { !it.ready }?.let { ch ->
                runCatching { adapter.ensureChapter(b, ch) }
                refreshMeta(store.bySlug(slug) ?: b)
            }
        }
        val (segs, ui) = synchronized(lock) {
            if (!initialized) {
                val ch = chapters.firstOrNull { it.index == current }
                if (ch != null) {
                    val para = when {
                        startChapter != null -> startParagraph ?: 0
                        else -> b.posParagraph
                    }.coerceIn(0, (ch.paragraphCount - 1).coerceAtLeast(0))
                    val ord = ch.firstOrd + para
                    windowAround(ord)
                    if (para > 0 || startChapter != null) requestScroll(ord)
                    initialized = segments.any { it.chapterId == ch.id }
                }
            } else if (winTo <= winFrom) {
                // 장이 막 들어왔을 수 있다(받는 중) — 다시 창을 잡는다.
                chapters.firstOrNull { it.index == current }?.let { windowAround(it.firstOrd) }
            }
            val segs = segments.filter { it.firstOrd >= winFrom && it.endOrd <= winTo }
            segs to buildUi(b, segs, adapter)
        }
        val ids = segs.map { it.id }
        val segById = segs.associateBy { it.id }
        val rows = store.paragraphs(ids).mapNotNull { p ->
            val seg = segById[p.segmentId] ?: return@mapNotNull null
            ReaderRow(seg.firstOrd + p.index, DocKey.bookSegment(seg.id), p.index, p.text, p.state, p.kind == ParagraphKind.HEADING, p.extra)
        }.sortedBy { it.ord }
        return ContentSnapshot(
            head = ReaderHead(b.title, b.author.orEmpty(), ui.attribution),
            rows = rows,
            sentences = Graph.analysis.sentences(DocKind.BOOK, ids),
            annotations = Graph.analysis.annotations(DocKind.BOOK, ids),
            extra = ui,
        )
    }

    private fun refreshMeta(b: Book) {
        val chs = store.chapters(b.id)
        val segs = store.segments(b.id)
        val ps = store.parts(b.id).associateBy { it.id }
        synchronized(lock) {
            book = b
            chapters = chs
            segments = segs
            parts = ps
            partSizes = chs.mapNotNull { it.partId }.groupingBy { it }.eachCount()
        }
    }

    // ── 창 ──────────────────────────────────────────────────

    /** 지금 모드의 경계(ord). 장 단위면 지금 장, 아니면 책 전체. */
    private fun bounds(): IntRange {
        if (mode == ReadMode.CONTINUOUS) return 0..Int.MAX_VALUE
        val ch = chapters.firstOrNull { it.index == current } ?: return 0..-1
        return ch.firstOrd until ch.firstOrd + maxOf(ch.paragraphCount, 1)
    }

    private fun inBounds(s: BookSegment): Boolean { val b = bounds(); return s.firstOrd >= b.first && s.endOrd - 1 <= b.last }

    /** ord가 든 조각과 그다음 조각으로 창을 잡는다. */
    private fun windowAround(ord: Int) {
        val inB = segments.filter(::inBounds)
        val seg = inB.lastOrNull { it.firstOrd <= ord } ?: inB.firstOrNull()
        if (seg == null) { winFrom = ord; winTo = ord; return }
        val i = inB.indexOf(seg)
        winFrom = seg.firstOrd
        winTo = (inB.getOrNull(i + 1) ?: seg).endOrd
        // 조각 앞부분이면 앞 조각도(위로 조금 올려도 끊기지 않게).
        if (ord - seg.firstOrd < 3) inB.getOrNull(i - 1)?.let { winFrom = it.firstOrd }
    }

    private fun requestScroll(ord: Int) { _scroll.value = ScrollRequest(ord, ++scrollSeq) }

    fun consumeScroll(seq: Int) { if (_scroll.value?.seq == seq) _scroll.value = null }

    override fun onScroll(firstOrd: Int, lastOrd: Int) {
        val changed = synchronized(lock) {
            lastFirst = firstOrd
            val inB = segments.filter(::inBounds)
            val win = inB.filter { it.firstOrd >= winFrom && it.endOrd <= winTo }
            if (win.isEmpty()) return
            var changed = false
            val last = win.last()
            if (lastOrd >= last.endOrd - 12) {
                val next = inB.firstOrNull { it.firstOrd >= last.endOrd }
                if (next != null) { winTo = next.endOrd; changed = true }
                else if (mode == ReadMode.CONTINUOUS) {
                    // 다음 장 본문이 아직 없으면(성경: 처음 여는 장) 만들어 달라고 표시.
                    val ch = chapters.firstOrNull { it.id == last.chapterId }
                    chapters.firstOrNull { ch != null && it.index == ch.index + 1 && !it.ready }?.let {
                        if (pendingEnsure == null) { pendingEnsure = it.index; changed = true }
                    }
                }
            }
            val first = win.first()
            if (firstOrd <= first.firstOrd + 4) {
                val prev = inB.lastOrNull { it.endOrd <= first.firstOrd }
                if (prev != null) { winFrom = prev.firstOrd; changed = true }
            }
            // 창이 너무 커지면 보이는 곳에서 먼 쪽 조각을 내린다.
            val now = inB.filter { it.firstOrd >= winFrom && it.endOrd <= winTo }
            if (now.size > MAX_WINDOW) {
                val vis = now.indexOfFirst { firstOrd < it.endOrd }.coerceAtLeast(0)
                if (vis > now.size / 2) winFrom = now[1].firstOrd else winTo = now[now.size - 2].endOrd
                changed = true
            }
            changed
        }
        if (changed) trigger.value++
    }

    override fun onSettled(visible: List<io.github.manig235.gloss.reader.ReaderRow>, after: List<io.github.manig235.gloss.reader.ReaderRow>) {
        // 1) 읽던 위치(장 + 장 안 문단)
        val top = visible.firstOrNull()
        val b = book
        if (top != null && b != null) {
            val ch = synchronized(lock) { chapters.lastOrNull { it.firstOrd <= top.ord } }
            if (ch != null) {
                if (mode == ReadMode.CONTINUOUS) synchronized(lock) { current = ch.index }
                // 이 화면에서 실제로 움직였을 때만(뒤로 가기 스택에서 돌아와 복원된 자리로 남의 새 위치를 덮어쓰지 않게).
                val para = top.ord - ch.firstOrd
                if (synchronized(lock) { gate.settle(ch.index, para) }) io.launch { store.savePosition(b.id, ch.index, para) }
            }
            // 장의 마지막 문단이 보였으면 그 장은 읽음.
            val done = synchronized(lock) { ReadMarks.finished(chapters, visible.map { it.ord }) }
            if (done.isNotEmpty()) io.launch { store.markRead(done.map { it.id }) }
        }
        // 2) 보이는 문단 + 뒤 2개만 분석(빨리 지나친 문단은 여기 오지 않는다 — 멈췄을 때만 불린다).
        val tasks = (visible + after)
            .filter { !it.heading && it.text.isNotBlank() && it.state != AnalysisState.DONE }
            .map { AnalysisQueue.Task(it.doc, it.local, it.text) }
        lastTasks = tasks
        if (resumed) AnalysisQueue.want(owner, tasks)
    }

    // ── 모드·장 이동(메인 스레드) ──────────────────────────────

    fun setMode(m: ReadMode) {
        val b = book ?: return
        synchronized(lock) {
            if (mode == m) return
            val anchor = lastFirst.takeIf { it >= 0 } ?: winFrom
            mode = m
            chapters.lastOrNull { it.firstOrd <= anchor }?.let { current = it.index }
            windowAround(anchor)
            requestScroll(anchor)
        }
        io.launch { store.setReadMode(b.id, m) }
        trigger.value++
    }

    fun goChapter(index: Int) {
        val b = book ?: return
        synchronized(lock) {
            val ch = chapters.firstOrNull { it.index == index } ?: return
            current = index
            if (!ch.ready) pendingEnsure = index
            windowAround(ch.firstOrd)
            requestScroll(ch.firstOrd)
            initialized = true
        }
        synchronized(lock) { gate.moved(index, 0) }
        io.launch { store.savePosition(b.id, index, 0) }
        trigger.value++
    }

    // ── 화면 ────────────────────────────────────────────────

    private fun buildUi(b: Book, segs: List<BookSegment>, adapter: BookSourceAdapter): BookUi {
        val chById = chapters.associateBy { it.id }
        val heads = HashMap<Int, ChapterHead>()
        for (s in segs) {
            if (s.index != 0) continue
            val ch = chById[s.chapterId] ?: continue
            val part = ch.partId?.let { parts[it] }
            val firstInPart = part != null && chapters.firstOrNull { it.partId == part.id }?.id == ch.id
            val single = part != null && (partSizes[part.id] ?: 0) <= 1
            heads[s.firstOrd] = ChapterHead(
                partTitle = if (firstInPart) part!!.title else null,
                chapterTitle = if (single) null else adapter.chapterTitle(b, ch),
            )
        }
        val cur = if (mode == ReadMode.CHAPTER) chapters.firstOrNull { it.index == current }
        else chapters.lastOrNull { it.firstOrd <= (lastFirst.takeIf { it >= 0 } ?: winFrom) }
        val last = segs.lastOrNull()
        val lastCh = last?.let { chById[it.chapterId] }
        val inB = segments.filter(::inBounds)
        val moreBelow = last != null && inB.any { it.firstOrd >= last.endOrd }
        val atStart = segs.firstOrNull()?.let { f -> inB.none { it.endOrd <= f.firstOrd } } ?: true
        val nextCh = lastCh?.let { lc -> chapters.firstOrNull { it.index == lc.index + 1 } }
        val waiting = !moreBelow && b.state == BookState.IMPORTING && (nextCh == null || !nextCh.ready)
        return BookUi(
            book = b, mode = mode, chapter = cur, chapterLabel = cur?.let { labelOf(it) },
            prev = cur?.let { c -> chapters.firstOrNull { it.index == c.index - 1 } },
            next = cur?.let { c -> chapters.firstOrNull { it.index == c.index + 1 } },
            heads = heads, moreBelow = moreBelow, atStart = atStart, waiting = waiting, attribution = adapter.attribution(b),
            labels = chapters.map { it.firstOrd to labelOf(it) },
        )
    }

    private fun labelOf(ch: BookChapter): String {
        val part = ch.partId?.let { parts[it] }
        return when {
            part == null -> book?.let { BookSources.of(it.source).chapterTitle(it, ch) } ?: ch.title
            (partSizes[part.id] ?: 0) <= 1 -> part.title
            else -> "${part.title} · ${ch.title}"
        }
    }

    // ── 분석·카드 ────────────────────────────────────────────

    override fun onOpen() {
        val b = store.bySlug(slug) ?: return
        store.touchOpened(b.id)
        // 지난번에 하다 끊긴 문단(RUNNING)은 다시 기다리는 상태로.
        Graph.analysis.resetRunning(DocKind.BOOK, store.segments(b.id).map { it.id })
    }

    override fun resume() {
        resumed = true
        if (lastTasks.isNotEmpty()) AnalysisQueue.want(owner, lastTasks)
    }

    override fun pause() {
        resumed = false
        AnalysisQueue.release(owner)
    }

    override suspend fun retry(row: ReaderRow) {
        Graph.analysis.setParagraphState(row.doc, row.local, AnalysisState.PENDING)
        if (resumed) AnalysisQueue.want(owner, listOf(AnalysisQueue.Task(row.doc, row.local, row.text)) + lastTasks)
    }

    override fun origin(row: ReaderRow, offset: Int): CardOrigin {
        val b = book ?: return CardOrigin(null, null, null)
        val adapter = BookSources.of(b.source)
        val (ch, part, size) = synchronized(lock) {
            val ch = chapters.lastOrNull { it.firstOrd <= row.ord }
            val part = ch?.partId?.let { parts[it] }
            Triple(ch, part, part?.let { partSizes[it.id] } ?: 0)
        }
        val src = ch?.let {
            adapter.cardSource(b, it, part, size, row.ord - it.firstOrd,
                BookParagraph(row.doc.id, row.local, if (row.heading) ParagraphKind.HEADING else ParagraphKind.BODY, row.text, row.state, row.extra), offset)
        }
        return CardOrigin(articleId = null, title = b.title, url = adapter.pageUrl(b), source = src)
    }

    override fun isSameOrigin(card: Card): Boolean = card.source?.book == slug

    /** 자동 추가 단위 = 장 하나(어느 모드로 읽든 같다). */
    override fun unitOf(row: ReaderRow): PickUnit? {
        val ch = synchronized(lock) { chapters.lastOrNull { it.firstOrd <= row.ord } } ?: return null
        return ch.paragraphCount.takeIf { it > 0 }?.let { PickUnit("book:$slug:${ch.index}", it) }
    }

    fun close() {
        AnalysisQueue.release(owner)
    }

    private companion object {
        const val MAX_WINDOW = 6
    }
}
