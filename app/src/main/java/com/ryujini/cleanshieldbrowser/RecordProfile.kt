package com.ryujini.cleanshieldbrowser

/**
 * 포커스 녹화 파일의 **크기와 화질**을 정하는 순수 계산 (v2.2.2, 요구사항 1).
 *
 * v2.2.1 까지는 화면 전체 크기(예: 1080×2400)로 부호화기를 열어 두고 영상 영역만 그 위에
 * 그렸습니다. 그래서 MP4 안에는 영상 아래·위에 **검은 여백**이 그대로 남았고, 파일도
 * 화면 전체를 담은 것과 비슷하게 컸습니다.
 *
 * v2.2.2 부터는 부호화기 해상도를 **잘라 낸 영상 크기(짝수 정렬)** 에 딱 맞추고,
 * 비트레이트는 3.5~4Mbps, 키프레임은 2초로 잡습니다. 여백이 사라지고 용량은 대략 1/4 이 됩니다.
 *
 * 기기 없이 단위 테스트([com.ryujini.cleanshieldbrowser.RecordProfileTest])로 확인할 수 있습니다.
 */
object RecordProfile {

    /** v2.2.2: 포커스 녹화 비트레이트의 아래·위 한계 (3.5~4Mbps). */
    const val MIN_BIT_RATE = 3_500_000
    const val MAX_BIT_RATE = 4_000_000

    /** v2.2.2: 키프레임 간격(초). 2~3초 사이에서 2초로 잡습니다. */
    const val KEY_FRAME_SECONDS = 2

    /** 부호화기가 받아 주는 가장 작은 변. */
    const val MIN_SIDE = 16

    /** 1080p(1920×1080)에서 [MAX_BIT_RATE] 가 되도록 맞추는 기준 화소 수. */
    private const val FULL_HD_PIXELS = 1920.0 * 1080.0

    /** 짝수로 맞춥니다 (H.264 부호화기는 홀수 크기를 싫어합니다). */
    fun even(value: Int): Int {
        val doubled = (value.coerceAtLeast(0) / 2) * 2
        return doubled
    }

    /**
     * 부호화기에 넘길 영상 크기.
     *
     * @param screenWidth 화면(녹화 원본) 가로
     * @param screenHeight 화면(녹화 원본) 세로
     * @param cropWidth 잘라 낸 영상 영역 가로 (0 이면 자르지 않음)
     * @param cropHeight 잘라 낸 영상 영역 세로 (0 이면 자르지 않음)
     * @return [가로, 세로] — 짝수 정렬, 화면보다 크지 않고, 16 이상
     */
    fun encoderSize(
        screenWidth: Int,
        screenHeight: Int,
        cropWidth: Int,
        cropHeight: Int
    ): IntArray {
        val screenW = even(screenWidth.coerceAtLeast(0)).coerceAtLeast(MIN_SIDE)
        val screenH = even(screenHeight.coerceAtLeast(0)).coerceAtLeast(MIN_SIDE)
        val cropW = even(cropWidth)
        val cropH = even(cropHeight)
        // 자를 영역이 없거나 화면 전체와 같으면(여백이 없으면) 화면 크기 그대로.
        if (cropW < MIN_SIDE || cropH < MIN_SIDE) return intArrayOf(screenW, screenH)
        if (cropW >= screenW - 8 && cropH >= screenH - 8) return intArrayOf(screenW, screenH)
        return intArrayOf(
            cropW.coerceAtMost(screenW).coerceAtLeast(MIN_SIDE),
            cropH.coerceAtMost(screenH).coerceAtLeast(MIN_SIDE)
        )
    }

    /**
     * 크기에 맞춘 비트레이트. 1080p 에서 4Mbps, 작은 영상은 3.5Mbps 아래로 내리지 않습니다.
     */
    fun bitRate(width: Int, height: Int): Int {
        val pixels = width.toDouble().coerceAtLeast(1.0) * height.toDouble().coerceAtLeast(1.0)
        val scaled = (MAX_BIT_RATE * (pixels / FULL_HD_PIXELS)).toInt()
        return scaled.coerceIn(MIN_BIT_RATE, MAX_BIT_RATE)
    }

    /** 키프레임 간격(초). */
    fun keyFrameSeconds(): Int = KEY_FRAME_SECONDS

    /**
     * 같은 크기의 화면 전체를 담았을 때와 견줘 몇 배로 줄어드는지(대략).
     * 영상 영역이 화면의 1/4 이면 4.0 을 돌려줍니다. 화면 전체면 1.0.
     */
    fun shrinkFactor(screenWidth: Int, screenHeight: Int, videoWidth: Int, videoHeight: Int): Float {
        val screenPixels = screenWidth.toLong().coerceAtLeast(1L) * screenHeight.toLong().coerceAtLeast(1L)
        val videoPixels = videoWidth.toLong().coerceAtLeast(1L) * videoHeight.toLong().coerceAtLeast(1L)
        if (videoPixels >= screenPixels) return 1f
        return screenPixels.toFloat() / videoPixels.toFloat()
    }
}
