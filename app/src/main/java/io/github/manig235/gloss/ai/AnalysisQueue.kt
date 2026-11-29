package io.github.manig235.gloss.ai

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.codex.CodexRuntime
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Annotation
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
 * 기사 문단을 위에서부터 차례로 미리 분석해 DB에 저장한다. 읽기 화면이 열릴 때 [start], 닫힐 때 [stop].
 * 사용자가 보고 있는 문단을 [prioritize]로 앞당긴다.
 *
 * - 앱 전체에서 동시에 [MAX_CONCURRENT]개 문단까지만 AI에 보낸다.
 * - 다음 문단은 "보고 있는 문단 → 그 아래 → 위" 순으로 고른다.
 * - 실패한 문단은 한 번 더 시도한 뒤 FAILED로 둔다(다음에 기사를 다시 열면 다시 시도).
 * - 로그인이 필요하면 그 기사의 분석을 멈추고 [loginRequired]를 켠다(문단은 PENDING으로 돌려 둔다).
 * - 열린 기사가 하나라도 있으면 Codex 프로세스를 살려 두고, 마지막 기사를 닫으면 1분 뒤 내린다(CodexRuntime.keepAlive).
 */
object AnalysisQueue {
    private const val MAX_CONCURRENT = 2
    private const val MAX_ATTEMPTS = 2

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<Long, Job>()
    private val priority = HashMap<Long, Int>()
    private val permits = Semaphore(MAX_CONCURRENT)

    private val _loginRequired = MutableStateFlow(false)
    /** 분석이 ChatGPT 로그인 때문에 멈췄는가. 로그인 후 [start]를 다시 부르면 이어서 한다. */
    val loginRequired: StateFlow<Boolean> = _loginRequired

    init {
        CodexRuntime.keepAlive = { synchronized(jobs) { jobs.isNotEmpty() } }
    }

    fun start(articleId: Long) {
        synchronized(jobs) {
            if (jobs[articleId]?.isActive == true) return
            _loginRequired.value = false
            val job = scope.launch { run(articleId) }
            jobs[articleId] = job
            // 다 끝나도 기사가 열려 있는 동안은 keepAlive가 true여야 한다(즉석 조회·문장 해설). 그래서 끝나도 지우지 않는다.
        }
    }

    fun prioritize(articleId: Long, paragraphIndex: Int) {
        synchronized(priority) { priority[articleId] = paragraphIndex }
    }

    fun stop(articleId: Long) {
        val last = synchronized(jobs) {
            jobs.remove(articleId)?.cancel()
            jobs.isEmpty()
        }
        synchronized(priority) { priority.remove(articleId) }
        if (last) CodexRuntime.scheduleIdleStop()
    }

    private suspend fun run(articleId: Long) = coroutineScope {
        val store = Graph.articles
        val skip = WordFrequency.topN(Graph.settings.skipTopN)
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
            val want = synchronized(priority) { priority[articleId] } ?: 0
            val next = pending.firstOrNull { it.index >= want } ?: pending.lastOrNull { it.index < want } ?: return null
            inFlight += next.index
            next
        }

        val workers = (0 until MAX_CONCURRENT).map {
            launch {
                while (true) {
                    permits.withPermit {
                        val next = pick() ?: return@withPermit null
                        store.setParagraphState(articleId, next.index, AnalysisState.RUNNING)
                        try {
                            val result = Graph.analyzer.analyzeParagraph(next.text, skip)
                            store.saveAnalysis(
                                articleId, next.index,
                                result.sentences.mapIndexed { i, s -> Sentence(articleId, next.index, i, s.start, s.end, s.translationKo) },
                                result.words.map { w -> Annotation(articleId = articleId, paragraphIndex = next.index, start = w.start, end = w.end, info = w.info) },
                            )
                        } catch (e: CancellationException) {
                            store.setParagraphState(articleId, next.index, AnalysisState.PENDING)
                            throw e
                        } catch (e: AnalyzerException) {
                            if (e.needsLogin) {
                                store.setParagraphState(articleId, next.index, AnalysisState.PENDING)
                                synchronized(lock) { stopped = true }
                                _loginRequired.value = true
                            } else {
                                fail(articleId, next.index, attempts, lock)
                            }
                        } catch (e: Exception) {
                            fail(articleId, next.index, attempts, lock)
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
    private suspend fun fail(articleId: Long, index: Int, attempts: HashMap<Int, Int>, lock: Any) {
        val n = synchronized(lock) { (attempts[index] ?: 0) + 1 }.also { synchronized(lock) { attempts[index] = it } }
        if (n < MAX_ATTEMPTS) {
            delay(2_000)
            Graph.articles.setParagraphState(articleId, index, AnalysisState.PENDING)
        } else {
            Graph.articles.setParagraphState(articleId, index, AnalysisState.FAILED)
        }
    }
}
