package io.github.manig235.gloss.dict

import io.github.manig235.gloss.ai.WordFrequency
import io.github.manig235.gloss.data.WordInfo

/**
 * 폰 안 사전만으로 바로 만드는 단어 결과(AI 없이, 플랫폼 독립). 다른 앱에서 보낸 단어·짧은 구의 뜻 창
 * (reader/QuickMeaningSession)이 열리자마자 보여 준다: 표제어(활용형이면 원형)·발음·품사·한국어 뜻·형태 이름.
 * 사전([Dictionary])은 플랫폼이 미리 읽어 둔다(안드로이드 DictionaryAndroid.warmUp, PC Controller).
 */
data class OfflineWord(
    /** 보낸 형태(정리한 글). */
    val surface: String,
    /** 표제어. 활용형이면 원형(eroded → erode), 숙어는 사전 표제어(없으면 낱말마다 원형). 사전에 없는 말이면 원형 추정. */
    val lemma: String,
    val isPhrase: Boolean,
    /** 사전 한국어 뜻(최대 [MAX_SENSES]개, 사전 순서). 비어 있으면 사전에 없는 말(숙어·신조어 등 → AI). */
    val senses: List<DictSense>,
    /** 발음기호(표제어 기준, 낱말 하나일 때만). */
    val ipa: String?,
    /** 보낸 형태가 표제어와 다르면 그 형태 이름("과거형", "복수형" …, [Dictionary.formLabel]). 같으면 null. */
    val formLabel: String?,
    /** 기능어(the, of …, [Stopwords]): 뜻은 보여 주지만 단어장에 넣지 않는다. 숙어는 아니다. */
    val stopword: Boolean,
) {
    val inDictionary: Boolean get() = senses.isNotEmpty()

    /** 첫 뜻의 품사. */
    val pos: String? get() = senses.firstOrNull()?.pos

    /**
     * 사전 뜻으로 만든 단어 정보(뜻·품사 = 첫 사전 뜻, 발음기호 = 사전). 읽기 화면이 AI 뜻을 못 받았을 때 사전 뜻으로 저장하는 것과 같은 모양에
     * 발음기호를 더했다 — 로그아웃 등으로 AI 세부(예문·유의어)가 없어도 단어장 카드에 발음이 남는다. 사전에 없으면 null.
     */
    fun toInfo(): WordInfo? {
        val first = senses.firstOrNull() ?: return null
        return WordInfo(surface = surface, lemma = lemma, isPhrase = isPhrase, meaningKo = first.ko, pos = first.pos, ipa = ipa)
    }

    companion object {
        /** 뜻 창에 보일 사전 뜻 수. */
        const val MAX_SENSES = 4

        /** [text]는 정리한 짧은 글(reader/QuickText.clean). */
        fun of(text: String): OfflineWord {
            val surface = text.trim().replace(WS, " ")
            val isPhrase = surface.contains(' ')
            val guess = if (isPhrase) surface.split(' ').joinToString(" ") { baseForm(it) } else baseForm(surface)
            // 낱말은 원형의 뜻(표제어와 맞게), 없으면 보낸 형태로 찾는다. 숙어는 그대로 → 낱말마다 원형(took into account → take into account).
            val entry = if (isPhrase) Dictionary.lookup(surface) ?: Dictionary.lookup(guess)
            else Dictionary.lookup(guess) ?: Dictionary.lookup(surface)
            val lemma = entry?.headword ?: guess
            return OfflineWord(
                surface = surface,
                lemma = lemma,
                isPhrase = isPhrase,
                senses = entry?.senses.orEmpty().take(MAX_SENSES),
                ipa = if (isPhrase) null else Dictionary.ipa(lemma),
                formLabel = if (surface.equals(lemma, ignoreCase = true)) null else Dictionary.formLabel(surface, lemma),
                stopword = !isPhrase && (Stopwords.contains(surface) || Stopwords.contains(lemma)),
            )
        }

        /**
         * 낱말 하나의 원형. 흔한 단어 목록([WordFrequency])이 아는 원형이면 그것(news·data·people은 그대로, better → good),
         * 아니면 사전 굴절표([Dictionary.lemmaOf], eroded → erode). 굴절표만 보면 news → new, data → datum처럼 다른 단어가 되는 일이 있다.
         */
        fun baseForm(word: String): String {
            val common = WordFrequency.lemmaGuess(word)
            return if (WordFrequency.rank(common) != null) common else Dictionary.lemmaOf(word)
        }

        private val WS = Regex("\\s+")
    }
}
