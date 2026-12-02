package io.github.manig235.gloss.reader

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.ai.AnalyzerException
import io.github.manig235.gloss.ai.ParagraphAnalysis
import io.github.manig235.gloss.data.WordInfo
import kotlinx.coroutines.delay

/**
 * debug 빌드 전용: 뜻 창([QuickLookActivity])의 AI 상태를 에뮬레이터에서 보려고 분석기를 바꾼다(앱 프로세스가 살아 있는 동안).
 * adb shell am start -n <패키지>/io.github.manig235.gloss.reader.QuickDebugActivity -e ai ok|login|fail|app
 *   ok = 뜻·유의어·예문을 채우는 가짜(조금 늦게), login = 로그인 필요, fail = 실패, app = 원래 분석기로.
 */
class QuickDebugActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("ai") ?: "ok"
        val app = original ?: Graph.analyzer.also { original = it }
        Graph.analyzer = when (mode) {
            "login" -> Fixed(needsLogin = true)
            "fail" -> Fixed(fail = true)
            "app" -> app
            else -> Fixed()
        }
        Toast.makeText(this, "뜻 창 분석기: $mode", Toast.LENGTH_SHORT).show()
        finish()
    }

    private class Fixed(private val needsLogin: Boolean = false, private val fail: Boolean = false) : Analyzer {
        private suspend fun check(ms: Long) {
            delay(ms)
            if (needsLogin) throw AnalyzerException("ChatGPT 로그인이 필요해요").apply { this.needsLogin = true }
            if (fail) throw AnalyzerException("AI 응답이 늦어요. 다시 시도해 주세요.")
        }

        override suspend fun quickLookup(selection: String, sentence: String): WordInfo {
            check(1200)
            val phrase = selection.trim().contains(' ')
            return WordInfo(surface = selection, lemma = selection.lowercase().trim(), isPhrase = phrase, meaningKo = "‘$selection’의 뜻(시험)", pos = if (phrase) "phrase" else "n.")
        }

        override suspend fun details(info: WordInfo, sentence: String): WordInfo {
            check(1800)
            return info.copy(
                ipa = info.ipa ?: if (info.isPhrase) null else "/ˈtɛst/",
                synonyms = listOf("ease", "relieve"),
                antonyms = listOf("worsen"),
                exampleEn = "This is a short example with ${info.lemma}.",
                exampleKo = "‘${info.lemma}’을(를) 쓴 짧은 예문이에요.",
            )
        }

        override suspend fun lookup(selection: String, sentence: String): WordInfo = details(quickLookup(selection, sentence), sentence)
        override suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis = ParagraphAnalysis(emptyList(), emptyList())
        override suspend fun explainSentence(sentence: String, paragraph: String): String = "(시험) 문장 해설"
    }

    private companion object {
        /** 처음 본 원래 분석기("app"으로 되돌릴 때). */
        var original: Analyzer? = null
    }
}
