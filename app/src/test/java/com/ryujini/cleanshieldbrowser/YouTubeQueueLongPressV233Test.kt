package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.3.3: 세로 모드에서 유튜브 영상 제목을 꾹 눌러도 대기열 메뉴가 안 뜨던 문제.
 *
 * 원인은 두 가지였습니다.
 *  1. 제목 글자를 꾹 누르면 WebView 의 글자 선택이 먼저 시작되며 `touchcancel` 이 와서,
 *     [Scripts.PEEK] 의 500ms 타이머가 지워졌습니다(메뉴가 아예 안 뜸).
 *  2. `m.youtube.com` 카드(`ytm-video-with-context-renderer` 등)는 제목이 `<a href="/watch...">`
 *     **바깥**에 있어, 누른 요소의 조상만 훑어서는 영상 링크를 못 찾았습니다.
 *
 * 고친 자리가 소스에 그대로 있는지 글자로 확인합니다.
 */
class YouTubeQueueLongPressV233Test {

    private val main: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private val activity: String by lazy {
        File(main, "java/com/ryujini/cleanshieldbrowser/MainActivity.kt").readText()
    }

    @Test
    fun holdTimerFiresBeforeTextSelectionStealsIt() {
        assertTrue("꾹 누르기 시작을 400ms 로 당겼습니다", Scripts.PEEK.contains("var START = 400"))
    }

    @Test
    fun touchcancelStillOpensTheQueueMenu() {
        val start = Scripts.PEEK.indexOf("document.addEventListener('touchcancel'")
        assertTrue("touchcancel 처리", start >= 0)
        val body = Scripts.PEEK.substring(start, minOf(Scripts.PEEK.length, start + 700))
        assertTrue("취소하지 않고 대기열 메뉴를 확정합니다", body.contains("openQueue()"))
        assertTrue("그 밖의 경우만 정리합니다", body.contains("call0('peekCancel')"))
    }

    @Test
    fun youtubeCardTitleFindsTheWatchLink() {
        val js = Scripts.YOUTUBE_QUEUE
        for (selector in listOf(
            "ytm-video-with-context-renderer",
            "ytm-compact-video-renderer",
            "ytm-rich-item-renderer",
            "yt-lockup-view-model"
        )) {
            assertTrue("카드 선택자: " + selector, js.contains(selector))
        }
        assertTrue("카드 안의 /watch 링크를 찾습니다", js.contains("a[href*=\"/watch\"]"))
        assertTrue("쇼츠도 찾습니다", js.contains("a[href*=\"/shorts/\"]"))
        assertTrue("PEEK 도 이 함수를 씁니다", js.contains("anchorOf: anchorOf"))
    }

    @Test
    fun cardsDoNotStartTextSelection() {
        assertTrue(
            "카드 글자는 선택하지 않습니다",
            Scripts.YOUTUBE_QUEUE.contains("-webkit-user-select:none !important")
        )
        assertTrue("브라우저 기본 메뉴도 막습니다", Scripts.YOUTUBE_QUEUE.contains("contextmenu"))
        assertTrue(Scripts.YOUTUBE_QUEUE.contains("e.preventDefault"))
    }

    @Test
    fun appLongPressOpensTheMenuOnYouTube() {
        assertTrue("앱의 길게 누르기가 유튜브를 먼저 봅니다", activity.contains("Scripts.YT_QUEUE_LONG_PRESS"))
        assertTrue(
            "영상 카드 자리에서 대기열 메뉴를 엽니다",
            Scripts.YT_QUEUE_LONG_PRESS.contains("__csYtQueue.longPress")
        )
    }

    @Test
    fun lastTouchPointIsRemembered() {
        assertTrue("손가락 자리를 기억합니다", Scripts.YOUTUBE_QUEUE.contains("window.__csLastTouch"))
        assertTrue("그 자리의 요소를 찾습니다", Scripts.YOUTUBE_QUEUE.contains("elementFromPoint"))
    }
}
