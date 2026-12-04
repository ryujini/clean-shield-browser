package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.3.5 (사용자 요구사항 1): **새로운 방식의 유튜브 작은 창(PiP)**.
 *
 * 기존에는 세로 모드에서 홈으로 나가면 웹 화면 전체(유튜브 상단 바·추천 목록)가 함께 축소되어
 * 영상이 작아지고, 유튜브가 `visibilityState` 를 보고 스스로 멈추기도 했습니다.
 *
 * 새 방식은 네 가지를 함께 합니다.
 *  1. 문서 시작(0ms)부터 `document.hidden`·`visibilityState`·`visibilitychange` 를 막습니다
 *     ([Scripts.YOUTUBE_VISIBLE_LOCK]).
 *  2. PiP 에 들어가는 동안 재생 중인 `<video>`(유튜브는 플레이어 상자)에 **클래스만** 붙여
 *     화면을 꽉 채웁니다([Scripts.PIP_FILL]). 나올 때 클래스만 떼면 원래 화면이 돌아옵니다
 *     ([Scripts.PIP_UNFILL]).
 *  3. `onPause` 에서 웹뷰를 재우지 않고 재생을 한 번 더 밀어 줍니다.
 *  4. 영상의 `videoWidth`·`videoHeight` 로 작은 창의 비율을 맞춥니다([PipVideo]).
 */
class PipFillV235Test {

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

    // ---------------------------------------------------------------- 1. 문서 시작 방어

    @Test
    fun theVisibilityLockRunsFromDocumentStart() {
        val js = Scripts.YOUTUBE_VISIBLE_LOCK
        assertTrue("document.hidden 을 잠급니다", js.contains("define('hidden', true)"))
        assertTrue("visibilityState 도 잠급니다", js.contains("define('visibilityState', false)"))
        assertTrue("webkit 판도 함께", js.contains("define('webkitVisibilityState', false)"))
        assertTrue("숨김 사건을 막습니다", js.contains("mute('visibilitychange')"))
        assertTrue("pagehide 도 막습니다", js.contains("mute('pagehide')"))
        assertTrue("blur 도 막습니다", js.contains("mute('blur')"))
        assertTrue("유튜브 문서에서만 돕니다", js.contains("youtube\\.com${'$'}"))
        assertTrue("잠금을 켜고 끌 수 있습니다", js.contains("window.__csPipLock"))
        assertTrue("두 번 걸리지 않습니다", js.contains("window.__csVisLockReady"))
    }

    @Test
    fun theLockIsInstalledAsADocumentStartScript() {
        val start = activity.indexOf("private fun installVisibilityLock(")
        assertTrue(start >= 0)
        val body = activity.substring(start, activity.indexOf("private fun removeVisibilityLock(", start))
        assertTrue("문서 시작 스크립트로 겁니다", body.contains("WebViewCompat.addDocumentStartJavaScript"))
        assertTrue("모든 프레임에 겁니다", body.contains("setOf(\"*\")"))
        assertTrue("두 스위치가 모두 꺼져 있으면 걸지 않습니다", body.contains("if (!pipOn && !backgroundPlayOn) return"))
        assertTrue("이미 걸린 것을 먼저 걷어 냅니다", body.contains("removeVisibilityLock(tab)"))
    }

    @Test
    fun theLockIsTiedToTheSwitchesAndTidyUp() {
        assertTrue("탭을 만들 때 겁니다", activity.contains("installVisibilityLock(target)"))
        assertTrue("탭을 닫을 때 걷어 냅니다", activity.contains("removeVisibilityLock(closing)"))
        assertTrue("앱이 꺼질 때 걷어 냅니다", activity.contains("for (tab in tabs) removeVisibilityLock(tab)"))
        // PiP 스위치를 바꾸면 남은 탭에 다시 겁니다(스위치 설명에서 반드시 곧바로 뒤에 나와야 합니다).
        val switchStart = activity.indexOf("\"동영상 작은 창(PiP)\"")
        assertTrue("PiP 스위치를 찾지 못했습니다", switchStart >= 0)
        val switchBody = activity.substring(switchStart, minOf(activity.length, switchStart + 700))
        assertTrue("PiP 스위치를 바꾸면 다시 겁니다", switchBody.contains("installVisibilityLock(tab)"))
        assertTrue("끄면 씌어 있던 CSS 도 걷습니다", switchBody.contains("if (!on) unfillPageForPip()"))
    }

