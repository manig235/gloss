package io.github.manig235.gloss.ai

import android.app.Application
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.codex.CodexAuth
import io.github.manig235.gloss.codex.CodexRuntime
import io.github.manig235.gloss.codex.init

/** ai/·codex/ 초기화(AppInit에서 한 줄로 부른다). Codex 바이너리가 있으면 실제 분석기, 없으면 FakeAnalyzer 그대로. */
object AiInit {
    fun run(app: Application) {
        CodexRuntime.init(app)
        if (CodexRuntime.isAvailable()) Graph.analyzer = CodexAnalyzer(loggedIn = { CodexAuth.isLoggedIn(app) })
        CodexAuth.refresh(app)
    }
}
