package io.github.manig235.gloss.reader

import android.app.StatusBarManager
import org.junit.Assert.assertEquals
import org.junit.Test

/** 다른 앱에서 받은 글을 어디로 열지(QuickLookActivity)와 퀵 패널 버튼 넣기 결과 문구. */
class QuickRouteTest {

    @Test fun sentText() {
        // 짧은 글은 뜻 창(AI를 바로 부르는 보낸 글), 정리한 글로.
        assertEquals(QuickRoute.Meaning("mitigate", QuickSource.SENT), QuickRoute.forSent("“mitigate,”", anyUrl = false))
        assertEquals(QuickRoute.Meaning("take into account", QuickSource.SENT), QuickRoute.forSent("take into account", anyUrl = true))
        // 문장 이상은 읽기 화면.
        val long = "Officials ruled out a ceasefire. Talks continue."
        assertEquals(QuickRoute.Reader(long), QuickRoute.forSent(long, anyUrl = false))
        assertEquals(QuickRoute.Reader("one two three four five"), QuickRoute.forSent("one two three four five", anyUrl = false))
        // 쓸 글이 없다.
        assertEquals(QuickRoute.Empty(copied = false), QuickRoute.forSent("  12 34 ", anyUrl = false))
        assertEquals(QuickRoute.Empty(copied = false), QuickRoute.forSent(null, anyUrl = true))
    }

    @Test fun linksGoToArticleImport() {
        // 공유는 "제목 + 링크"도 기사, 고른 글은 글 전체가 링크 하나일 때만.
        val shared = "Cities race to curb plastic https://www.theguardian.com/environment/x"
        assertEquals(QuickRoute.Article("https://www.theguardian.com/environment/x"), QuickRoute.forSent(shared, anyUrl = true))
        assertEquals(QuickRoute.Reader(shared), QuickRoute.forSent(shared, anyUrl = false))
        assertEquals(QuickRoute.Article("https://www.bbc.com/news/1"), QuickRoute.forSent("https://www.bbc.com/news/1", anyUrl = false))
    }

    @Test fun highlightLinkSharesTheSelection() {
        // 크롬에서 고른 글을 공유하면 "고른 글" + 그 자리 강조 링크(#:~:text=)가 온다: 링크를 떼고 고른 글로 판단한다.
        val word = "\"eroded\"\nhttps://www.nytimes.com/2026/12/01/climate/coast.html#:~:text=eroded"
        assertEquals(QuickRoute.Meaning("eroded", QuickSource.SENT), QuickRoute.forSent(word, anyUrl = true))
        val sentence = "“The coastline has eroded faster than expected this year.” https://ex.com/a#:~:text=The%20coastline,this%20year"
        assertEquals(QuickRoute.Reader("The coastline has eroded faster than expected this year."), QuickRoute.forSent(sentence, anyUrl = true))
        // 링크만 왔으면 지금처럼 기사, 강조 링크가 아닌 "제목 + 링크"도 그대로 기사.
        assertEquals(QuickRoute.Article("https://ex.com/a#:~:text=foo"), QuickRoute.forSent("https://ex.com/a#:~:text=foo", anyUrl = true))
        assertEquals(QuickRoute.Article("https://ex.com/a"), QuickRoute.forSent("Seas rise https://ex.com/a", anyUrl = true))
    }

    @Test fun copiedText() {
        // 짧으면 바로 뜻 창(사전에 없으면 창 안에서 묻는다), 길거나 링크면 먼저 묻는다.
        assertEquals(QuickRoute.Meaning("serendipity", QuickSource.COPIED), QuickRoute.forCopied(" serendipity\n"))
        val long = "Officials ruled out a ceasefire. Talks continue."
        assertEquals(QuickRoute.ConfirmCopied(long), QuickRoute.forCopied(long))
        assertEquals(QuickRoute.ConfirmCopied("https://www.bbc.com/news/1"), QuickRoute.forCopied("https://www.bbc.com/news/1"))
        // 비었거나 글자가 없으면 "먼저 복사해 주세요".
        assertEquals(QuickRoute.Empty(copied = true), QuickRoute.forCopied(null))
        assertEquals(QuickRoute.Empty(copied = true), QuickRoute.forCopied("   "))
        assertEquals(QuickRoute.Empty(copied = true), QuickRoute.forCopied("010-1234-5678"))
        // 확인한 뒤: 링크 하나면 기사, 아니면 읽기 화면.
        assertEquals(QuickRoute.Article("https://www.bbc.com/news/1"), QuickRoute.afterConfirm("https://www.bbc.com/news/1"))
        assertEquals(QuickRoute.Reader(long), QuickRoute.afterConfirm(long))
    }

    @Test fun tileRequestResult() {
        assertEquals("넣었어요", QuickTile.resultMessage(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED))
        assertEquals("이미 있어요", QuickTile.resultMessage(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED))
        assertEquals("안 넣었어요", QuickTile.resultMessage(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED))
        assertEquals("넣지 못했어요", QuickTile.resultMessage(StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND))
    }
}
