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

    // ---------------------------------------------------------------- v2.2.4 페이지 HTML

    /** HTML 응답의 `<head>` 맨 앞에 넣는 스타일 요소의 id. */
    const val PAGE_STYLE_ID = "__cs_yt_early"

    /** 한 HTML 안에서 고칠 `ytInitialPlayerResponse` 는 이만큼까지 봅니다(안전선). */
    const val MAX_PAGE_OBJECTS = 8

    /**
     * 유튜브 **페이지 HTML** 을 그대로 돌려주기 전에 손보는 곳 (v2.2.4, 요구사항 3).
     *
     * 1. 페이지 안에 직접 적혀 오는 초기 재생 정보(`ytInitialPlayerResponse = {...}` /
     *    `window["ytInitialPlayerResponse"] = {...}`)에서 광고 자리를 미리 지웁니다.
     *    [YOUTUBE_AD_HOOK] 은 페이지가 시작된 뒤에 문을 잡으므로, 그 전에 이미 파싱된 초기
     *    재생 정보에는 광고가 붙어 있었습니다. 이제 응답 단계에서 지웁니다.
     * 2. 광고 오버레이를 첫 페인트 전부터 숨기는 CSS([Scripts.YOUTUBE_AD_CSS])를 `<head>`
     *    맨 앞에 넣습니다. 광고가 잠깐 떴다 지워지는 깜빡임이 눈에 보이지 않습니다.
     *
     * JSON 이 깨졌거나 모양이 다르면 그 부분은 그대로 둡니다(재생을 막지 않습니다).
     */
    fun stripPageHtml(html: String, css: String = Scripts.YOUTUBE_AD_CSS): String {
        if (html.isEmpty()) return html
        var out = stripInitialPlayerResponses(html)
        out = injectEarlyStyle(out, css)
        return out
    }

    /** HTML 안의 `ytInitialPlayerResponse` 대입문들에서 광고 자리를 지웁니다. */
    fun stripInitialPlayerResponses(html: String): String {
        if (!html.contains("ytInitialPlayerResponse")) return html
        val builder = StringBuilder(html.length)
        var cursor = 0
        var replaced = 0
        val key = "ytInitialPlayerResponse"
        while (replaced < MAX_PAGE_OBJECTS) {
            val found = html.indexOf(key, cursor)
            if (found < 0) break
            val brace = firstObjectBrace(html, found + key.length)
            if (brace < 0) {
                cursor = found + key.length
                continue
            }
            val end = jsonObjectEnd(html, brace)
            if (end < 0) {
                cursor = found + key.length
                continue
            }
            val raw = html.substring(brace, end)
            val cleaned = stripAds(raw)
            if (cleaned == raw) {
                cursor = end
                continue
            }
            builder.append(html, cursor, brace)
            builder.append(cleaned)
            cursor = end
            replaced++
        }
        if (replaced == 0) return html
        builder.append(html, cursor, html.length)
        return builder.toString()
    }

    /** [from] 뒤에 처음 나오는 `{` 위치. 그 사이에 또 다른 대입(=)이 나오면 이 객체는 건넌 것입니다. */
    private fun firstObjectBrace(text: String, from: Int): Int {
        var i = from
        var sawAssign = false
        while (i < text.length) {
            val c = text[i]
            if (c == '=') sawAssign = true
            if (c == '{' && sawAssign) return i
            // 대입문 하나를 지나 다른 문장으로 넘어가면 그만 봅니다.
            if (c == ';' || c == '<') return -1
            i++
        }
        return -1
    }

    /**
     * [start] 의 `{` 와 쌍을 이루는 `}` 다음 위치(끝 인덱스, 포함하지 않음).
     * 문자열 안의 괄호·역슬래시는 세지 않습니다. 짝이 없으면 -1.
     */
    fun jsonObjectEnd(text: String, start: Int): Int {
        if (start < 0 || start >= text.length || text[start] != '{') return -1
        var depth = 0
        var inString = false
        var escaped = false
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i + 1
                    }
                }
            }
            i++
        }
        return -1
    }

    /** HTML 의 `<head>` 맨 앞에 광고 숨김 CSS 를 넣습니다 (이미 있으면 그대로). */
    fun injectEarlyStyle(html: String, css: String = Scripts.YOUTUBE_AD_CSS): String {
        if (html.isEmpty() || css.isBlank()) return html
        if (html.contains("id=\"" + PAGE_STYLE_ID + "\"") || html.contains("id='" + PAGE_STYLE_ID + "'")) {
            return html
        }
        val style = "<style id=\"" + PAGE_STYLE_ID + "\">" + css + "</style>"
        val lower = html.lowercase()
        val head = lower.indexOf("<head")
        if (head >= 0) {
            val close = html.indexOf('>', head)
            if (close >= 0) return html.substring(0, close + 1) + style + html.substring(close + 1)
        }
        val htmlTag = lower.indexOf("<html")
        if (htmlTag >= 0) {
            val close = html.indexOf('>', htmlTag)
            if (close >= 0) return html.substring(0, close + 1) + style + html.substring(close + 1)
        }
        return style + html
    }
}
