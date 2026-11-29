package io.github.manig235.gloss.review

/**
 * 새 기사에서 단어장 단어(밑줄)를 다시 눌렀을 때 읽기 화면이 부른다.
 * "다시 봤는데 기억이 안 났다" = Rating.AGAIN, kind="reencounter"로 FSRS에 반영한다.
 * 자리표시 구현. review/ 담당 작업이 채운다.
 */
object Reencounter {
    fun record(cardId: Long) {}
}
