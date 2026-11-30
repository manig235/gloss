package io.github.manig235.gloss.ai

import io.github.manig235.gloss.codex.CodexLog
import io.github.manig235.gloss.codex.CodexRuntime
import io.github.manig235.gloss.codex.ModelCatalog
import io.github.manig235.gloss.data.WordInfo
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * 기기 안(폰·PC)의 Codex app-server로 기사를 분석하는 [Analyzer]. 플랫폼 독립: [CodexRuntime]에 실행 환경이 설치돼 있어야 한다
 * (안드로이드 AiInit, PC desktop/의 시작 코드).
 *
 * - 요청마다 새 ephemeral 스레드(맥락이 쌓이지 않음). 프로세스는 [CodexRuntime]이 첫 요청 때 띄우고 유휴 시 내린다.
 * - 모델: [modelSetting]이 null(자동)이면 계정이 쓸 수 있는 모델 중 빠른 것 + 낮은 추론 강도. 문장 해설은 한 단계 높은 강도.
 *   자동일 때 계정이 모델을 거절하면 다음 후보로 최대 2번 더 시도한다.
 * - 문단 분석·즉석 조회는 strict JSON Schema(`outputSchema`)로 답을 제한하고, 그래도 망가진 답은 [JsonRepair]로 살린다.
 */
