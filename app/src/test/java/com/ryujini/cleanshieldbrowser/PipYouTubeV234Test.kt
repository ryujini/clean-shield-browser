package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 유튜브에서만 작은 창(PiP)이 잘 되지 않던 문제 (v2.3.4, 사용자 제보).
 *
 * 유튜브 모바일은 작은 창으로 바뀌며 `document.visibilityState` 가 `hidden` 이 되면 자체
 * 스크립트로 `<video>` 를 멈추거나 전체화면을 풀어 버립니다. 그래서 작은 창에 들어갈 때와
 * 들어간 직후에 배경 재생 잠금을 다시 켜고(`bgToggle(true)`), 멈춰 있으면 재생을 한 번
 * 밀어 주도록([Scripts.PIP_RESUME]) 해야 합니다. 다른 사이트에는 손대지 않습니다.
 */
class PipYouTubeV234Test {

    private val main: String by lazy {
        File(
            listOf(File("src/main"), File("app/src/main")).first { it.isDirectory },
            "java/com/ryujini/cleanshieldbrowser/MainActivity.kt"
        ).readText()
    }

    @Test
    fun enteringTheSmallWindowArmsYouTubePlayback() {
        assertTrue("들어가기 직전에 준비합니다", main.contains("pipKeepPlaying = armYouTubeForPip()"))
        val start = main.indexOf("private fun armYouTubeForPip(")
        assertTrue("준비 함수를 찾지 못했습니다", start >= 0)
        val body = main.substring(start, main.indexOf("private fun applyPipChrome", start))
        assertTrue("유튜브인지 봅니다", body.contains("isYouTubePage()"))
        assertTrue("재생 중이었을 때만 켭니다", body.contains("pipPagePlaying"))
        assertTrue(
            "배경 재생 잠금을 다시 켭니다",
            body.contains("activeTabOrNull()?.evaluateJavascript(Scripts.bgToggle(true), null)")
        )
    }

    @Test
    fun theSmallWindowPushesPlaybackAgainOnceItIsOn() {
        val start = main.indexOf("override fun onPictureInPictureModeChanged")
        assertTrue("작은 창 상태 처리를 찾지 못했습니다", start >= 0)
        val body = main.substring(start, main.indexOf("private fun applyPipChrome", start))
        assertTrue("작은 창 안에서 재생을 밀어 줍니다", body.contains("Scripts.PIP_RESUME"))
        assertTrue("배경 재생 잠금도 다시 켭니다", body.contains("Scripts.bgToggle(true)"))
        assertTrue("WebView 도 깨워 둡니다", body.contains("resumeTimers()"))
        assertTrue("나올 때 사용자가 고른 값으로 되돌립니다", body.contains("Scripts.bgToggle(backgroundPlayOn)"))
    }

    @Test
    fun theResumeScriptActuallyResumesAndKeepsTheVisibilityLock() {
        val js = Scripts.PIP_RESUME
        assertTrue("배경 재생 잠금을 켭니다", js.contains("window.__csBg.on=true"))
        assertTrue("멈춘 영상을 한 번 재생합니다", js.contains("var p=v.play()"))
        assertTrue("재생 실패는 조용히 넘깁니다", js.contains("p.catch(function(){})"))
        assertTrue("지금 상태를 돌려줍니다", js.contains("return v.paused?'p':'P'"))
        assertFalse("음소거를 마음대로 풀지 않습니다", js.contains("muted=false"))
    }

    @Test
    fun otherSitesAreLeftAlone() {
        // 페이지 영상이 재생 중인지 먼저 확인한 뒤에만 진입하므로, 멈춰 둔 영상을 되살리지 않습니다.
        assertTrue("진입 전에 재생 여부를 확인합니다", main.contains("if (decodeJsString(raw) == \"P\" && !isFinishing && !isDestroyed) {"))
        assertTrue("확인했을 때만 PipPagePlaying 을 세웁니다", main.contains("pipPagePlaying = true"))
    }
}
