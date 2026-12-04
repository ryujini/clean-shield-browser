package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.3.5 (사용자 요구사항 2): 오른쪽 **세로 영상 플로팅 바 다섯 단추 정밀 점검**.
 *
 * 사용자 제보: "플로팅 바 전체화면(⛶) 눌러도 아무 동작 안 하고, 플로팅 버튼들 다 동작 안 하는
 * 것 같다." 원인은 세 가지였습니다.
 *  1. 나중에 붙은 탭(WebView)이 바를 덮어 터치가 웹뷰로 갔습니다 → 보일 때마다 [bringToFront].
 *  2. `⛶` 는 손짓 없이 `requestFullscreen()` 만 불러 WebView 가 거절했습니다
 *     → 전체화면 단추 자리에 **진짜 터치**(DOWN→UP)를 보냅니다([BarTouch]).
 *  3. `▶`·`⬇` 는 흐리게만 두고 눌리지도, 안내도 없었습니다 → 누르면 이유를 알려 줍니다.
 */
class PortraitBarV235Test {

    private val main: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private fun read(relative: String): String = File(main, relative).readText()

    private fun codeOnly(source: String): String {
        val kept = ArrayList<String>()
        var inBlock = false
        for (line in source.lines()) {
            val trimmed = line.trim()
            when {
                inBlock -> if (trimmed.contains("*/")) inBlock = false
                trimmed.startsWith("/*") -> if (!trimmed.contains("*/")) inBlock = true
                trimmed.startsWith("*") -> Unit
                trimmed.startsWith("//") -> Unit
                else -> kept.add(line)
            }
        }
        return kept.joinToString("\n")
    }

    private val activity: String by lazy {
        codeOnly(read("java/com/ryujini/cleanshieldbrowser/MainActivity.kt"))
    }

    private fun code(start: String, end: String): String {
        val from = activity.indexOf(start)
        assertTrue("$start 를 찾지 못했습니다", from >= 0)
        val to = activity.indexOf(end, from)
        assertTrue("$end 를 찾지 못했습니다", to > from)
        return activity.substring(from, to)
    }

    // ---------------------------------------------------------------- 터치가 가리지 않게

    @Test
    fun theBarIsRaisedAboveTheWebViewEveryTimeItShows() {
        val body = code("private fun showPortraitVideoBar()", "private fun hidePortraitVideoBar()")
        assertTrue("보일 때마다 맨 위로 올립니다", body.contains("bar.bringToFront()"))
        val created = code("private fun ensurePortraitBar()", "private fun barButton(")
        assertTrue("바 자체가 누름을 받습니다", created.contains("isClickable = true"))
        assertTrue("포커스도 받습니다", created.contains("isFocusable = true"))
        assertTrue("단추가 잘리지 않습니다", created.contains("clipChildren = false"))
    }

    @Test
    fun aNewTabDoesNotCoverTheBar() {
        assertTrue("탭을 바꿀 때", code("private fun switchTab(", "private fun captureThumbnail(").contains("portraitBar?.bringToFront()"))
        assertTrue("새 탭을 열 때", code("private fun openNewTab(", "private fun closeTab(").contains("portraitBar?.bringToFront()"))
    }

    // ---------------------------------------------------------------- ⛶ 진짜 터치

    @Test
    fun theFullscreenButtonIsTappedForReal() {
        val body = code("private fun aimAtFullscreenButton(", "private fun fallbackToCinemaForFullscreen()")
        assertTrue("페이지에서 단추 자리를 물어봅니다", body.contains("Scripts.FULLSCREEN_BUTTON"))
        assertTrue("보이면 그 자리를 칩니다", body.contains("tapWebView(tab, aim.fx, aim.fy)"))
        assertTrue("숨어 있으면 컨트롤을 띄우고 다시 찾습니다", body.contains("Scripts.PIP_SHOW_CONTROLS"))
        assertTrue("그래도 안 되면 영상을 톡 치고 한 번 더", body.contains("aimAtFullscreenButton(tab, attempt + 1)"))
        assertTrue("톡 쳐서 멈췄으면 재생을 되살립니다", body.contains("Scripts.PIP_RESUME"))
        assertTrue("광고면 광고를 키우지 않습니다", body.contains("BarTouch.Kind.AD"))
        assertTrue("못 찾으면 꽉 찬 화면으로 대신합니다", body.contains("fallbackToCinemaForFullscreen()"))

        val tap = code("private fun dispatchTap(", "private fun restorePortraitBarAfterFailure()")
        assertTrue("손가락을 누릅니다", tap.contains("MotionEvent.ACTION_DOWN"))
        assertTrue("손가락을 띄웁니다", tap.contains("MotionEvent.ACTION_UP"))
        assertTrue("진짜 이벤트로 보냅니다", tap.contains("target.dispatchTouchEvent("))
    }

    @Test
    fun theFullscreenScriptFindsTheRealButton() {
        val js = Scripts.FULLSCREEN_BUTTON
        assertTrue("유튜브 전체화면 단추", js.contains("button.ytp-fullscreen-button"))
        assertTrue("한국어 이름", js.contains("전체 화면"))
        assertTrue("영어 이름", js.contains("Fullscreen"))
        assertTrue("컨트롤이 숨었는지 봅니다", js.contains("ytp-autohide"))
        assertTrue("일반 video 는 오른쪽 아래", js.contains("v.controls"))
        assertTrue("화면 비율로 알려 줍니다", js.contains("visualViewport"))
        assertTrue("광고는 따로 알립니다", js.contains("return 'A'"))

        val reveal = Scripts.PIP_SHOW_CONTROLS
        assertTrue("감춤 클래스를 걷어 컨트롤을 띄웁니다", reveal.contains("remove('ytp-autohide')"))
        assertTrue("마우스 움직임을 보냅니다", reveal.contains("'mousemove'"))
        assertFalse("재생을 건드리지 않습니다", reveal.contains(".play()") || reveal.contains(".pause()"))
    }

