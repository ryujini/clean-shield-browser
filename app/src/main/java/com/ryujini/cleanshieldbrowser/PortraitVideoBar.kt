package com.ryujini.cleanshieldbrowser

/**
 * 세로 모드 영상 플로팅 바 (v2.3.4, 사용자 지시).
 *
 * 세로로 폰을 들고 영상을 보고 있을 때, 화면 **오른쪽 가운데**에 반투명한 단추 다섯 개
 * (전체 화면 · 꽉 찬 화면 · 내장 플레이어 · 다운로드 · 닫기)를 띄웁니다.
 *
 * 이 파일에는 Android 뷰를 모르는 **판단만** 둡니다. 화면을 만들고 단추를 다는 일은
 * [MainActivity] 가 하고, 여기서는 "지금 띄울까 / 어떤 단추를 누를 수 있나 / 닫아 둔 영상인가"만
 * 가립니다. 그래야 규칙을 단위 테스트로 고정할 수 있습니다.
 *
 * 닫기 규칙: 사용자가 ✕(또는 다른 단추)를 누르면 그 영상·세션에서는 다시 뜨지 않습니다.
 * 열쇠는 `페이지 주소 | 잡힌 스트림 주소` 이므로, 페이지를 옮기거나 다른 영상을 열면 열쇠가
 * 달라져 다시 뜹니다.
 */
object PortraitVideoBar {

    /** 바에 놓는 단추 다섯 개. [glyph] 는 화면에 그리는 글자입니다. */
    enum class Action(val label: String, val glyph: String) {
        FULLSCREEN("전체 화면", "⛶"),
        CINEMA("꽉 찬 화면", "🎬"),
        PLAYER("내장 플레이어", "▶"),
        DOWNLOAD("다운로드", "⬇"),
        CLOSE("닫기", "✕")
    }

    /** 화면에 놓는 순서. */
    val ACTIONS = listOf(
        Action.FULLSCREEN,
        Action.CINEMA,
        Action.PLAYER,
        Action.DOWNLOAD,
        Action.CLOSE
    )

    /**
     * 바를 띄울 만한 상황인지 (영상 재생 여부는 빼고).
     * 세로일 때만, 첫 화면이 아닐 때만, 전체 화면·꽉 찬 화면·재생 창이 떠 있지 않을 때만.
     */
    fun eligible(
        portrait: Boolean,
        onHomePage: Boolean,
        fullscreen: Boolean,
        cinema: Boolean,
        playerOpen: Boolean
    ): Boolean {
        if (!portrait) return false
        if (onHomePage) return false
        if (fullscreen || cinema || playerOpen) return false
        return true
    }

    /**
     * 실제로 띄울지. 페이지 안에서 영상이 재생 중이거나([playing]),
     * cross-origin iframe 처럼 물어볼 수 없어서 StreamProbe·영상 감지가 잡아 둔 스트림이 있으면
     * ([hasStream]) 띄웁니다.
     */
    fun shouldShow(playing: Boolean, hasStream: Boolean): Boolean = playing || hasStream

    /** 이 단추를 지금 누를 수 있는지. 내장 플레이어·다운로드는 잡힌 스트림이 있어야 합니다. */
    fun enabled(action: Action, canPlay: Boolean, canDownload: Boolean): Boolean {
        return when (action) {
            Action.PLAYER -> canPlay
            Action.DOWNLOAD -> canDownload
            else -> true
        }
    }

    /**
     * v2.3.5 (사용자 요구사항 2): 잡힌 스트림이 없어 할 일이 없을 때 보여 줄 안내.
     * 할 일이 있으면 null 입니다.
     *
     * v2.3.4 까지는 이런 단추를 흐리게만 두고 아무 말도 하지 않았습니다(그래서 "단추가 다
     * 고장 났다"고 보였습니다). 이제는 흐리게 두되 누를 수는 있게 하고, 누르면 이 말을 띄웁니다.
     */
    fun unavailableMessage(action: Action, canPlay: Boolean, canDownload: Boolean): String? {
        return when (action) {
            Action.PLAYER -> when {
                canPlay -> null
                canDownload -> "이 영상은 내장 플레이어로 틀 수 없어요. ⬇ 로 저장한 뒤 재생해 주세요"
                else -> "이 페이지에서는 내장 플레이어로 틀 영상 주소를 못 찾았어요"
            }
            Action.DOWNLOAD -> if (canDownload) null else "이 페이지에서는 다운로드할 영상 주소를 못 찾았어요"
            else -> null
        }
    }

    /**
     * 닫아 둔 영상·세션의 열쇠. 페이지 주소와 잡힌 스트림 주소로 만듭니다.
     * 둘 다 비어 있으면 빈 문자열(닫기 기록을 만들지 않음)입니다.
     */
    fun key(pageUrl: String, streamUrl: String?): String {
        val page = cleanUrl(pageUrl)
        val stream = cleanUrl(streamUrl ?: "")
        if (page.isEmpty() && stream.isEmpty()) return ""
        return page + "|" + stream
    }

    /**
     * 사용자가 닫아 둔 영상인지.
     *
     * 스트림이 잡히기 전에 닫았을 수도 있으므로(광고가 먼저 재생되는 동안 등) 페이지 열쇠만으로
     * 닫은 경우도 그 페이지에서는 계속 닫힌 것으로 봅니다. 반대로 다른 스트림을 골라 닫았다면
     * 그 스트림에서만 닫히고, 같은 페이지의 다른 영상으로 가면 다시 뜹니다.
     */
    fun isDismissed(dismissedKey: String?, pageUrl: String, streamUrl: String?): Boolean {
        if (dismissedKey.isNullOrEmpty()) return false
        if (dismissedKey == key(pageUrl, streamUrl)) return true
        val pageOnly = key(pageUrl, null)
        return pageOnly.isNotEmpty() && dismissedKey == pageOnly
    }

    /**
     * 주소에서 조각(#)과 재생 위치 같은 군더더기를 덜어 냅니다.
     * 같은 영상의 `?v=abc&t=35` 와 `?v=abc&t=90` 이 다른 영상으로 보이지 않게 하기 위한 것입니다.
     */
    fun cleanUrl(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""
        text = text.substringBefore('#')
        val base = text.substringBefore('?')
        val query = text.substringAfter('?', "")
        if (query.isEmpty()) return base
        val kept = query.split('&').filter { part ->
            val name = part.substringBefore('=').lowercase()
            name.isNotEmpty() && !DROPPED_QUERY.contains(name) && !name.startsWith("utm_")
        }
        return if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
    }

    /** 영상 위치만 바꾸는 인자들 (같은 영상으로 봅니다). */
    private val DROPPED_QUERY = setOf("t", "start", "time_continue", "si", "pp", "feature")
}
