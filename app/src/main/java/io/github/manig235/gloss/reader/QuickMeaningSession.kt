package io.github.manig235.gloss.reader

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.ai.AnalyzerException
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.VocabStore
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.dict.DictSense
import io.github.manig235.gloss.dict.Dictionary
import io.github.manig235.gloss.dict.OfflineWord
import io.github.manig235.gloss.dict.Stopwords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.CoroutineContext

/** 뜻 창을 어떻게 열었나. */
enum class QuickSource {
    /** 명시적으로 보낸 글(안드로이드 글 선택 "Gloss로 분석"·공유, PC gloss://text): AI를 바로 부른다. */
    SENT,

    /** 복사한 글(안드로이드 빠른 설정 버튼·앱 아이콘 길게 누르기): 사전에 없는 말은 사용자가 눌러야 AI로 보낸다(비밀번호 등이 복사돼 있을 수 있다). */
    COPIED,
}

/** 뜻 창의 AI 단계. */
enum class QuickAi {
    /** 아직 부르지 않음(사전을 읽는 중). */
    IDLE,

    /** 복사한 글이 사전에 없다: [QuickMeaningSession.askAi]("AI로 찾아보기")를 눌러야 보낸다. */
    ASK,

    /** 사전에 없는 말의 뜻을 AI가 찾는 중(Analyzer.quickLookup). */
    MEANING,

    /** 발음·유의어·반의어·예문을 불러오는 중(Analyzer.details). */
    DETAILS,

    DONE,

    /** ChatGPT 로그인이 필요하다. 로그인 뒤 [QuickMeaningSession.retry]. */
    NEEDS_LOGIN,

    /** 실패([QuickMeaningUi.error]). [QuickMeaningSession.retry]로 실패한 단계부터 다시. */
    FAILED,
}

/**
 * 뜻 창 상태(불변). 화면은 이것만 보고 그린다(안드로이드 Compose, PC는 [toJson]).
 * 표시용 값(표제어·발음·품사·형태 이름·버튼)은 여기서 계산해 두 플랫폼이 같게 보인다.
 */
