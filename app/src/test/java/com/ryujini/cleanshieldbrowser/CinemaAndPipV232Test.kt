package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.3.2 화면·작은 창 수정 확인 (사용자 실기기 제보 2건).
 *
 *  1. 가로 진입 / 광고 직후 시네아 모드가 깔끔하지 않던 문제
 *     — 노치 자리 흰 띠, 유튜브 상단바와 겹치는 ✕, 조상 컨테이너에 갇히는 영상, 광고를 키우던 문제.
 *  2. 작은 창(PiP)이 꽉 차지 않고 꺼졌다 켜졌다 하던 문제
 *     — 조상의 스태킹 컨텍스트(z-index·isolation), 1초마다 스타일을 되돌렸다 거는 감시.
 *
 * 스크립트가 그 일을 실제로 하는지 글자로 고정합니다.
 */
class CinemaAndPipV232Test {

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
    fun pipFreesStackingContextsAndPaintsTheRoot() {
        val js = Scripts.pipFill(true)
        assertTrue("조상 z-index", js.contains("ps.setProperty('z-index','auto','important')"))
        assertTrue("조상 isolation", js.contains("ps.setProperty('isolation','auto','important')"))
        assertTrue("조상 opacity", js.contains("ps.setProperty('opacity','1','important')"))
        assertTrue("body/html 스크롤 차단", js.contains("b.style.setProperty('overflow','hidden','important')"))
        assertTrue("body/html 배경", js.contains("h.style.setProperty('background','#000','important')"))
        assertTrue("꽉 찬 영상에 표시를 남깁니다", js.contains("v.__jiniPipFilled=true"))
    }

    @Test
    fun pipRestoreUndoesTheRootAndTheMarker() {
        val js = Scripts.PIP_RESTORE
        assertTrue("body/html 되돌리기", js.contains("window.__jiniPipRoot"))
        assertTrue("표시 지우기", js.contains("v.__jiniPipFilled=false"))
        assertTrue("시네아 모드의 조상도 되돌립니다", Scripts.CINEMA_RESTORE.contains("csCinemaFree(v,false)"))
    }

    @Test
    fun pipWatcherIsLightAndKeepsWatching() {
        val js = Scripts.PIP_KEEP
        assertTrue("멈춰 있으면 재생을 민다", js.contains("if(v.paused&&!v.ended)"))
        assertTrue("그대로면 스타일을 건드리지 않습니다", js.contains("'K':'N'"))
        assertFalse("매번 조상 스타일을 되돌렸다 걸지 않습니다", js.contains("csPipFree(v,true)"))
    }
}
