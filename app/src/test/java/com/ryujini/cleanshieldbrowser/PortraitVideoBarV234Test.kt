package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 세로 모드 영상 플로팅 바의 표시 규칙 (v2.3.4, 사용자 지시).
 *
 * 화면에 띄울지·닫아 둔 영상인지·어떤 단추를 누를 수 있는지를 Android 뷰 없이 판단하는 부분을
 * 글자로 고정합니다. 화면을 만드는 일은 [MainActivity] 가 합니다.
 */
class PortraitVideoBarV234Test {

    @Test
    fun onlyInPortraitOnARealPageWithNoFullscreen() {
        assertTrue(PortraitVideoBar.eligible(true, false, false, false, false))
        assertFalse("가로에서는 띄우지 않습니다", PortraitVideoBar.eligible(false, false, false, false, false))
        assertFalse("첫 화면에서는 띄우지 않습니다", PortraitVideoBar.eligible(true, true, false, false, false))
        assertFalse("전체 화면에서는 띄우지 않습니다", PortraitVideoBar.eligible(true, false, true, false, false))
        assertFalse("꽉 찬 화면에서는 띄우지 않습니다", PortraitVideoBar.eligible(true, false, false, true, false))
        assertFalse("재생 창이 떠 있으면 띄우지 않습니다", PortraitVideoBar.eligible(true, false, false, false, true))
    }

    @Test
    fun showsWhenAVideoPlaysOrAStreamWasCaught() {
        assertTrue("페이지 안에서 재생 중", PortraitVideoBar.shouldShow(playing = true, hasStream = false))
        assertTrue("cross-origin iframe(티비몬)처럼 잡힌 스트림만 있을 때", PortraitVideoBar.shouldShow(playing = false, hasStream = true))
        assertFalse("아무 영상도 없을 때", PortraitVideoBar.shouldShow(playing = false, hasStream = false))
    }

    @Test
    fun playerAndDownloadNeedACaughtStream() {
        assertFalse("내장 플레이어는 잡힌 스트림이 있어야 누릅니다", PortraitVideoBar.enabled(PortraitVideoBar.Action.PLAYER, canPlay = false, canDownload = false))
        assertFalse("다운로드도 잡힌 스트림이 있어야 누릅니다", PortraitVideoBar.enabled(PortraitVideoBar.Action.DOWNLOAD, canPlay = false, canDownload = false))
        assertTrue(PortraitVideoBar.enabled(PortraitVideoBar.Action.PLAYER, canPlay = true, canDownload = true))
        assertTrue(PortraitVideoBar.enabled(PortraitVideoBar.Action.DOWNLOAD, canPlay = false, canDownload = true))
        assertTrue("전체 화면은 늘 누를 수 있습니다", PortraitVideoBar.enabled(PortraitVideoBar.Action.FULLSCREEN, false, false))
        assertTrue("꽉 찬 화면은 늘 누를 수 있습니다", PortraitVideoBar.enabled(PortraitVideoBar.Action.CINEMA, false, false))
        assertTrue("닫기는 늘 누를 수 있습니다", PortraitVideoBar.enabled(PortraitVideoBar.Action.CLOSE, false, false))
    }

    @Test
    fun theBarCarriesFiveIcons() {
        val glyphs = PortraitVideoBar.ACTIONS.map { it.glyph }
        assertEquals(listOf("⛶", "🎬", "▶", "⬇", "✕"), glyphs)
        assertEquals(5, PortraitVideoBar.ACTIONS.size)
    }

    @Test
    fun theSameVideoGetsTheSameKey() {
        val a = PortraitVideoBar.key("https://m.youtube.com/watch?v=abc&t=35", null)
        val b = PortraitVideoBar.key("https://m.youtube.com/watch?v=abc&t=90#comments", null)
        assertEquals("재생 위치만 다른 같은 영상은 같은 열쇠", a, b)
        assertFalse(
            "다른 영상은 다른 열쇠",
            PortraitVideoBar.key("https://m.youtube.com/watch?v=abc", null) ==
                PortraitVideoBar.key("https://m.youtube.com/watch?v=def", null)
        )
        assertEquals("둘 다 비면 빈 열쇠", "", PortraitVideoBar.key("", null))
    }

    @Test
    fun closingSticksToThatVideoOnly() {
        val page = "https://m.youtube.com/watch?v=abc"
        val stream = "https://cdn.example.com/a.mp4"
        val dismissed = PortraitVideoBar.key(page, stream)
        assertTrue("닫은 그 영상에서는 다시 뜨지 않습니다", PortraitVideoBar.isDismissed(dismissed, page, stream))
        assertFalse(
            "같은 페이지의 다른 영상으로 가면 다시 뜨지 않습니다",
            PortraitVideoBar.isDismissed(dismissed, page, "https://cdn.example.com/b.mp4")
        )
        assertFalse(
            "새 페이지로 가면 다시 뜹니다",
            PortraitVideoBar.isDismissed(dismissed, "https://m.youtube.com/watch?v=def", null)
        )
    }

    @Test
    fun closingBeforeAStreamIsCaughtStillHoldsOnThatPage() {
        val page = "https://tvmon1.com/player"
        val dismissed = PortraitVideoBar.key(page, null)
        assertTrue(
            "스트림이 잡히기 전에 닫아도 그 페이지에서는 닫힌 채로 둡니다",
            PortraitVideoBar.isDismissed(dismissed, page, "https://cdn.example.com/late.m3u8")
        )
        assertFalse("닫은 적이 없으면 뜹니다", PortraitVideoBar.isDismissed(null, page, null))
    }

    @Test
    fun urlCleaningDropsFragmentAndPlaybackPosition() {
        assertEquals("https://a.com/v", PortraitVideoBar.cleanUrl("https://a.com/v#x"))
        assertEquals("https://a.com/v?id=1", PortraitVideoBar.cleanUrl("https://a.com/v?id=1&t=10&utm_source=x"))
        assertEquals("https://a.com/v", PortraitVideoBar.cleanUrl("https://a.com/v?start=5"))
        assertEquals("", PortraitVideoBar.cleanUrl("   "))
    }
}
