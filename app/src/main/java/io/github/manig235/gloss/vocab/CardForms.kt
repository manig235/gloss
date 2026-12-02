package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.dict.Dictionary

/** 카드의 문장 속 형태가 원형과 다르면 그 형태 이름("과거분사", "복수형" …). 같으면 null. */
fun Card.formLabel(): String? {
    if (answer.equals(info.lemma, ignoreCase = true)) return null
    val before = sentence.substring((answerStart - 40).coerceAtLeast(0), answerStart)
    return Dictionary.formLabel(answer, info.lemma, before)
}

/**
 * 보낸 단어만 있는 카드인가: 다른 앱에서 단어·짧은 구만 보내 넣은 카드(빠른 뜻, reader/QuickMeaningSession)는 기사·글·책 없이
 * 보낸 말이 곧 문장이자 정답이다. 단어장은 문장 칸 대신 "보낸 단어"·"보낸 형태"를 보인다(PC 단어장과 같은 기준·같은 말).
 */
val Card.wordOnly: Boolean
    get() = source == null && articleTitle.isNullOrBlank() && articleUrl.isNullOrBlank() && sentence.trim() == answer.trim()

/** 단어장 상세의 문장 머리글: "책 문장" / "기사 문장". 보낸 단어만 있는 카드([wordOnly])면 null(문장 칸을 숨긴다). */
fun Card.sentenceTitle(): String? = when {
    wordOnly -> null
    source != null -> "책 문장"
    else -> "기사 문장"
}

/** "기사에서: eroded · 과거분사", 보낸 단어만 있는 카드는 "보낸 형태: eroded · 과거형" (원형과 같으면 null). */
fun Card.formLine(): String? {
    if (answer.equals(info.lemma, ignoreCase = true)) return null
    return (if (wordOnly) "보낸 형태: " else "기사에서: ") + answer + (formLabel()?.let { " · $it" } ?: "")
}

/** 단어장 상세의 형태 안내: "기사에서는 'eroded' 형태로 나왔어요", 보낸 단어만 있는 카드는 [formLine]과 같은 "보낸 형태: …" (원형과 같으면 null). */
fun Card.formNote(): String? {
    if (answer.equals(info.lemma, ignoreCase = true)) return null
    return if (wordOnly) formLine() else "기사에서는 '$answer' 형태로 나왔어요"
}
