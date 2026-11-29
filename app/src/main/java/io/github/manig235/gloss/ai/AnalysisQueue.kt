package io.github.manig235.gloss.ai

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Annotation
import io.github.manig235.gloss.data.Sentence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 기사 문단을 위에서부터 차례로 미리 분석해 DB에 저장한다. 읽기 화면이 열릴 때 [start], 닫힐 때 [stop].
 * 사용자가 보고 있는 문단을 [prioritize]로 앞당긴다.
 *
 * 단순한 첫 구현(한 번에 한 문단). ai/ 담당 작업이 재시도·동시성·Codex 수명 관리로 다듬는다. 공개 시그니처는 유지.
 */
object AnalysisQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<Long, Job>()
    private val priority = HashMap<Long, Int>()
    private val lock = Mutex()

    fun start(articleId: Long) {
        synchronized(jobs) {
            if (jobs[articleId]?.isActive == true) return
            jobs[articleId] = scope.launch { run(articleId) }
        }
    }

    fun prioritize(articleId: Long, paragraphIndex: Int) {
        synchronized(priority) { priority[articleId] = paragraphIndex }
    }

    fun stop(articleId: Long) {
        synchronized(jobs) { jobs.remove(articleId)?.cancel() }
    }

    private suspend fun run(articleId: Long) {
        val store = Graph.articles
        while (true) {
            val pending = store.paragraphs(articleId).filter { it.state == AnalysisState.PENDING || it.state == AnalysisState.RUNNING }
            if (pending.isEmpty()) return
            val want = synchronized(priority) { priority[articleId] } ?: 0
            val next = pending.firstOrNull { it.index >= want } ?: pending.first()
            store.setParagraphState(articleId, next.index, AnalysisState.RUNNING)
            try {
                val result = lock.withLock { Graph.analyzer.analyzeParagraph(next.text, emptySet()) }
                store.saveAnalysis(
                    articleId, next.index,
                    result.sentences.mapIndexed { i, s -> Sentence(articleId, next.index, i, s.start, s.end, s.translationKo) },
                    result.words.map { w -> Annotation(articleId = articleId, paragraphIndex = next.index, start = w.start, end = w.end, info = w.info) },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                store.setParagraphState(articleId, next.index, AnalysisState.PENDING)
                throw e
            } catch (e: Exception) {
                store.setParagraphState(articleId, next.index, AnalysisState.FAILED)
            }
        }
    }
}
