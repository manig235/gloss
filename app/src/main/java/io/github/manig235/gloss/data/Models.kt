package io.github.manig235.gloss.data

/**
 * Gloss의 공통 데이터 모델. 저장은 [GlossDb](SQLite)가 맡는다.
 * 문자 위치(start/end)는 모두 해당 문단 text 안의 UTF-16 인덱스이고 end는 포함하지 않는다.
 */

/** 기사 출처 매체. id는 sources/SourceCatalog의 id("nyt", "guardian", …) 또는 공유로 받은 기사면 "web". */
data class Article(
    val id: Long = 0,
    val url: String,
    val sourceId: String,
    val title: String,
    val byline: String? = null,
    val publishedAt: Long? = null,
    val fetchedAt: Long = System.currentTimeMillis(),
    val readAt: Long? = null,
)

enum class AnalysisState(val code: Int) {
    PENDING(0), RUNNING(1), DONE(2), FAILED(3);
    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: PENDING }
}

data class Paragraph(
    val articleId: Long,
    val index: Int,
    val text: String,
    val state: AnalysisState = AnalysisState.PENDING,
)

/** 문단 안 한 문장(문서 [DocKey]의 paragraphIndex번 문단). translationKo는 미리 분석 때 만드는 짧은 해석, explanationKo는 누를 때 만드는 구조 해설. */
data class Sentence(
    val doc: DocKey,
    val paragraphIndex: Int,
    val index: Int,
    val start: Int,
    val end: Int,
    val translationKo: String? = null,
    val explanationKo: String? = null,
)

/** 단어 또는 숙어 하나에 대한 문맥 해설. 미리 분석 결과와 즉석 조회 결과가 같은 모양이다. */
data class WordInfo(
    val surface: String,          // 기사에 나온 형태 그대로 (mitigated)
    val lemma: String,            // 기본형 (mitigate), 숙어면 기본형 구 (collateral damage)
    val isPhrase: Boolean,
    val meaningKo: String,        // 이 문장에서의 뜻 (부수적인)
    val pos: String? = null,      // 품사 (adj., v., n., phrase …)
    val ipa: String? = null,
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
    val exampleEn: String? = null,
    val exampleKo: String? = null,
    /** 이 뜻의 난이도(CEFR "A1"…"C2"). 미리 분석이 매긴다(즉석 조회·옛 분석은 null). 자동 추가가 어려운 단어부터 고를 때 쓴다. */
    val level: String? = null,
) {
    /** 발음·유의어·반의어·예문이 채워졌나(미리 분석은 뜻·품사만 만들고, 나머지는 누를 때 채운다). */
    val hasDetails: Boolean get() = ipa != null || synonyms.isNotEmpty() || antonyms.isNotEmpty() || exampleEn != null
}

/** 문단 안에서 [WordInfo]가 붙은 위치. */
data class Annotation(
    val id: Long = 0,
    val doc: DocKey,
    val paragraphIndex: Int,
    val start: Int,
    val end: Int,
    val info: WordInfo,
)

/** FSRS 카드 상태. */
enum class CardState(val code: Int) {
    NEW(0), LEARNING(1), REVIEW(2), RELEARNING(3);
    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: NEW }
}

/**
 * 단어장 카드(lemma 기준 하나). 단어 팝업의 "단어장에 추가"로 만들거나, 읽은 문단의 어려운 단어를 자동으로 넣는다([auto]).
 * sentence는 처음 만난 기사 문장이고, 퀴즈는 그 안의 [answerStart, answerEnd)를 빈칸으로 만든다(정답 = 그 부분 문자열).
 */
data class Card(
    val id: Long = 0,
    val info: WordInfo,
    val sentence: String,
    val answerStart: Int,
    val answerEnd: Int,
    val articleId: Long?,
    val articleTitle: String?,
    val articleUrl: String?,
    val createdAt: Long = System.currentTimeMillis(),
    // FSRS
    val due: Long = System.currentTimeMillis(),
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val state: CardState = CardState.NEW,
    val lastReview: Long? = null,
    /** 책에서 저장한 카드의 위치. null이면 기사 카드(articleId·articleUrl). */
    val source: CardSource? = null,
    /** 읽은 문단에서 앱이 자동으로 넣은 카드(사용자가 "단어장에 추가"를 누른 것은 false). */
    val auto: Boolean = false,
) {
    val answer: String get() = sentence.substring(answerStart, answerEnd)

    /** 카드에 보일 출처 문구: 책이면 "Alice · 3장", 기사면 기사 제목. */
    val sourceLabel: String? get() = source?.label ?: articleTitle
}

/**
 * 책 카드의 출처 위치. 누르면 앱 안 읽기 화면에서 그 자리를 연다.
 * book = books.slug(책을 지워도 남는다), chapter = book_chapters.idx, paragraph = 장 안 문단 번호.
 * 성경은 verse에 절 번호를 넣고 label을 "Genesis 1:3"처럼 만든다.
 */
data class CardSource(
    val book: String,
    val chapter: Int,
    val paragraph: Int,
    val label: String,
    val verse: Int? = null,
)

/** FSRS 평가. 퀴즈는 사용자가 버튼을 누르지 않고 결과로 자동 판정한다. */
enum class Rating(val code: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }

data class ReviewLog(
    val id: Long = 0,
    val cardId: Long,
    val reviewedAt: Long,
    val rating: Rating,
    val typed: String,
    val elapsedMs: Long,
    val hintUsed: Boolean,
    val typo: Boolean,
    /** "quiz" = 복습 퀴즈, "reencounter" = 새 기사에서 단어장 단어를 다시 누름. */
    val kind: String = "quiz",
)
