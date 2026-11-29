package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 단어장 CSV(순수 함수). RFC 4180: 필드 구분 쉼표, 줄 끝 CRLF, 쉼표·따옴표·줄바꿈이 든 필드는 큰따옴표로 감싸고
 * 안의 큰따옴표는 두 번 쓴다. 엑셀이 UTF-8로 읽도록 맨 앞에 BOM(U+FEFF)을 붙인다.
 */
object VocabCsv {
    const val BOM = "﻿"

    val HEADER = listOf(
        "단어", "기본형", "뜻", "품사", "발음", "유의어", "반의어", "예문", "예문 해석",
        "문장", "기사 제목", "URL", "저장일", "다음 복습일",
    )

    fun write(cards: List<Card>, out: Appendable, timeZone: TimeZone = TimeZone.getDefault()) {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { this.timeZone = timeZone }
        out.append(BOM)
        line(out, HEADER)
        for (c in cards) line(out, row(c) { fmt.format(Date(it)) })
    }

    fun toString(cards: List<Card>, timeZone: TimeZone = TimeZone.getDefault()): String =
        StringBuilder().also { write(cards, it, timeZone) }.toString()

    fun row(c: Card, date: (Long) -> String): List<String> {
        val i = c.info
        return listOf(
            c.answer, i.lemma, i.meaningKo, i.pos.orEmpty(), i.ipa.orEmpty(),
            i.synonyms.joinToString(", "), i.antonyms.joinToString(", "),
            i.exampleEn.orEmpty(), i.exampleKo.orEmpty(),
            c.sentence, c.articleTitle.orEmpty(), c.articleUrl.orEmpty(),
            date(c.createdAt), date(c.due),
        )
    }

    fun escape(field: String): String {
        val needsQuote = field.any { it == ',' || it == '"' || it == '\r' || it == '\n' } ||
            (field.isNotEmpty() && (field.first().isWhitespace() || field.last().isWhitespace()))
        return if (needsQuote) "\"" + field.replace("\"", "\"\"") + "\"" else field
    }

    /**
     * 기사 문장·제목은 외부에서 온 글이라 엑셀이 수식으로 실행하지 않게 막는다(CSV 수식 주입).
     * =, +, -, @, 탭, CR로 시작하면 앞에 작은따옴표를 붙인다(OWASP 권고).
     */
    fun guardFormula(field: String): String =
        if (field.isNotEmpty() && field[0] in "=+-@\t\r") "'" + field else field

    private fun line(out: Appendable, fields: List<String>) {
        fields.forEachIndexed { idx, f ->
            if (idx > 0) out.append(',')
            out.append(escape(guardFormula(f)))
        }
        out.append("\r\n")
    }

    /** 내보낼 파일 이름(사용자가 SAF 창에서 바꿀 수 있다). */
    fun fileName(now: Long = System.currentTimeMillis()): String =
        "gloss-단어장-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now)) + ".csv"
}
