package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.books.BookReaderContent
import io.github.manig235.gloss.books.BookUi
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.dict.DictEntry
import io.github.manig235.gloss.dict.Dictionary
import io.github.manig235.gloss.reader.ArticleContent
import io.github.manig235.gloss.reader.ExplainState
import io.github.manig235.gloss.reader.Popup
import io.github.manig235.gloss.reader.ReaderContent
import io.github.manig235.gloss.reader.ReaderEvent
import io.github.manig235.gloss.reader.ReaderSession
import io.github.manig235.gloss.reader.ReaderUi
import io.github.manig235.gloss.reader.SentencePopup
import io.github.manig235.gloss.reader.Span
import io.github.manig235.gloss.reader.WordPopup
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 열린 읽기 화면들. 화면 하나 = 안드로이드와 같은 [ReaderSession] 하나(단일 스레드 [main] 디스패처 위).
 * 상태가 바뀌면 [emit]으로 UI에 보낸다: "reader.ui"(본문·분석 상태, 바뀔 때만)와 "reader.popup"(팝업·문장 해설),
 * "reader.autoAdded"(읽은 문단의 어려운 단어를 단어장에 자동으로 넣음).
 *
 * 책은 [open]에 BookReaderContent를 넘긴다(DesktopBooks). reader.ui에 "book"(BookUi)이 더 실리고, "reader.scroll"로 스크롤 요청이 간다.
 */
class ReaderHub(private val main: CoroutineDispatcher, private val emit: (String, JSONObject) -> Unit) {

    private class Open(val id: String, val session: ReaderSession, val scope: CoroutineScope)
    private val open = HashMap<String, Open>()

    /** 기사 읽기 화면을 연다. 화면 id를 돌려준다. */
    fun openArticle(articleId: Long): String = open(ArticleContent(articleId))

    @Synchronized
    fun open(content: ReaderContent): String {
        val id = UUID.randomUUID().toString()
        val scope = CoroutineScope(SupervisorJob() + main)
        val session = ReaderSession(content, scope)
        open[id] = Open(id, session, scope)
        content.resume()
        scope.launch {
            combine(session.ui, session.notFound) { ui, nf -> ui to nf }.conflate().collect { (ui, nf) ->
                emit("reader.ui", JSONObject().put("id", id).put("notFound", nf).put("ui", ui?.let(::encodeUi) ?: JSONObject.NULL))
            }
        }
        scope.launch {
            // 팝업·해설·본문(문장 해석이 저장될 때) 중 하나가 바뀌면 팝업을 다시 보낸다.
            var last: String? = null
            combine(session.popup, session.explain, session.ui) { p, ex, ui -> Triple(p, ex, ui) }.conflate().collect { (p, ex, ui) ->
                val msg = JSONObject().put("id", id).put("popup", p?.let { encodePopup(it, ex, ui) } ?: JSONObject.NULL)
                val text = msg.toString()
                if (text != last) { last = text; emit("reader.popup", msg) }
            }
        }
        // 어려운 단어 자동 추가: UI는 처음 한 번(firstTime) 안내를 띄운다(본문에는 단어장 밑줄로 보인다).
        scope.launch {
            session.events.collect { e ->
                if (e is ReaderEvent.AutoAdded) emit("reader.autoAdded", JSONObject().put("id", id).put("lemmas", JSONArray(e.lemmas)).put("firstTime", e.firstTime))
            }
        }
        // 책: 모드 전환·장 이동·처음 열기 때 "이 문단을 맨 위로"(seq가 바뀌면 새 요청).
        if (content is BookReaderContent) scope.launch {
            content.scroll.filterNotNull().collect { r -> emit("reader.scroll", JSONObject().put("id", id).put("ord", r.ord).put("seq", r.seq)) }
        }
        return id
    }

    /** 열린 읽기 화면의 내용(책: 모드·장 이동)에 세션 스레드에서 [f]를 돌린다. */
    fun onContent(id: String, f: (ReaderContent) -> Unit) {
        val o = synchronized(this) { open[id] } ?: throw IllegalArgumentException("닫힌 읽기 화면이에요")
        o.scope.launch { f(o.session.content) }
    }

    @Synchronized
    fun close(id: String) {
        val o = open.remove(id) ?: return
        o.session.content.pause()
        (o.session.content as? BookReaderContent)?.close()
        o.scope.cancel()
    }

    @Synchronized
    fun closeAll() = open.keys.toList().forEach(::close)

    /** 명령 처리(UI의 reader.* 호출). 세션 스레드에서 돌린다. */
    fun command(action: String, c: JSONObject): Any? {
        val o = synchronized(this) { open[c.getString("readerId")] } ?: throw IllegalArgumentException("닫힌 읽기 화면이에요")
        val s = o.session
        o.scope.launch {
            when (action) {
                "reader.word" -> s.openWord(c.getInt("paragraph"), Span(c.getInt("start"), c.getInt("end")), c.optBoolean("phrase"))
                "reader.sentence" -> s.openSentence(c.getInt("paragraph"), c.getInt("offset"))
                "reader.marker" -> s.openSentenceSpan(c.getInt("paragraph"), Span(c.getInt("start"), c.getInt("end")))
                "reader.closePopup" -> s.closePopup()
                "reader.add" -> s.addToVocab()
                "reader.remove" -> s.removeFromVocab()
                "reader.retryPopup" -> s.retryPopup()
                "reader.retryExplain" -> s.retryExplanation()
                "reader.retryParagraph" -> s.retryParagraph(c.getInt("paragraph"))
                "reader.visible" -> s.onVisible(c.getInt("first"), c.getInt("last"))
                "reader.settled" -> s.onSettled(c.getInt("first"), c.getInt("last"))
                else -> throw IllegalArgumentException("Unsupported reader action")
            }
        }
        return null
    }

