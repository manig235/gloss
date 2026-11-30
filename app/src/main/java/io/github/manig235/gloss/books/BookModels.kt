package io.github.manig235.gloss.books

import io.github.manig235.gloss.data.AnalysisState

/*
 * 책 데이터 모델. 구조: 책 → (편: 단편집의 한 편, 선택) → 장(사용자에게 보이는 단위) → 조각(보이지 않는 약 1,500단어 처리 단위) → 문단.
 * ord = 책 전체에서 문단 순서(조각.firstOrd + 조각 안 idx). 장 사이에는 빈 번호가 있어도 된다(성경처럼 장을 나중에 만드는 경우).
 */

enum class BookState(val code: Int) {
    NONE(0), DOWNLOADING(1), IMPORTING(2), READY(3), FAILED(4);
    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: NONE }
}

/** 읽기 모드. 책마다 마지막 모드를 기억한다. */
enum class ReadMode(val code: Int) {
    CHAPTER(0), CONTINUOUS(1);
    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: CHAPTER }
}

/** 문단 종류. 소제목(성경 \s1 등)은 굵게 보이고 미리 분석하지 않는다. */
object ParagraphKind {
    const val BODY = 0
    const val HEADING = 1
}

data class Book(
    val id: Long,
    /** 소설: Standard Ebooks 경로("a-a-milne/winnie-the-pooh"). 성경: "bsb/GEN" 같은 값. */
    val slug: String,
    /** "se" = Standard Ebooks, "bsb" = Berean Standard Bible. [BookSources]가 이 값으로 동작을 고른다. */
    val source: String,
    val title: String,
    val author: String?,
    val level: Int?,
    val wordCount: Int,
    val state: BookState,
    val progress: Float,
    val error: String?,
    val readMode: ReadMode,
    val posChapter: Int,
    val posParagraph: Int,
    val openedAt: Long?,
    val addedAt: Long,
)

data class BookPart(val id: Long, val bookId: Long, val index: Int, val title: String)

data class BookChapter(
    val id: Long,
    val bookId: Long,
    val partId: Long?,
    /** 책 안 순서(0부터). 위치·카드 출처의 장 번호. */
    val index: Int,
    val title: String,
    val firstOrd: Int,
    val paragraphCount: Int,
    val wordCount: Int,
    /** 본문이 다 들어갔는가(받는 중이거나 성경처럼 아직 안 만든 장은 false). */
    val ready: Boolean,
    /** 사용자가 끝까지 읽었는가(마지막 문단이 화면에 보였음). 본문이 들어 있다는 뜻의 [ready]와 다르다. */
    val read: Boolean = false,
)

data class BookSegment(
    val id: Long,
    val bookId: Long,
    val chapterId: Long,
    val index: Int,
    val firstOrd: Int,
    val paragraphCount: Int,
    val wordCount: Int,
) {
    val endOrd: Int get() = firstOrd + paragraphCount
}

data class BookParagraph(
    val segmentId: Long,
    val index: Int,
    val kind: Int,
    val text: String,
    val state: AnalysisState,
    /** 출처별 덧붙임(JSON). 성경: 절 번호 위치 등. */
    val extra: String?,
)

/** 새로 넣을 문단. */
data class NewParagraph(val text: String, val kind: Int = ParagraphKind.BODY, val extra: String? = null)
