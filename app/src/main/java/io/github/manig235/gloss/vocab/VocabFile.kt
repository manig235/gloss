package io.github.manig235.gloss.vocab

import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.CardSource
import io.github.manig235.gloss.data.CardState
import io.github.manig235.gloss.data.WordInfo
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 단어장 파일(기기 사이 옮기기용, 순수 함수). 자동 동기화 대신 "내보내기 → 다른 기기에서 가져오기".
 * 형식: UTF-8 JSON `{"format":"gloss-vocab","version":1,"exportedAt":…,"cards":[…]}`. 카드마다 단어 해설·문장·출처와 FSRS 상태를 담는다.
 * 기사 id(articleId)는 기기마다 달라서 넣지 않는다(제목·URL은 넣는다).
 *
 * 가져오기 규칙([merge]): 같은 기본형(lemma)이 없으면 새 카드로 넣고, 있으면 마지막 복습이 더 나중인 쪽을 남긴다(같으면 그대로).
 */
object VocabFile {
    const val FORMAT = "gloss-vocab"
    const val VERSION = 1

    fun encode(cards: List<Card>, now: Long = System.currentTimeMillis(), app: String = "gloss"): String = JSONObject()
        .put("format", FORMAT).put("version", VERSION).put("exportedAt", now).put("app", app)
        .put("cards", JSONArray(cards.map(::card)))
        .toString(1)

    /** 파일 내용 → 카드(id=0, articleId=null). 형식이 아니면 IllegalArgumentException. */
    fun decode(text: String): List<Card> {
        val root = try { JSONObject(text.removePrefix(VocabCsv.BOM)) } catch (e: Exception) { throw IllegalArgumentException("Gloss 단어장 파일이 아니에요", e) }
        require(root.optString("format") == FORMAT) { "Gloss 단어장 파일이 아니에요" }
        require(root.optInt("version", 0) in 1..VERSION) { "더 새 Gloss에서 만든 파일이에요. 앱을 업데이트해 주세요." }
        val a = root.optJSONArray("cards") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i -> runCatching { card(a.getJSONObject(i)) }.getOrNull() }
    }

    data class Plan(val add: List<Card>, val replace: List<Card>, val skipped: Int)

    /** [existingByLemma]: 지금 단어장(lemma → 카드). 바꿀 카드는 기존 id를 그대로 쓴다. */
    fun merge(incoming: List<Card>, existingByLemma: Map<String, Card>): Plan {
        val add = ArrayList<Card>()
        val replace = ArrayList<Card>()
        var skipped = 0
        val seen = HashSet<String>()
        for (c in incoming) {
            if (!seen.add(c.info.lemma)) { skipped++; continue }
            val old = existingByLemma[c.info.lemma]
            when {
                old == null -> add += c.copy(id = 0, articleId = null)
                (c.lastReview ?: 0) > (old.lastReview ?: 0) -> replace += c.copy(id = old.id, articleId = old.articleId)
                else -> skipped++
            }
        }
        return Plan(add, replace, skipped)
    }

    fun fileName(now: Long = System.currentTimeMillis()): String =
        "gloss-단어장-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now)) + ".gloss.json"

    private fun card(c: Card): JSONObject = JSONObject()
        .put("surface", c.info.surface).put("lemma", c.info.lemma).put("isPhrase", c.info.isPhrase).put("meaningKo", c.info.meaningKo)
        .put("pos", c.info.pos).put("ipa", c.info.ipa).put("synonyms", JSONArray(c.info.synonyms)).put("antonyms", JSONArray(c.info.antonyms))
        .put("exampleEn", c.info.exampleEn).put("exampleKo", c.info.exampleKo)
        .put("sentence", c.sentence).put("answerStart", c.answerStart).put("answerEnd", c.answerEnd)
        .put("articleTitle", c.articleTitle).put("articleUrl", c.articleUrl).put("createdAt", c.createdAt)
        .put("due", c.due).put("stability", c.stability).put("difficulty", c.difficulty).put("reps", c.reps).put("lapses", c.lapses)
        .put("state", c.state.code).put("lastReview", c.lastReview)
        .put("source", c.source?.let { s -> JSONObject().put("book", s.book).put("chapter", s.chapter).put("paragraph", s.paragraph).put("label", s.label).put("verse", s.verse) })

    private fun str(o: JSONObject, k: String): String? = if (o.isNull(k)) null else o.optString(k).takeIf { o.has(k) }
    private fun list(o: JSONObject, k: String): List<String> = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

    private fun card(o: JSONObject): Card {
        val sentence = o.getString("sentence")
        val start = o.getInt("answerStart")
        val end = o.getInt("answerEnd")
        require(start in 0..end && end <= sentence.length && start < end) { "정답 위치가 문장 밖이에요" }
        return Card(
            info = WordInfo(
                surface = o.getString("surface"), lemma = o.getString("lemma"), isPhrase = o.optBoolean("isPhrase"),
                meaningKo = o.getString("meaningKo"), pos = str(o, "pos"), ipa = str(o, "ipa"),
                synonyms = list(o, "synonyms"), antonyms = list(o, "antonyms"), exampleEn = str(o, "exampleEn"), exampleKo = str(o, "exampleKo"),
            ),
            sentence = sentence, answerStart = start, answerEnd = end,
            articleId = null, articleTitle = str(o, "articleTitle"), articleUrl = str(o, "articleUrl"),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            due = o.optLong("due", System.currentTimeMillis()), stability = o.optDouble("stability", 0.0), difficulty = o.optDouble("difficulty", 0.0),
            reps = o.optInt("reps"), lapses = o.optInt("lapses"), state = CardState.of(o.optInt("state")),
            lastReview = if (o.isNull("lastReview") || !o.has("lastReview")) null else o.getLong("lastReview"),
            source = o.optJSONObject("source")?.let { s ->
                CardSource(s.getString("book"), s.optInt("chapter"), s.optInt("paragraph"), s.optString("label"), if (s.isNull("verse") || !s.has("verse")) null else s.getInt("verse"))
            },
        )
    }
}
