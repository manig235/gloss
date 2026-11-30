package io.github.manig235.gloss.books

import androidx.compose.runtime.Composable
import io.github.manig235.gloss.books.bible.BibleText
import io.github.manig235.gloss.books.bible.rememberBibleDecoration
import io.github.manig235.gloss.reader.ParagraphDecoration
import io.github.manig235.gloss.reader.ParagraphUi

/**
 * 출처별 문단 꾸밈(글자는 그대로, 절 번호·들여쓰기 등) — 안드로이드 Compose 전용.
 * [BookSourceAdapter]는 PC와 같이 쓰므로 Compose 의존을 여기로 뗐다.
 */
object BookDecorations {
    fun of(source: String): (@Composable (ParagraphUi) -> ParagraphDecoration?)? = when (source) {
        BibleText.SOURCE -> { p -> rememberBibleDecoration(p) }
        else -> null
    }
}
