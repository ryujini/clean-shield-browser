package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 어느 유튜브 응답을 앱이 대신 받아 광고를 지울지 고르는 규칙 (v2.2.4, 요구사항 3).
 *
 * 잘못 고르면 재생이 망가지므로, **재생 페이지 문서 하나**만 넘깁니다.
 *  - 넘김: `youtube.com/watch?v=…`, `m.youtube.com/watch`, `youtube.com/shorts/…`, `m.youtube.com/`
 *  - 넘기지 않음: 재생 정보 API(`/youtubei/v1/player`), 영상 바이트(googlevideo), 이미지, 다른 사이트
 */
class YouTubePagePickV224Test {

    @Test
    fun watchAndShortsPagesAreRewritten() {
        assertTrue(AdBlocker.isYouTubePageDocument("https://www.youtube.com/watch?v=abc123"))
        assertTrue(AdBlocker.isYouTubePageDocument("https://m.youtube.com/watch?v=abc123&t=10"))
        assertTrue(AdBlocker.isYouTubePageDocument("https://youtube.com/shorts/xyz"))
    }

    @Test
    fun theHomeFeedIsLeftToThePageItself() {
        // 첫 화면(피드)은 SPA 로 계속 다시 그려져, 통째로 손대면 오히려 깨질 수 있습니다.
        // 거기 광고는 페이지가 시작된 뒤 심는 CSS 가 막습니다.
        assertFalse(AdBlocker.isYouTubePageDocument("https://m.youtube.com/"))
        assertFalse(AdBlocker.isYouTubePageDocument("https://www.youtube.com/"))
    }

    @Test
    fun playbackAndAssetsAreNeverTouched() {
        assertFalse(AdBlocker.isYouTubePageDocument("https://www.youtube.com/youtubei/v1/player?key=x"))
        assertFalse(AdBlocker.isYouTubePageDocument("https://rr1---sn-abc.googlevideo.com/videoplayback?id=1"))
        assertFalse(AdBlocker.isYouTubePageDocument("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertFalse(AdBlocker.isYouTubePageDocument("https://www.youtube.com/embed/abc"))
        assertFalse(AdBlocker.isYouTubePageDocument("https://www.google.com/search?q=youtube"))
        assertFalse(AdBlocker.isYouTubePageDocument(""))
    }

    @Test
    fun onlyMainFrameGetRequestsAreServed() {
        val watch = "https://m.youtube.com/watch?v=abc"
        assertTrue(YouTubePage.shouldServe(watch, "GET", true, true))
        assertFalse("광고 차단이 꺼져 있으면 그대로 둡니다", YouTubePage.shouldServe(watch, "GET", true, false))
        assertFalse("POST 는 건드리지 않습니다", YouTubePage.shouldServe(watch, "POST", true, true))
        assertFalse("iframe 안의 요청은 건드리지 않습니다", YouTubePage.shouldServe(watch, "GET", false, true))
        assertFalse(
            "재생 정보 API 는 v2.2.3 처럼 스크립트가 지웁니다",
            YouTubePage.shouldServe("https://www.youtube.com/youtubei/v1/player", "GET", true, true)
        )
    }

    @Test
    fun onlyHtmlResponsesAreRewritten() {
        assertEquals("text/html", YouTubePage.htmlMime("text/html; charset=utf-8"))
        assertEquals("text/html", YouTubePage.htmlMime(null))
        assertEquals("", YouTubePage.htmlMime("application/json"))
        assertEquals("", YouTubePage.htmlMime("video/mp4"))
    }
}
