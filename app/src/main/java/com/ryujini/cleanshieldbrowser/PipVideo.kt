package com.ryujini.cleanshieldbrowser

/**
 * v2.3.5 (사용자 요구사항 1-4): 작은 창(PiP)의 **모양**을 정하는 계산만 모아 둡니다.
 *
 * Android 는 작은 창의 가로:세로 비율을 `0.42 ~ 2.39` 안에서만 받습니다. 세로로 찍힌 영상
 * (9:16 = 0.5625)을 가로 16:9 로 열면 위아래가 검게 남으므로, 페이지에서 읽은
 * `videoWidth`·`videoHeight` 로 비율을 맞춥니다.
 *
 * 화면을 만드는 일은 [MainActivity] 가 하고, 여기서는 숫자만 다룹니다. 기기 없이 단위 테스트로
 * 고정할 수 있게 하기 위해서입니다.
 */
object PipVideo {

    /** 비율을 읽지 못했을 때 쓰는 값(가로 영상). */
    const val DEFAULT_RATIO = 16f / 9f

    /** Android PiP 가 받는 가장 좁은 비율. */
    const val MIN_RATIO = 0.42f

    /** Android PiP 가 받는 가장 넓은 비율. */
    const val MAX_RATIO = 2.39f

    /** 영상의 실제 픽셀 크기. */
    data class Size(val width: Int, val height: Int) {
        val ratio: Float
            get() = if (width > 0 && height > 0) width.toFloat() / height.toFloat() else 0f
    }

    /**
     * [Scripts.PIP_FILL] 의 답 `"F|1280x720"` 을 풀어 영상 크기로 돌립니다.
     * 형식이 다르거나 0 이면 null 입니다.
     */
    fun parseFill(raw: String?): Size? {
        val text = (raw ?: "").trim().trim('"')
        if (!text.startsWith("F|")) return null
        val dims = text.removePrefix("F|")
        val width = dims.substringBefore('x').trim().toIntOrNull() ?: 0
        val height = dims.substringAfter('x', "").trim().toIntOrNull() ?: 0
        if (width <= 0 || height <= 0) return null
        return Size(width, height)
    }

    /**
     * [Scripts.PORTRAIT_VIDEO_PLAYING] 의 답 `"P:1280:720"` 을 풀어 영상 크기로 돌립니다.
     * 재생 중이 아니거나(`A`, 빈 문자열) 크기를 못 읽었으면 null 입니다.
     */
    fun parsePortrait(raw: String?): Size? {
        val parts = (raw ?: "").trim().trim('"').split(':')
        if (parts.size < 3 || parts[0] != "P") return null
        val width = parts[1].trim().toIntOrNull() ?: 0
        val height = parts[2].trim().toIntOrNull() ?: 0
        if (width <= 0 || height <= 0) return null
        return Size(width, height)
    }

    /** PiP 가 받는 범위로 다듬은 비율. 값이 없으면 가로 영상 비율입니다. */
    fun clampRatio(ratio: Float): Float {
        if (!ratio.isFinite() || ratio <= 0f) return DEFAULT_RATIO
        return ratio.coerceIn(MIN_RATIO, MAX_RATIO)
    }

    /**
     * `PictureInPictureParams.Builder().setAspectRatio(Rational(16, height))` 에 넣을 height.
     * 세로 영상이면 커지고(9:16 → 28), 가로 영상이면 9 입니다.
     */
    fun rationalHeight(ratio: Float): Int = Math.round(16f / clampRatio(ratio)).coerceIn(7, 38)
}
