package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 유튜브 광고 차단을 문서 시작(0ms) 방식으로 바꾼 v2.3.4 (사용자 지시).
 *
 * v2.3.3 까지는 앱이 유튜브 HTML 을 대신 받아 고쳤고, 그 사이에 광고가 1~2초 멈춰 선 화면이
 * 보였습니다. 이제는 `WebViewCompat.addDocumentStartJavaScript` 로 유튜브 스크립트가 실행되기
 * **직전**에 광고 정보를 지웁니다.
 *
 * 가장 중요한 조건: `유튜브 광고 차단` 스위치가 꺼져 있으면 첫 영상이든 SPA 로 갈아탄 두 번째
 * 영상이든 광고 JSON·광고 서버를 **하나도** 건드리지 않아야 합니다.
 */
class YouTubeDocStartV234Test {

    private val main: String by lazy {
        File(
            listOf(File("src/main"), File("app/src/main")).first { it.isDirectory },
            "java/com/ryujini/cleanshieldbrowser/MainActivity.kt"
        ).readText()
    }

    @Test
    fun theAdScriptRunsBeforeThePageScripts() {
        assertTrue(
            "문서 시작 스크립트로 겁니다",
            main.contains("WebViewCompat.addDocumentStartJavaScript(")
        )
        assertTrue(
            "지원 여부를 먼저 확인합니다",
            main.contains("WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)")
        )
        assertTrue(
            "지원하지 않는 기기에서는 예전처럼 onPageStarted 에서 넣습니다",
            main.contains("if (!ytDocumentStartSupported()) {\n                        view.evaluateJavascript(Scripts.YOUTUBE_AD_HOOK, null)")
        )
    }

    @Test
    fun theScriptIsGatedByTheSwitch() {
        assertTrue(
            "광고 차단 스위치가 꺼져 있으면 스크립트를 걸지 않습니다",
            main.contains("private fun installYouTubeDocumentScripts(tab: ShieldWebView) {\n        removeYouTubeDocumentScripts(tab)\n        if (!ytAdBlockOn) return")
        )
        assertTrue(
            "스위치를 켜고 끄면 모든 탭에 바로 반영합니다",
            main.contains("for (tab in tabs) installYouTubeDocumentScripts(tab)")
        )
        assertTrue(
            "이미 열린 유튜브 페이지는 새로 고쳐 스크립트를 걷어 냅니다",
            main.contains("if (isYouTubePage()) webView.reload()")
        )
        assertTrue(
            "광고 차단이 꺼져 있을 때의 통과 규칙이 남아 있어야 합니다",
            main.contains("val youtubeAdsAllowed = !ytAdBlockOn &&")
        )
    }

    @Test
    fun theHookStripsAdsAtEveryJsonEntryPoint() {
        val js = Scripts.YOUTUBE_AD_HOOK
        for (field in listOf("adPlacements", "playerAds", "adSlots", "adBreakHeartbeatParams")) {
            assertTrue("광고 자리를 지웁니다: $field", js.contains(field))
        }
        assertTrue("JSON.parse 결과에서 지웁니다", js.contains("JSON.parse = function(text, reviver)"))
        assertTrue("Response.json() 결과에서도 지웁니다", js.contains("R.prototype.json = function()"))
        assertTrue("fetch 응답 본문에서 지웁니다", js.contains("window.fetch = function(input, init)"))
        assertTrue("XMLHttpRequest 응답에서 지웁니다", js.contains("XP.open = function(method, url)"))
        assertTrue("초기 재생 정보를 잠급니다", js.contains("Object.defineProperty(window, 'ytInitialPlayerResponse'"))
    }

    @Test
    fun theHookDoesNothingOnOtherSites() {
        val js = Scripts.YOUTUBE_AD_HOOK
        assertTrue("모든 페이지에 걸리므로 유튜브 문서에서만 돕니다", js.contains("youtube-nocookie"))
        assertTrue("호스트를 먼저 확인합니다", js.contains("location.hostname"))
        assertTrue("한 번만 겁니다", js.contains("if(window.__csYtAd0) return;"))
    }

    @Test
    fun theOldPausedAdPictureIsGone() {
        val js = Scripts.youtube(true, ads = true)
        assertFalse("광고를 끝으로 밀어 넘기던 seek 를 걷어 냈습니다", js.contains("v.currentTime = d"))
        assertFalse("광고를 강제로 다시 트는 코드도 없앴습니다", js.contains("if(v.paused){ v.play(); }"))
        assertTrue("대신 [건너뛰기] 단추를 누릅니다", js.contains("clickAll('.ytp-ad-skip-button')"))
        assertTrue("광고 소리는 끕니다", js.contains("mutedByUs = true"))
    }

    @Test
    fun theHtmlRewritePathIsFullyRemoved() {
        assertFalse("HTML 을 다시 받아 고치지 않습니다", main.contains("YouTubePage.fetch"))
        assertFalse("하얀 화면 되불러오기 처리도 없앴습니다", main.contains("ytBlankRetried = true"))
        assertFalse("HTML 손질을 잠시 끄는 신호도 없앴습니다", main.contains("skipYtRewriteUntil"))
    }
}
