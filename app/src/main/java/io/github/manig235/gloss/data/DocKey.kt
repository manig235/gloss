package io.github.manig235.gloss.data

/**
 * 분석 결과(sentences·annotations·taps)가 붙는 문서의 종류. 코드값은 DB `doc_kind` 칸에 그대로 들어가므로 바꾸지 않는다.
 *
 * - [ARTICLE]: id = articles.id, 문단 번호 = paragraphs.idx
 * - [BOOK]: id = book_segments.id(보이지 않는 약 1,500단어 조각), 문단 번호 = book_paragraphs.idx(조각 안 순서).
 *   소설과 성경 모두 책 테이블(books → book_chapters → book_segments → book_paragraphs)을 같이 쓴다.
 */
enum class DocKind(val code: Int) {
    ARTICLE(0), BOOK(1);
    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: ARTICLE }
}

/** 문서 키(종류 + id). 분석 큐·분석 저장소·읽기 화면이 이걸로 문서를 구분한다. */
data class DocKey(val kind: DocKind, val id: Long) {
    override fun toString() = "${kind.name.lowercase()}:$id"

    companion object {
        fun article(id: Long) = DocKey(DocKind.ARTICLE, id)
        fun bookSegment(segmentId: Long) = DocKey(DocKind.BOOK, segmentId)

        /** [toString]의 반대. 형식이 틀리면 null. */
        fun parse(s: String): DocKey? {
            val i = s.indexOf(':')
            if (i <= 0) return null
            val kind = DocKind.entries.firstOrNull { it.name.equals(s.substring(0, i), ignoreCase = true) } ?: return null
            val id = s.substring(i + 1).toLongOrNull() ?: return null
            return DocKey(kind, id)
        }
    }
}