data class QuickMeaningUi(
    /** 글마다 새 값(새 글을 열면 바뀐다). */
    val key: Long,
    /** 보낸 글(QuickText.clean으로 정리한 것). */
    val text: String,
    val source: QuickSource,
    /** 폰 안 사전 결과. 사전을 읽는 동안 null. */
    val word: OfflineWord? = null,
    /**
     * 단어 정보. 사전에 있으면 처음부터(뜻 = 첫 사전 뜻, [OfflineWord.toInfo]), 없으면 AI 뜻이 오면.
     * details가 오면 발음·유의어·반의어·예문이 채워진다. "단어장에 추가"는 이 값으로 카드를 만든다.
     */
    val info: WordInfo? = null,
    val ai: QuickAi = QuickAi.IDLE,
    /** [QuickAi.FAILED]·[QuickAi.NEEDS_LOGIN]일 때 보일 문구. */
    val error: String? = null,
    /** 단어장 상태(읽기 화면 팝업과 같은 값). null = 확인 중, NotSaved·Created·Existing, Skipped = 기능어(넣지 않음). */
    val save: SaveStatus? = null,
    /** 뜻이 오기 전에 "단어장에 추가"를 눌러 둠 → 뜻이 오는 대로 저장한다. */
    val addRequested: Boolean = false,
) {
    /** 사전 결과가 나왔나(그 전에는 보낸 글만 보인다). */
    val ready: Boolean get() = word != null
    val inDictionary: Boolean get() = word?.inDictionary == true
    val isPhrase: Boolean get() = word?.isPhrase ?: text.contains(' ')
    val needsLogin: Boolean get() = ai == QuickAi.NEEDS_LOGIN
    val detailsLoading: Boolean get() = ai == QuickAi.DETAILS

    /**
     * 표제어: 사전에 있으면 원형, 없으면 AI 기본형(오기 전에는 보낸 그대로).
     * 숙어인데 AI 기본형의 낱말 수가 더 적으면(hastily convened → convene) 숙어 전체의 원형(읽기 화면 팝업과 같다).
     */
    val headword: String
        get() {
            val w = word ?: return text
            if (w.inDictionary) return w.lemma
            val i = info ?: return text
            if (w.isPhrase && i.lemma.trim().split(' ').size < w.surface.split(' ').size) return w.lemma
            return i.lemma
        }

    /** 발음기호: AI(details) → 사전. */
    val ipa: String? get() = info?.ipa?.takeIf { it.isNotBlank() } ?: word?.ipa

    /** 품사: 단어 정보(사전 첫 뜻 또는 AI) → 사전. */
    val pos: String? get() = info?.pos?.takeIf { it.isNotBlank() } ?: word?.pos

    /** 보낸 형태가 표제어와 다른가(활용형). 그러면 "보낸 형태 · [formLabel]"을 보인다. */
    val inflected: Boolean get() = !text.equals(headword, ignoreCase = true)

    /** 형태 이름("과거형", "복수형" …). 모르면 null(그래도 [inflected]면 보낸 형태는 보인다). */
    val formLabel: String?
        get() {
            if (!inflected) return null
            val w = word
            return if (w != null && headword == w.lemma) w.formLabel else Dictionary.formLabel(text, headword)
        }

    /** 사전 한국어 뜻(최대 4개). 사전에 없으면 비고, 뜻은 [info]의 meaningKo(AI). */
    val senses: List<DictSense> get() = word?.senses.orEmpty()

    /** "단어장에 추가" 버튼: 단어장에 없고 기능어가 아닐 때. 사전에 없는 말은 AI가 뜻을 찾는 중에도 눌러 둘 수 있다. */
    val canAdd: Boolean get() = save == SaveStatus.NotSaved && !addRequested && (info != null || ai == QuickAi.MEANING)

    /** "단어장에 있어요 · 빼기". */
    val canRemove: Boolean get() = save == SaveStatus.Created || save == SaveStatus.Existing

    /** PC(stdio JSON)로 보낼 모양. 단어 정보는 desktop ReaderHub의 읽기 화면 팝업(info)과 같은 이름을 쓴다. */
    fun toJson(): JSONObject = JSONObject()
        .put("key", key).put("text", text).put("source", source.name).put("ready", ready)
        .put("inDictionary", inDictionary).put("isPhrase", isPhrase)
        .put("headword", headword).put("ipa", ipa ?: JSONObject.NULL).put("pos", pos ?: JSONObject.NULL)
        .put("inflected", inflected).put("form", formLabel ?: JSONObject.NULL)
        .put("senses", JSONArray(senses.map { JSONObject().put("pos", it.pos ?: JSONObject.NULL).put("ko", it.ko) }))
        .put("info", info?.let { infoJson(it) } ?: JSONObject.NULL)
        .put("ai", ai.name).put("error", error ?: JSONObject.NULL).put("needsLogin", needsLogin).put("detailsLoading", detailsLoading)
        .put("save", save?.name ?: JSONObject.NULL).put("canAdd", canAdd).put("canRemove", canRemove).put("addRequested", addRequested)

    // hasDetails: 화면이 "AI 세부가 왔나"(스켈레톤을 거둘지)로 쓴다. 사전 뜻에는 발음기호가 처음부터 있어 유의어·반의어·예문으로만 본다.
    private fun infoJson(w: WordInfo): JSONObject = JSONObject()
        .put("surface", w.surface).put("lemma", w.lemma).put("isPhrase", w.isPhrase)
        .put("meaningKo", w.meaningKo).put("pos", w.pos ?: JSONObject.NULL).put("ipa", w.ipa ?: JSONObject.NULL)
        .put("synonyms", JSONArray(w.synonyms)).put("antonyms", JSONArray(w.antonyms))
        .put("exampleEn", w.exampleEn ?: JSONObject.NULL).put("exampleKo", w.exampleKo ?: JSONObject.NULL)
        .put("hasDetails", w.synonyms.isNotEmpty() || w.antonyms.isNotEmpty() || !w.exampleEn.isNullOrBlank())
}

