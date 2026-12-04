package com.ryujini.cleanshieldbrowser

/**
 * v2.3.5 (사용자 요구사항 2-⛶): 플로팅 바의 `⛶` 를 **진짜 손가락 터치**로 바꾸기 위한 계산.
 *
 * ## 왜 필요한가
 *
 * 페이지에 `element.requestFullscreen()` 을 JavaScript 로 불러도, Android WebView 는 "사용자가
 * 직접 누른 것"이 아니라고 보고 거절합니다. 그래서 v2.3.4 까지는 `⛶` 를 눌러도 아무 일이
 * 일어나지 않았습니다(그리고 바만 사라져 "고장 났다"고 보였습니다).
 *
 * [Scripts.FULLSCREEN_BUTTON] 이 전체화면 단추의 위치를 **화면 비율(0~1)** 로 알려 주면, 앱이
 * 그 자리에 `ACTION_DOWN` → `ACTION_UP` 을 보냅니다. 비율로 받기 때문에 화면 배율·확대와
 * 상관없이 WebView 안의 같은 자리를 칩니다.
 *
 * 위치를 고르는 규칙만 여기에 두어 기기 없이 단위 테스트합니다.
 */
object BarTouch {

    /** 무엇을 칠지. */
    enum class Kind {
        /** 칠 곳을 찾지 못했습니다. */
        NONE,

        /** 전체화면 단추가 보입니다 — 그 자리를 칩니다. */
        BUTTON,

        /** 컨트롤이 숨어 있습니다 — 영상 가운데를 한 번 톡 쳐 띄운 뒤 다시 묻습니다. */
        REVEAL,

        /** 전체화면 단추가 없는 일반 `<video controls>` — 오른쪽 아래를 칩니다. */
        CORNER,

        /** 유튜브 광고가 재생 중입니다 — 광고를 키우지 않고 안내만 합니다. */
        AD
    }

    /** 어디를 칠지. [fx]·[fy] 는 화면 가로·세로 비율(0~1)입니다. */
    data class Aim(val kind: Kind, val fx: Float = 0.5f, val fy: Float = 0.5f)

    /** 아무것도 칠 수 없을 때. */
    val NONE = Aim(Kind.NONE)

    /**
     * [Scripts.FULLSCREEN_BUTTON] 의 답을 풀어 칠 곳으로 돌립니다.
     * `"B|0.93|0.94"`, `"H|0.5|0.4"`, `"V|0.9|0.9"` 를 읽고, 그 밖의 값은 [NONE] 입니다.
     */
    fun parse(raw: String?): Aim {
        val text = (raw ?: "").trim().trim('"')
        if (text.isEmpty()) return NONE
        if (text == "A") return Aim(Kind.AD)
        val parts = text.split('|')
        if (parts.size < 3) return NONE
        val kind = when (parts[0]) {
            "B" -> Kind.BUTTON
            "H" -> Kind.REVEAL
            "V" -> Kind.CORNER
            "A" -> return Aim(Kind.AD)
            else -> return NONE
        }
        val fx = parts[1].trim().toFloatOrNull() ?: return NONE
        val fy = parts[2].trim().toFloatOrNull() ?: return NONE
        if (!fx.isFinite() || !fy.isFinite()) return NONE
        return Aim(kind, clamp(fx), clamp(fy))
    }

    /** 화면 비율(0~1)을 0.5% 안쪽으로 밀어, 화면 가장자리·시스템 제스처 영역을 피합니다. */
    fun clamp(value: Float): Float = value.coerceIn(0.005f, 0.995f)

    /** 비율을 [width]×[height] 뷰의 좌표(px)로 바꿉니다. */
    fun point(fx: Float, fy: Float, width: Int, height: Int): FloatArray {
        val safeW = if (width > 0) width.toFloat() else 1f
        val safeH = if (height > 0) height.toFloat() else 1f
        return floatArrayOf(clamp(fx) * safeW, clamp(fy) * safeH)
    }

    /** 한 번 톡: 손가락을 대고 있는 시간. 이보다 짧으면 WebView 가 탭으로 보지 않을 수 있습니다. */
    const val TAP_HOLD_MS = 45L

    /** 컨트롤이 뜨기를 기다리는 시간(유튜브는 약 0.2~0.3초에 컨트롤을 그립니다). */
    const val REVEAL_WAIT_MS = 420L

    /** 전체화면으로 바뀌었는지 기다려 보는 시간. */
    const val FULLSCREEN_WAIT_MS = 900L
}
