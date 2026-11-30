package io.github.manig235.gloss.books

/** 책 본문 다루기(순수 함수): 단어 수, 조각 나누기, 공백 정리. */
object BookText {
    /** 조각(보이지 않는 처리 단위)의 목표 단어 수. */
    const val SEGMENT_WORDS = 1500
    /** 장 끝에 이보다 짧은 꼬리 조각은 만들지 않고 앞 조각에 붙인다. */
    const val MIN_TAIL_WORDS = 400

    fun wordCount(text: String): Int {
        var n = 0
        var inWord = false
        for (ch in text) {
            val w = !ch.isWhitespace()
            if (w && !inWord) n++
            inWord = w
        }
        return n
    }

    /**
     * 문단들을 문단 경계에서 약 [target]단어 조각으로 나눈다. 각 조각은 문단 번호 범위.
     * 빈 장도 조각 하나(빈 범위)는 만들지 않는다 — 빈 목록을 돌려준다.
     */
    fun segment(paragraphs: List<String>, target: Int = SEGMENT_WORDS, minTail: Int = MIN_TAIL_WORDS): List<IntRange> {
        if (paragraphs.isEmpty()) return emptyList()
        val counts = paragraphs.map(::wordCount)
        val suffix = IntArray(counts.size + 1).also { for (i in counts.indices.reversed()) it[i] = it[i + 1] + counts[i] }
        val out = ArrayList<IntRange>()
        var start = 0
        var acc = 0
        for (i in counts.indices) {
            acc += counts[i]
            // 목표를 넘었고, 남은 분량이 너무 짧지 않으면 여기서 자른다.
            if (acc >= target && i < counts.lastIndex && suffix[i + 1] >= minTail) {
                out += start..i
                start = i + 1
                acc = 0
            }
        }
        out += start..counts.lastIndex
        return out
    }

    /**
     * EPUB에서 뽑은 글을 읽기 화면용으로 다듬는다: 줄바꿈 없는 공백은 한 칸으로, 단어 결합 문자·소프트 하이픈은 지우고,
     * Standard Ebooks가 겹따옴표 사이에 넣는 아주 좁은 공백도 지운다. 줄바꿈(시 행)은 남긴다.
     */
    fun clean(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                '⁠', '­', '​', '﻿', ' ' -> Unit
                ' ', ' ', ' ', '\t', '\r' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        // 줄 단위로 공백을 정리한다.
        return sb.toString().split('\n')
            .map { it.replace(MULTI_SPACE, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private val MULTI_SPACE = Regex(" {2,}")
}
