package io.github.manig235.gloss.reader

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.ai.Analyzer
import io.github.manig235.gloss.ai.AnalyzerException
import io.github.manig235.gloss.ai.ParagraphAnalysis
import io.github.manig235.gloss.ai.SentenceSpan
import io.github.manig235.gloss.ai.WordSpan
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.WordInfo
import kotlinx.coroutines.delay

/**
 * debug 전용 샘플 기사. 본문은 이 프로젝트를 위해 직접 쓴 가상의 뉴스(실제 매체 기사 아님).
 * 어려운 단어와 숙어(collateral damage, wishful thinking …)를 일부러 넣었다.
 */
object SampleArticle {
    const val URL = "https://gloss.sample/port-hallam-floating-barriers"

    val title = "As Seas Rise, a Harbor City Bets on Barriers That Float"

    val paragraphs = listOf(
        "The city council of Port Hallam voted on Tuesday to fund an untested network of floating flood barriers, a gamble that supporters say could spare the waterfront from the worst storms and critics call an expensive exercise in wishful thinking.",
        "The barriers, hollow steel pontoons that lie dormant on the harbor floor, are designed to rise automatically when the tide surges past a set threshold. Engineers say the system could mitigate damage to roughly four thousand homes, though they concede it has never been tested against a storm of the magnitude the region endured two winters ago.",
        "Not all are sold. Fishermen, whose livelihoods depend on unobstructed access to the open sea, worry that the pontoons will become a navigational hazard. “Nobody asked us,” said Mara Ellison, who has worked the same mooring for three decades. “We are going to be the collateral damage of somebody else’s experiment.”",
        "City officials dismissed those concerns as premature, insisting that boats would be able to pass freely except during the handful of days each year when the barriers are deployed. They also pointed to a recent assessment that found the existing sea wall had eroded faster than anticipated, leaving the old town increasingly vulnerable.",
        "The project’s price tag, estimated at \$420 million, has drawn scrutiny from fiscal watchdogs, who argue that the council has underestimated maintenance costs and overstated the likelihood of federal reimbursement. Some economists contend that the money would yield greater dividends if it were spent relocating the most exposed households inland.",
        "Still, the vote reflects a broader shift in how coastal communities weigh risk. After years of incremental repairs, many are now willing to embrace bold, even unproven, measures rather than wait for a catastrophe to force their hand. Few think it will be easy. Whether Port Hallam’s wager pays off may not be known until the next major storm makes landfall.",
    )

    /** 문장 앞부분 → 짧은 해석. */
    val translations = listOf(
        "The city council of Port Hallam" to "포트 할럼 시의회는 화요일, 검증되지 않은 부유식 홍수 방벽망에 예산을 대기로 의결했다. 지지자들은 해안 지역을 최악의 폭풍에서 지켜 줄 도박이라 하고, 비판자들은 값비싼 희망 사항일 뿐이라고 한다.",
        "The barriers, hollow steel" to "항구 바닥에 가라앉아 있는 속이 빈 강철 부교인 이 방벽은, 조수가 정해진 기준을 넘어 밀려오면 자동으로 떠오르도록 설계됐다.",
        "Engineers say the system" to "기술자들은 이 시스템이 약 4천 가구의 피해를 줄일 수 있다고 말하지만, 두 해 전 겨울 이 지역을 덮친 규모의 폭풍으로 시험해 본 적은 없다고 인정한다.",
        "Not all are sold." to "모두가 납득한 것은 아니다.",
        "Fishermen, whose livelihoods" to "먼바다로 막힘없이 나가야 생계를 꾸리는 어부들은 부교가 배의 항해를 위협할까 걱정한다.",
        "“Nobody asked us,”" to "“아무도 우리에게 묻지 않았어요.” 30년 동안 같은 계류장에서 일해 온 마라 엘리슨의 말이다.",
        "“We are going to be" to "“우리는 남의 실험에 휘말린 부수적 피해자가 될 거예요.”",
        "City officials dismissed" to "시 관계자들은 이런 우려가 섣부르다며 일축했고, 방벽을 펼치는 1년 중 며칠을 빼면 배가 자유롭게 지나다닐 수 있다고 강조했다.",
        "They also pointed to" to "이들은 기존 방파제가 예상보다 빨리 침식돼 구시가지가 점점 취약해지고 있다는 최근 평가도 근거로 들었다.",
        "The project’s price tag" to "4억 2천만 달러로 추산되는 사업비는 재정 감시 단체들의 따가운 검토를 받고 있다. 이들은 시의회가 유지비는 과소평가하고 연방 보전 가능성은 부풀렸다고 주장한다.",
        "Some economists contend" to "일부 경제학자들은 그 돈을 가장 위험한 가구를 내륙으로 옮기는 데 쓰는 편이 더 큰 효과를 낼 것이라고 본다.",
        "Still, the vote reflects" to "그래도 이번 표결은 해안 공동체가 위험을 저울질하는 방식이 넓게 바뀌고 있음을 보여 준다.",
        "After years of incremental" to "수년간 조금씩 보수해 온 끝에, 이제 많은 곳이 재앙에 떠밀려 움직이기보다 과감한, 심지어 검증되지 않은 대책이라도 받아들이려 한다.",
        "Few think it will be easy." to "쉬울 거라고 보는 사람은 거의 없다.",
        "Whether Port Hallam’s wager" to "포트 할럼의 승부수가 통할지는 다음 대형 폭풍이 상륙할 때까지 알 수 없을지도 모른다.",
    )

