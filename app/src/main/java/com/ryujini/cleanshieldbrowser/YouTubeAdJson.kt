package com.ryujini.cleanshieldbrowser

import org.json.JSONArray
import org.json.JSONObject

/**
 * 유튜브 재생 정보에서 광고 자리를 걷어 내는 곳 (v2.2.3, 요구사항 2).
 *
 * 유튜브는 영상 하나를 열 때 `/youtubei/v1/player` 로 "이 영상을 어떻게 튼다"는 JSON 을 받습니다.
 * 그 안에 `adPlacements` · `playerAds` · `adSlots` 가 있으면 플레이어가 **영상 앞에 광고를 먼저**
 * 겁니다. 지금까지는 광고가 뜬 뒤 2~3초 기다렸다가 건너뛰었습니다([Scripts.YOUTUBE]).
 *
 * v2.2.3 부터는 그 JSON 에서 광고 자리를 **미리 지워** 광고가 아예 붙지 않게 합니다(0초).
 * 이 파일은 앱(안드로이드) 쪽에서 같은 일을 하는 순수 함수입니다 — 페이지 안에서 돌리는
 * 같은 규칙의 스크립트는 [Scripts.YOUTUBE_AD_HOOK] 에 있고, 규칙이 어긋나지 않았는지
 * 단위 테스트가 이 함수로 확인합니다.
 *
 * 광고를 지워도 `streamingData`(영상 주소)·`playabilityStatus`(재생 가능 여부)는 건드리지
 * 않으므로 영상 자체는 그대로 재생됩니다. 응답 모양이 예상과 다르면(JSON 이 아니거나 깨졌으면)
 * **원문을 그대로** 돌려주어 재생을 막지 않습니다.
 */
object YouTubeAdJson {

    /** 지우는 광고 필드. 유튜브가 판을 바꾸면 여기에만 더하면 됩니다. */
    val AD_FIELDS = listOf(
        "adPlacements",
        "playerAds",
        "adSlots",
        "adBreakHeartbeatParams"
    )

    /**
     * 너무 깊이 들어가지 않습니다. 재생 정보는 `playerResponse` 처럼 한두 겹 아래에 오지만,
     * 페이지 응답 전체를 끝없이 훑으면 큰 JSON 에서 느려집니다.
     */
    const val MAX_DEPTH = 4

    /** 광고 필드가 들어 있는지 싸게 확인합니다 (JSON 을 풀기 전에). */
    fun hasAdFields(json: String): Boolean {
        if (json.isEmpty()) return false
        for (field in AD_FIELDS) {
            if (json.contains("\"" + field + "\"")) return true
        }
        return false
    }

    /**
     * [json] 에서 광고 필드를 지운 JSON 문자열을 돌려줍니다.
     * - 광고 필드가 없으면 원문 그대로(문자열 변환도 하지 않음).
     * - JSON 이 아니거나 깨졌으면 원문 그대로.
     * - 유튜브 응답이 `)]}'` 같은 접두사로 시작하면 그 접두사는 그대로 두고 본문만 고칩니다.
     */
    fun stripAds(json: String): String {
        if (!hasAdFields(json)) return json
        val bodyStart = json.indexOf('{')
        if (bodyStart < 0) return json
        val prefix = json.substring(0, bodyStart)
        return try {
            val root = JSONObject(json.substring(bodyStart))
            stripObject(root, 0)
            prefix + root.toString()
        } catch (t: Throwable) {
            json
        }
    }

    /** [root] 안의 광고 필드를 지웁니다. 하나라도 지웠으면 true. */
    fun stripObject(root: JSONObject, depth: Int = 0): Boolean {
        var changed = false
        for (field in AD_FIELDS) {
            if (root.has(field)) {
                root.remove(field)
                changed = true
            }
        }
        if (depth >= MAX_DEPTH) return changed
        val names = root.keys()
        while (names.hasNext()) {
            val name = names.next()
            val value = root.opt(name)
            if (value is JSONObject) {
                if (stripObject(value, depth + 1)) changed = true
            } else if (value is JSONArray) {
                if (stripArray(value, depth + 1)) changed = true
            }
        }
        return changed
    }

    private fun stripArray(array: JSONArray, depth: Int): Boolean {
        var changed = false
        for (i in 0 until array.length()) {
            val value = array.opt(i)
            if (value is JSONObject) {
                if (stripObject(value, depth)) changed = true
            } else if (value is JSONArray) {
                if (stripArray(value, depth)) changed = true
            }
        }
        return changed
    }

    /**
     * 스크립트가 하는 일을 글로 적은 안내(🛡 설정에 보여 줍니다).
     */
    fun summary(): String =
        "광고 정보(adPlacements · playerAds · adSlots)를 재생 전에 지워 광고가 0초에 붙지 않게 합니다."
}
