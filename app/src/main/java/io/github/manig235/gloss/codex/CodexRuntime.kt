package io.github.manig235.gloss.codex

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 오래 사는 `codex app-server` 프로세스 하나(stdio JSON-RPC)를 관리한다.
 *
 * - 첫 요청 때 띄우고([use]), 진행 중인 요청이 없고 [keepAlive]가 false인 상태가 [IDLE_STOP_MS] 이어지면 내린다.
 *   (AnalysisQueue가 keepAlive = "열린 기사가 있음"을 넘긴다. 읽기 화면이 열려 있는 동안만 Codex가 돈다.)
 * - 프로세스가 도는 동안 [CodexService](포그라운드 서비스)를 붙잡는다. 백그라운드에서는 앱의 DNS가 막힌다.
 * - ChatGPT 로그인은 앱이 Keystore에 두고, access token만 `account/login/start`(chatgptAuthTokens)로 stdio에 넘긴다.
 *   토큰 갱신 요청(`account/chatgptAuthTokens/refresh`)도 앱이 처리한다. auth.json은 만들지 않는다.
 * - 요청마다 독립된 ephemeral 스레드를 만들어 맥락이 쌓이지 않게 한다([runTurn]).
 */
object CodexRuntime {

    enum class Phase { STOPPED, STARTING, READY, FAILED }
    data class Status(val phase: Phase, val detail: String? = null)

    /** 턴 실패의 종류. 화면 문구·재시도 판단에 쓴다. */
    enum class FailureKind { AUTH, USAGE_LIMIT, MODEL_UNAVAILABLE, TIMEOUT, OTHER }

    class TurnFailure(message: String, val kind: FailureKind, val model: String? = null) : IOException(message)

    /** 한 번의 요청(새 ephemeral 스레드 + 턴 하나). */
    data class TurnSpec(
        val prompt: String,
        val developerInstructions: String,
        val model: String? = null,
        val effort: String? = null,
        /** 마지막 답을 이 JSON Schema(strict)로 제한한다. null이면 자유 텍스트. */
        val outputSchema: JSONObject? = null,
        val timeoutMs: Long = 120_000,
    )

    const val IDLE_STOP_MS = 60_000L

    private val _status = MutableStateFlow(Status(Phase.STOPPED))
    val status: StateFlow<Status> = _status

    /** 프로세스를 살려 둘 이유(열린 기사 등). AnalysisQueue가 설정한다. */
    @Volatile var keepAlive: () -> Boolean = { false }

    private lateinit var app: Context
    internal lateinit var auth: ChatGptAuthManager
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startMutex = Mutex()
    @Volatile private var client: AppServerClient? = null
    @Volatile private var proc: Process? = null
    private var serviceHeld = false
    private val active = AtomicInteger(0)
    private var idleJob: Job? = null
    private val collectors = ConcurrentHashMap<String, Collector>()

