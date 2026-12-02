package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.codex.ChatGptAuthManager
import io.github.manig235.gloss.codex.CodexLog
import io.github.manig235.gloss.codex.CodexRuntime
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.dict.Dictionary
import io.github.manig235.gloss.review.DueFormat
import io.github.manig235.gloss.reader.SampleArticle
import io.github.manig235.gloss.settings.GlossSettings
import io.github.manig235.gloss.sources.SourceCatalog
import io.github.manig235.gloss.sources.TextDoc
import io.github.manig235.gloss.vocab.VocabCsv
import io.github.manig235.gloss.vocab.VocabFile
import io.github.manig235.gloss.vocab.formLabel
import io.github.manig235.gloss.review.ReviewRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/**
 * PC 백엔드의 중심. 안드로이드의 Graph·AppInit 자리: DB·설정·Codex를 설치하고, UI(stdio JSON)의 요청을 처리한다.
 *
 * 요청: `{"id":n,"action":"…",…}` → 응답 `{"type":"reply","id":n,"ok":true,"result":…}` 또는 `ok:false,error`.
 * 알림: `{"type":"event","name":"state"|"reader.ui"|"reader.popup"|"quick.state",…}`, 셸에 부탁: `{"type":"openUrl","url":…}`.
 *
 * 다른 담당이 붙일 곳(desktop/HANDOFF.md):
 * - 기사: [addArticle](Readability 결과 저장) — 셸의 앱 안 브라우저 창이 "articles.add"로 보낸다. 매체·RSS는 sources/ 공유 코드.
 * - 책: "books.*"·"bible.*"는 [DesktopBooks](읽기는 [readers]에 BookReaderContent).
 * - 뜻 창: "quick.*"는 [QuickHub](다른 곳에서 보낸 단어·짧은 구, 셸이 gloss://text를 받으면 quick.open).
 */