    class Entry(val forms: List<String>, val info: WordInfo)

    private fun w(forms: String, lemma: String, meaning: String, pos: String, ipa: String, syn: List<String>, ant: List<String>, ex: String, exKo: String) =
        Entry(forms.split('|'), WordInfo(surface = "", lemma = lemma, isPhrase = lemma.contains(' '), meaningKo = meaning, pos = pos, ipa = ipa, synonyms = syn, antonyms = ant, exampleEn = ex, exampleKo = exKo))

    val dictionary = listOf(
        w("untested", "untested", "검증되지 않은", "adj.", "/ʌnˈtestɪd/", listOf("unproven", "untried"), listOf("proven"), "The vaccine remains untested in children.", "그 백신은 아직 어린이에게 시험되지 않았다."),
        w("gamble", "gamble", "도박, 모험", "n.", "/ˈɡæmbəl/", listOf("risk", "wager"), listOf("certainty"), "Opening a restaurant is always a gamble.", "식당을 여는 건 언제나 모험이다."),
        w("wishful thinking", "wishful thinking", "희망 사항, 근거 없는 낙관", "phrase", "/ˌwɪʃfəl ˈθɪŋkɪŋ/", listOf("daydream", "fantasy"), listOf("realism"), "Hoping prices will fall soon is wishful thinking.", "물가가 곧 내리길 바라는 건 희망 사항이다."),
        w("dormant", "dormant", "잠들어 있는, 활동하지 않는", "adj.", "/ˈdɔːrmənt/", listOf("inactive", "idle"), listOf("active"), "The volcano has been dormant for centuries.", "그 화산은 수백 년 동안 활동하지 않았다."),
        w("threshold", "threshold", "기준점, 문턱", "n.", "/ˈθreʃhoʊld/", listOf("limit", "cutoff"), emptyList(), "Inflation crossed the 3% threshold.", "물가 상승률이 3% 기준선을 넘었다."),
        w("mitigate", "mitigate", "(피해를) 줄이다, 완화하다", "v.", "/ˈmɪtɪɡeɪt/", listOf("lessen", "alleviate"), listOf("aggravate"), "Trees help mitigate the effects of heat.", "나무는 더위의 영향을 줄여 준다."),
        w("concede", "concede", "(마지못해) 인정하다", "v.", "/kənˈsiːd/", listOf("admit", "acknowledge"), listOf("deny"), "He conceded that the plan had flaws.", "그는 계획에 결함이 있다는 걸 인정했다."),
        w("magnitude", "magnitude", "규모, 크기", "n.", "/ˈmæɡnɪtuːd/", listOf("scale", "size"), emptyList(), "No one grasped the magnitude of the crisis.", "아무도 위기의 규모를 파악하지 못했다."),
        w("livelihoods|livelihood", "livelihood", "생계 (수단)", "n.", "/ˈlaɪvlihʊd/", listOf("living", "income"), emptyList(), "Tourism is the island's main livelihood.", "관광은 그 섬의 주된 생계 수단이다."),
        w("unobstructed", "unobstructed", "막힘없는, 탁 트인", "adj.", "/ˌʌnəbˈstrʌktɪd/", listOf("clear", "open"), listOf("blocked"), "The room has an unobstructed view of the bay.", "그 방은 만이 탁 트여 보인다."),
        w("hazard", "hazard", "위험 요소", "n.", "/ˈhæzərd/", listOf("danger", "risk"), listOf("safeguard"), "Icy roads are a hazard for drivers.", "빙판길은 운전자에게 위험 요소다."),
        w("mooring", "mooring", "계류장(배를 매어 두는 곳)", "n.", "/ˈmʊrɪŋ/", listOf("berth", "dock"), emptyList(), "The boat broke free of its mooring.", "배가 계류장에서 풀려났다."),
        w("collateral damage", "collateral damage", "부수적 피해", "phrase", "/kəˌlætərəl ˈdæmɪdʒ/", listOf("side effect", "fallout"), emptyList(), "Small shops became collateral damage in the trade war.", "작은 가게들이 무역 전쟁의 부수적 피해자가 됐다."),
        w("premature", "premature", "시기상조의, 섣부른", "adj.", "/ˌpriːməˈtʃʊr/", listOf("hasty", "early"), listOf("timely"), "It is premature to declare victory.", "승리를 선언하기엔 이르다."),
        w("deployed|deploy", "deploy", "배치하다, 펼치다", "v.", "/dɪˈplɔɪ/", listOf("station", "use"), listOf("withdraw"), "Rescue teams were deployed overnight.", "구조대가 밤사이 배치됐다."),
        w("eroded|erode", "erode", "침식되다, 서서히 약해지다", "v.", "/ɪˈroʊd/", listOf("wear away", "weaken"), listOf("strengthen"), "Waves have eroded the cliffs.", "파도가 절벽을 깎아 냈다."),
        w("vulnerable", "vulnerable", "취약한, 위험에 노출된", "adj.", "/ˈvʌlnərəbəl/", listOf("exposed", "defenseless"), listOf("secure"), "Older people are more vulnerable to heat.", "노인은 더위에 더 취약하다."),
        w("scrutiny", "scrutiny", "면밀한 검토, 감시", "n.", "/ˈskruːtəni/", listOf("examination", "inspection"), listOf("neglect"), "The deal came under intense scrutiny.", "그 거래는 강도 높은 검토를 받았다."),
        w("watchdogs|watchdog", "watchdog", "감시 단체", "n.", "/ˈwɑːtʃdɔːɡ/", listOf("monitor", "regulator"), emptyList(), "A consumer watchdog flagged the ads.", "소비자 감시 단체가 그 광고를 문제 삼았다."),
        w("reimbursement", "reimbursement", "(비용) 상환, 보전", "n.", "/ˌriːɪmˈbɜːrsmənt/", listOf("refund", "repayment"), emptyList(), "Keep receipts for reimbursement.", "비용 청구를 위해 영수증을 보관하세요."),
        w("contend", "contend", "(강하게) 주장하다", "v.", "/kənˈtend/", listOf("argue", "claim"), listOf("deny"), "Critics contend the law is unfair.", "비판자들은 그 법이 불공정하다고 주장한다."),
        w("dividends|dividend", "dividend", "이득, 효과", "n.", "/ˈdɪvɪdend/", listOf("benefit", "return"), listOf("loss"), "Early investment in schools pays dividends.", "학교에 일찍 투자하면 효과를 본다."),
        w("incremental", "incremental", "점진적인, 조금씩의", "adj.", "/ˌɪŋkrəˈmentəl/", listOf("gradual", "step-by-step"), listOf("sweeping"), "The changes were incremental, not radical.", "변화는 급진적이지 않고 점진적이었다."),
        w("catastrophe", "catastrophe", "대재앙", "n.", "/kəˈtæstrəfi/", listOf("disaster", "calamity"), listOf("blessing"), "The flood was a catastrophe for farmers.", "그 홍수는 농부들에게 대재앙이었다."),
        w("force their hand", "force someone's hand", "(원치 않는 행동을) 하게 만들다", "phrase", "/fɔːrs ðer hænd/", listOf("compel", "pressure"), emptyList(), "Falling sales forced the CEO's hand.", "매출 하락이 CEO를 어쩔 수 없이 움직이게 했다."),
        w("wager", "wager", "승부수, 내기", "n.", "/ˈweɪdʒər/", listOf("bet", "gamble"), emptyList(), "It was a wager on young talent.", "그것은 젊은 인재에게 건 승부수였다."),
        w("makes landfall", "make landfall", "(태풍이) 상륙하다", "phrase", "/meɪk ˈlændfɔːl/", listOf("hit land", "come ashore"), emptyList(), "The typhoon made landfall near Busan.", "태풍이 부산 근처에 상륙했다."),
    )