    @Volatile private var cachedModels: List<ModelInfo> = emptyList()
    /** 이번 앱 실행에서 계정이 거절한 모델(자동 선택에서 뒤로 보낸다). */
    val rejectedModels: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        CodexLog.init(app.filesDir)
        auth = ChatGptAuthManager(app)
        // 남은 평문 auth.json이 있으면 암호화 저장소로 옮기고 지운다(실패해도 앱 시작은 막지 않는다; 실행 직전에 다시 한다).
        Thread({ runCatching { ChatGptAuthStorage.prepare(app) }.onFailure { CodexLog.line("[auth] 로그인 정보 보호 실패: ${it.javaClass.simpleName}") } },
            "gloss-auth-migration").apply { isDaemon = true }.start()
    }

    val isInitialized: Boolean get() = ::app.isInitialized

    /** 이 APK에 Codex 바이너리가 들어 있는가. */
    fun isAvailable(context: Context): Boolean = CodexProcess.binary(context.applicationContext).exists()

    val isRunning: Boolean get() = client?.closed == false

    /** 마지막으로 받은 모델 목록(없으면 빈 목록). */
    val models: List<ModelInfo> get() = cachedModels

    // ---- 수명 ------------------------------------------------------------------

    /**
     * 프로세스를 (필요하면 띄워서) 쓰고, 끝나면 유휴 정지를 예약한다. 블록 안의 요청은 블로킹이므로 IO 디스패처에서 돈다.
     */
    suspend fun <T> use(block: suspend (AppServerClient) -> T): T {
        active.incrementAndGet()
        synchronized(this) { idleJob?.cancel(); idleJob = null }
        try {
            val c = ensureStarted()
            return withContext(Dispatchers.IO) { block(c) }
        } finally {
            if (active.decrementAndGet() == 0) scheduleIdleStop()
        }
    }

    /** 유휴 정지 타이머를 (다시) 건다. AnalysisQueue가 마지막 기사를 닫을 때도 부른다. */
    fun scheduleIdleStop(delayMs: Long = IDLE_STOP_MS) {
        synchronized(this) {
            idleJob?.cancel()
            if (client == null) return
            idleJob = scope.launch {
                delay(delayMs)
                if (active.get() == 0 && !keepAlive()) {
                    CodexLog.line("[runtime] 유휴 ${delayMs / 1000}초: 정지")
                    stop()
                } else {
                    scheduleIdleStop(delayMs) // 아직 쓰는 중이면 다시 확인한다.
                }
            }
        }
    }

    private suspend fun ensureStarted(): AppServerClient = startMutex.withLock {
        client?.takeIf { !it.closed }?.let { return it }
        withContext(Dispatchers.IO) {
            try {
                startBlocking()
            } catch (e: Exception) {
                CodexLog.line("[runtime] 시작 실패: ${e.javaClass.simpleName}: ${e.message}")
                teardown()
                _status.value = Status(Phase.FAILED, e.message ?: "시작하지 못했어요")
                throw (e as? IOException ?: IOException(e.message ?: "Codex를 시작하지 못했어요", e))
            }
        }
    }

    private fun startBlocking(): AppServerClient {
        _status.value = Status(Phase.STARTING)
        synchronized(this) {
            if (!serviceHeld) { CodexService.acquire(app); serviceHeld = true }
        }
        val pb = CodexProcess.prepare(app, CodexProcess.appServerArgs())
        val p = pb.start()
        proc = p
        CodexProcess.pump(p.errorStream, "err")
        val holder = arrayOfNulls<AppServerClient>(1)
        val c = AppServerClient(p, ::onNotification, { method, _ -> CodexLog.line("[runtime] 서버 요청 거절: $method") },
            refreshChatGptTokens = { params, reply ->
                scope.launch {
                    try {
                        if (client !== holder[0]) { reply(null); return@launch }
                        val previous = params.optString("previousAccountId").takeIf { it.isNotBlank() && it != "null" }
                        reply(auth.credentials(forceRefresh = true, previousAccountId = previous)?.externalParams())
                    } catch (_: Exception) {
                        reply(null)
                    }
                }
            },
        ) { onClosed(holder[0]) }
        holder[0] = c
        c.start()
        c.request("initialize", JSONObject()
            .put("clientInfo", JSONObject().put("name", "gloss-android").put("title", "Gloss").put("version", "0.1.0"))
            .put("capabilities", JSONObject().put("experimentalApi", true)), 60)
        c.notify("initialized")
        CodexLog.line("[runtime] initialize 완료")
        // 저장된 ChatGPT 로그인이 있으면 access token만 넘긴다(만료가 가까우면 먼저 갱신).
        try {
            auth.credentials()?.let { installCredentials(c, it) }
        } catch (e: IOException) {
            CodexLog.line("[runtime] 저장된 로그인 적용 실패: ${e.message}")
        }
        client = c
        _status.value = Status(Phase.READY)
        return c
    }

    internal fun installCredentials(c: AppServerClient, credentials: ChatGptCredentials) {
        c.request("account/login/start", credentials.externalParams().put("type", "chatgptAuthTokens"), 30)
        CodexLog.line("[runtime] ChatGPT 로그인 적용")
    }

    /** 로그인이 바뀌었을 때: 실행 중이면 새 토큰을 넘긴다. */
    internal fun onCredentialsChanged(credentials: ChatGptCredentials) {
        val c = client ?: return
        scope.launch { runCatching { installCredentials(c, credentials) }.onFailure { stop() } }
    }

    /** 로그아웃: 실행 중인 프로세스가 이전 토큰을 들고 있지 않게 내린다. */
    internal fun onLoggedOut() {
        val c = client ?: return
        scope.launch {
            runCatching { c.request("account/logout", JSONObject(), 10) }
            stop()
        }
    }

    /** 즉시 정지. 진행 중인 요청은 실패한다. */
    fun stop() {
        scope.launch { startMutex.withLock { teardown() } }
    }

    private fun teardown() {
        val old = client
        client = null
        old?.close()
        proc?.let { p ->
            p.destroy()
            scope.launch {
                withContext(NonCancellable) {
                    if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly()
                }
            }
        }
        proc = null
        collectors.values.forEach { it.done.complete(Outcome("interrupted", null, "Codex가 종료됐어요", null)) }
        collectors.clear()
        synchronized(this) {
            idleJob?.cancel(); idleJob = null
            if (serviceHeld) { CodexService.release(app); serviceHeld = false }
        }
        if (_status.value.phase != Phase.FAILED) _status.value = Status(Phase.STOPPED)
    }

    private fun onClosed(closed: AppServerClient?) {
        if (closed == null || client !== closed) return
        CodexLog.line("[runtime] app-server가 종료됐습니다")
        scope.launch {
            startMutex.withLock {
                if (client === closed) {
                    teardown()
                    _status.value = Status(Phase.FAILED, "Codex 프로세스가 종료됐어요")
                }
            }
        }
    }

    // ---- 조회 ------------------------------------------------------------------

    data class Account(val loggedIn: Boolean, val email: String?, val plan: String?, val type: String?)

    /** app-server의 `account/read`. */
    suspend fun readAccount(): Account = use { c ->
        val r = c.request("account/read", JSONObject().put("refreshToken", false), 30)
        val a = r.optJSONObject("account")
        val type = a?.optString("type")?.takeIf { it.isNotEmpty() && it != "null" }
        Account(
            loggedIn = type != null,
            email = a?.optString("email")?.takeIf { it.isNotEmpty() && it != "null" },
            plan = a?.optString("planType")?.takeIf { it.isNotEmpty() && it != "null" },
            type = type,
        )
    }

    /** `model/list`(모든 쪽). 실패하면 [IOException]. 성공하면 캐시한다. */
    suspend fun listModels(): List<ModelInfo> = use { c ->
        val all = ArrayList<ModelInfo>()
        var cursor: String? = null
        for (page in 0 until 5) {
            val params = JSONObject().put("limit", 100)
            if (cursor != null) params.put("cursor", cursor)
            val r = c.request("model/list", params, 30)
            all += ModelCatalog.parse(r)
            cursor = r.optString("nextCursor").takeIf { it.isNotEmpty() && it != "null" }
            if (cursor == null) break
        }
        CodexLog.line("[runtime] 모델 ${all.size}개")
        cachedModels = all
        all
    }

    /** 캐시가 비었으면 불러온다. 실패하면 빈 목록. */
    suspend fun modelsOrLoad(): List<ModelInfo> = cachedModels.ifEmpty {
        try {
            listModels()
        } catch (e: IOException) {
            CodexLog.line("[runtime] 모델 목록 실패: ${e.message}")
            emptyList()
        }
    }

    // ---- 턴 --------------------------------------------------------------------

    private data class Outcome(val status: String, val text: String?, val error: String?, val errorInfo: String?)

    private class Collector {
        val done = CompletableDeferred<Outcome>()
        @Volatile var finalText: String? = null
        @Volatile var anyText: String? = null
        val deltas = StringBuilder()
        @Volatile var error: String? = null
        @Volatile var errorInfo: String? = null
    }

    /**
     * 새 ephemeral 스레드에서 턴 하나를 돌리고 마지막 답(문자열)을 돌려준다.
     * 실패하면 [TurnFailure](종류 포함) 또는 [IOException]. 코루틴이 취소되면 턴을 중단시킨다.
     */
    suspend fun runTurn(spec: TurnSpec): String = use { c ->
        val workspace = File(app.filesDir, "workspace").apply { mkdirs() }
        val start = JSONObject()
            .put("cwd", workspace.path)
            .put("approvalPolicy", "never")
            .put("sandbox", "read-only")
            .put("ephemeral", true)
            .put("developerInstructions", spec.developerInstructions)
        spec.model?.let { start.put("model", it) }
        val threadId = try {
            c.request("thread/start", start, 30).optJSONObject("thread")?.optString("id")?.takeIf { it.isNotEmpty() }
        } catch (e: IOException) {
            throw classify(e.message, null, spec.model)
        } ?: throw IOException("스레드를 만들지 못했어요")
        val col = Collector()
        collectors[threadId] = col
        var turnId: String? = null
        try {
            val input = JSONArray().put(JSONObject().put("type", "text").put("text", spec.prompt).put("text_elements", JSONArray()))
            val tp = JSONObject().put("threadId", threadId).put("input", input).put("summary", "none")
            spec.model?.let { tp.put("model", it) }
            spec.effort?.let { tp.put("effort", it) }
            spec.outputSchema?.let { tp.put("outputSchema", it) }
            turnId = try {
                c.request("turn/start", tp, 30).optJSONObject("turn")?.optString("id")
            } catch (e: IOException) {
                throw classify(e.message, null, spec.model)
            }
            val outcome = withTimeoutOrNull(spec.timeoutMs) { col.done.await() }
                ?: run {
                    interrupt(c, threadId, turnId)
                    throw TurnFailure("AI 응답 시간이 지났어요", FailureKind.TIMEOUT)
                }
            when (outcome.status) {
                "completed" -> outcome.text?.takeIf { it.isNotBlank() }
                    ?: throw TurnFailure("AI가 빈 답을 보냈어요", FailureKind.OTHER)
                else -> throw classify(outcome.error ?: "AI 요청이 실패했어요(${outcome.status})", outcome.errorInfo, spec.model)
            }
        } catch (e: CancellationException) {
            interrupt(c, threadId, turnId)
            throw e
        } finally {
            collectors.remove(threadId)
            // 끝난 스레드는 구독을 끊어 서버가 메모리에서 내리게 한다(ephemeral이라 디스크에는 남지 않는다).
            scope.launch { runCatching { c.request("thread/unsubscribe", JSONObject().put("threadId", threadId), 10) } }
        }
    }

    private fun interrupt(c: AppServerClient, threadId: String, turnId: String?) {
        if (turnId.isNullOrEmpty()) return
        scope.launch { runCatching { c.request("turn/interrupt", JSONObject().put("threadId", threadId).put("turnId", turnId), 10) } }
    }

    private val UNSUPPORTED_MODEL = Regex("""['"]([a-zA-Z0-9._:-]+)['"] model is not supported""", RegexOption.IGNORE_CASE)

    /** 오류 문구·codexErrorInfo로 실패 종류를 가른다. */
    internal fun classify(message: String?, errorInfo: String?, model: String?): TurnFailure {
        val msg = message ?: "AI 요청이 실패했어요"
        val lower = msg.lowercase()
        UNSUPPORTED_MODEL.find(msg)?.let { return TurnFailure(msg, FailureKind.MODEL_UNAVAILABLE, it.groupValues[1]) }
        return when {
            errorInfo == "modelNotFound" -> TurnFailure(msg, FailureKind.MODEL_UNAVAILABLE, model)
            errorInfo == "unauthorized" || "401" in lower || "unauthorized" in lower || "not logged in" in lower ||
                "sign in again" in lower || "log in again" in lower || "login" in lower && "required" in lower -> TurnFailure(msg, FailureKind.AUTH)
            errorInfo == "usageLimitExceeded" || errorInfo == "rateLimitExceeded" || "usage limit" in lower || "rate limit" in lower ->
                TurnFailure(msg, FailureKind.USAGE_LIMIT)
            else -> TurnFailure(msg, FailureKind.OTHER)
        }
    }

    private fun onNotification(method: String, p: JSONObject) {
        val threadId = p.optString("threadId")
        when (method) {
            "item/agentMessage/delta" -> collectors[threadId]?.let { synchronized(it.deltas) { it.deltas.append(p.optString("delta")) } }
            "item/completed" -> {
                val col = collectors[threadId] ?: return
                val item = p.optJSONObject("item") ?: return
                if (item.optString("type") == "agentMessage") {
                    val text = item.optString("text")
                    col.anyText = text
                    val phase = item.optString("phase")
                    if (phase.isEmpty() || phase == "null" || phase == "final_answer") col.finalText = text
                }
            }
            "error" -> {
                if (p.optBoolean("willRetry", false)) return
                val col = collectors[threadId] ?: return
                val err = p.optJSONObject("error")
                col.error = err?.optString("message")?.takeIf { it.isNotEmpty() }
                col.errorInfo = err?.opt("codexErrorInfo")?.let { if (it is JSONObject) it.keys().asSequence().firstOrNull() else it.toString() }
            }
            "turn/completed" -> {
                val col = collectors[threadId] ?: return
                val turn = p.optJSONObject("turn")
                val status = turn?.optString("status") ?: "completed"
                val err = turn?.optJSONObject("error")
                val text = col.finalText ?: col.anyText ?: synchronized(col.deltas) { col.deltas.toString() }.takeIf { it.isNotBlank() }
                val errorInfo = err?.opt("codexErrorInfo")?.let { if (it is JSONObject) it.keys().asSequence().firstOrNull() else it.toString() }
                col.done.complete(Outcome(status, text, err?.optString("message")?.takeIf { it.isNotEmpty() } ?: col.error, errorInfo ?: col.errorInfo))
            }
            "account/updated", "account/login/completed" -> CodexAuth.onServerAccountChanged()
        }
    }
}
