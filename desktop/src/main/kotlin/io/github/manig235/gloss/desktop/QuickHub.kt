package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.data.VocabStore
import io.github.manig235.gloss.reader.QuickMeaningSession
import io.github.manig235.gloss.reader.QuickSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 뜻 창: 다른 곳(브라우저 확장 "선택한 글 Gloss로 분석" = gloss://text)에서 보낸 단어·짧은 구(4단어까지, reader/QuickText).
 * 안드로이드와 같은 [QuickMeaningSession] 하나를 읽기 화면과 같은 단일 스레드 [main]에서 돌린다(창은 하나 — 새 글이 오면 그 글로 바꾼다).
 * 기사·글 문서는 만들지 않고, 단어장에는 사용자가 눌러야 넣는다.
 *
 * - 요청: `quick.open {text}` → `{opened, key}`(셸만 보낸다. 짧은 글이 아니면 opened=false → 셸이 지금처럼 확인 창을 띄운다).
 *   화면은 `quick.askAi|retry|add|remove|close {key}` — key가 지금 창과 다르면(그 사이 새 글이 왔으면) 무시한다. 셸은 key 없이 닫는다.
 * - 알림: 상태가 바뀔 때마다 "quick.state" `{ui: QuickMeaningUi.toJson() | null}`. 셸이 마지막 값을 셸 상태(quick)로 들고 화면에 넘긴다
 *   (링크로 앱이 켜질 때처럼 화면이 늦게 떠도 보이게).
 */
class QuickHub(private val main: CoroutineDispatcher, private val emit: (String, JSONObject) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + main)
    private lateinit var session: QuickMeaningSession

    /** Graph가 설치된 뒤에 부른다(Controller.start). [analyzer]는 AI를 부를 때마다 읽는다. */
    fun start(vocab: VocabStore, analyzer: () -> Analyzer) {
        session = QuickMeaningSession(scope, vocab, analyzer)
        scope.launch {
            session.ui.collect { ui -> emit("quick.state", JSONObject().put("ui", ui?.toJson() ?: JSONObject.NULL)) }
        }
    }

    /** 요청 처리. 세션 함수는 세션 스레드([main])에서만 부른다. */
    suspend fun command(action: String, c: JSONObject): Any? = withContext(main) {
        val s = session
        if (action == "quick.open") {
            val opened = s.open(c.getString("text"), QuickSource.SENT)
            return@withContext JSONObject().put("opened", opened).put("key", s.ui.value?.key?.takeIf { opened } ?: JSONObject.NULL)
        }
        val key = (c.opt("key") as? Number)?.toLong()
        if (key != null && s.ui.value?.key != key) return@withContext null
        when (action) {
            "quick.askAi" -> s.askAi()
            "quick.retry" -> s.retry()
            "quick.add" -> s.add()
            "quick.remove" -> s.remove()
            "quick.close" -> s.close()
            else -> throw IllegalArgumentException("지원하지 않는 요청이에요")
        }
        null
    }

    /** 로그인을 마치면 "로그인 필요"로 멈춘 창을 다시 시도한다. 세션 스레드([main])에서 부른다. */
    fun onLoggedIn() {
        if (::session.isInitialized && session.ui.value?.needsLogin == true) session.retry()
    }

    /** 앱 종료: 하던 사전·AI 작업을 멈춘다(누른 단어장 쓰기는 세션이 끝까지 한다). */
    fun close() = scope.cancel()
}
