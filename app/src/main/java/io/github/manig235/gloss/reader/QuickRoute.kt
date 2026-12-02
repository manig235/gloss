package io.github.manig235.gloss.reader

import io.github.manig235.gloss.home.HomeLogic
import io.github.manig235.gloss.sources.TextDoc

/**
 * 다른 앱에서 받은 글을 어디로 열지([QuickLookActivity]). 순수 함수라 단위 테스트한다.
 * - 기사 링크 → 메인 화면의 기사 가져오기
 * - 짧은 글([QuickText]) → 보던 앱 위 뜻 창([QuickMeaningSession])
 * - 긴 글 → 읽기 화면(글 문서, [TextReaderActivity])
 * - 복사한 긴 글은 먼저 묻는다(비밀번호·개인 글이 복사돼 있을 수 있다). 복사한 짧은 글은 바로 뜻 창 —
 *   사전에 없는 말이면 뜻 창 안에서 AI로 보내기 전에 묻는다(QuickAi.ASK).
 */
sealed interface QuickRoute {
    /** 기사 링크: 메인 화면이 앱 안 브라우저로 본문을 가져온다. */
    data class Article(val url: String) : QuickRoute

    /** 단어·짧은 구: 뜻 창. */
    data class Meaning(val text: String, val source: QuickSource) : QuickRoute

    /** 문장 이상: 읽기 화면(글 문서). */
    data class Reader(val text: String) : QuickRoute

    /** 복사한 긴 글: "복사한 글을 분석할까요?"로 묻고, 누르면 [afterConfirm]. */
    data class ConfirmCopied(val text: String) : QuickRoute

    /** 쓸 글이 없다(비었거나 글자가 없음). */
    data class Empty(val copied: Boolean) : QuickRoute

    companion object {
        /**
         * 명시적으로 보낸 글(글 선택 메뉴 "Gloss로 분석"·공유). [anyUrl]: 공유는 "제목 + 링크"로 오니 글 속 아무 링크나 기사로 본다.
         * 고른 글은 글 전체가 링크 하나일 때만 기사.
         */
        fun forSent(text: String?, anyUrl: Boolean): QuickRoute {
            // 크롬 등은 고른 글을 공유할 때 그 자리로 가는 링크(…#:~:text=…)를 붙인다. 그 링크는 기사를 보내려는 게 아니라
            // 고른 글의 출처라서, 떼고 남은 글(고른 글)로 판단한다. 링크만 왔으면 지금처럼 기사.
            selectionWithoutHighlight(text)?.let { return forSent(it, anyUrl = false) }
            HomeLogic.articleLinkIn(text, anyUrl)?.let { return Article(it) }
            QuickText.clean(text)?.let { return Meaning(it, QuickSource.SENT) }
            return if (TextDoc.clean(text) == null) Empty(copied = false) else Reader(text!!)
        }

        /** 복사한 글(퀵 패널 버튼·앱 아이콘 메뉴). 짧으면 바로 뜻 창, 길면(링크 포함) 먼저 묻는다. */
        fun forCopied(text: String?): QuickRoute {
            val t = text?.trim()
            if (t.isNullOrEmpty() || t.none { it.isLetter() }) return Empty(copied = true)
            QuickText.clean(t)?.let { return Meaning(it, QuickSource.COPIED) }
            return ConfirmCopied(t)
        }

        /** 고른 글 강조 링크(텍스트 조각 `:~:text=`가 든 주소). */
        private val HIGHLIGHT_LINK = Regex("""\S*://\S*:~:text=\S*""")

        /** 강조 링크가 붙은 공유면 링크와 감싼 따옴표를 뗀 고른 글, 아니면(또는 글자가 안 남으면) null. */
        internal fun selectionWithoutHighlight(text: String?): String? {
            if (text == null || ":~:text=" !in text) return null
            val rest = HIGHLIGHT_LINK.replace(text, " ").trim()
                .removeSurrounding("\"").removeSurrounding("“", "”").trim()
            return rest.takeIf { r -> r.any { it.isLetter() } }
        }

        /** 복사한 긴 글을 "분석"으로 확인한 뒤: 글 전체가 링크 하나면 기사, 아니면 읽기 화면. */
        fun afterConfirm(text: String): QuickRoute {
            HomeLogic.articleLinkIn(text, anyUrl = false)?.let { return Article(it) }
            return if (TextDoc.clean(text) == null) Empty(copied = true) else Reader(text)
        }
    }
}
