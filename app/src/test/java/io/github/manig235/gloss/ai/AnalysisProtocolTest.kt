package io.github.manig235.gloss.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisProtocolTest {

    private val text = "Officials ruled out a ceasefire. The strikes caused collateral damage, and officials said the damage was limited."
    private val spans = SentenceSplitter.split(text)

    private fun item(t: String, occ: Int = 1, lemma: String = t.lowercase(), phrase: Boolean = t.contains(' '), meaning: String = "뜻") =
        """{"text":"$t","occurrence":$occ,"lemma":"$lemma","phrase":$phrase,"meaningKo":"$meaning","pos":"n.","ipa":null,"synonyms":["a","b"],"antonyms":[],"exampleEn":"Ex.","exampleKo":"예."}"""

    private fun answer(vararg items: String) =
        """{"sentences":[{"i":0,"ko":"관리들은 휴전을 배제했다."},{"i":1,"ko":"공습이 부수적 피해를 냈다."}],"items":[${items.joinToString(",")}]}"""

    @Test fun locateUsesWordBoundariesAndOccurrence() {
        val first = AnalysisProtocol.locate(text, "officials", 1)!!
        assertEquals(0, first.first)
        val second = AnalysisProtocol.locate(text, "officials", 2)!!
        assertEquals("officials", text.substring(second.first, second.last + 1))
        assertTrue(second.first > 40)
        // 없는 번째면 첫 등장
        assertEquals(first, AnalysisProtocol.locate(text, "Officials", 5))
        // 단어 일부("damage" 안의 "age")는 맞지 않는다
        assertNull(AnalysisProtocol.locate(text, "age", 1))
        assertNull(AnalysisProtocol.locate(text, "armistice", 1))
        // 끝의 문장부호·굽은 따옴표 차이는 무시
        assertNotNull(AnalysisProtocol.locate(text, "collateral damage,", 1))
        val curly = "It’s a “done deal” now."
        val r = AnalysisProtocol.locate(curly, "it's", 1)!!
        assertEquals("It’s", curly.substring(r.first, r.last + 1))
    }

    @Test fun parseMapsOffsetsAndDropsMismatches() {
        val raw = answer(
            item("ruled out", lemma = "rule out"),
            item("collateral damage"),
            item("damage", occ = 2),
            item("armistice"),             // 문단에 없음 → 버림
            item("ceasefire"),
        )
        val a = AnalysisProtocol.parseParagraph(raw, text, spans) { false }
        assertEquals(2, a.sentences.size)
        assertEquals("관리들은 휴전을 배제했다.", a.sentences[0].translationKo)
        assertEquals(text.indexOf("The strikes"), a.sentences[1].start)
        val surfaces = a.words.map { text.substring(it.start, it.end) }
        assertEquals(listOf("ruled out", "ceasefire", "collateral damage", "damage"), surfaces)
        assertEquals("rule out", a.words[0].info.lemma)
        assertTrue(a.words[0].info.isPhrase)
        // 두 번째 damage는 뒤쪽 것
        assertEquals(text.lastIndexOf("damage"), a.words[3].start)
    }

    @Test fun overlapsKeepTheLongerSpan() {
        val raw = answer(item("collateral"), item("collateral damage"))
        val a = AnalysisProtocol.parseParagraph(raw, text, spans) { false }
        assertEquals(listOf("collateral damage"), a.words.map { it.info.surface })
    }

    @Test fun commonSingleWordsAndProperNounsAreDropped() {
        val raw = answer(item("strikes", lemma = "strike"), item("Officials", lemma = "Official"), item("ruled out", lemma = "rule out"))
        val skip = setOf("strike", "rule", "out")
        val a = AnalysisProtocol.parseParagraph(raw, text, spans) { WordFrequency.isCommon(it, skip) }
        // strike(흔함)와 대문자 기본형(고유명사로 봄)은 빠지고, 흔한 단어로 된 숙어는 남는다.
        assertEquals(listOf("ruled out"), a.words.map { it.info.surface })
    }

    @Test fun surfaceIsTakenFromTheParagraphNotTheModel() {
        val raw = answer(item("CEASEFIRE", lemma = "ceasefire"))
        val a = AnalysisProtocol.parseParagraph(raw, text, spans) { false }
        assertEquals("ceasefire", a.words.single().info.surface)
    }

    @Test fun malformedAndPartialAnswers() {
        assertThrows(IllegalArgumentException::class.java) { AnalysisProtocol.parseParagraph("Sorry, I can't.", text, spans) { false } }
        assertThrows(IllegalArgumentException::class.java) { AnalysisProtocol.parseParagraph("""{"sentences":[],"items":[]}""", text, spans) { false } }
        // 코드 블록 + 앞뒤 설명
        val fenced = "Here you go:\n```json\n" + answer(item("ceasefire")) + "\n```\nDone."
        assertEquals(1, AnalysisProtocol.parseParagraph(fenced, text, spans) { false }.words.size)
        // 중간에 끊긴 답: 완성된 항목까지만 살린다
        val full = answer(item("ceasefire"), item("collateral damage"))
        val truncated = full.substring(0, full.indexOf("collateral damage") + 25)
        val a = AnalysisProtocol.parseParagraph(truncated, text, spans) { false }
        assertEquals(listOf("ceasefire"), a.words.map { it.info.surface })
        assertEquals(2, a.sentences.size)
        // 뜻이 빠진 항목·타입이 이상한 필드는 조용히 버리거나 기본값
        val weird = """{"sentences":[{"i":0,"ko":"번역"},{"i":7,"ko":"범위 밖"}],"items":[{"text":"ceasefire"},{"text":"ruled out","meaningKo":"배제했다","synonyms":"exclude, eliminate","occurrence":"x"}]}"""
        val b = AnalysisProtocol.parseParagraph(weird, text, spans) { false }
        assertEquals(listOf("ruled out"), b.words.map { it.info.surface })
        assertEquals(listOf("exclude", "eliminate"), b.words[0].info.synonyms)
        assertEquals("", b.sentences[1].translationKo)
    }

    @Test fun lookupParsing() {
        val info = AnalysisProtocol.parseLookup(item("mitigate", lemma = "mitigate", meaning = "완화하다"), "mitigated")
        assertEquals("mitigated", info.surface)
        assertEquals("완화하다", info.meaningKo)
        assertFalse(info.isPhrase)
        val noLemma = AnalysisProtocol.parseLookup("""{"meaningKo":"배제하다","phrase":true}""", " rule out ")
        assertEquals("rule out", noLemma.lemma)
        assertTrue(noLemma.isPhrase)
        assertThrows(IllegalArgumentException::class.java) { AnalysisProtocol.parseLookup("{}", "x") }
    }

    @Test fun schemasAreStrict() {
        fun check(o: JSONObject) {
            if (o.optString("type") == "object") {
                assertFalse(o.getBoolean("additionalProperties"))
                val props = o.getJSONObject("properties")
                val required = o.getJSONArray("required")
                assertEquals(props.length(), required.length())
                props.keys().forEach { check(props.getJSONObject(it)) }
            }
            o.optJSONObject("items")?.let { check(it) }
        }
        check(AnalysisProtocol.paragraphSchema())
        check(AnalysisProtocol.itemSchema())
    }

    @Test fun paragraphItemsCarryCefrLevel() {
        fun leveled(json: String, level: String) = json.dropLast(1) + ",\"level\":\"$level\"}"
        val raw = answer(
            leveled(item("ruled out", lemma = "rule out"), "b2"),
            leveled(item("collateral damage"), "C1"),
            leveled(item("ceasefire"), "X9"),
        )
        val words = AnalysisProtocol.parseParagraph(raw, text, spans) { false }.words.associate { it.info.lemma to it.info.level }
        assertEquals("B2", words["rule out"])
        assertEquals("C1", words["collateral damage"])
        // 모르는 값은 버린다(자동 추가가 빈도로 추정).
        assertTrue("ceasefire" in words)
        assertNull(words["ceasefire"])
        val enum = AnalysisProtocol.paragraphSchema().getJSONObject("properties").getJSONObject("items")
            .getJSONObject("items").getJSONObject("properties").getJSONObject("level").getJSONArray("enum")
        assertEquals(AnalysisProtocol.LEVELS, (0 until enum.length()).map { enum.getString(it) })
        assertTrue(AnalysisProtocol.paragraphPrompt(listOf("A b."), emptyList(), 2000).contains("CEFR"))
    }

    @Test fun promptListsSentencesAndCommonWords() {
        val p = AnalysisProtocol.paragraphPrompt(listOf("A b.", "C d."), listOf("officials", "said"), 2000)
        assertTrue(p.contains("[0] A b."))
        assertTrue(p.contains("[1] C d."))
        assertTrue(p.contains("officials, said"))
        assertTrue(p.contains("2000"))
    }

    @Test fun explanationCleanup() {
        assertEquals("끊어 읽기: a / b\n해석: 가", AnalysisProtocol.cleanExplanation("```\n## 끊어 읽기: a / b\n**해석**: 가\n```"))
    }
}