class Controller(val paths: AppPaths, private val send: (JSONObject) -> Unit) : AutoCloseable {
    /** 읽기 세션·상태 알림이 도는 단일 스레드(안드로이드 메인 스레드 자리). */
    private val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "gloss-main").apply { isDaemon = true } }
    val main = mainExecutor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)

    val db = JdbcGlossDb(paths.db)
    val settings = GlossSettings(FilePrefs(paths.settings))
    private val vault = SecretVault(paths.secrets)
    val auth = DesktopAuth(openUrl = { send(JSONObject().put("type", "openUrl").put("url", it)) })
    lateinit var analyzer: SwitchingAnalyzer
        private set
    val readers = ReaderHub(main) { name, data -> event(name, data) }
    val quick = QuickHub(main) { name, data -> event(name, data) }

    /**
     * 뜻 창이 부르는 분석기. 실제 Codex 분석기만 쓴다: 로그인 전이면 "로그인 필요"가 뜬다
     * ([SwitchingAnalyzer]처럼 오프라인 분석기로 넘어가면 가짜 뜻이 보이고 단어장에 저장될 수 있다). 테스트는 바꿔 끼운다.
     */
    @Volatile internal var quickAnalyzer: () -> Analyzer = { analyzer.codex }
    private val books = DesktopBooks(paths, readers) { name, data -> event(name, data) }
    private val review = DesktopReview()
    private val articles = DesktopArticles(paths)

    fun start() {
        Graph.install(db, settings)
        CodexLog.init(paths.logs)
        CodexRuntime.install(DesktopCodexHost(paths) { auth.refresh() }, ChatGptAuthManager(vault.chatGpt()))
        analyzer = SwitchingAnalyzer(loggedIn = auth::isLoggedIn)
        Graph.analyzer = analyzer
        quick.start(Graph.vocab) { quickAnalyzer() }
        auth.refresh()
        // 사전(폰 안 사전과 같은 자료)은 클래스패스에서 미리 읽는다.
        Thread({ Dictionary.warmUp { name -> Controller::class.java.classLoader.getResourceAsStream(name) } }, "dict-warmup").apply { isDaemon = true }.start()
        books.start(scope)
        scope.launch {
            var wasLoggedIn: Boolean? = null
            combine(auth.state, settings.version, db.cardsVersion, db.articlesVersion, CodexRuntime.status) { a, _, _, _, _ -> a }.conflate().collect { a ->
                val now = a is DesktopAuth.State.LoggedIn
                if (wasLoggedIn == false && now) {
                    withContext(Dispatchers.IO) { runCatching { SwitchingAnalyzer.clearFakeAnalysis() } }
                    // 뜻 창에서 로그인했으면 멈춘 AI 단계(뜻·예문)를 바로 다시.
                    quick.onLoggedIn()
                }
                wasLoggedIn = now
                event("state", withContext(Dispatchers.IO) { state() })
            }
        }
    }

    private fun event(name: String, data: JSONObject) = send(JSONObject().put("type", "event").put("name", name).put("data", data))

    /** 요청 하나. 오래 걸리는 일은 IO에서, 응답은 끝나면 보낸다. */
    fun handle(c: JSONObject) {
        val id = c.opt("id")
        scope.launch(Dispatchers.IO) {
            val reply = JSONObject().put("type", "reply").put("id", id)
            try {
                reply.put("ok", true).put("result", dispatch(c.getString("action"), c) ?: JSONObject.NULL)
            } catch (e: Exception) {
                reply.put("ok", false).put("error", (e as? IllegalArgumentException ?: e as? IOException ?: e as? IllegalStateException)?.message
                    ?: "요청을 처리하지 못했어요. 다시 시도해 주세요.")
                if (e !is IllegalArgumentException) CodexLog.line("[desktop] ${c.optString("action")} 실패: ${e.javaClass.simpleName}")
            }
            send(reply)
        }
    }

    private suspend fun dispatch(action: String, c: JSONObject): Any? = when (action) {
        "app.state" -> state()
        "auth.login" -> { auth.login(c.optBoolean("device")); null }
        "auth.cancel" -> { auth.cancel(); null }
        "auth.logout" -> { auth.logout(); null }
        "auth.reopen" -> { auth.reopen(); null }
        "models.list" -> models()
        "settings.set" -> { setSettings(c.getJSONObject("settings")); state() }
        "home" -> home()
        "articles.list" -> JSONArray(Graph.articles.recent(100).map(::articleJson))
        "articles.add" -> JSONObject().put("id", addArticle(c))
        // 다른 앱·웹에서 보낸 글(gloss://text, 셸만 보낸다 — 사용자가 확인을 누른 뒤): 글 문서로 저장.
        "articles.text" -> JSONObject().put("id", requireNotNull(TextDoc.save(c.getString("text").take(TextDoc.MAX_CHARS * 2))) { "분석할 글이 없어요" })
        "articles.sample" -> JSONObject().put("id", sampleArticle())
        "reader.open" -> JSONObject().put("id", readers.openArticle(c.getLong("articleId")))
        "reader.close" -> { readers.close(c.getString("readerId")); null }
        "vocab.list" -> vocabList()
        // 지운 단어는 "아는 단어"로 기억해 다시 자동으로 넣지 않는다(안드로이드 단어장과 같다).
        "vocab.delete" -> { Graph.vocab.get(c.getLong("cardId"))?.let { Graph.vocab.markKnown(it.info.lemma) }; null }
        "vocab.csv" -> JSONObject().put("name", VocabCsv.fileName()).put("text", VocabCsv.toString(Graph.vocab.all()))
        "vocab.export" -> JSONObject().put("name", VocabFile.fileName()).put("text", VocabFile.encode(Graph.vocab.all(), app = "gloss-desktop"))
        "vocab.import" -> importVocab(c.getString("text"))
        "review.start" -> review.start()
        "review.state" -> review.state()
        "review.hint" -> review.hint()
        "review.submit" -> review.submit(c.optString("typed"), c.optBoolean("giveUp"))
        "review.next" -> review.next()
        "review.known" -> review.known()
        "review.undoKnown" -> review.undoKnown()
        in DesktopArticles.ACTIONS -> articles.dispatch(action, c)
        else -> when {
            action.startsWith("reader.") -> readers.command(action, c)
            action.startsWith("quick.") -> quick.command(action, c)
            action.startsWith("books.") || action.startsWith("bible.") -> books.command(action, c)
            else -> throw IllegalArgumentException("지원하지 않는 요청이에요")
        }
    }

    // ── 상태 ───────────────────────────────────────────────

    fun state(): JSONObject {
        val a = auth.state.value
        val status = CodexRuntime.status.value
        return JSONObject()
            .put("version", APP_VERSION).put("platform", DesktopRuntime.platformDir)
            .put("codex", JSONObject().put("available", CodexRuntime.isAvailable()).put("phase", status.phase.name).put("detail", status.detail ?: JSONObject.NULL))
            .put("analyzer", if (analyzer.usingCodex) "codex" else "offline")
            .put("auth", when (a) {
                DesktopAuth.State.LoggedOut -> JSONObject().put("state", "loggedOut")
                is DesktopAuth.State.InProgress -> JSONObject().put("state", "inProgress").put("url", a.url ?: JSONObject.NULL).put("code", a.userCode ?: JSONObject.NULL)
                is DesktopAuth.State.LoggedIn -> JSONObject().put("state", "loggedIn").put("email", a.email ?: JSONObject.NULL).put("plan", a.plan ?: JSONObject.NULL)
                is DesktopAuth.State.Error -> JSONObject().put("state", "error").put("message", a.message)
            })
            .put("settings", JSONObject().put("model", settings.model ?: JSONObject.NULL).put("homeTab", settings.homeTab)
                .put("onboardingDone", settings.onboardingDone).put("skipTopN", settings.skipTopN).put("showBibleNotes", settings.showBibleNotes)
                .put("autoAdd", settings.autoAdd).put("newPerDay", settings.newPerDay))
            .put("counts", JSONObject().put("due", ReviewRepo.dueCount()).put("vocab", Graph.vocab.count()))
    }

    private suspend fun models(): JSONArray {
        if (!CodexRuntime.isAvailable() || !auth.isLoggedIn()) return JSONArray()
        val list = try { CodexRuntime.listModels() } catch (_: IOException) { emptyList() }
        return JSONArray(list.map { JSONObject().put("model", it.model).put("displayName", it.displayName).put("isDefault", it.isDefault) })
    }

    private fun setSettings(s: JSONObject) {
        if (s.has("model")) settings.model = (s.opt("model") as? String)?.takeIf { it.isNotBlank() && it.length <= 200 }
        if (s.has("homeTab")) settings.homeTab = s.getInt("homeTab").coerceIn(0, 1)
        if (s.has("onboardingDone")) settings.onboardingDone = s.getBoolean("onboardingDone")
        if (s.has("showBibleNotes")) settings.showBibleNotes = s.getBoolean("showBibleNotes")
        if (s.has("autoAdd")) settings.autoAdd = s.getBoolean("autoAdd")
        if (s.has("newPerDay")) settings.newPerDay = s.getInt("newPerDay").coerceIn(0, 500)
    }

    private fun home(): JSONObject = JSONObject()
        .put("due", ReviewRepo.dueCount()).put("vocab", Graph.vocab.count())
        .put("articles", JSONArray(Graph.articles.recent(20).map(::articleJson)))

    private fun articleJson(a: Article): JSONObject {
        val done = Graph.articles.paragraphs(a.id)
        return JSONObject().put("id", a.id).put("title", a.title).put("url", a.url).put("sourceId", a.sourceId)
            .put("sourceName", if (a.sourceId == TextDoc.SOURCE_ID) TextDoc.DISPLAY_NAME else SourceCatalog.sources.firstOrNull { it.id == a.sourceId }?.name ?: runCatching { java.net.URI(a.url).host?.removePrefix("www.") }.getOrNull() ?: a.sourceId)
            .put("textDoc", TextDoc.isTextDoc(a.url))
            .put("byline", a.byline ?: JSONObject.NULL).put("publishedAt", a.publishedAt ?: JSONObject.NULL)
            .put("fetchedAt", a.fetchedAt).put("readAt", a.readAt ?: JSONObject.NULL)
            .put("paragraphs", done.size)
    }

    /**
     * 기사 저장(본문은 문단 목록). 같은 URL이면 기존 id. 기사 담당의 앱 안 브라우저 + Readability 결과가 여기로 온다.
     * 필드: url(https), title, sourceId(SourceCatalog id 또는 "web"), byline?, publishedAt?(ms), paragraphs[](빈 문단 제외).
     */
    fun addArticle(c: JSONObject): Long {
        val url = c.getString("url")
        require(url.startsWith("https://") || url.startsWith("http://")) { "기사 주소를 확인해 주세요" }
        val paragraphs = c.getJSONArray("paragraphs").let { a -> (0 until a.length()).map { a.getString(it).trim() } }.filter { it.isNotEmpty() }
        require(paragraphs.isNotEmpty()) { "본문을 찾지 못했어요" }
        return Graph.articles.insert(
            Article(url = url, sourceId = c.optString("sourceId", "web").ifBlank { "web" }, title = c.getString("title").trim().ifEmpty { url },
                byline = (c.opt("byline") as? String)?.takeIf { it.isNotBlank() }, publishedAt = (c.opt("publishedAt") as? Number)?.toLong()),
            paragraphs,
        )
    }

    /** 앱에 들어 있는 샘플 기사(직접 쓴 가상 뉴스). 로그인 전에도 읽기·단어장·복습을 써 볼 수 있다. */
    private fun sampleArticle(): Long = Graph.articles.findByUrl(SampleArticle.URL)?.id ?: Graph.articles.insert(
        Article(url = SampleArticle.URL, sourceId = "web", title = SampleArticle.title, byline = "Gloss 샘플 기사", publishedAt = System.currentTimeMillis()),
        SampleArticle.paragraphs,
    )

    private fun vocabList(): JSONArray {
        val now = System.currentTimeMillis()
        return JSONArray(Graph.vocab.all().map { c -> cardJson(c, now) })
    }

    private fun cardJson(c: Card, now: Long): JSONObject = JSONObject()
        .put("id", c.id).put("answer", c.answer).put("lemma", c.info.lemma).put("isPhrase", c.info.isPhrase)
        .put("meaningKo", c.info.meaningKo).put("pos", c.info.pos ?: JSONObject.NULL).put("ipa", c.info.ipa ?: JSONObject.NULL)
        .put("synonyms", JSONArray(c.info.synonyms)).put("antonyms", JSONArray(c.info.antonyms))
        .put("sentence", c.sentence).put("answerStart", c.answerStart).put("answerEnd", c.answerEnd)
        .put("form", c.formLabel() ?: JSONObject.NULL)
        .put("source", c.sourceLabel ?: JSONObject.NULL).put("url", c.articleUrl ?: JSONObject.NULL)
        .put("book", DesktopBooks.cardSource(c) ?: JSONObject.NULL)
        .put("createdAt", c.createdAt).put("due", c.due).put("dueText", DueFormat.relative(c.due, now)).put("isDue", c.due <= now)
        .put("state", c.state.name).put("reps", c.reps).put("auto", c.auto)

    private fun importVocab(text: String): JSONObject {
        require(text.length <= 50_000_000) { "파일이 너무 커요" }
        val incoming = VocabFile.decode(text)
        val existing = Graph.vocab.all().associateBy { it.info.lemma }
        val plan = VocabFile.merge(incoming, existing)
        db.transaction {
            plan.add.forEach { Graph.vocab.addFromTap(it) }
            plan.replace.forEach { Graph.vocab.replace(it) }
        }
        return JSONObject().put("added", plan.add.size).put("updated", plan.replace.size).put("skipped", plan.skipped)
    }

    override fun close() {
        runCatching { readers.closeAll() }
        runCatching { quick.close() }
        runCatching { auth.close() }
        runCatching { CodexRuntime.stop() }
        scope.cancel()
        mainExecutor.shutdownNow()
        runCatching { db.close() }
    }

    companion object {
        /** desktop/build.gradle.kts·ui/package.json과 같은 값. */
        val APP_VERSION: String = Controller::class.java.`package`?.implementationVersion ?: "0.1.0-dev"
    }
}
