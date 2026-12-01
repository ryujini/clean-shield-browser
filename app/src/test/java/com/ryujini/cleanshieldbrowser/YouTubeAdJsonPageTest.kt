package com.ryujini.cleanshieldbrowser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 페이지 HTML 단계에서 유튜브 광고를 미리 걷어내기 (v2.2.4, 요구사항 3).
 *
 * 사용자 신고: 유튜브에서 광고가 잠깐 떴다가 지워지는 모습(깜빡임)이 보였습니다. 원인은
 * 광고를 **페이지가 다 그려진 뒤** 스크립트로 지웠기 때문입니다. 이제는 앱이 HTML 을 대신 받아
 *  - HTML 안에 직접 적혀 오는 초기 재생 정보(`ytInitialPlayerResponse`)에서 광고 자리를 지우고,
 *  - 광고 오버레이를 숨기는 CSS 를 `<head>` 맨 앞에 넣어 첫 화면이 그려지기 전에 감춥니다.
 *
 * 영상 주소(`streamingData`)는 건드리지 않아 재생은 그대로입니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class YouTubeAdJsonPageTest {

    private val player = JSONObject().apply {
        put("playabilityStatus", JSONObject().put("status", "OK"))
        put(
            "streamingData",
            JSONObject().put("expiresInSeconds", "21540")
                .put("adaptiveFormats", JSONArray().put(JSONObject().put("itag", 137)))
        )
        put("adPlacements", JSONArray().put(JSONObject().put("adPlacementRenderer", JSONObject())))
        put("playerAds", JSONArray().put(JSONObject().put("slot", 1)))
        put("adSlots", JSONArray().put(JSONObject().put("adSlotRenderer", JSONObject())))
    }

    private fun page(): String = "<!DOCTYPE html><html><head><title>영상</title></head><body>" +
        "<script>var ytInitialPlayerResponse = " + player + ";</script>" +
        "<script>var other = {adPlacements: 1};</script>" +
        "</body></html>"

    @Test
    fun initialPlayerResponseLosesItsAdFields() {
        val cleaned = YouTubeAdJson.stripInitialPlayerResponses(page())
        for (field in YouTubeAdJson.AD_FIELDS) {
            assertFalse("초기 재생 정보에 광고 자리가 남으면 안 됩니다: " + field, cleaned.contains("\"" + field + "\""))
        }
        assertTrue("영상 주소는 남아 있어야 합니다", cleaned.contains("streamingData"))
        assertTrue("다른 스크립트는 건드리지 않습니다", cleaned.contains("var other = {adPlacements: 1};"))
    }

    @Test
    fun unrelatedHtmlIsLeftAlone() {
        val plain = "<html><head></head><body>광고 없는 페이지</body></html>"
        assertEquals(plain, YouTubeAdJson.stripInitialPlayerResponses(plain))
    }

    @Test
    fun bracesInsideStringsDoNotBreakTheObjectScan() {
        val tricky = JSONObject().apply {
            put("playabilityStatus", JSONObject().put("status", "OK"))
            put("streamingData", JSONObject().put("note", "a } brace { inside"))
            put("adPlacements", JSONArray().put("x"))
        }
        val html = "<script>var ytInitialPlayerResponse = " + tricky + ";</script>"
        val cleaned = YouTubeAdJson.stripInitialPlayerResponses(html)
        assertFalse(cleaned.contains("adPlacements"))
        assertTrue(cleaned.contains("a } brace { inside"))
    }

    @Test
    fun brokenJsonLeavesThePageUntouched() {
        val broken = "<script>var ytInitialPlayerResponse = {adPlacements: [};</script>"
        assertEquals(broken, YouTubeAdJson.stripInitialPlayerResponses(broken))
    }

    @Test
    fun earlyCssGoesRightAfterHeadTag() {
        val html = "<!DOCTYPE html><html><head><title>t</title></head><body></body></html>"
        val out = YouTubeAdJson.injectEarlyStyle(html)
        val head = out.indexOf("<head>")
        val style = out.indexOf("<style id=\"" + YouTubeAdJson.PAGE_STYLE_ID + "\">")
        assertTrue("스타일 요소가 있어야 합니다", style > head)
        assertTrue("첫 페인트 전에 먹도록 <head> 바로 뒤여야 합니다", style - head < 60)
        assertTrue("광고 오버레이 숨김 규칙이 들어 있어야 합니다", out.contains(".ytp-ad-overlay-container"))
        assertTrue("유튜브 모바일 광고도 숨깁니다", out.contains("ytm-promoted-"))
    }

    @Test
    fun cssIsNotAddedTwice() {
        val once = YouTubeAdJson.injectEarlyStyle("<html><head></head><body></body></html>")
        val twice = YouTubeAdJson.injectEarlyStyle(once)
        assertEquals(once, twice)
    }

    @Test
    fun fullPagePassDoesBothJobs() {
        val out = YouTubeAdJson.stripPageHtml(page())
        assertFalse(out.contains("\"adPlacements\""))
        assertTrue(out.contains("id=\"" + YouTubeAdJson.PAGE_STYLE_ID + "\""))
    }
}