    @Test
    fun lockingIsJustOneLineOfScript() {
        assertTrue("켤 수 있습니다", Scripts.pipVisibility(true).contains("window.__csPipLock.on=true"))
        assertTrue("끌 수 있습니다", Scripts.pipVisibility(false).contains("window.__csPipLock.on=false"))
        assertTrue("잠금이 없으면 만들어 둡니다", Scripts.pipVisibility(true).contains("window.__csPipLock={on:false}"))
    }

    @Test
    fun theYouTubeScriptRespectsTheSameLock() {
        val js = Scripts.youtube(backgroundPlay = false)
        assertTrue("유튜브 스크립트도 잠금을 봅니다", js.contains("function pipLocked()"))
        assertTrue("visibilitychange 도 잠금을 봅니다", js.contains("if(!bg.on && !pipLocked()) return;"))
        assertTrue("잠금이 켜져 있으면 '보이는 중'", js.contains("if(bg.on || pipLocked())"))
    }

    // ---------------------------------------------------------------- 2. 영상만 꽉 채우기

    @Test
    fun theFillCssGluesTheVideoToTheScreen() {
        val js = Scripts.PIP_FILL
        assertTrue("position:fixed", js.contains("position:fixed !important"))
        assertTrue("inset:0", js.contains("inset:0 !important"))
        assertTrue("가로 100vw", js.contains("width:100vw !important"))
        assertTrue("세로 100vh", js.contains("height:100vh !important"))
        assertTrue("검은 바탕", js.contains("background:#000 !important"))
        assertTrue("맨 위 층", js.contains("z-index:2147483647 !important"))
        assertTrue("페이지 스크롤을 막습니다", js.contains("html.jini-pip-root,body.jini-pip-root{overflow:hidden"))
        assertTrue("스타일은 클래스로만 씌웁니다", js.contains("jini-pip-fill"))
        assertFalse("사이트의 인라인 스타일을 덮어쓰지 않습니다", js.contains("setAttribute('style'"))
    }

    @Test
    fun theFillTargetsThePlayingVideoAndTheYouTubePlayerBox() {
        val js = Scripts.PIP_FILL
        assertTrue("재생 중인 영상만", js.contains("c.paused||c.ended"))
        assertTrue("화면에 보이는 크기인지 봅니다", js.contains("clientWidth"))
        assertTrue("유튜브는 플레이어 상자", js.contains(".html5-video-player"))
        assertTrue("같은 출처 iframe 도 펼칩니다", js.contains("frameElement"))
        assertTrue("조상의 갇힘을 풉니다", js.contains("jini-pip-free"))
        assertTrue("영상 비율을 돌려줍니다", js.contains("'F|'+(v.videoWidth||0)+'x'+(v.videoHeight||0)"))
    }

    @Test
    fun theUnfillRemovesOnlyWhatWeAdded() {
        val js = Scripts.PIP_UNFILL
        assertTrue("씌운 클래스를 걷습니다", js.contains("classList.remove('jini-pip-fill')"))
        assertTrue("조상 클래스도 걷습니다", js.contains("classList.remove('jini-pip-free')"))
        assertTrue("html·body 클래스도 걷습니다", js.contains("classList.remove('jini-pip-root')"))
        assertTrue("심은 스타일 상자도 지웁니다", js.contains("getElementById('__cs_pip_fill')"))
        assertFalse("사이트 스타일을 되돌리려 들지 않습니다", js.contains("setAttribute('style'"))
    }