    @Test
    fun theAimParserReadsEveryReply() {
        val button = BarTouch.parse("B|0.930|0.940")
        assertEquals(BarTouch.Kind.BUTTON, button.kind)
        assertEquals(0.93f, button.fx, 0.001f)
        assertEquals(0.94f, button.fy, 0.001f)

        assertEquals(BarTouch.Kind.REVEAL, BarTouch.parse("H|0.5|0.4").kind)
        assertEquals(BarTouch.Kind.CORNER, BarTouch.parse("V|0.9|0.9").kind)
        assertEquals(BarTouch.Kind.AD, BarTouch.parse("A").kind)
        assertEquals(BarTouch.Kind.NONE, BarTouch.parse("").kind)
        assertEquals(BarTouch.Kind.NONE, BarTouch.parse("이상한 값").kind)

        val point = BarTouch.point(0.5f, 0.25f, 1000, 2000)
        assertEquals(500f, point[0], 0.5f)
        assertEquals(500f, point[1], 0.5f)
        assertEquals("가장자리로 밀지 않습니다", 0.005f, BarTouch.parse("B|-1|2").fx, 0.0001f)
    }

    // ---------------------------------------------------------------- ▶ · ⬇ 안내

    @Test
    fun anUnavailableButtonSaysWhyInsteadOfVanishing() {
        assertNull(
            "플레이할 수 있으면 안내가 없습니다",
            PortraitVideoBar.unavailableMessage(PortraitVideoBar.Action.PLAYER, canPlay = true, canDownload = true)
        )
        assertNotNull(
            "주소를 못 잡았으면 이유를 알려 줍니다",
            PortraitVideoBar.unavailableMessage(PortraitVideoBar.Action.PLAYER, canPlay = false, canDownload = false)
        )
        assertNotNull(
            "HLS 처럼 바로 못 트는 영상도 알려 줍니다",
            PortraitVideoBar.unavailableMessage(PortraitVideoBar.Action.PLAYER, canPlay = false, canDownload = true)
        )
        assertNotNull(
            "다운로드는 주소가 있어야",
            PortraitVideoBar.unavailableMessage(PortraitVideoBar.Action.DOWNLOAD, canPlay = false, canDownload = false)
        )
        assertNull(
            "전체 화면은 늘 할 일이 있습니다",
            PortraitVideoBar.unavailableMessage(PortraitVideoBar.Action.FULLSCREEN, canPlay = false, canDownload = false)
        )
        assertNull(
            "닫기도 늘 할 일이 있습니다",
            PortraitVideoBar.unavailableMessage(PortraitVideoBar.Action.CLOSE, canPlay = false, canDownload = false)
        )
    }

    @Test
    fun theBarTellsTheUserInsteadOfClosingSilently() {
        val body = code("private fun onPortraitBarTap(", "private fun requestFullscreenFromBar()")
        assertTrue("이유를 먼저 봅니다", body.contains("PortraitVideoBar.unavailableMessage(action, canPlay, canDownload)"))
        assertTrue("이유를 토스트로 보여 줍니다", body.contains("toast(blocked)"))
        assertTrue("그때는 바를 닫지 않습니다", body.indexOf("toast(blocked)") < body.indexOf("hidePortraitVideoBar()"))
        assertTrue("영상 주소를 한 번 더 찾아보게 합니다", body.contains("Scripts.VIDEO"))

        val dim = code("private fun setBarActionDim(", "private fun onPortraitBarTap(")
        assertTrue("흐리게만 두지 않고 누를 수 있게", dim.contains("button.isEnabled = true"))
        assertTrue("모양은 흐리게", dim.contains("button.alpha = if (available) 1f else 0.35f"))
    }

    @Test
    fun cinemaModeAndCloseStillWork() {
        val body = code("private fun onPortraitBarTap(", "private fun requestFullscreenFromBar()")
        assertTrue("🎬 는 꽉 찬 화면", body.contains("PortraitVideoBar.Action.CINEMA -> enterCinemaMode()"))
        assertTrue("✕ 는 닫기만", body.contains("PortraitVideoBar.Action.CLOSE -> Unit"))
        assertTrue("닫으면 그 영상에서는 다시 뜨지 않습니다", body.contains("portraitBarDismissedKey = PortraitVideoBar.key(pageUrl, item?.url)"))
    }

    @Test
    fun aFailedActionBringsTheBarBack() {
        val body = code("private fun restorePortraitBarAfterFailure()", "private fun openStreamInPlayer(")
        assertTrue("닫기 기록을 지웁니다", body.contains("portraitBarDismissedKey = null"))
        assertTrue("곧 다시 살펴봅니다", body.contains("checkPortraitVideoBar()"))

        val cinema = code("private fun enterCinemaMode()", "private fun applyCinemaBackdrop()")
        assertTrue("영상을 못 찾으면 이유를 알려 줍니다", cinema.contains("꽉 찬 화면으로 띄울 영상을 찾지 못했어요"))
        assertTrue("그리고 바를 되살립니다", cinema.contains("restorePortraitBarAfterFailure()"))
    }

    @Test
    fun theFiveButtonsAreUnchanged() {
        assertEquals(listOf("⛶", "🎬", "▶", "⬇", "✕"), PortraitVideoBar.ACTIONS.map { it.glyph })
        assertFalse("닫기는 언제나 누를 수 있습니다", PortraitVideoBar.unavailableMessage(PortraitVideoBar.Action.CLOSE, false, false) != null)
    }
}
