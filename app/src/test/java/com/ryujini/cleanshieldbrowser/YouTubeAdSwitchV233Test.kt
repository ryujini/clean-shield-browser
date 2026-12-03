package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.3.3: `유튜브 광고 차단 · 자동 건너뛰기` 를 껐는데도 유튜브 쪽 스크립트가 광고를 계속
 * 숨기고 건너뛰던 문제의 수정 확인 (사용자 승인 수정).
 *
 * 스크립트는 스위치 값([MainActivity] 의 `ytAdBlockOn`)을 받아 [Scripts.youtube] 에 넘깁니다.
 * 꺼져 있으면 광고 숨김 CSS 를 심지 않고, 광고를 밀어 넘기지도 않습니다. 배경 재생 잠금만 남습니다.
 */
class YouTubeAdSwitchV233Test {

    private val main: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private val activity: String by lazy {
        File(main, "java/com/ryujini/cleanshieldbrowser/MainActivity.kt").readText()
    }

    @Test
    fun scriptCarriesAnAdSwitch() {
        assertFalse("치환되지 않은 자리표시자가 남으면 안 됩니다", Scripts.youtube(true, ads = true).contains("__CS_YT_AD_ON__"))
        assertTrue(Scripts.youtube(true, ads = true).contains("var ADON = true;"))
        assertTrue(Scripts.youtube(true, ads = false).contains("var ADON = false;"))
    }

    @Test
    fun adsOffStopsHidingAndSkipping() {
        val off = Scripts.youtube(true, ads = false)
        assertTrue("숨김 CSS 를 심지 않습니다", off.contains("if(!ADON) return;"))
        assertTrue("건너뛰기도 하지 않습니다", off.contains("if(!ADON) return;"))
        assertFalse("예전처럼 무조건 심지 않습니다", off.contains("var ADON = true;"))
        // 선택자 목록 자체는 스크립트 글 안에 남지만, ADON 이 false 면 쓰이지 않습니다.
        assertTrue("배경 재생 기본값은 따로 유지됩니다", off.contains("on: true"))
    }

    @Test
    fun pageInjectionUsesTheSwitch() {
        assertTrue("페이지를 그릴 때 스위치를 넘깁니다", activity.contains("Scripts.youtube(backgroundPlayOn, ads = ytAdBlockOn)"))
        // 홈 화면에서 미리 넣는 한 곳은 이미 `if (!ytAdBlockOn ...) return` 으로 막혀 있습니다.
        assertTrue(
            "미리 넣는 곳도 스위치를 봅니다",
            activity.contains("if (!ytAdBlockOn || !NetGate.allowed(this@MainActivity)) return@postDelayed")
        )
    }
}
