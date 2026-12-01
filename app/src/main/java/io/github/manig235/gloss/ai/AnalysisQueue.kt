package io.github.manig235.gloss.ai

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.codex.CodexRuntime
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Annotation
import io.github.manig235.gloss.data.DocKey
import io.github.manig235.gloss.data.DocKind
import io.github.manig235.gloss.data.Paragraph
import io.github.manig235.gloss.data.Sentence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 문단 미리 분석 큐. 문서는 [DocKey](종류+id)로 구분한다. 두 가지 방식이 있다.
 *
 * - **기사(문서 전체)**: [start]로 기사 문단을 위에서부터 차례로 분석해 DB에 저장한다. 닫힐 때 [stop].
 *   사용자가 보고 있는 문단을 [prioritize]로 앞당긴다. 다음 문단은 "보고 있는 문단 → 그 아래 → 위" 순.
 * - **책(보이는 문단만)**: 읽기 화면이 [want]로 "지금 보이는 문단 + 뒤 2개"를 넘긴다. 목록이 바뀌면 거기 없는 문단은
 *   (이미 AI에 보낸 것만 빼고) 하지 않는다 — 빨리 지나친 문단은 건너뛰고, 다시 보이면 그때 넣는다. 닫힐 때 [release].
 *
 * 공통:
 * - 앱 전체에서 동시에 [MAX_CONCURRENT]개 문단까지만 AI에 보낸다.
 * - 실패한 문단은 한 번 더 시도한 뒤 FAILED로 둔다(다음에 다시 열면 다시 시도).
 * - 로그인이 필요하면 그 문서의 분석을 멈추고 [loginRequired]를 켠다(문단은 PENDING으로 돌려 둔다).
 * - 열린 문서가 하나라도 있으면 Codex 프로세스를 살려 두고, 마지막 문서를 닫으면 1분 뒤 내린다(CodexRuntime.keepAlive).
 */
object AnalysisQueue {
    private const val MAX_CONCURRENT = 2
    private const val MAX_ATTEMPTS = 2

