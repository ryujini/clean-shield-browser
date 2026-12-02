package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 작은 창(PiP) 영상만 보이기 · 유튜브 첫 페인트 CSS (v2.2.4, 요구사항 2·3).
 *
 * 사용자 신고 두 가지를 스크립트가 어떻게 막는지 확인합니다.
 *  1. 홈으로 나가 작은 창으로 들어가면 주소창·툴바가 작은 창 안에서 영상을 가렸습니다.
 *     → [Scripts.pipFill] 이 재생 중인 `<video>` 하나를 작은 창 가득 고정하고,
 *       [Scripts.PIP_RESTORE] 가 원래 스타일로 되돌립니다.
 *  2. 광고가 잠깐 떴다 지워지는 깜빡임 → [Scripts.YOUTUBE_AD_CSS] 를 첫 페인트 전에 심습니다.
 */
class PipAndAdScriptsV224Test {

    @Test
    fun pipFillPinsThePlayingVideoToTheWholeWindow() {
        val js = Scripts.pipFill(true)
        assertTrue(js.contains("position"))
        assertTrue(js.contains("fixed"))
        assertTrue(js.contains("100vw"))
        assertTrue(js.contains("100vh"))
        assertTrue("영상이 잘리지 않고 다 보이게", js.contains("object-fit"))
        assertTrue("멈춰 있었으면 다시 재생", js.contains("v.play()"))
        assertTrue("iframe·shadowRoot 안의 영상까지 찾습니다", js.contains("csVideos"))
    }

    @Test
    fun pipFillWithoutResumeDoesNotPressPlay() {
        val js = Scripts.pipFill(false)
        assertFalse("사용자가 멈춰 둔 영상을 함부로 틀지 않습니다", js.contains("if(true){try{if(v.paused)v.play();"))
        assertTrue(js.contains("if(false){try{if(v.paused)v.play();"))
    }

    @Test
    fun pipRestoreUndoesTheInlineStyle() {
        val js = Scripts.PIP_RESTORE
        assertTrue(js.contains("setAttribute('style'"))
        assertTrue(js.contains("__jiniPipVideo=null"))
    }

    @Test
    fun inlineVideoPollAsksOnlyForAPlayingVideo() {
        val js = Scripts.INLINE_VIDEO_PLAYING
        assertTrue(js.contains("csVideos"))
        assertTrue(js.contains("!l[i].paused") || js.contains("v.paused"))
        assertTrue(js.contains("return 'P'"))
        // 작은 미리보기·배너 영상으로 홈을 누를 때마다 작은 창이 뜨지 않게 크기를 봅니다.
        assertTrue("화면에 충분히 크게 보이는 영상만 따집니다", js.contains("clientWidth") && js.contains("clientHeight"))
    }

    @Test
    fun keepPlayingScriptReappliesThePinWhenThePageRebuildsIt() {
        val js = Scripts.PIP_KEEP_PLAYING
        assertTrue(js.contains("isConnected"))
        assertTrue(js.contains("v.play()"))
        assertTrue(js.contains("position"))
    }

    @Test
    fun adCssHidesEverySelectorTheRuntimeScriptKnows() {
        val css = Scripts.YOUTUBE_AD_CSS
        for (selector in Scripts.YOUTUBE_AD_HIDE_SELECTORS) {
            assertTrue("첫 페인트 CSS 에 빠진 선택자: " + selector, css.contains(selector + "{display:none !important}"))
        }
        assertTrue("영상 광고 오버레이", css.contains(".ytp-ad-"))
        assertTrue("유튜브 모바일 광고", css.contains("ytm-promoted-"))
    }

    @Test
    fun runtimeYoutubeScriptUsesTheSameListWithoutPlaceholders() {
        val js = Scripts.youtube(true)
        assertFalse("치환되지 않은 자리표시자가 남으면 안 됩니다", js.contains("__CS_YT_HIDE__"))
        assertFalse(js.contains("__CS_BG_DEFAULT__"))
        for (selector in Scripts.YOUTUBE_AD_HIDE_SELECTORS) {
            assertTrue("실행 스크립트에 빠진 선택자: " + selector, js.contains(selector))
        }
    }

    @Test
    fun earlyStyleScriptCarriesTheCssItself() {
        val js = Scripts.YOUTUBE_EARLY_STYLE
        assertTrue(js.contains(YouTubeAdJson.PAGE_STYLE_ID))
        assertTrue("CSS 를 글자 상수로 안고 있어야 합니다", js.contains(".ytp-ad-overlay-container"))
        assertTrue("20ms 간격으로 head 를 기다립니다", js.contains("setInterval"))
    }
}