class CodexAnalyzer(
    /** 저장된 ChatGPT 로그인이 있는가(빠른 확인, 네트워크 없음). */
    private val loggedIn: () -> Boolean = { runCatching { CodexRuntime.auth.stored() != null }.getOrDefault(false) },
    /** 지금 설정된 모델(null = 자동). 기본은 Graph.settings.model. */
    private val modelSetting: () -> String? = { io.github.manig235.gloss.Graph.settings.model },
    /** 사용자가 이미 아는 것으로 보는 흔한 단어 수(프롬프트 문구용). */
    private val knownCount: () -> Int = { io.github.manig235.gloss.Graph.settings.skipTopN },
) : Analyzer {

    override suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis {
        val spans = SentenceSplitter.split(text)
        if (spans.isEmpty()) return ParagraphAnalysis(emptyList(), emptyList())
        val sentences = spans.map { text.substring(it.first, it.last + 1) }
        val common = commonWordsIn(text, skipLemmas)
        val prompt = AnalysisProtocol.paragraphPrompt(sentences, common, knownCount())
        return withParseRetry {
            val raw = run(prompt, AnalysisProtocol.paragraphSchema(), effortSteps = 0, timeoutMs = 150_000)
            AnalysisProtocol.parseParagraph(raw, text, spans) { WordFrequency.isCommon(it, skipLemmas) }
        }
    }

    override suspend fun lookup(selection: String, sentence: String): WordInfo {
        val sel = selection.trim()
        if (sel.isEmpty()) throw AnalyzerException("고른 단어가 없어요")
        val prompt = AnalysisProtocol.lookupPrompt(sel, sentence.trim())
        return withParseRetry {
            AnalysisProtocol.parseLookup(run(prompt, AnalysisProtocol.itemSchema(), effortSteps = 0, timeoutMs = 90_000), sel)
        }
    }

    override suspend fun quickLookup(selection: String, sentence: String): WordInfo {
        val sel = selection.trim()
        if (sel.isEmpty()) throw AnalyzerException("고른 단어가 없어요")
        return withParseRetry {
            AnalysisProtocol.parseLookup(run(AnalysisProtocol.quickPrompt(sel, sentence.trim()), AnalysisProtocol.briefItemSchema(), effortSteps = 0, timeoutMs = 60_000), sel)
        }
    }

    override suspend fun details(info: WordInfo, sentence: String): WordInfo = withParseRetry {
        val raw = run(AnalysisProtocol.detailsPrompt(info.lemma, info.meaningKo, sentence.trim()), AnalysisProtocol.detailsSchema(), effortSteps = 0, timeoutMs = 60_000)
        AnalysisProtocol.mergeDetails(raw, info)
    }

    override suspend fun explainSentence(sentence: String, paragraph: String): String {
        val raw = run(AnalysisProtocol.explainPrompt(sentence.trim(), paragraph), null, effortSteps = 1, timeoutMs = 120_000)
        return AnalysisProtocol.cleanExplanation(raw).ifBlank { throw AnalyzerException("해설을 만들지 못했어요") }
    }

    /** 답을 해석하지 못하면 한 번만 다시 묻는다(그래도 안 되면 AnalyzerException). */
    private suspend fun <T> withParseRetry(block: suspend () -> T): T {
        var last: IllegalArgumentException? = null
        repeat(2) {
            try {
                return block()
            } catch (e: IllegalArgumentException) {
                CodexLog.line("[analyzer] 답 해석 실패: ${e.message}")
                last = e
            }
        }
        throw AnalyzerException("AI 답을 읽지 못했어요. 다시 시도해 주세요.", last)
    }

    /** 문단에 나온 흔한 단어(혼자서는 해설하지 않을 것). 프롬프트에 넣어 모델이 고르지 않게 한다. */
    private fun commonWordsIn(text: String, skip: Set<String>): List<String> {
        if (skip.isEmpty()) return emptyList()
        return WORD.findAll(text).map { it.value.lowercase() }.distinct()
            .filter { it.length > 2 && WordFrequency.isCommon(it, skip) }.toList()
    }

    private suspend fun run(prompt: String, schema: org.json.JSONObject?, effortSteps: Int, timeoutMs: Long): String {
        if (!CodexRuntime.isAvailable()) throw AnalyzerException("이 기기에서는 AI를 실행할 수 없어요(Codex 없음)")
        if (!loggedIn()) throw loginRequired()
        val chosen = modelSetting()
        val models = CodexRuntime.modelsOrLoad()
        val candidates: List<String?> = if (chosen != null) listOf(chosen)
        else ModelCatalog.fastCandidates(models, CodexRuntime.rejectedModels).map { it.model }.take(MAX_MODEL_TRIES).ifEmpty { listOf(null) }
        var lastError: CodexRuntime.TurnFailure? = null
        for (model in candidates) {
            val info = models.firstOrNull { it.model == model }
            val effort = ModelCatalog.effortFor(info, "low", effortSteps)
            try {
                val started = System.currentTimeMillis()
                val out = CodexRuntime.runTurn(CodexRuntime.TurnSpec(
                    prompt = prompt,
                    developerInstructions = AnalysisProtocol.DEVELOPER_INSTRUCTIONS,
                    model = model,
                    effort = effort,
                    outputSchema = schema,
                    timeoutMs = timeoutMs,
                ))
                CodexLog.line("[analyzer] ${model ?: "기본 모델"}/${effort ?: "-"} ${System.currentTimeMillis() - started}ms")
                return out
            } catch (e: CodexRuntime.TurnFailure) {
                lastError = e
                if (e.kind == CodexRuntime.FailureKind.MODEL_UNAVAILABLE && chosen == null) {
                    (e.model ?: model)?.let { CodexRuntime.rejectedModels += it }
                    CodexLog.line("[analyzer] 모델 거절: ${e.model ?: model} → 다음 후보")
                    continue
                }
                throw map(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw AnalyzerException("AI를 실행하지 못했어요: ${e.message ?: "알 수 없는 오류"}", e)
            }
        }
        throw lastError?.let { map(it) } ?: AnalyzerException("쓸 수 있는 AI 모델이 없어요")
    }

    private fun map(e: CodexRuntime.TurnFailure): AnalyzerException = when (e.kind) {
        CodexRuntime.FailureKind.AUTH -> loginRequired(e)
        CodexRuntime.FailureKind.USAGE_LIMIT -> AnalyzerException("ChatGPT 사용 한도에 도달했어요. 잠시 뒤 다시 시도해 주세요.", e)
        CodexRuntime.FailureKind.MODEL_UNAVAILABLE -> AnalyzerException("이 계정에서 쓸 수 없는 모델이에요. 설정에서 모델을 바꿔 주세요.", e)
        CodexRuntime.FailureKind.TIMEOUT -> AnalyzerException("AI 응답이 늦어요. 다시 시도해 주세요.", e)
        CodexRuntime.FailureKind.OTHER -> AnalyzerException("AI 요청이 실패했어요: ${e.message}", e)
    }

    private fun loginRequired(cause: Throwable? = null) =
        AnalyzerException("ChatGPT 로그인이 필요해요", cause).apply { needsLogin = true }

    private companion object {
        const val MAX_MODEL_TRIES = 3
        val WORD = Regex("[A-Za-z][A-Za-z'’-]*")
    }
}
