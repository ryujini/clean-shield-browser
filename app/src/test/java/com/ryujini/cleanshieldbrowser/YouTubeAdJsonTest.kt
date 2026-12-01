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
 * 유튜브 광고 0초 — 재생 정보에서 광고 자리 걷어 내기 (v2.2.3, 요구사항 2).
 *
 * 유튜브의 `/youtubei/v1/player` 응답에서 `adPlacements` · `playerAds` · `adSlots` 를 지우면
 * 플레이어가 붙일 광고가 없어 영상이 바로 시작합니다. 영상 주소(`streamingData`)와 재생 가능
 * 여부(`playabilityStatus`)는 그대로 두어야 재생이 망가지지 않습니다.
 *
 * (페이지 안에서 도는 같은 규칙의 스크립트는 `Scripts.YOUTUBE_AD_HOOK` 입니다.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class YouTubeAdJsonTest {

    /** 유튜브 재생 응답을 닮은 JSON 하나. */
    private fun playerResponse(): String = JSONObject().apply {
        put("responseContext", JSONObject().put("serviceTrackingParams", JSONArray()))
        put("playabilityStatus", JSONObject().put("status", "OK"))
        put(
            "streamingData",
            JSONObject().put("expiresInSeconds", "21540")
                .put("adaptiveFormats", JSONArray().put(JSONObject().put("itag", 137)))
        )
        put(
            "adPlacements",
            JSONArray().put(
                JSONObject().put("adPlacementRenderer", JSONObject().put("renderer", "instream"))
            )
        )
        put("playerAds", JSONArray().put(JSONObject().put("playerLegacyDesktopWatchAdsRenderer", JSONObject())))
        put("adSlots", JSONArray().put(JSONObject().put("adSlotRenderer", JSONObject())))
    }.toString()

    @Test
    fun adFieldsAreRemoved() {
        val cleaned = JSONObject(YouTubeAdJson.stripAds(playerResponse()))
        for (field in YouTubeAdJson.AD_FIELDS) {
            assertFalse("광고 자리가 남아 있으면 안 됩니다: " + field, cleaned.has(field))
        }
    }

    @Test
    fun theVideoItselfIsUntouched() {
        val cleaned = JSONObject(YouTubeAdJson.stripAds(playerResponse()))
        assertEquals("OK", cleaned.getJSONObject("playabilityStatus").getString("status"))
        assertEquals(
            "21540",
            cleaned.getJSONObject("streamingData").getString("expiresInSeconds")
        )
        assertEquals(
            137,
            cleaned.getJSONObject("streamingData").getJSONArray("adaptiveFormats")
                .getJSONObject(0).getInt("itag")
        )
    }

    @Test
    fun nothingElseIsDropped() {
        val before = JSONObject(playerResponse())
        val after = JSONObject(YouTubeAdJson.stripAds(playerResponse()))
        val beforeKeys = before.keys().asSequence().toSet() - YouTubeAdJson.AD_FIELDS.toSet()
        val afterKeys = after.keys().asSequence().toSet()
        assertEquals(beforeKeys, afterKeys)
    }

    @Test
    fun adsNestedUnderPlayerResponseAreRemovedToo() {
        // 페이지 응답(`/youtubei/v1/next`)처럼 한 겹 아래에 재생 정보가 오는 경우.
        val json = JSONObject().put(
            "playerResponse",
            JSONObject(playerResponse())
        ).toString()
        val cleaned = JSONObject(YouTubeAdJson.stripAds(json))
        val nested = cleaned.getJSONObject("playerResponse")
        assertFalse(nested.has("adPlacements"))
        assertFalse(nested.has("playerAds"))
        assertTrue(nested.has("streamingData"))
    }

    @Test
    fun aResponseWithoutAdsIsReturnedUntouched() {
        val plain = "{\"playabilityStatus\":{\"status\":\"OK\"}}"
        assertEquals(plain, YouTubeAdJson.stripAds(plain))
        assertFalse(YouTubeAdJson.hasAdFields(plain))
    }

    @Test
    fun brokenJsonIsPassedThroughSoPlaybackStillWorks() {
        val broken = "{\"adPlacements\": [ not json"
        assertEquals(broken, YouTubeAdJson.stripAds(broken))
    }

    @Test
    fun theAntiJsonPrefixIsKept() {
        // 유튜브는 때때로 `)]}'` 로 시작하는 본문을 돌려줍니다. 접두사는 그대로 두고 본문만 고칩니다.
        val body = ")]}'\n" + playerResponse()
        val cleaned = YouTubeAdJson.stripAds(body)
        assertTrue(cleaned.startsWith(")]}'"))
        val json = JSONObject(cleaned.substringAfter(")]}'").trim())
        assertFalse(json.has("adPlacements"))
    }

    @Test
    fun nestingWithinTheLimitIsCleaned() {
        // 한두 겹 아래에 재생 정보가 오는 모습(playerResponse 등)은 그 안까지 지웁니다.
        var nested = JSONObject().put("adPlacements", JSONArray())
        repeat(YouTubeAdJson.MAX_DEPTH - 1) {
            nested = JSONObject().put("next", nested)
        }
        val cleaned = JSONObject(YouTubeAdJson.stripAds(JSONObject().put("root", nested).toString()))
        assertFalse(YouTubeAdJson.hasAdFields(cleaned.toString()))
    }

    @Test
    fun veryDeepNestingStopsWithoutBreakingTheJson() {
        // 끝없이 훑지 않습니다(큰 응답에서 느려지지 않게). 깊든 말든 JSON 은 멀쩡해야 합니다.
        var nested = JSONObject().put("adPlacements", JSONArray())
        repeat(40) {
            nested = JSONObject().put("next", nested)
        }
        val cleaned = JSONObject(YouTubeAdJson.stripAds(JSONObject().put("root", nested).toString()))
        assertTrue(cleaned.has("root"))
    }

    @Test
    fun onlyThePlayerApiIsRecognised() {
        assertTrue(
            AdBlocker.isYouTubePlayerApi(
                "https://www.youtube.com/youtubei/v1/player?key=AIza&prettyPrint=false"
            )
        )
        assertTrue(AdBlocker.isYouTubePlayerApi("https://m.youtube.com/youtubei/v1/player"))
        assertFalse(
            "영상 바이트(googlevideo)는 재생 정보가 아닙니다",
            AdBlocker.isYouTubePlayerApi("https://rr3---sn-abc.googlevideo.com/videoplayback?id=1")
        )
        assertFalse(
            "다른 사이트의 비슷한 주소는 건드리지 않습니다",
            AdBlocker.isYouTubePlayerApi("https://example.com/youtubei/v1/player")
        )
        assertFalse(AdBlocker.isYouTubePlayerApi(""))
    }

    @Test
    fun playerApiIsNeverBlockedAsAnAd() {
        // 재생 정보를 막으면 영상 정보가 사라져 재생이 안 됩니다. 지우기만 하고 막지는 않습니다.
        assertFalse(
            AdBlocker.isYouTubeAd("https://www.youtube.com/youtubei/v1/player?key=AIza")
        )
        assertTrue(
            "광고 통계 요청은 그대로 막습니다",
            AdBlocker.isYouTubeAd("https://www.youtube.com/api/stats/ads?x=1")
        )
    }
}