    /** 책 방식에서 분석할 문단 하나. */
    data class Task(val doc: DocKey, val index: Int, val text: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<DocKey, Job>()
    private val priority = HashMap<DocKey, Int>()
    private val permits = Semaphore(MAX_CONCURRENT)

    private class Session(val job: Job) {
        @Volatile var wanted: List<Task> = emptyList()
        /** 로그인이 필요해 멈췄다. 목록이 다시 오면(로그인 뒤 스크롤) 풀린다. */
        @Volatile var stopped = false
    }
    private val sessions = HashMap<String, Session>()

    private val _loginRequired = MutableStateFlow(false)
    /** 분석이 ChatGPT 로그인 때문에 멈췄는가. 로그인 후 [start]/[want]를 다시 부르면 이어서 한다. */
    val loginRequired: StateFlow<Boolean> = _loginRequired

    init {
        CodexRuntime.keepAlive = { synchronized(jobs) { jobs.isNotEmpty() || sessions.isNotEmpty() } }
    }

    // ── 기사: 문서 전체 ─────────────────────────────────────────

    fun start(doc: DocKey) {
        require(doc.kind == DocKind.ARTICLE) { "문서 전체 분석은 기사만" }
        synchronized(jobs) {
            if (jobs[doc]?.isActive == true) return
            _loginRequired.value = false
            val job = scope.launch { runArticle(doc) }
            jobs[doc] = job
            // 다 끝나도 기사가 열려 있는 동안은 keepAlive가 true여야 한다(즉석 조회·문장 해설). 그래서 끝나도 지우지 않는다.
        }
    }

    fun prioritize(doc: DocKey, paragraphIndex: Int) {
        synchronized(priority) { priority[doc] = paragraphIndex }
    }

    fun stop(doc: DocKey) {
        val last = synchronized(jobs) {
            jobs.remove(doc)?.cancel()
            jobs.isEmpty() && sessions.isEmpty()
        }
        synchronized(priority) { priority.remove(doc) }
        if (last) CodexRuntime.scheduleIdleStop()
    }

    private suspend fun runArticle(doc: DocKey) = coroutineScope {
        val articleId = doc.id
        val store = Graph.articles
        val attempts = HashMap<Int, Int>()
        val inFlight = HashSet<Int>()
        val lock = Any()
        var stopped = false

        // 지난번에 하다 끊긴 문단(RUNNING)과 실패한 문단은 다시 대기열로.
        store.paragraphs(articleId).filter { it.state == AnalysisState.RUNNING || it.state == AnalysisState.FAILED }
            .forEach { store.setParagraphState(articleId, it.index, AnalysisState.PENDING) }

        fun pick(): Paragraph? = synchronized(lock) {
            if (stopped) return null
            val pending = store.paragraphs(articleId).filter { it.state == AnalysisState.PENDING && it.index !in inFlight && it.text.isNotBlank() }
            val want = synchronized(priority) { priority[doc] } ?: 0
            val next = pending.firstOrNull { it.index >= want } ?: pending.lastOrNull { it.index < want } ?: return null
            inFlight += next.index
            next
        }

        val workers = (0 until MAX_CONCURRENT).map {
            launch {
                while (true) {
                    permits.withPermit {
                        val next = pick() ?: return@withPermit null
                        try {
                            when (analyze(doc, next.index, next.text)) {
                                Outcome.LOGIN -> synchronized(lock) { stopped = true }
                                Outcome.FAILED -> fail(doc, next.index, attempts, lock)
                                Outcome.DONE -> Unit
                            }
                        } finally {
                            synchronized(lock) { inFlight -= next.index }
                        }
                        next
                    } ?: break
                }
            }
        }
        workers.forEach { it.join() }
    }

    /** 실패 처리: 첫 실패면 잠깐 뒤 다시 대기열로, 두 번째면 FAILED. */
    private suspend fun fail(doc: DocKey, index: Int, attempts: HashMap<Int, Int>, lock: Any) {
        val n = synchronized(lock) { (attempts[index] ?: 0) + 1 }.also { synchronized(lock) { attempts[index] = it } }
        if (n < MAX_ATTEMPTS) {
            delay(2_000)
            Graph.analysis.setParagraphState(doc, index, AnalysisState.PENDING)
        } else {
            Graph.analysis.setParagraphState(doc, index, AnalysisState.FAILED)
        }
    }

    // ── 책: 보이는 문단만 ────────────────────────────────────────

    /**
     * [owner](읽기 화면 하나)가 지금 분석했으면 하는 문단 목록(앞일수록 먼저). 이미 분석된 문단은 넣지 않아도 되고,
     * 넣어도 DB 상태를 보고 건너뛴다. 빈 목록이면 새로 보내지 않는다(보내 둔 것은 끝까지 한다).
     */
    fun want(owner: String, tasks: List<Task>) {
        synchronized(jobs) {
            val s = sessions[owner]
            if (s != null && s.job.isActive) {
                if (s.stopped && s.wanted != tasks) s.stopped = false
                s.wanted = tasks
                return
            }
            _loginRequired.value = false
            lateinit var session: Session
            val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { runVisible(session) }
            session = Session(job).also { it.wanted = tasks }
            sessions[owner] = session
            job.start()
        }
    }

    fun release(owner: String) {
        val last = synchronized(jobs) {
            sessions.remove(owner)?.job?.cancel()
            jobs.isEmpty() && sessions.isEmpty()
        }
        if (last) CodexRuntime.scheduleIdleStop()
    }

    private suspend fun runVisible(session: Session) = coroutineScope {
        val lock = Any()
        val inFlight = HashSet<Pair<DocKey, Int>>()
        val finished = HashSet<Pair<DocKey, Int>>()   // 이번 화면에서 끝냈거나 포기한 문단
        val attempts = HashMap<Pair<DocKey, Int>, Int>()
        fun pick(): Task? = synchronized(lock) {
            if (session.stopped) return null
            session.wanted.firstOrNull { t -> (t.doc to t.index).let { it !in inFlight && it !in finished } && t.text.isNotBlank() }
                ?.also { inFlight += it.doc to it.index }
        }

        val workers = (0 until MAX_CONCURRENT).map {
            launch {
                while (true) {
                    val t = pick()
                    if (t == null) { delay(250); continue }
                    val key = t.doc to t.index
                    try {
                        val outcome = permits.withPermit { analyze(t.doc, t.index, t.text) }
                        synchronized(lock) {
                            when (outcome) {
                                Outcome.DONE -> finished += key
                                Outcome.LOGIN -> session.stopped = true
                                Outcome.FAILED -> {
                                    val n = (attempts[key] ?: 0) + 1
                                    attempts[key] = n
                                    if (n >= MAX_ATTEMPTS) finished += key
                                }
                            }
                        }
                        if (outcome == Outcome.FAILED) {
                            val gaveUp = synchronized(lock) { key in finished }
                            if (!gaveUp) delay(2_000)
                            Graph.analysis.setParagraphState(t.doc, t.index, if (gaveUp) AnalysisState.FAILED else AnalysisState.PENDING)
                        }
                    } finally {
                        synchronized(lock) { inFlight -= key }
                    }
                }
            }
        }
        workers.forEach { it.join() }
    }

    // ── 공통 ────────────────────────────────────────────────

    private enum class Outcome { DONE, FAILED, LOGIN }

    /** 문단 하나를 분석해 저장한다. 취소되면 PENDING으로 돌려 두고 다시 던진다. */
    private suspend fun analyze(doc: DocKey, index: Int, text: String): Outcome {
        val store = Graph.analysis
        val skip = WordFrequency.topN(Graph.settings.skipTopN)
        store.setParagraphState(doc, index, AnalysisState.RUNNING)
        return try {
            val result = Graph.analyzer.analyzeParagraph(text, skip)
            store.saveAnalysis(
                doc, index,
                result.sentences.mapIndexed { i, s -> Sentence(doc, index, i, s.start, s.end, s.translationKo) },
                result.words.map { w -> Annotation(doc = doc, paragraphIndex = index, start = w.start, end = w.end, info = w.info) },
            )
            Outcome.DONE
        } catch (e: CancellationException) {
            // 앱(또는 테스트)이 DB를 닫으며 취소했으면 되돌릴 곳이 없다 — 다음에 열 때 RUNNING을 PENDING으로 돌린다.
            runCatching { store.setParagraphState(doc, index, AnalysisState.PENDING) }
            throw e
        } catch (e: AnalyzerException) {
            if (e.needsLogin) {
                store.setParagraphState(doc, index, AnalysisState.PENDING)
                _loginRequired.value = true
                Outcome.LOGIN
            } else Outcome.FAILED
        } catch (e: Exception) {
            Outcome.FAILED
        }
    }
}
