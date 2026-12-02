package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 유튜브 대기열의 페이지 쪽 스크립트가 앱과 맞물려 있는지 (v2.3.0, 요구사항 1·2).
 *
 * 브리지는 인수 개수가 정확히 맞아야 불리므로, 스크립트가 부르는 이름과 앱이 여는 이름이
 * 같은지 글자로 확인합니다. 또 길게 누르기(Peek)가 대기열 메뉴에 자리를 비켜 주는지,
 * 영상이 끝났을 때(`ended`) 알리는 통로가 있는지 봅니다.
 */
class YouTubeQueueScriptV225Test {

    @Test
    fun thePageScriptReportsTheEndOfAVideo() {
        val js = Scripts.YOUTUBE_QUEUE
        assertTrue("영상 끝을 감지해야 합니다", js.contains("'ended'"))
        assertTrue("앱의 ytEnded 로 알려야 합니다", js.contains("'ytEnded'"))
        assertTrue("광고가 끝난 것은 건너뜁니다", js.contains("adShowing"))
        assertTrue("한 영상에 한 번만 알립니다", js.contains("reported"))
        assertTrue("페이지 안에서 영상이 바뀌어도 다시 걸어야 합니다", js.contains("setInterval"))
        assertTrue("다음 영상 메뉴를 앱에 넘깁니다", js.contains("'ytQueueMenu'"))
        assertTrue("영상 링크만 대기열 메뉴로 보냅니다", js.contains("wants"))
    }

    @Test
    fun theLongPressHandsYoutubeVideoLinksToTheQueue() {
        val peek = Scripts.PEEK
        assertTrue("미리보기 자리에서 대기열 메뉴를 먼저 물어봅니다", peek.contains("__csYtQueue"))
        assertTrue("대기열 메뉴가 열리면 미리보기를 열지 않습니다", peek.contains("window.__csYtQueue.menu"))
    }

    @Test
    fun theNextVideoIsPlayedWithoutAFinger() {
        val js = Scripts.YT_AUTOPLAY
        assertTrue("영상을 재생합니다", js.contains("v.play()"))
        assertTrue("광고 중에는 건드리지 않습니다", js.contains("adShowing"))
        assertTrue("재생 단추도 눌러 봅니다", js.contains("ytp-large-play-button"))
        assertFalse("무한 반복하지 않습니다", js.contains("while(true)"))
    }
}