/**
 * 다른 앱에서 보낸 단어·짧은 구([QuickText])의 뜻 창 상태와 동작(플랫폼 독립). 기사·글 문서는 만들지 않는다.
 *
 * 흐름: [open] → 폰 안 사전 결과(바로) → 단어장 확인 → AI.
 * - 사전에 있으면 details(예문·유의어)만 부르고, 없으면 quickLookup(뜻) 다음에 details.
 * - 복사한 글([QuickSource.COPIED])이 사전에 없으면 [askAi]를 누를 때까지 AI를 부르지 않는다(ASK).
 * - 로그인이 필요하면 NEEDS_LOGIN, 그 밖의 실패는 FAILED — 둘 다 [retry]로 실패한 단계부터 다시.
 * - 단어장에는 저절로 넣지 않는다: [add](읽기 화면 팝업과 같은 카드, 출처 칸은 비움)·[remove](markKnown, 읽기 화면 "단어장에서 빼기"와 같다).
 *
 * [scope]는 한 스레드에서 도는 범위여야 한다(ReaderSession과 같다): 안드로이드는 ViewModel scope(메인), PC는 desktop/의 단일 스레드 디스패처.
 * 공개 함수도 그 스레드에서 부른다. 창 하나에 세션 하나를 두고 새 글이 오면 [open]을 다시 부른다.
 * 사전은 플랫폼이 미리 읽는다(아직이면 [DICT_WAIT_MS]까지 기다리고, 그래도 없으면 사전에 없는 말로 다룬다).
 */
