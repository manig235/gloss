package io.github.manig235.gloss.dict

import io.github.manig235.gloss.ai.WordFrequency
import java.io.InputStream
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
/** 굴절형 → 원형과 형태(한국어 이름). 예: eroded → erode, 과거분사 */
data class FormInfo(val lemma: String, val labelKo: String)

object Dictionary {
    @Volatile private var map: Map<String, List<DictSense>>? = null
    @Volatile private var ipaMap: Map<String, String> = emptyMap()
    /** 굴절형 → (원형, 위키낱말사전 태그 묶음) 목록. */
    @Volatile private var formMap: Map<String, List<Pair<String, String>>> = emptyMap()
    private val lock = Any()

    /**
     * 백그라운드에서 미리 읽어 둔다(읽기 화면 들어갈 때). [source]는 자산 이름("dict/en_ko.tsv" 등)을 받아 스트림을 연다(없으면 null).
     * 안드로이드는 DictionaryAndroid.kt의 warmUp(context)(APK assets), PC는 desktop/이 같은 자료를 클래스패스에서 연다.
     */
    fun warmUp(source: (String) -> InputStream?) {
        if (map != null) return
        synchronized(lock) {
            if (map != null) return
            ipaMap = runCatching { loadPairs(source, "dict/ipa.tsv") }.getOrDefault(emptyMap())
            formMap = runCatching { loadForms(source) }.getOrDefault(emptyMap())
            map = runCatching { load(source) }.getOrDefault(emptyMap())
            _ready.value = true
        }
    }

    val isReady: Boolean get() = map != null

    private val _ready = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** 사전을 다 읽었으면 true(화면이 이걸 보고 원형·형태 표시를 다시 그린다). */
    val ready: kotlinx.coroutines.flow.StateFlow<Boolean> = _ready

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

    /** 발음기호(미국식 우선). 원형으로 찾는다. 숙어는 없음. */
    fun ipa(word: String): String? {
        val w = word.trim().replace('’', '\'')
        return ipaMap[w] ?: ipaMap[w.lowercase()]
    }

    /** 원형 추정: 굴절형 표 → 사전 표제어 → 단순 규칙. 숙어는 단어마다. */
    fun lemmaOf(surface: String): String {
        val s = surface.trim()
        if (s.contains(' ')) return s.split(Regex("\\s+")).joinToString(" ") { lemmaOf(it) }
        val w = s.lowercase().replace('’', '\'')
        formMap[w]?.firstOrNull()?.let { return it.first }
        lookup(w)?.headword?.let { if (it != w) return it }
        return WordFrequency.lemmaGuess(w)
    }

    /**
     * 기사에 나온 형태가 원형과 다르면 그 형태의 이름("과거분사", "복수형" …). 같으면 null.
     * 과거형/과거분사가 같은 모양(eroded)이면 바로 앞 단어(have·be 동사 등)로 고른다.
     * @param before 이 단어 바로 앞의 글(문맥 판단용)
     */
    fun formLabel(surface: String, lemma: String, before: String = ""): String? {
        val words = surface.trim().split(Regex("\\s+"))
        val lemmas = lemma.trim().split(Regex("\\s+"))
        // 숙어: 원형과 다른 첫 단어의 형태(ruled out → ruled)
        for ((i, w) in words.withIndex()) {
            val base = lemmas.getOrNull(i) ?: lemmaOf(w)
            if (w.equals(base, ignoreCase = true)) continue
            val ctx = before + " " + words.take(i).joinToString(" ")
            return labelFor(w.lowercase().replace('’', '\''), base.lowercase(), ctx)
        }
        return null
    }

    private val AUX = Regex("(?i)\\b(have|has|had|having|'ve|'s|'d|be|been|being|is|are|was|were|am|get|gets|got|gotten)\\s+(\\w+\\s+)?$")

    private fun labelFor(form: String, lemma: String, before: String): String? {
        val tags = formMap[form]?.let { list -> (list.firstOrNull { it.first == lemma } ?: list.first()).second.split(' ').toSet() }
            ?: guessTags(form, lemma) ?: return null
        return when {
            "plural" in tags -> "복수형"
            "comparative" in tags -> "비교급"
            "superlative" in tags -> "최상급"
            "third-person" in tags -> "3인칭 단수"
            "gerund" in tags || ("present" in tags && "participle" in tags) -> "-ing형"
            "past" in tags && "participle" in tags -> if (AUX.containsMatchIn(before.takeLast(40) + " ")) "과거분사" else "과거형"
            "participle" in tags -> "과거분사"
            "past" in tags -> "과거형"
            else -> null
        }
    }

    /** 표에 없는 규칙 변화(-s, -ed, -ing …) 추정. */
    private fun guessTags(form: String, lemma: String): Set<String>? = when {
        !form.startsWith(lemma.take(2)) -> null
        form.endsWith("ing") -> setOf("present", "participle")
        form.endsWith("ed") -> setOf("past", "participle")
        form.endsWith("est") -> setOf("superlative")
        form.endsWith("er") && form.length > lemma.length -> setOf("comparative")
        form.endsWith("s") -> setOf("plural")
        else -> null
    }

    /** 단위 테스트용: 자산 없이 표를 넣는다(뜻 [senses]는 표제어 → 뜻 목록). */
    internal fun setForTest(
        forms: Map<String, List<Pair<String, String>>>,
        ipa: Map<String, String> = emptyMap(),
        senses: Map<String, List<DictSense>> = emptyMap(),
    ) {
        formMap = forms; ipaMap = ipa; map = senses
    }

    /** 빌드 도구(aapt)가 .gz 자산을 풀고 이름에서 .gz를 떼어 넣는다 → 둘 다 시도. */
    private fun open(source: (String) -> InputStream?, name: String): InputStream =
        runCatching { source(name) }.getOrNull()
            ?: source("$name.gz")?.let(::GZIPInputStream)
            ?: throw java.io.FileNotFoundException(name)

    private fun loadPairs(source: (String) -> InputStream?, name: String): Map<String, String> {
        val out = HashMap<String, String>(120_000)
        open(source, name).bufferedReader(Charsets.UTF_8).use { r ->
            r.forEachLine { line -> val t = line.indexOf('\t'); if (t > 0) out.putIfAbsent(line.substring(0, t), line.substring(t + 1)) }
        }
        return out
    }

    private fun loadForms(source: (String) -> InputStream?): Map<String, List<Pair<String, String>>> {
        val out = HashMap<String, MutableList<Pair<String, String>>>(120_000)
        open(source, "dict/forms.tsv").bufferedReader(Charsets.UTF_8).use { r ->
            r.forEachLine { line ->
                val p = line.split('\t')
                if (p.size >= 3) out.getOrPut(p[0]) { ArrayList(1) } += p[1] to p[2]
            }
        }
        return out
    }

    private fun load(source: (String) -> InputStream?): Map<String, List<DictSense>> {
        val out = HashMap<String, MutableList<DictSense>>(80_000)
        open(source, "dict/en_ko.tsv").use { raw ->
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