    /** 다른 기사에서 미리 저장해 둔 것처럼 넣는 단어장 단어(밑줄·활용형 맞춤 확인용). */
    private val deckSeeds = listOf(
        Triple("mitigate", "줄이다, 완화하다", "Sea walls can mitigate flood risk."),
        Triple("erode", "침식되다", "Trust began to erode."),
        Triple("vulnerable", "취약한", "Coastal towns are vulnerable."),
        Triple("wishful thinking", "희망 사항", "That is wishful thinking."),
        Triple("shift", "변화", "A shift in policy surprised many."),
        Triple("relocate", "이전하다", "The firm will relocate to Seoul."),
        Triple("vote", "투표하다", "Citizens vote on Sunday."),
    )

    /** 샘플 기사 id. reset이면 기사·시드를 지우고 새로 넣는다. */
    fun seed(reset: Boolean): Long {
        val db = Graph.db.writableDatabase
        if (reset) {
            db.execSQL("DELETE FROM cards WHERE article_url=? OR article_url='https://gloss.sample/other'", arrayOf(URL))
            db.execSQL("DELETE FROM articles WHERE url=?", arrayOf(URL))
            Graph.db.bumpArticles(); Graph.db.bumpCards()
        }
        for ((lemma, meaning, sentence) in deckSeeds) {
            val i = sentence.lowercase().indexOf(lemma).coerceAtLeast(0)
            val end = (i + lemma.length).coerceAtMost(sentence.length)
            Graph.vocab.addFromTap(
                Card(
                    info = WordInfo(surface = sentence.substring(i, end), lemma = lemma, isPhrase = lemma.contains(' '), meaningKo = meaning),
                    sentence = sentence, answerStart = i, answerEnd = end,
                    articleId = null, articleTitle = "Earlier sample", articleUrl = "https://gloss.sample/other",
                ),
            )
        }
        return Graph.articles.insert(
            Article(url = URL, sourceId = "web", title = title, byline = "By Gloss Sample Desk", publishedAt = System.currentTimeMillis() - 3_600_000L * 5),
            paragraphs,
        )
    }

