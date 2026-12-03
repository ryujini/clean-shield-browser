package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.3.3: 일반 `광고 · 팝업 차단`(adBlockOn)과 `유튜브 광고 차단 · 자동 건너뛰기`(ytAdBlockOn)를
 * **완전히 독립**으로 동작시키는 확인 (사용자 최종 지시).
 *
 * 유튜브 광고 차단을 꺼 두면, 일반 광고 차단이 켜져 있어도 유튜브가 광고를 불러오는 Google 광고
 * 서버는 막지 않아야 광고가 정상적으로 나옵니다. 그 밖의 팝업·낚시 광고는 그대로 막습니다.
 */
class AdBlockerYouTubeIndependentV233Test {

    private val adServers = listOf(
        "https://googleads.g.doubleclick.net/pagead/id",
        "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
        "https://www.googleadservices.com/pagead/conversion.js",
        "https://securepubads.g.doubleclick.net/tag/js/gpt.js",
        "https://www.youtube.com/pagead/ads?client=ca-pub-1",
        "https://www.youtube.com/api/stats/ads?ver=2",
        "https://s0.2mdn.net/ads/richmedia/studio/1.js"
    )

    @Test
    fun youTubeAdServersAreRecognised() {
        for (url in adServers) {
            assertTrue("유튜브 광고 서버로 봐야 합니다: " + url, AdBlocker.isYouTubeAdServer(url))
        }
        assertFalse("영상 바이트는 광고 서버가 아닙니다", AdBlocker.isYouTubeAdServer("https://rr1.googlevideo.com/videoplayback?id=1"))
        assertFalse("일반 페이지", AdBlocker.isYouTubeAdServer("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun normalBlocklistWouldOtherwiseBlockGoogleAdServers() {
        // 기본값(keepYouTubeAds=false)에서는 예전처럼 막힙니다.
        val googleAdServers = listOf(
            "https://googleads.g.doubleclick.net/pagead/id",
            "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
            "https://www.googleadservices.com/pagead/conversion.js",
            "https://securepubads.g.doubleclick.net/tag/js/gpt.js"
        )
        for (url in googleAdServers) {
            assertTrue("예전 동작: " + url, AdBlocker.isBlocked(url, enabled = true))
            assertFalse(
                "유튜브 광고 차단이 꺼져 있으면 통과: " + url,
                AdBlocker.isBlocked(url, enabled = true, keepYouTubeAds = true)
            )
        }
    }

    @Test
    fun youtubeSwitchOffLetsThoseAdsThrough() {
        for (url in adServers) {
            assertFalse(
                "유튜브 광고 차단이 꺼져 있으면 광고가 나와야 합니다: " + url,
                AdBlocker.isBlocked(url, enabled = true, keepYouTubeAds = true)
            )
        }
    }

    @Test
    fun otherAdsAreStillBlockedOnYouTube() {
        val popups = listOf(
            "https://popads.net/js/pop.js",
            "https://propellerads.com/ad.js",
            "https://exoclick.com/banner.php"
        )
        for (url in popups) {
            assertFalse("유튜브 광고 서버가 아닙니다: " + url, AdBlocker.isYouTubeAdServer(url))
            assertTrue(
                "팝업·낚시 광고는 그대로 막습니다: " + url,
                AdBlocker.isBlocked(url, enabled = true, keepYouTubeAds = true)
            )
        }
    }

    @Test
    fun generalSwitchOffStillBlocksNothing() {
        assertFalse(AdBlocker.isBlocked("https://googleads.g.doubleclick.net/pagead/id", enabled = false))
        assertFalse(
            AdBlocker.isBlocked(
                "https://googleads.g.doubleclick.net/pagead/id",
                enabled = false,
                keepYouTubeAds = false
            )
        )
    }

    @Test
    fun pageUsesTheSwitchIndependently() {
        val main = listOf(java.io.File("src/main"), java.io.File("app/src/main")).first { it.isDirectory }
        val activity = java.io.File(main, "java/com/ryujini/cleanshieldbrowser/MainActivity.kt").readText()
        assertTrue(
            "일반 차단이 유튜브 광고 스위치를 봅니다",
            activity.contains("keepYouTubeAds = youtubeAdsAllowed")
        )
        assertTrue("유튜브 스위치가 꺼져 있을 때만 허용합니다", activity.contains("!ytAdBlockOn"))
        assertTrue(
            "유튜브 광고 차단 자체도 스위치를 봅니다",
            activity.contains("if (ytAdBlockOn && AdBlocker.isYouTubeAd(url))")
        )
    }
}