class QuickMeaningSession(
    private val scope: CoroutineScope,
    private val vocab: VocabStore = Graph.vocab,
    /** 부를 분석기(부를 때마다 읽는다). PC는 로그아웃 때 가짜 분석기 대신 로그인 필요가 나오는 Codex 분석기를 넘긴다. */
    private val analyzer: () -> Analyzer = { Graph.analyzer },
    /** DB·AI를 돌릴 곳(테스트는 같은 디스패처). */
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val _ui = MutableStateFlow<QuickMeaningUi?>(null)
    val ui: StateFlow<QuickMeaningUi?> = _ui

    private var nextKey = 1L
    /** 지금 글의 사전·AI 작업(새 글·닫기에서 모두 멈춘다). 단어장 쓰기는 [scope]에서 끝까지 한다. */
    private var work: CoroutineScope? = null
    private var workJob: Job? = null
    private var aiJob: Job? = null
    /** 단어장 쓰기와 그 뒤 상태 갱신을 차례로(예문이 오는 것과 "추가"가 엇갈려도 카드에 예문이 남게). */
    private val writes = Mutex()
    /** 지금 단어장에 있는 이 단어의 카드(있던 것 또는 방금 넣은 것). 빼기에 쓴다. */
    private var inVocab: Card? = null
    /** 이 창에서 "빼기"로 지운 카드. 다시 "추가"하면 그대로(원래 문장·복습 상태) 되살린다. */
    private var removed: Card? = null

    /**
     * 짧은 글이면 뜻 창을 열고 true(이전 글의 AI 작업은 멈춘다). 짧은 글이 아니면([QuickText.clean]) 아무것도 바꾸지 않고 false —
     * 그때는 지금처럼 읽기 화면(글 문서)으로 연다.
     */
    fun open(raw: String?, source: QuickSource): Boolean {
        val text = QuickText.clean(raw) ?: return false
        stop()
        val key = nextKey++
        val job = SupervisorJob(scope.coroutineContext[Job])
        val w = CoroutineScope(scope.coroutineContext + job)
        workJob = job
        work = w
        _ui.value = QuickMeaningUi(key = key, text = text, source = source)
        w.launch { start(key) }
        return true
    }

    /** 복사한 글이 사전에 없을 때 "AI로 찾아보기". */
    fun askAi() {
        val s = _ui.value ?: return
        if (s.ai == QuickAi.ASK) runAi(s.key) { meaning(s.key) }
    }

    /** 실패·로그인 필요 뒤 다시 시도: 뜻이 없으면 뜻부터, 있으면 예문부터. */
    fun retry() {
        val s = _ui.value ?: return
        if (s.ai != QuickAi.FAILED && s.ai != QuickAi.NEEDS_LOGIN) return
        runAi(s.key) { if (s.info == null) meaning(s.key) else details(s.key) }
    }

    /** "단어장에 추가". 뜻이 아직 없으면(AI가 찾는 중) 눌러 두고, 뜻이 오는 대로 저장한다. */
    fun add() {
        val s = _ui.value ?: return
        if (!s.canAdd) return
        if (s.info == null) {
            update(s.key) { it.copy(addRequested = true) }
            return
        }
        scope.launch { save(s.key) }
    }

    /** "빼기": 읽기 화면 팝업의 "단어장에서 빼기"와 같이 markKnown(다시 자동으로 넣지 않음). 창은 그대로, 다시 "추가"하면 되살린다. */
    fun remove() {
        val s = _ui.value ?: return
        if (!s.canRemove) return
        val lemma = inVocab?.info?.lemma ?: s.info?.lemma ?: return
        scope.launch {
            writes.withLock {
                val old = withContext(io + NonCancellable) { vocab.markKnown(lemma) }
                if (current(s.key) == null) return@withLock
                removed = old ?: removed
                inVocab = null
                update(s.key) { it.copy(save = SaveStatus.NotSaved, addRequested = false) }
            }
        }
    }

    /** 창을 닫는다: 하던 사전·AI 작업을 멈춘다(누른 단어장 쓰기는 끝까지 한다). */
    fun close() {
        stop()
        _ui.value = null
    }

    private fun stop() {
        workJob?.cancel()
        workJob = null
        work = null
        aiJob = null
        inVocab = null
        removed = null
    }

    // ── 내부 ──────────────────────────────────────────────────

    private suspend fun start(key: Long) {
        val s = current(key) ?: return
        val word = withContext(io) {
            if (!Dictionary.isReady) withTimeoutOrNull(DICT_WAIT_MS) { Dictionary.ready.first { it } }
            OfflineWord.of(s.text)
        }
        update(key) { it.copy(word = word, info = word.toInfo(), save = if (word.stopword) SaveStatus.Skipped else null) }
        if (!word.stopword) {
            val card = withContext(io) { findCard(word.lemma, s.text, s.text.lowercase()) }
            inVocab = card
            update(key) { it.copy(save = if (card != null) SaveStatus.Existing else SaveStatus.NotSaved) }
        }
        when {
            word.inDictionary -> runAi(key) { details(key) }
            s.source == QuickSource.SENT -> runAi(key) { meaning(key) }
            else -> update(key) { it.copy(ai = QuickAi.ASK) }
        }
    }

    /** 사전에 없는 말: AI 뜻(quickLookup) → 기능어·단어장 다시 확인 → 눌러 둔 추가 → 예문(details). */
    private suspend fun meaning(key: Long) {
        val s = current(key) ?: return
        update(key) { it.copy(ai = QuickAi.MEANING, error = null) }
        val raw = withContext(io) { analyzer().quickLookup(s.text, s.text) }
        val info = raw.copy(surface = s.text, isPhrase = s.isPhrase || raw.isPhrase)
        update(key) { it.copy(info = info) }
        // AI 기본형으로 다시 본다(읽기 화면 saveCard와 같은 기준).
        if (!info.isPhrase && Stopwords.contains(info.lemma)) {
            update(key) { it.copy(save = SaveStatus.Skipped, addRequested = false) }
        } else if (inVocab == null && current(key)?.save == SaveStatus.NotSaved) {
            val card = withContext(io) { findCard(info.lemma) }
            if (card != null) {
                inVocab = card
                update(key) { it.copy(save = SaveStatus.Existing, addRequested = false) }
            }
        }
        if (current(key)?.addRequested == true) save(key)
        if (info.hasExtras) update(key) { it.copy(ai = QuickAi.DONE) } else details(key)
    }

    /**
     * 발음·유의어·반의어·예문을 채운다. 단어장 카드에 아직 유의어·예문이 없으면(방금 넣은 카드 등) 카드에도 채운다(읽기 화면과 같다).
     * 다른 글에서 넣어 이미 채워진 카드는 그 글의 뜻에 맞춘 것이라 건드리지 않는다. 발음기호는 사전 뜻에도 있어 기준으로 삼지 않는다.
     */
    private suspend fun details(key: Long) {
        val s = current(key) ?: return
        val base = s.info ?: return
        update(key) { it.copy(ai = QuickAi.DETAILS, error = null) }
        val full = withContext(io) { analyzer().details(base, s.text) }.copy(surface = s.text)
        writes.withLock {
            val card = inVocab
            if (card != null && !card.info.hasExtras) withContext(io + NonCancellable) { vocab.updateDetails(card.info.lemma, full) }
            update(key) { it.copy(info = full, ai = QuickAi.DONE) }
        }
    }

    /** 지금 뜻으로 카드를 넣는다("빼기"로 지운 카드가 있으면 그것을 되살린다). */
    private suspend fun save(key: Long) = writes.withLock {
        val s = current(key) ?: return@withLock
        val info = s.info
        if (info == null || s.save != SaveStatus.NotSaved) {
            update(key) { it.copy(addRequested = false) }
            return@withLock
        }
        val card = removed?.copy(id = 0) ?: cardFor(s.text, info)
        val (stored, created) = withContext(io + NonCancellable) {
            val (id, created) = vocab.addFromTap(card)
            vocab.get(id) to created
        }
        if (current(key) == null) return@withLock
        inVocab = stored
        removed = null
        update(key) { it.copy(save = if (created) SaveStatus.Created else SaveStatus.Existing, addRequested = false) }
    }

    /** AI 단계 하나를 돌린다. 실패하면 NEEDS_LOGIN·FAILED로(뜻이 없으면 눌러 둔 추가는 없던 일로). */
    private fun runAi(key: Long, block: suspend () -> Unit) {
        val w = work ?: return
        aiJob?.cancel()
        aiJob = w.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val login = (e as? AnalyzerException)?.needsLogin == true
                update(key) {
                    it.copy(
                        ai = if (login) QuickAi.NEEDS_LOGIN else QuickAi.FAILED,
                        error = when {
                            login -> LOGIN_MESSAGE
                            e is AnalyzerException && !e.message.isNullOrBlank() -> e.message
                            it.info == null -> "뜻을 가져오지 못했어요."
                            else -> "예문을 가져오지 못했어요."
                        },
                        addRequested = it.addRequested && it.info != null,
                    )
                }
            }
        }
    }

    /** 단어장에서 이 단어의 카드(앞 후보부터). */
    private fun findCard(vararg lemmas: String): Card? =
        lemmas.asSequence().filter { it.isNotBlank() }.distinct().firstNotNullOfOrNull { vocab.byLemma(it) }

    private fun current(key: Long): QuickMeaningUi? = _ui.value?.takeIf { it.key == key }

    /** 유의어·반의어·예문이 있나(발음기호만 있는 사전 뜻과 구별한다). */
    private val WordInfo.hasExtras: Boolean get() = synonyms.isNotEmpty() || antonyms.isNotEmpty() || !exampleEn.isNullOrBlank()

    private fun update(key: Long, f: (QuickMeaningUi) -> QuickMeaningUi) {
        _ui.update { u -> if (u != null && u.key == key) f(u) else u }
    }

    companion object {
        /** 사전이 아직 안 읽혔을 때 기다리는 최대 시간. */
        const val DICT_WAIT_MS = 10_000L
        const val LOGIN_MESSAGE = "ChatGPT 로그인이 필요해요."

        /**
         * 뜻 창에서 넣는 카드. 읽기 화면 팝업(ReaderSession.saveCard)과 같은 기준: 보낸 글이 곧 문단·문장이고 전체가 선택이라
         * [ReaderText.cardSpan]으로 문장 = 보낸 글, 정답 = 그 전체(보낸 형태 그대로), 단어 정보는 지금 뜻(사전 첫 뜻 또는 AI 뜻, 온 예문까지).
         * 기사·글 문서를 만들지 않으므로 출처 칸(articleId·제목·주소·책 위치)은 비운다. 직접 넣은 카드(auto = false).
         */
        fun cardFor(text: String, info: WordInfo): Card {
            val (sentence, start, end) = ReaderText.cardSpan(text, 0, text.length, 0, text.length)
            return Card(
                info = info.copy(surface = sentence.substring(start, end)),
                sentence = sentence, answerStart = start, answerEnd = end,
                articleId = null, articleTitle = null, articleUrl = null, source = null,
            )
        }
    }
}
