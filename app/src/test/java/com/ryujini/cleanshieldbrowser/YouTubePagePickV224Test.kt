package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 어느 유튜브 주소가 "재생 페이지" 인지 가리는 규칙 (v2.2.4 → v2.3.4 정리).
 *
 * v2.2.4 때는 이 규칙으로 **앱이 HTML 을 대신 받아 고쳤습니다**([YouTubePage]). v2.3.4 에서 그
 * 방식을 걷어 내고 문서 시작(0ms) 스크립트로 바꾸면서, HTML 을 다시 받는 통로는 사라졌습니다.
 * 규칙 자체는 그대로 남아 앱의 여러 곳에서 "유튜브 재생 페이지인가"를 가리는 데 씁니다.
 *  - 참: `youtube.com/watch?v=…`, `m.youtube.com/watch`, `youtube.com/shorts/…`
 *  - 거짓: 첫 화면(피드), 재생 정보 API(`/youtubei/v1/player`), 영상 바이트(googlevideo), 이미지,
 *          임베드 주소, 다른 사이트
 */
class YouTubePagePickV224Test {

    @Test
    fun watchAndShortsPagesArePlaybackPages() {
        assertTrue(AdBlocker.isYouTubePageDocument("https://www.youtube.com/watch?v=abc123"))
        assertTrue(AdBlocker.isYouTubePageDocument("https://m.youtube.com/watch?v=abc123&t=10"))
        assertTrue(AdBlocker.isYouTubePageDocument("https://youtube.com/shorts/xyz"))
    }

    @Test
    fun theHomeFeedIsLeftToThePageItself() {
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
    fun theHtmlRewritePathIsGoneInV234() {
        val main = java.io.File(
            listOf(
                java.io.File("src/main"),
                java.io.File("app/src/main")
            ).first { it.isDirectory },
            "java/com/ryujini/cleanshieldbrowser/MainActivity.kt"
        ).readText()
        assertFalse("HTML 을 다시 받아 고치던 호출이 남으면 안 됩니다", main.contains("YouTubePage."))
        assertFalse("유튜브 HTML 손질을 가로채면 안 됩니다", main.contains("shouldServe("))
    }
}
