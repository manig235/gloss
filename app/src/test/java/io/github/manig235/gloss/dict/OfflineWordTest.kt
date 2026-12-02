package io.github.manig235.gloss.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfflineWordTest {

    @Before fun setUp() {
        Dictionary.setForTest(
            forms = mapOf(
                "eroded" to listOf("erode" to "participle past"),
                "took" to listOf("take" to "past"),
                // 위키낱말사전 굴절표에는 이런 줄도 있다(news를 new의 복수형으로 본다).
                "news" to listOf("new" to "plural"),
            ),
            ipa = mapOf("mitigate" to "/m/", "erode" to "/e/"),
            senses = mapOf(
                "mitigate" to listOf(DictSense("v.", "완화하다, 누그러뜨리다")),
                "erode" to listOf(DictSense("v.", "좀먹다, 부식하다"), DictSense("v.", "(지리) 침식하다")),
                "eroded" to listOf(DictSense("adj.", "침식된")),
                "news" to listOf(DictSense("n.", "소식")),
                "new" to listOf(DictSense("adj.", "새로운")),
                "the" to listOf(DictSense("art.", "그")),
                "take into account" to listOf(DictSense("v.", "고려하다")),
                "run" to (1..6).map { DictSense("v.", "뜻$it") },
            ),
        )
    }

    @Test fun wordInDictionary() {
        val w = OfflineWord.of("mitigate")
        assertTrue(w.inDictionary)
        assertEquals("mitigate", w.lemma)
        assertEquals("/m/", w.ipa)
        assertEquals("v.", w.pos)
        assertEquals(listOf("완화하다, 누그러뜨리다"), w.senses.map { it.ko })
        assertNull(w.formLabel)
        assertFalse(w.stopword)
        assertFalse(w.isPhrase)
        // 사전 뜻으로 만든 단어 정보: 뜻·품사 = 첫 뜻.
        val info = w.toInfo()!!
        assertEquals("완화하다, 누그러뜨리다", info.meaningKo)
        assertEquals("v.", info.pos)
        assertEquals("mitigate", info.lemma)
        // 발음기호도 사전 것을 넣는다(로그아웃이라 AI 세부가 없어도 카드에 발음이 남게).
        assertEquals("/m/", info.ipa)
        // 문장 첫머리처럼 대문자로 보내도 같은 표제어.
        assertEquals("mitigate", OfflineWord.of("Mitigate").lemma)
        assertNull(OfflineWord.of("Mitigate").formLabel)
    }

    @Test fun notInDictionary() {
        val w = OfflineWord.of("rizz")
        assertFalse(w.inDictionary)
        assertTrue(w.senses.isEmpty())
        assertNull(w.toInfo())
        assertEquals("rizz", w.lemma)
        assertFalse(w.stopword)
    }

    @Test fun functionWordShowsMeaningButIsStopword() {
        val w = OfflineWord.of("The")
        assertTrue(w.inDictionary)
        assertTrue(w.stopword)
        assertEquals("그", w.senses.single().ko)
    }

    @Test fun inflectedFormShowsBaseForm() {
        // 활용형이면 원형과 원형의 뜻, 형태 이름은 Dictionary.formLabel(문맥 없음 → 과거형).
        val w = OfflineWord.of("eroded")
        assertEquals("erode", w.lemma)
        assertEquals("과거형", w.formLabel)
        assertEquals(listOf("좀먹다, 부식하다", "(지리) 침식하다"), w.senses.map { it.ko })
        assertEquals("/e/", w.ipa)
        assertEquals("erode", w.toInfo()!!.lemma)
        // 흔한 단어 목록이 아는 단어는 굴절표에 휘둘리지 않는다(news는 new의 복수형이 아니다).
        val news = OfflineWord.of("news")
        assertEquals("news", news.lemma)
        assertEquals("소식", news.senses.single().ko)
        assertNull(news.formLabel)
    }

    @Test fun phrase() {
        val p = OfflineWord.of("took into account")
        assertTrue(p.isPhrase)
        assertEquals("take into account", p.lemma)
        assertEquals("고려하다", p.senses.single().ko)
        assertEquals("과거형", p.formLabel)
        assertNull(p.ipa)
        assertEquals("take into account", OfflineWord.of("Take into account").lemma)
        // 사전에 없는 숙어: 낱말마다 원형으로 추정.
        val q = OfflineWord.of("hastily convened")
        assertFalse(q.inDictionary)
        assertFalse(q.stopword)
    }

    @Test fun atMostFourSenses() {
        assertEquals(OfflineWord.MAX_SENSES, OfflineWord.of("run").senses.size)
        assertEquals("뜻1", OfflineWord.of("run").senses.first().ko)
    }
}