    @Test
    fun theFillIsAppliedOnEntryAndRemovedOnExit() {
        val enter = activity.substring(activity.indexOf("private fun enterPip()"), activity.indexOf("private fun fillPageForPip()"))
        assertTrue("진입 직전에 씌웁니다", enter.contains("fillPageForPip()"))
        val fill = activity.substring(activity.indexOf("private fun fillPageForPip()"), activity.indexOf("private fun updatePipAspect()"))
        assertTrue("웹 전체화면에서는 건드리지 않습니다", fill.contains("if (customView != null || fullscreenHolder != null) return"))
        assertTrue("페이지 스크립트", fill.contains("Scripts.PIP_FILL"))
        assertTrue("읽은 비율을 적어 둡니다", fill.contains("pageVideoAspect = size.ratio"))

        val mode = activity.substring(
            activity.indexOf("override fun onPictureInPictureModeChanged"),
            activity.indexOf("private fun applyPipChrome")
        )
        assertTrue("들어갈 때 잠금을 켭니다", mode.contains("setPageVisibilityLock(true)"))
        assertTrue("나올 때 클래스를 걷습니다", mode.contains("unfillPageForPip()"))
        assertTrue("나올 때 잠금도 끕니다", mode.contains("setPageVisibilityLock(false)"))
        assertTrue("나올 때 배경 재생은 사용자가 고른 값으로", mode.contains("Scripts.bgToggle(backgroundPlayOn)"))
    }

    // ---------------------------------------------------------------- 3. 진입 중 멈추지 않게

    @Test
    fun theWebViewIsNotPausedInTheSmallWindow() {
        val start = activity.indexOf("override fun onPause()")
        val body = activity.substring(start, activity.indexOf("override fun onResume()", start))
        assertTrue("작은 창에서는 웹뷰를 재우지 않습니다", body.contains("val pipNow = inPip || isInPipNow()"))
        assertTrue("작은 창이면 살려 둡니다", body.contains("val keepAlive = pipNow ||"))
        assertTrue("살려 두는 쪽은 재생 유지", body.contains("tab.onResume()"))
        assertTrue("타이머도 살립니다", body.contains("tab.resumeTimers()"))
        assertTrue("재생을 한 번 더 밀어 줍니다", body.contains("Scripts.PIP_RESUME"))
        assertTrue(
            "웹뷰 정지는 살려 두지 않을 때만",
            body.contains("} else {\n            for (tab in tabs) {\n                try {\n                    tab.onPause()")
        )
    }

    // ---------------------------------------------------------------- 4. 비율

    @Test
    fun theWindowShapeFollowsTheVideo() {
        assertEquals(16f / 9f, PipVideo.clampRatio(0f), 0.0001f)
        assertEquals(9f / 16f, PipVideo.clampRatio(9f / 16f), 0.0001f)
        assertEquals(9, PipVideo.rationalHeight(16f / 9f))
        assertEquals(28, PipVideo.rationalHeight(9f / 16f))
        assertTrue("너무 좁은 비율은 다듬습니다", PipVideo.clampRatio(0.1f) >= PipVideo.MIN_RATIO)
        assertTrue("너무 넓은 비율도 다듬습니다", PipVideo.clampRatio(5f) <= PipVideo.MAX_RATIO)
    }

    @Test
    fun videoSizeIsReadFromThePageReplies() {
        val fill = PipVideo.parseFill("F|1920x1080")
        assertNotNull(fill)
        assertEquals(1920, fill!!.width)
        assertEquals(1080, fill.height)
        assertEquals(16f / 9f, fill.ratio, 0.0001f)
        assertNull("영상을 못 찾았을 때", PipVideo.parseFill(""))
        assertNull("0 크기는 무시합니다", PipVideo.parseFill("F|0x0"))
        assertNull(PipVideo.parseFill(null))

        val portrait = PipVideo.parsePortrait("P:1080:1920")
        assertNotNull(portrait)
        assertEquals(9f / 16f, portrait!!.ratio, 0.0001f)
        assertNull("광고일 때", PipVideo.parsePortrait("A"))
        assertNull("재생 중이 아닐 때", PipVideo.parsePortrait(""))
    }

    @Test
    fun theBarPollPassesTheVideoSizeOn() {
        val js = Scripts.PORTRAIT_VIDEO_PLAYING
        assertTrue("영상 크기를 함께 돌려줍니다", js.contains("'P:'+(v.videoWidth||0)+':'+(v.videoHeight||0)"))
        assertTrue("바가 그 값을 적어 둡니다", activity.contains("PipVideo.parsePortrait(reply)?.let { pageVideoAspect = it.ratio }"))
    }
}