    fun translationFor(sentence: String): String =
        translations.firstOrNull { sentence.trimStart().startsWith(it.first) }?.second ?: "(샘플 해석 없음)"
}

/** 샘플 기사용 분석기: 사전에 있는 단어는 진짜 같은 값, 나머지는 그럴듯한 가짜. 지연을 줘서 로딩 상태를 볼 수 있다. */
class SampleAnalyzer(private val failParagraphOnce: String? = null) : Analyzer {
    @Volatile private var failed = false

    override suspend fun analyzeParagraph(text: String, skipLemmas: Set<String>): ParagraphAnalysis {
        delay(1400)
        if (text == failParagraphOnce && !failed) { failed = true; throw AnalyzerException("샘플 실패") }
        val sentences = ReaderText.splitSentences(text).map { SentenceSpan(it.start, it.end, SampleArticle.translationFor(text.substring(it.start, it.end))) }
        val words = ArrayList<WordSpan>()
        val lower = text.lowercase()
        for (e in SampleArticle.dictionary) {
            for (form in e.forms) {
                var from = 0
                while (true) {
                    val i = lower.indexOf(form.lowercase(), from)
                    if (i < 0) break
                    val end = i + form.length
                    val boundary = (i == 0 || !lower[i - 1].isLetter()) && (end >= lower.length || !lower[end].isLetter())
                    if (boundary && words.none { it.start < end && i < it.end }) {
                        words += WordSpan(i, end, e.info.copy(surface = text.substring(i, end)))
                    }
                    from = end
                }
            }
        }
        return ParagraphAnalysis(sentences, words.sortedBy { it.start })
    }

    override suspend fun lookup(selection: String, sentence: String): WordInfo {
        delay(1600)
        SampleArticle.dictionary.firstOrNull { e -> e.forms.any { it.equals(selection, ignoreCase = true) } }?.let { return it.info.copy(surface = selection) }
        val phrase = selection.trim().contains(' ')
        return WordInfo(
            surface = selection,
            lemma = selection.lowercase().trim(),
            isPhrase = phrase,
            meaningKo = if (phrase) "‘$selection’ 숙어의 문맥 뜻(샘플)" else "‘$selection’의 문맥 뜻(샘플)",
            pos = if (phrase) "phrase" else "n.",
            ipa = if (phrase) null else "/ˈsæmpəl/",
            synonyms = listOf("example", "instance"),
            antonyms = emptyList(),
            exampleEn = "Here is a short example with $selection.",
            exampleKo = "‘$selection’을(를) 쓴 짧은 예문입니다.",
        )
    }

    override suspend fun explainSentence(sentence: String, paragraph: String): String {
        delay(2600)
        return "주절은 문장 앞부분의 주어와 동사이고, 쉼표 뒤는 앞 내용을 덧붙여 설명하는 부분이에요. " +
            "관계사절(who/that …)은 바로 앞 명사를 꾸며 줍니다. 길게 느껴지면 쉼표 단위로 끊어 읽어 보세요."
    }
}
