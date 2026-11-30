package io.github.manig235.gloss.codex.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.wanted.android.wanted.design.actions.button.WantedButton
import com.wanted.android.wanted.design.actions.chip.WantedChip
import com.wanted.android.wanted.design.loading.loading.WantedCircularProgressIndicator
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import com.wanted.android.wanted.design.util.ButtonSize
import com.wanted.android.wanted.design.util.ButtonType
import com.wanted.android.wanted.design.util.ButtonVariant
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.AnalyzerException
import io.github.manig235.gloss.ai.CodexAnalyzer
import io.github.manig235.gloss.codex.CodexAuth
import io.github.manig235.gloss.codex.CodexLog
import io.github.manig235.gloss.codex.CodexRuntime
import io.github.manig235.gloss.codex.isAvailable
import io.github.manig235.gloss.codex.init
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * debug 전용 Codex 점검 화면: 런타임 시작·계정 확인, ChatGPT 로그인, 모델 목록, 샘플 분석/조회/해설.
 * `--es run <동작>`으로 adb에서 바로 실행할 수 있다(동작: check, proxy, models, analyze, lookup, explain, browser, device, cancel, logout, stop).
 */
class CodexDebugActivity : ComponentActivity() {

    private var result by mutableStateOf("")
    private var busy by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        CodexAuth.refresh(this)
        pending = intent.getStringExtra("run")
        setContent {
            DesignSystemTheme {
                val scope = rememberCoroutineScope()
                val auto = pending
                LaunchedEffect(auto) { if (auto != null) { pending = null; perform(scope, auto) } }
                Screen(scope)
            }
        }
    }

    /** adb로 이미 떠 있는 화면에 다시 보낸 `--es run …`도 실행한다. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("run")?.let { pending = it }
    }

    private var pending by mutableStateOf<String?>(null)

    private val analyzer by lazy { Graph.analyzer as? CodexAnalyzer ?: CodexRuntime.init(applicationContext).let { CodexAnalyzer() } }

    private fun perform(scope: CoroutineScope, action: String) {
        when (action) {
            "browser" -> { CodexAuth.startLogin(this); return }
            "device" -> { CodexAuth.startDeviceCodeLogin(this); return }
            "cancel" -> { CodexAuth.cancelLogin(this); return }
            "logout" -> { CodexAuth.logout(this); return }
            "stop" -> { CodexRuntime.stop(); result = "정지 요청"; return }
        }
        if (busy != null) return
        busy = action
        scope.launch {
            val started = System.currentTimeMillis()
            result = try {
                when (action) {
                    "check" -> {
                        val a = CodexRuntime.readAccount()
                        "initialize 성공\naccount/read: " + if (a.loggedIn) "로그인됨 (${a.type}, ${a.email ?: "?"}, ${a.plan ?: "?"})" else "로그아웃 상태"
                    }
                    "proxy" -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        "CONNECT chatgpt.com:443 → " + io.github.manig235.gloss.codex.CodexProcess.proxyProbe() +
                            "\nCONNECT auth.openai.com:443 → " + io.github.manig235.gloss.codex.CodexProcess.proxyProbe("auth.openai.com")
                    }
                    "models" -> CodexRuntime.listModels().joinToString("\n") { "${it.model}  [${it.efforts.joinToString("/")}]  ${it.description.take(40)}" }
                        .ifEmpty { "(모델 없음)" }
                    "analyze" -> {
                        val r = analyzer.analyzeParagraph(SAMPLE, io.github.manig235.gloss.ai.WordFrequency.topN(Graph.settings.skipTopN))
                        buildString {
                            r.sentences.forEachIndexed { i, s -> appendLine("[$i] ${SAMPLE.substring(s.start, s.end)}\n    → ${s.translationKo}") }
                            appendLine()
                            r.words.forEach { w -> appendLine("• ${SAMPLE.substring(w.start, w.end)} (${w.info.lemma}, ${w.info.pos ?: "-"}, ${w.info.ipa ?: "-"}) ${w.info.meaningKo}  syn=${w.info.synonyms.joinToString()}") }
                        }
                    }
                    "lookup" -> analyzer.lookup("collateral damage", SAMPLE_SENTENCE).let {
                        "${it.surface} → ${it.lemma} (${it.pos}, ${it.ipa})\n${it.meaningKo}\nsyn: ${it.synonyms}\nant: ${it.antonyms}\n${it.exampleEn}\n${it.exampleKo}"
                    }
                    "explain" -> analyzer.explainSentence(SAMPLE_SENTENCE, SAMPLE)
                    else -> "알 수 없는 동작: $action"
                } + "\n\n(${System.currentTimeMillis() - started} ms)"
            } catch (e: AnalyzerException) {
                "AnalyzerException(needsLogin=${e.needsLogin}): ${e.message}"
            } catch (e: Exception) {
                "${e.javaClass.simpleName}: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    @Composable
    private fun Screen(scope: CoroutineScope) {
        val c = DesignSystemTheme.colors
        val t = DesignSystemTheme.typography
        val auth by CodexAuth.state.collectAsState()
        val status by CodexRuntime.status.collectAsState()
        val log by CodexLog.lines.collectAsState()
        Column(
            Modifier.fillMaxSize().background(c.backgroundNeutralPrimary).systemBarsPadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Codex 점검", style = t.headline1Bold, color = c.foregroundNeutralPrimary)
            Text("debug 빌드 전용 화면이에요.", style = t.caption1Regular, color = c.foregroundNeutralSecondary)

            Card {
                Label("상태")
                Line("Codex", if (CodexRuntime.isAvailable(this@CodexDebugActivity)) "있음" else "없음 (FakeAnalyzer)")
                Line("런타임", status.phase.name + (status.detail?.let { " · $it" } ?: ""))
                Line("ChatGPT", when (val s = auth) {
                    CodexAuth.State.LoggedOut -> "로그아웃"
                    is CodexAuth.State.InProgress -> "로그인 진행 중"
                    is CodexAuth.State.LoggedIn -> "로그인됨 · ${s.email ?: "?"} · ${s.plan ?: "?"}"
                    is CodexAuth.State.Error -> "오류 · ${s.message}"
                })
                Line("모델 설정", Graph.settings.model ?: "자동")
            }

            Card {
                Label("ChatGPT 로그인")
                val s = auth
                if (s is CodexAuth.State.InProgress) {
                    if (s.userCode != null) {
                        Text("브라우저에 아래 코드를 입력해 주세요(복사해 두었어요)", style = t.body2Regular, color = c.foregroundNeutralSecondary)
                        Text(s.userCode, style = t.title1Bold, color = c.foregroundNeutralPrimary)
                        s.url?.let { Text(it, style = t.caption1Regular, color = c.foregroundNeutralSecondary) }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WantedCircularProgressIndicator()
                            Spacer(Modifier.width(12.dp))
                            Text("브라우저에서 로그인을 마쳐 주세요", style = t.body1Medium, color = c.foregroundNeutralPrimary)
                        }
                    }
                    Button("취소", primary = false) { perform(scope, "cancel") }
                } else if (s is CodexAuth.State.LoggedIn) {
                    Button("로그아웃", primary = false) { perform(scope, "logout") }
                } else {
                    Button("브라우저로 로그인") { perform(scope, "browser") }
                    Button("기기 코드로 로그인", primary = false) { perform(scope, "device") }
                }
            }

            Card {
                Label("시험")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WantedChip(text = "시작·계정", onClick = { perform(scope, "check") })
                    WantedChip(text = "모델 목록", onClick = { perform(scope, "models") })
                    WantedChip(text = "프록시", onClick = { perform(scope, "proxy") })
                    WantedChip(text = "정지", onClick = { perform(scope, "stop") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WantedChip(text = "문단 분석", onClick = { perform(scope, "analyze") })
                    WantedChip(text = "단어 조회", onClick = { perform(scope, "lookup") })
                    WantedChip(text = "문장 해설", onClick = { perform(scope, "explain") })
                }
                busy?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WantedCircularProgressIndicator()
                        Spacer(Modifier.width(10.dp))
                        Text("$it 실행 중…", style = t.body2Medium, color = c.foregroundNeutralPrimary)
                    }
                }
                if (result.isNotEmpty()) {
                    SelectionContainer {
                        Text(result, style = t.caption1Regular, color = c.foregroundNeutralPrimary)
                    }
                }
            }

            Card {
                Label("로그 (최근, 가림 처리)")
                SelectionContainer {
                    Text(log.takeLast(40).joinToString("\n"), style = t.caption1Regular.copy(fontFamily = FontFamily.Monospace), color = c.foregroundNeutralSecondary)
                }
            }
        }
    }

    @Composable
    private fun Card(content: @Composable ColumnScope.() -> Unit) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DesignSystemTheme.colors.surfaceNeutralSecondary).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }

    @Composable
    private fun Label(text: String) =
        Text(text, style = DesignSystemTheme.typography.body1Bold, color = DesignSystemTheme.colors.foregroundNeutralPrimary)

    @Composable
    private fun Line(k: String, v: String) {
        Row {
            Text(k, style = DesignSystemTheme.typography.body2Medium, color = DesignSystemTheme.colors.foregroundNeutralSecondary, modifier = Modifier.width(84.dp))
            Text(v, style = DesignSystemTheme.typography.body2Regular, color = DesignSystemTheme.colors.foregroundNeutralPrimary)
        }
    }

    @Composable
    private fun Button(text: String, primary: Boolean = true, onClick: () -> Unit) {
        WantedButton(
            text = text,
            modifier = Modifier.fillMaxWidth(),
            type = if (primary) ButtonType.PRIMARY else ButtonType.ASSISTIVE,
            size = ButtonSize.MEDIUM,
            variant = if (primary) ButtonVariant.SOLID else ButtonVariant.OUTLINED,
            onClick = onClick,
        )
    }

    private companion object {
        const val SAMPLE_SENTENCE = "Officials said the strikes caused collateral damage, but they did not rule out further action."
        const val SAMPLE = "Mr. Smith, a U.S. envoy, arrived on Tuesday. $SAMPLE_SENTENCE Analysts warned the escalation could jeopardize fragile talks."
    }
}
