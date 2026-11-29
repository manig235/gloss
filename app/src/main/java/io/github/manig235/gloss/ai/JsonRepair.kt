package io.github.manig235.gloss.ai

import org.json.JSONObject

/**
 * LLM 답에서 JSON 객체를 꺼낸다. 스키마를 줘도 앞뒤 설명·코드 블록이 붙거나 중간에 끊길 수 있어서,
 * 1) 그대로 2) 코드 블록 안 3) 첫 `{`부터 마지막 `}`까지 4) 끊긴 JSON을 마지막으로 완성된 값까지 잘라 닫기 순으로 시도한다.
 */
internal object JsonRepair {

    fun parseObject(raw: String): JSONObject? {
        val s = raw.trim().removePrefix("﻿")
        tryParse(s)?.let { return it }
        FENCE.find(s)?.groupValues?.get(1)?.trim()?.let { inner -> tryParse(inner)?.let { return it } }
        val first = s.indexOf('{')
        if (first < 0) return null
        val last = s.lastIndexOf('}')
        if (last > first) tryParse(s.substring(first, last + 1))?.let { return it }
        return repairTruncated(s.substring(first))
    }

    private val FENCE = Regex("```(?:json)?\\s*([\\s\\S]*?)```")

    private fun tryParse(s: String): JSONObject? = try {
        if (s.startsWith("{")) JSONObject(s) else null
    } catch (_: Exception) {
        null
    }

    /**
     * 끊긴 JSON(`{"items":[{...},{"text":"ab`)을 살린다. 문자열 밖에서 값이 끝난 지점(`}` `]` 뒤, 또는 배열·객체 안의 `,` 앞)을 기억해 두고,
     * 뒤에서부터 그 지점까지 자른 뒤 열린 괄호를 닫아 파싱해 본다.
     */
    internal fun repairTruncated(s: String): JSONObject? {
        val stack = StringBuilder()
        val cuts = ArrayList<Pair<Int, String>>() // (잘라낼 끝 위치, 그때 닫아야 할 괄호)
        var inString = false
        var escape = false
        for ((i, c) in s.withIndex()) {
            if (inString) {
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{', '[' -> stack.append(if (c == '{') '}' else ']')
                '}', ']' -> {
                    if (stack.isEmpty()) return null
                    stack.setLength(stack.length - 1)
                    if (stack.isEmpty()) return tryParse(s.substring(0, i + 1))
                    cuts += (i + 1) to stack.reversed().toString()
                }
                ',' -> cuts += i to stack.reversed().toString()
            }
        }
        for ((end, closers) in cuts.asReversed()) {
            tryParse(s.substring(0, end).trimEnd().trimEnd(',') + closers)?.let { return it }
        }
        return null
    }
}
