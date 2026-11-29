package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.dict.Dictionary

/** 카드의 문장 속 형태가 원형과 다르면 그 형태 이름("과거분사", "복수형" …). 같으면 null. */
fun Card.formLabel(): String? {
    if (answer.equals(info.lemma, ignoreCase = true)) return null
    val before = sentence.substring((answerStart - 40).coerceAtLeast(0), answerStart)
    return Dictionary.formLabel(answer, info.lemma, before)
}

/** "기사에서: eroded · 과거분사" (원형과 같으면 null). */
fun Card.formLine(): String? {
    if (answer.equals(info.lemma, ignoreCase = true)) return null
    return "기사에서: $answer" + (formLabel()?.let { " · $it" } ?: "")
}
