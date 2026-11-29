package io.github.manig235.gloss.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * 영어 읽어 주기(TTS). 폰에 깔린 음성 엔진(기기 안, 무료)을 쓴다. 서버 없음.
 * 단어·문장은 [speak], 기사 전체는 [speakAll]로 문단을 차례로 읽고 지금 읽는 id를 [speaking]으로 알린다.
 */
object Speaker {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    private val pending = ArrayList<() -> Unit>()

    private val _speaking = MutableStateFlow<String?>(null)
    /** 지금 읽고 있는 발화 id(없으면 null). */
    val speaking: StateFlow<String?> = _speaking

    /** 영어 음성을 쓸 수 없으면 false(설치 안내용). */
    @Volatile var available: Boolean = true
        private set

    private fun ensure(context: Context) {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            val t = tts
            if (status != TextToSpeech.SUCCESS || t == null) { available = false; return@TextToSpeech }
            val r = t.setLanguage(Locale.US)
            available = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            t.setSpeechRate(0.95f)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) { _speaking.value = id }
                override fun onDone(id: String) { if (_speaking.value == id) _speaking.value = null }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String) { if (_speaking.value == id) _speaking.value = null }
                override fun onStop(id: String, interrupted: Boolean) { if (_speaking.value == id) _speaking.value = null }
            })
            ready = true
            synchronized(pending) { pending.forEach { it() }; pending.clear() }
        }
    }

    private fun whenReady(context: Context, f: () -> Unit) {
        ensure(context)
        if (ready) f() else synchronized(pending) { pending += f }
    }

    /** 하나만 읽는다(읽던 것은 멈춘다). */
    fun speak(context: Context, text: String, id: String = "one") = whenReady(context) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    /** 여러 덩이를 차례로 읽는다(id, 글). 읽던 것은 멈춘다. */
    fun speakAll(context: Context, items: List<Pair<String, String>>) = whenReady(context) {
        val t = tts ?: return@whenReady
        items.forEachIndexed { i, (id, text) ->
            t.speak(text, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    fun stop() {
        tts?.stop()
        _speaking.value = null
    }
}
