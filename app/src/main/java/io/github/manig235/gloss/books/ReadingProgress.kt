package io.github.manig235.gloss.books

/**
 * 읽던 위치 저장 규칙. 읽기 화면 하나(BookReaderContent)마다 하나.
 *
 * 문제: 읽기 화면이 뒤로 가기 스택에 남아 있다가 다시 보이면(목차 → 다른 장 → 뒤로) 스크롤 자리를 복원하며
 * "멈춤"을 한 번 더 알린다. 그때 저장하면 다른 화면에서 읽은 새 위치를 이 화면의 옛 위치로 덮어쓴다.
 * 규칙: 이 화면이 마지막으로 본 위치에서 **실제로 움직였을 때만** 저장한다. 복원은 같은 자리라 저장하지 않는다.
 */
class PositionGate {
    private var last: Pair<Int, Int>? = null

    /** 스크롤이 멈춘 자리. 저장해야 하면 true(그리고 그 자리를 기억). */
    fun settle(chapter: Int, paragraph: Int): Boolean {
        val p = chapter to paragraph
        if (p == last) return false
        last = p
        return true
    }

    /** 화면이 직접 옮긴 자리(장 이동 버튼 등) — 이미 저장했으니 기억만. */
    fun moved(chapter: Int, paragraph: Int) { last = chapter to paragraph }
}

object ReadMarks {
    /**
     * 화면에 보인 문단(ord)으로 끝까지 읽은 장을 고른다: 장의 마지막 문단이 보였으면 읽음.
     * 본문이 아직 없는 장(ready=false)·빈 장·이미 읽은 장은 빼므로, 한번에 읽기로 미리 채워진 장은 실제로 끝까지 보기 전엔 읽음이 아니다.
     */
    fun finished(chapters: List<BookChapter>, visibleOrds: Collection<Int>): List<BookChapter> {
        if (visibleOrds.isEmpty()) return emptyList()
        val seen = visibleOrds.toHashSet()
        return chapters.filter { it.ready && !it.read && it.paragraphCount > 0 && (it.firstOrd + it.paragraphCount - 1) in seen }
    }
}
