package io.github.manig235.gloss.ai

import io.github.manig235.gloss.data.WordInfo

/**
 * 기사 분석 AI의 계약. 실제 구현(CodexAnalyzer)은 폰 안의 Codex app-server를 사용자 본인의
 * ChatGPT 계정으로 돌린다. 화면 개발 중에는 [FakeAnalyzer]를 쓴다.
 *
 * 모든 함수는 suspend이고 오래 걸릴 수 있다(5~15초). 실패하면 [AnalyzerException]을 던진다.
 */
interface Analyzer {

    /**
     * 문단 하나를 미리 분석한다.
     * @param text 문단 원문
     * @param skipLemmas 해설할 필요가 없는 기본형(흔한 단어 상위 N개 등). 구현이 후보를 고를 때 뺀다.
     * @return 문장 경계 + 문장별 짧은 해석, 그리고 어려운 단어·숙어 해설(문단 안 위치 포함)
     */
    suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis

    /** 미리 분석되지 않은 단어(또는 드래그한 숙어)를 그 자리에서 해설한다. */
    suspend fun lookup(selection: String, sentence: String): WordInfo

    /** 뜻만 빠르게(문맥 뜻·품사·기본형). 발음·유의어 등은 [details]로 이어서 채운다. */
    suspend fun quickLookup(selection: String, sentence: String): WordInfo = lookup(selection, sentence)

    /** [info]에 발음·유의어·반의어·예문을 채워 돌려준다(뜻은 그대로). */
    suspend fun details(info: WordInfo, sentence: String): WordInfo = info

    /** 문장 구조 해설(팝업 아래 "문장 해설"). 단어를 누를 때 시작한다. */
    suspend fun explainSentence(sentence: String, paragraph: String): String
}

data class ParagraphAnalysis(
    val sentences: List<SentenceSpan>,
    val words: List<WordSpan>,
)

/** 문단 text 안의 [start, end) 범위. */
data class SentenceSpan(val start: Int, val end: Int, val translationKo: String)

data class WordSpan(val start: Int, val end: Int, val info: WordInfo)

class AnalyzerException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 로그인이 필요한 경우 화면이 ChatGPT 로그인으로 안내한다. */
    var needsLogin: Boolean = false
}