    // ── JSON ──────────────────────────────────────────────

    private fun spans(list: List<Span>) = JSONArray().apply { list.forEach { put(it.start); put(it.end) } }

    private fun encodeUi(ui: ReaderUi): JSONObject = JSONObject()
        .put("head", JSONObject().put("title", ui.head.title).put("sourceName", ui.head.sourceName).put("meta", ui.head.meta ?: JSONObject.NULL))
        // 보낸 글(TextDoc)의 내부 주소는 화면에 넘기지 않는다(원문 보기 없음).
        .put("article", ui.article?.let { JSONObject().put("id", it.id).put("url", it.url.takeUnless(io.github.manig235.gloss.sources.TextDoc::isTextDoc) ?: JSONObject.NULL).put("title", it.title) } ?: JSONObject.NULL)
        .put("book", (ui.extra as? BookUi)?.let(DesktopBooks::encodeUi) ?: JSONObject.NULL)
        .put("paragraphs", JSONArray(ui.paragraphs.map { p ->
            JSONObject().put("index", p.index).put("text", p.text).put("state", p.state.name).put("heading", p.heading)
                .put("tokens", JSONArray().apply { p.tokens.forEach { put(it.start); put(it.end) } })
                .put("deck", spans(p.deckSpans)).put("markers", spans(p.markers)).put("extra", p.extra ?: JSONObject.NULL)
        }))

    private fun encodePopup(p: Popup, explain: Map<Pair<Int, Span>, ExplainState>, ui: ReaderUi?): JSONObject {
        val paragraph = ui?.paragraph(p.paragraphIndex)?.text.orEmpty()
        val stored = ui?.sentences?.get(p.paragraphIndex)?.firstOrNull { it.span == p.sentence }
        val ex = explain[p.paragraphIndex to p.sentence]
        val sentence = JSONObject()
            .put("start", p.sentence.start).put("end", p.sentence.end)
            .put("text", paragraph.substring(p.sentence.start.coerceIn(0, paragraph.length), p.sentence.end.coerceIn(0, paragraph.length)))
            .put("translation", stored?.translationKo ?: JSONObject.NULL)
            .put("explanation", stored?.explanationKo ?: ex?.text ?: JSONObject.NULL)
            .put("loading", stored?.explanationKo == null && ex?.loading == true)
            .put("error", if (stored?.explanationKo == null) ex?.error ?: JSONObject.NULL else JSONObject.NULL)
        val out = JSONObject().put("key", p.key).put("paragraph", p.paragraphIndex).put("sentence", sentence)
            .put("highlight", JSONArray().put(p.highlight.start).put(p.highlight.end))
        return when (p) {
            is SentencePopup -> out.put("kind", "sentence")
            is WordPopup -> out.put("kind", "word").put("word", encodeWord(p, paragraph))
        }
    }

    /** 안드로이드 ReaderSheet.WordSection과 같은 계산: 표제어는 원형, 발음·형태는 폰 안 사전에서 바로. */
    private fun encodeWord(p: WordPopup, paragraph: String): JSONObject {
        val info = p.info
        val surfaceWords = p.surface.trim().split(WS).size
        val lemma = when {
            info == null -> Dictionary.lemmaOf(p.surface)
            surfaceWords > 1 && info.lemma.trim().split(WS).size < surfaceWords -> Dictionary.lemmaOf(p.surface)
            else -> info.lemma
        }
        val ipa = info?.ipa?.takeIf { it.isNotBlank() } ?: if (!lemma.contains(' ')) Dictionary.ipa(lemma) else null
        val pos = info?.pos?.takeIf { it.isNotBlank() } ?: p.dict?.senses?.firstOrNull()?.pos
        val before = paragraph.substring((p.span.start - 40).coerceAtLeast(0), p.span.start.coerceAtMost(paragraph.length))
        val formLabel = Dictionary.formLabel(p.surface, lemma, before)
        return JSONObject().put("surface", p.surface).put("lemma", lemma).put("isPhrase", p.isPhrase)
            .put("ipa", ipa ?: JSONObject.NULL).put("pos", pos ?: JSONObject.NULL)
            .put("form", if (!p.surface.equals(lemma, ignoreCase = true)) formLabel ?: "" else JSONObject.NULL)
            .put("info", info?.let(::encodeInfo) ?: JSONObject.NULL)
            .put("dict", p.dict?.let(::encodeDict) ?: JSONObject.NULL)
            .put("preAnalyzed", p.preAnalyzed).put("error", p.error ?: JSONObject.NULL).put("needsLogin", p.needsLogin)
            .put("save", p.save?.name ?: JSONObject.NULL).put("canAdd", p.canAdd).put("addRequested", p.addRequested)
            .put("detailsLoading", p.detailsLoading)
    }

    private fun encodeDict(d: DictEntry) = JSONObject().put("headword", d.headword)
        .put("senses", JSONArray(d.senses.map { JSONObject().put("pos", it.pos ?: JSONObject.NULL).put("ko", it.ko) }))

    private companion object {
        val WS = Regex("\\s+")
        fun encodeInfo(w: WordInfo): JSONObject = JSONObject().put("surface", w.surface).put("lemma", w.lemma).put("isPhrase", w.isPhrase)
            .put("meaningKo", w.meaningKo).put("pos", w.pos ?: JSONObject.NULL).put("ipa", w.ipa ?: JSONObject.NULL)
            .put("synonyms", JSONArray(w.synonyms)).put("antonyms", JSONArray(w.antonyms))
            .put("exampleEn", w.exampleEn ?: JSONObject.NULL).put("exampleKo", w.exampleKo ?: JSONObject.NULL)
            .put("hasDetails", w.hasDetails)
    }
}
