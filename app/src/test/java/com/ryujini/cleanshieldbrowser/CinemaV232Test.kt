package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.3.2 시네아 모드·광고 판별 확인 (사용자 실기기 제보 1).
 *
 * 가로 진입 / 광고 직후 시네아 모드가 깔끔하지 않던 문제 — 노치 자리 흰 띠, 유튜브 상단바와
 * 겹치는 ✕, 조상 컨테이너에 갇히는 영상, 광고를 키우던 문제를 스크립트가 실제로 다루는지
 * 글자로 고정합니다. (v2.3.3 에서 작은 창(PiP) 을 걷어 내며 PiP 쪽 확인은 이 파일에서 뺐습니다.)
 */
class CinemaV232Test {

    @Test
    fun cinemaModeFreesAncestorBoxes() {
        val js = Scripts.CINEMA_FILL
        assertTrue("영상 고정", js.contains("'position','fixed','important'"))
        assertTrue("조상 transform 을 풉니다", js.contains("ps.setProperty('transform','none','important')"))
        assertTrue("조상 overflow 를 풉니다", js.contains("ps.setProperty('overflow','visible','important')"))
        assertTrue("조상 contain 을 풉니다", js.contains("ps.setProperty('contain','none','important')"))
        assertTrue("조상 z-index 를 풉니다", js.contains("ps.setProperty('z-index','auto','important')"))
        assertTrue("body 스크롤을 막습니다", js.contains("b2.style.setProperty('overflow','hidden','important')"))
        assertTrue("화면을 검게 칠합니다", js.contains("b2.style.setProperty('background','#000','important')"))
    }

    @Test
    fun adIsNotBlownUpAndIsRetriedLater() {
        assertTrue("광고 판별", Scripts.AUTO_FULLSCREEN.contains("csAdShowing()"))
        assertTrue("광고면 전체화면을 청하지 않고 알립니다", Scripts.AUTO_FULLSCREEN.contains("return 'A'"))
        assertTrue("시네아 모드도 광고를 피합니다", Scripts.CINEMA_FILL.contains("if(csAdShowing())return 'A'"))
        assertTrue(
            "유튜브 광고 표시를 인식합니다",
            Scripts.CS_AD_JS.contains("ad-showing") && Scripts.CS_AD_JS.contains("ad-interrupting")
        )
    }

    @Test
    fun cinemaRestoreUndoesTheAncestors() {
        assertTrue("시네아 모드의 조상도 되돌립니다", Scripts.CINEMA_RESTORE.contains("csCinemaFree(v,false)"))
        assertFalse("되돌릴 때 영상 표시를 남기지 않습니다", Scripts.CINEMA_RESTORE.contains("__jiniCinemaFilled=true"))
    }
}
