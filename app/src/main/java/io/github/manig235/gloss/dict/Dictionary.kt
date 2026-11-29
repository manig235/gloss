package io.github.manig235.gloss.dict

import android.content.Context
import io.github.manig235.gloss.ai.WordFrequency
import java.util.zip.GZIPInputStream

/** 사전 한 항목: 품사별 한국어 뜻 몇 개. */
data class DictEntry(val headword: String, val senses: List<DictSense>)
data class DictSense(val pos: String?, val ko: String)

/**
 * 폰 안의 영한사전(위키낱말사전 기반, CC BY-SA). 단어를 누르면 AI를 기다리지 않고 바로 뜻을 보여 준다.
 * 문맥에 맞는 뜻은 AI가 이어서 준다(같은 화면에서 대체).
 *
 * 자료: assets/dict/en_ko.tsv.gz(APK 안에서는 풀린 en_ko.tsv) — 한 줄에 `표제어\t품사\t뜻1 | 뜻2 …`(같은 표제어 여러 줄 가능). scripts/build-dict.py로 만든다.
 * 처음 쓸 때 IO 스레드에서 한 번 읽어 메모리에 둔다([warmUp]).
 */
object Dictionary {
    @Volatile private var map: Map<String, List<DictSense>>? = null
    private val lock = Any()

    /** 백그라운드에서 미리 읽어 둔다(읽기 화면 들어갈 때). */
    fun warmUp(context: Context) {
        if (map != null) return
        synchronized(lock) {
            if (map != null) return
            map = runCatching { load(context) }.getOrDefault(emptyMap())
        }
    }

    val isReady: Boolean get() = map != null

    /** 기사에 나온 형태 그대로 찾는다: 그대로 → 소문자 → 기본형 추정 순. 숙어는 그대로/소문자만. */
    fun lookup(surface: String): DictEntry? {
        val m = map ?: return null
        val s = surface.trim().replace('’', '\'')
        if (s.isEmpty()) return null
        val keys = LinkedHashSet<String>().apply {
            add(s); add(s.lowercase())
            if (!s.contains(' ')) {
                add(WordFrequency.lemmaGuess(s))
                // lemmaGuess가 못 잡는 흔한 굴절형 보완
                val w = s.lowercase()
                if (w.endsWith("ies")) add(w.dropLast(3) + "y")
                if (w.endsWith("es")) add(w.dropLast(2))
                if (w.endsWith("s")) add(w.dropLast(1))
                if (w.endsWith("ed")) { add(w.dropLast(2)); add(w.dropLast(1)) }
                if (w.endsWith("ing")) { add(w.dropLast(3)); add(w.dropLast(3) + "e") }
                if (w.endsWith("er")) add(w.dropLast(2))
                if (w.endsWith("est")) add(w.dropLast(3))
                if (w.endsWith("ly")) add(w.dropLast(2))
            }
        }
        for (k in keys) m[k]?.let { return DictEntry(k, it) }
        return null
    }

    private fun load(context: Context): Map<String, List<DictSense>> {
        val out = HashMap<String, MutableList<DictSense>>(80_000)
        // 빌드 도구(aapt)가 .gz 자산을 풀고 이름에서 .gz를 떼어 넣는다 → 둘 다 시도.
        val stream = runCatching { context.assets.open("dict/en_ko.tsv") }.getOrNull()
            ?: GZIPInputStream(context.assets.open("dict/en_ko.tsv.gz"))
        stream.use { raw ->
            raw.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                val parts = line.split('\t')
                if (parts.size < 3) return@forEachLine
                val list = out.getOrPut(parts[0]) { ArrayList(2) }
                if (list.size < 4) list += DictSense(parts[1].ifBlank { null }, parts[2])
            }
        }
        return out
    }
}
