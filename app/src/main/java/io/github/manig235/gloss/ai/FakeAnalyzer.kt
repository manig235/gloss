package io.github.manig235.gloss.ai

import io.github.manig235.gloss.data.WordInfo
import kotlinx.coroutines.delay

/**
 * 화면 개발용 가짜 분석기. 6글자 이상 단어를 "어려운 단어"로 보고 그럴듯한 값을 채운다.
 * 실제 Codex 없이 읽기·복습 화면을 만들고 시험할 수 있게 한다.
 */
class FakeAnalyzer(private val latencyMs: Long = 800) : Analyzer {

    override suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis {
        delay(latencyMs)
        val sentences = SENTENCE.findAll(text).map { SentenceSpan(it.range.first, it.range.last + 1, "(가짜 해석) ${it.value.take(20)}…") }.toList()
            .ifEmpty { listOf(SentenceSpan(0, text.length, "(가짜 해석)")) }
        val words = WORD.findAll(text)
            .filter { it.value.length >= 6 && it.value.lowercase() !in skipLemmas }
            .map { WordSpan(it.range.first, it.range.last + 1, fake(it.value)) }
            .toList()
        return ParagraphAnalysis(sentences, words)
    }

    override suspend fun lookup(selection: String, sentence: String): WordInfo {
        delay(latencyMs)
        return fake(selection)
    }

    override suspend fun explainSentence(sentence: String, paragraph: String): String {
        delay(latencyMs * 2)
        return "(가짜 해설) 주어: …, 동사: …\n이 문장은 ${sentence.length}자입니다."
    }

    private fun fake(surface: String) = WordInfo(
        surface = surface,
        lemma = surface.lowercase(),
        isPhrase = surface.contains(' '),
        meaningKo = "‘$surface’의 문맥 뜻",
        pos = if (surface.contains(' ')) "phrase" else "n.",
        ipa = "/ˈfeɪk/",
        synonyms = listOf("similar", "alike"),
        antonyms = listOf("different"),
        exampleEn = "This is an example with $surface.",
        exampleKo = "$surface 예문입니다.",
        // 길수록 어렵다고 친다(자동 추가 순서를 화면에서 확인할 수 있게).
        level = when { surface.length >= 10 -> "C2"; surface.length >= 8 -> "C1"; else -> "B2" },
    )

    private companion object {
        val SENTENCE = Regex("[^.!?]+[.!?]+[\"”’)]*\\s*")
        val WORD = Regex("[A-Za-z][A-Za-z'’-]*")
    }
}
