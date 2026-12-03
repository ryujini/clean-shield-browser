package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 작은 창(PiP)에서 영상이 멈췄다 재생됐다 하거나 작은 창을 못 채우던 문제 (v2.3.1, 요구사항 3).
 *
 * 원인은 두 가지였습니다.
 *  - PiP 진입 때 유튜브가 `document.hidden` 을 보고 스스로 `video.pause()` 를 부르고,
 *    앱이 1초마다 `play()` 를 눌러 서로 밀어내며 "멈춤 ↔ 재생"이 반복됨.
 *  - `Scripts.pipFill` 이 `<video>` 에만 `position:fixed` 를 걸었는데, 유튜브 모바일의 조상
 *    컨테이너에 걸린 `transform`/`overflow`/`contain` 때문에 영상이 플레이어 상자에 갇힘.
 *
 * 이 테스트는 스크립트가 그 두 가지를 실제로 다루는지 글자로 확인합니다.
 */
class PipFillV231Test {

    @Test
    fun pipFlagIsSharedWithTheYouTubeScript() {
        assertTrue("PiP 진입 깃발을 켭니다", Scripts.PIP_ENTER.contains("window.__csInPip=true"))
        assertTrue("나올 때 끕니다", Scripts.PIP_EXIT.contains("window.__csInPip=false"))
        assertTrue(
            "유튜브 스크립트가 PiP 깃발을 봅니다",
            Scripts.youtube(true).contains("window.__csInPip === true")
        )
        assertTrue(
            "PiP 중에는 visibilitychange/blur 를 막습니다",
            Scripts.youtube(true).contains("if(!(bg.on || window.__csInPip === true)) return;")
        )
    }

    @Test
    fun pipFlagWorksEvenWhenBackgroundPlayIsOff() {
        val off = Scripts.youtube(false)
        assertTrue("배경 재생이 꺼져 있어도 PiP 깃발을 봅니다", off.contains("window.__csInPip"))
        assertTrue("기본값은 꺼짐으로 심깁니다", off.contains("on: false"))
    }

    @Test
    fun pipFillTakesTheVideoOutOfItsPlayerBox() {
        val js = Scripts.pipFill(true)
        assertTrue("영상을 고정합니다", js.contains("'position','fixed','important'"))
        assertTrue("작은 창 전체 크기", js.contains("'100vw','important'") && js.contains("'100vh','important'"))
        assertTrue("조상의 transform 을 풉니다", js.contains("ps.setProperty('transform','none','important')"))
        assertTrue("조상의 overflow 를 풉니다", js.contains("ps.setProperty('overflow','visible','important')"))
        assertTrue("조상의 contain 을 풉니다", js.contains("ps.setProperty('contain','none','important')"))
        assertTrue("가장 위에 그립니다", js.contains("'2147483647'"))
    }

    @Test
    fun theWatcherKeepsTheFillWhileInPip() {
        val js = Scripts.PIP_KEEP_PLAYING
        assertTrue("1초마다 고정을 다시 확인합니다", js.contains("csPipFree(v,true)"))
        assertTrue("위치·크기를 다시 겁니다", js.contains("'height','100vh','important'"))
    }

    @Test
    fun restorePutsEveryAncestorBack() {
        val js = Scripts.PIP_RESTORE
        assertTrue("조상을 원래대로 돌립니다", js.contains("csPipFree(null,false)"))
        assertTrue("영상 스타일도 되돌립니다", js.contains("v.setAttribute('style',s)"))
        assertFalse("되돌릴 때 남겨 두지 않습니다", js.contains("window.__jiniPipVideo=v;"))
    }
}
