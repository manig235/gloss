package io.github.manig235.gloss.review

/**
 * 단어별 입력칸(말해보카식) 순수 로직. 정답을 공백으로만 나눠 칸을 만들고(하이픈·아포스트로피는 한 칸),
 * 사용자는 띄어쓰기를 치지 않는다: 친 공백은 칸에 들어가지 않고 다음 칸으로 넘어가는 신호다.
 * 채점은 칸들을 공백 하나로 이어 [AnswerCheck]에 그대로 넘긴다.
 */
object WordSlots {

    /** 입력칸 편집 결과: 모든 칸의 글자와 포커스를 둘 칸. */
    data class Edit(val slots: List<String>, val focus: Int)

    /** 정답 → 칸별 단어. 공백(줄바꿈 없는 공백 포함)으로만 나눈다. */
    fun split(answer: String): List<String> =
        answer.trim().split(WS).filter { it.isNotEmpty() }.ifEmpty { listOf(answer.trim()) }

    /** 칸들 → 채점용 한 줄(빈 칸은 건너뛰고 공백 하나로 잇는다). */
    fun join(slots: List<String>): String = slots.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** 칸 하나가 그 자리 단어와 맞는지(대소문자·따옴표·하이픈 정규화는 [AnswerCheck]와 같다. 오타는 봐주지 않는다). */
    fun isWordCorrect(typed: String, target: String): Boolean =
        AnswerCheck.compare(typed, target) == AnswerCheck.Outcome.CORRECT

    /**
     * [index] 칸의 글자가 [newText]로 바뀌었을 때.
     *  - 공백이 없으면 그대로 넣고, 글자가 늘어서 그 칸이 맞았으면 다음 칸으로.
     *  - 공백이 있으면 공백은 버린다. 공백 뒤 글자(붙여넣기 등)는 다음 칸들로 나눠 넣고,
     *    끝에 친 공백이면(지금 칸이 비어 있지 않을 때만) 다음 칸으로 넘어간다.
     */
    fun edit(slots: List<String>, index: Int, newText: String, targets: List<String>): Edit {
        val out = slots.toMutableList()
        val last = out.lastIndex
        val old = out[index]
        if (!newText.any { isSpace(it) }) {
            out[index] = newText
            val advance = newText.length > old.length && index < last &&
                isWordCorrect(newText, targets.getOrElse(index) { "" })
            return Edit(out, if (advance) index + 1 else index)
        }
        val parts = newText.split(WS)
        out[index] = parts.first()
        val rest = parts.drop(1).filter { it.isNotEmpty() }
        var j = index
        for (token in rest) {
            if (j < last) { j++; out[j] = token } else out[j] = out[j] + token
        }
        val focus = when {
            rest.isNotEmpty() -> j
            out[index].isNotEmpty() && index < last -> index + 1
            else -> index
        }
        return Edit(out, focus)
    }

    /** 빈 칸에서 지우기: 앞 칸으로. */
    fun backspaceTarget(slots: List<String>, index: Int): Int =
        if (index > 0 && slots[index].isEmpty()) index - 1 else index

    private fun isSpace(ch: Char) = ch.isWhitespace() || ch in NBSP
    private const val NBSP = "   "
    private val WS = Regex("[\\s\\u00A0\\u2007\\u202F]+")
}
