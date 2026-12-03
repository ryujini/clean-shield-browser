package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 유튜브 첫 페인트 CSS · 광고 선택자 (v2.2.4, 요구사항 3 / v2.3.3 정리).
 *
 * 광고가 잠깐 떴다 지워지는 깜빡임을 막으려고 [Scripts.YOUTUBE_AD_CSS] 를 첫 페인트 전에 심습니다.
 * (v2.2.4 때 이 파일에는 작은 창(PiP) 테스트도 함께 있었는데, v2.3.3 에서 PiP 를 걷어 내며
 *  광고 쪽만 남겼습니다.)
 */
class YouTubeAdScriptsV224Test {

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
