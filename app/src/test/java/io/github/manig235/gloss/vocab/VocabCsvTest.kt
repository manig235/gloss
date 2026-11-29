package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.WordInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class VocabCsvTest {
    private val seoul = TimeZone.getTimeZone("Asia/Seoul")

    private fun card(sentence: String = "Officials said the \"temporary\" setback, however, was minor.") = Card(
        id = 7,
        info = WordInfo(
            surface = "setback", lemma = "setback", isPhrase = false, meaningKo = "차질, 좌절",
            pos = "n.", ipa = "/ˈsetbæk/", synonyms = listOf("hitch", "delay"), antonyms = emptyList(),
            exampleEn = "A minor setback.", exampleKo = "사소한 차질.",
        ),
        sentence = sentence,
        answerStart = sentence.indexOf("setback"), answerEnd = sentence.indexOf("setback") + 7,
        articleId = null, articleTitle = "Plan hits snag\nagain", articleUrl = "https://example.com/a?x=1,2",
        createdAt = 1_767_225_600_000L, // 2026-01-01 09:00 KST
        due = 1_767_312_000_000L,       // 2026-01-02 09:00 KST
    )

    @Test fun escapeFollowsRfc4180() {
        assertEquals("plain", VocabCsv.escape("plain"))
        assertEquals("\"a,b\"", VocabCsv.escape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", VocabCsv.escape("say \"hi\""))
        assertEquals("\"line1\nline2\"", VocabCsv.escape("line1\nline2"))
        assertEquals("\"a\r\nb\"", VocabCsv.escape("a\r\nb"))
        assertEquals("\" padded\"", VocabCsv.escape(" padded"))
        assertEquals("", VocabCsv.escape(""))
        assertEquals("한글 뜻", VocabCsv.escape("한글 뜻"))
    }

    @Test fun writesBomHeaderAndCrlfRows() {
        val csv = VocabCsv.toString(listOf(card()), seoul)
        assertTrue(csv.startsWith("﻿단어,기본형,뜻,품사,발음,유의어,반의어,예문,예문 해석,문장,기사 제목,URL,저장일,다음 복습일\r\n"))
        assertTrue(csv.endsWith("\r\n"))
        val body = csv.removePrefix("﻿").split("\r\n")
        assertEquals(3, body.size) // 헤더, 한 줄, 끝 빈 문자열
        assertEquals(
            "setback,setback,\"차질, 좌절\",n.,/ˈsetbæk/,\"hitch, delay\",,A minor setback.,사소한 차질.," +
                "\"Officials said the \"\"temporary\"\" setback, however, was minor.\"," +
                "\"Plan hits snag\nagain\",\"https://example.com/a?x=1,2\",2026-01-01 09:00,2026-01-02 09:00",
            body[1],
        )
    }

    @Test fun parsesBackToSameFields() {
        val c = card()
        val csv = VocabCsv.toString(listOf(c), seoul).removePrefix("﻿")
        val rows = parse(csv)
        assertEquals(VocabCsv.HEADER, rows[0])
        assertEquals(VocabCsv.row(c) { if (it == c.createdAt) "2026-01-01 09:00" else "2026-01-02 09:00" }, rows[1])
    }

    @Test fun emptyListIsHeaderOnly() {
        assertEquals("﻿" + VocabCsv.HEADER.joinToString(",") + "\r\n", VocabCsv.toString(emptyList(), seoul))
    }

    /** 테스트용 최소 RFC 4180 파서. */
    private fun parse(s: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val f = StringBuilder()
        var i = 0
        var quoted = false
        while (i < s.length) {
            val ch = s[i]
            if (quoted) {
                if (ch == '"' && i + 1 < s.length && s[i + 1] == '"') { f.append('"'); i++ }
                else if (ch == '"') quoted = false
                else f.append(ch)
            } else when (ch) {
                '"' -> quoted = true
                ',' -> { row.add(f.toString()); f.clear() }
                '\r' -> {}
                '\n' -> { row.add(f.toString()); f.clear(); rows.add(row); row = mutableListOf() }
                else -> f.append(ch)
            }
            i++
        }
        return rows
    }
}
