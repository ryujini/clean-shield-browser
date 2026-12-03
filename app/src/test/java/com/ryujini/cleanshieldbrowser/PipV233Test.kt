package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.3.3: 다시 만든 **동영상 작은 창(PiP)** 과 설정 스위치 확인.
 *
 * 사용자 지시: 꼬여 있던 PiP 코드를 전부 걷어 내고, 설정 스위치([MainActivity] 의 `pipOn`)로
 * 켜고 끄는 **단순한** PiP 를 처음부터 다시 만든다.
 *  - 스위치 OFF → 홈으로 나가도 절대 진입하지 않음
 *  - 스위치 ON → 전체화면 영상이거나 페이지 `<video>` 가 재생 중일 때만 진입
 *  - 작은 창에서는 브라우저 바를 숨기고, 돌아오면 되돌림
 *
 * 화면을 실제로 띄우는 테스트는 이 환경에서 너무 무거워, 약속한 자리가 소스에 있는지 확인합니다.
 */
class PipV233Test {

    private val main: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private fun read(relative: String): String = File(main, relative).readText()

    /** 주석을 뺀 코드만 남깁니다(설명 속 '숨깁니다' 같은 말에 흔들리지 않게). */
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

    @Test
    fun manifestAllowsPictureInPicture() {
        assertTrue(read("AndroidManifest.xml").contains("android:supportsPictureInPicture=\"true\""))
    }

    @Test
    fun settingSwitchExistsAndIsSaved() {
        assertTrue("설정 스위치", activity.contains("\"동영상 작은 창(PiP)\""))
        assertTrue("저장", activity.contains("save(\"pip\", on)"))
        assertTrue("앱을 다시 켜도 유지", activity.contains("getBoolean(\"pip\", true)"))
        assertTrue("스위치 값을 들고 있습니다", activity.contains("private var pipOn = true"))
    }

    @Test
    fun switchOffNeverEntersPip() {
        val start = activity.indexOf("private fun tryEnterPip()")
        assertTrue(start >= 0)
        val body = activity.substring(start, minOf(activity.length, start + 1200))
        assertTrue("스위치를 가장 먼저 봅니다", body.trimStart().substringAfter("{\n").trimStart().startsWith("if (!pipOn) return"))
        assertTrue("진입은 한 곳에서만", body.contains("enterPip()"))
    }

    @Test
    fun onlyPlayingVideoEntersPip() {
        val start = activity.indexOf("private fun tryEnterPip()")
        val body = activity.substring(start, minOf(activity.length, start + 1600))
        assertTrue("웹 전체화면", body.contains("customView != null"))
        assertTrue("앱 안 재생 창", body.contains("player.isPlaying()"))
        assertTrue("페이지 안의 재생 중 영상", body.contains("Scripts.PIP_PLAYING"))
    }

    @Test
    fun pipEntryUsesCleanParams() {
        val start = activity.indexOf("private fun enterPip()")
        assertTrue(start >= 0)
        val body = activity.substring(start, minOf(activity.length, start + 900))
        assertTrue("표준 API", body.contains("enterPictureInPictureMode(params)"))
        assertTrue("비율 지정", body.contains("setAspectRatio(Rational(16, height))"))
        assertTrue("비율은 0.42~2.39 안으로", body.contains("coerceIn(7, 38)"))
    }

    @Test
    fun pipHidesAndRestoresBrowserChrome() {
        val start = activity.indexOf("private fun applyPipChrome(")
        assertTrue(start >= 0)
        val body = activity.substring(start, minOf(activity.length, start + 1800))
        assertTrue("주소창 숨김", body.contains("topBar.visibility = View.GONE"))
        assertTrue("툴바 숨김", body.contains("bottomBar.visibility = View.GONE"))
        assertTrue("진행 막대 숨김", body.contains("progressBar.visibility = View.GONE"))
        assertTrue("돌아오면 다시 보임", body.contains("topBar.visibility = View.VISIBLE"))
        assertTrue("돌아오면 툴바도", body.contains("bottomBar.visibility = View.VISIBLE"))
        val modeStart = activity.indexOf("override fun onPictureInPictureModeChanged(")
        assertTrue(modeStart >= 0)
        val mode = activity.substring(modeStart, minOf(activity.length, modeStart + 1400))
        assertTrue("들어갈 때 숨김", mode.contains("applyPipChrome(true)"))
        assertTrue("나올 때 복원", mode.contains("applyPipChrome(false)"))
        assertTrue("영상이 멈추지 않게 탭을 깨웁니다", mode.contains("resumeTimers()"))
    }

    @Test
    fun oldPipPiecesStayGone() {
        assertFalse("페이지를 고정하던 스크립트", Scripts.PIP_PLAYING.contains("fixed"))
        assertFalse("PIP_KEEP 를 다시 만들지 않았습니다", activity.contains("PIP_KEEP"))
        assertFalse("PiP 전용 깃발을 다시 만들지 않았습니다", activity.contains("PIP_ENTER"))
        assertFalse("PiP 배율 맞춤을 다시 만들지 않았습니다", activity.contains("setPipMode"))
    }

    @Test
    fun inlineVideoPollOnlyCountsARealPlayingVideo() {
        val js = Scripts.PIP_PLAYING
        assertTrue(js.contains("v.paused"))
        assertTrue(js.contains("return 'P'"))
        assertTrue("크기를 봅니다", js.contains("clientWidth") && js.contains("clientHeight"))
    }
}
