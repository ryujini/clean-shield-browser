package com.ryujini.cleanshieldbrowser

/**
 * 두 손가락만으로 `원본 → 꽉찬화면 → 최대 5배` 를 오가는 배율 규칙 (v2.1.7, 요구사항 5).
 *
 * v2.1.6 까지는 구석에 `⛶ 꽉찬화면` 단추를 두어 눌러서 배율을 돌렸습니다. v2.1.7 부터는
 * 그 단추를 없애고, **손가락을 벌리고 오므리는 것만으로** 세 단계를 오갑니다.
 *
 *  - 1.0배(원본)에서 조금 벌리면 → 꽉찬화면 배율([fillScale])에 딱 맞춰집니다.
 *  - 꽉찬화면에서 더 벌리면 → 그 배율 그대로 최대 5배까지 커집니다.
 *  - 5배에서 오므리면 → 꽉찬화면에서 한 번 잠깐 멈춘 듯 맞춰지고, 더 오므리면 1.0배로 돌아옵니다.
 *
 * 손을 떼는 순간 어디에 맞출지는 [snapTarget] 이 정합니다. 배율 계산만 하는 순수 함수라
 * 기기 없이 단위 테스트로도 그대로 확인할 수 있습니다. (PlayerBoxTouchTest)
 */
object PinchZoom {

    const val MIN_SCALE = 1f

    /**
     * v2.3.0 (요구사항 16): 최대 확대 배율을 8배 → **5배**로 낮췄습니다.
     * 8배는 손가락으로 맞추기 어렵고 영상이 흐려지기만 해서, 5배면 충분합니다.
     */
    const val MAX_SCALE = 5f

    /** 원본으로 볼지 꽉찬화면으로 볼지 가르는 경계 비율 (꽉찬화면 배율까지의 55%). */
    private const val TO_ORIGINAL = 0.55f

    /** 꽉찬화면에 맞출지 더 확대한 상태로 둘지 가르는 배수 (꽉찬화면 × 1.35). */
    private const val TO_FILL = 1.35f

    /** 벌리기 시작한 뒤 이만큼(±5%)은 손가락 떨림으로 보고 그대로 둡니다 (v2.2.2). */
    private const val DEAD_ZONE_LOW = 0.95f
    private const val DEAD_ZONE_HIGH = 1.05f

    fun clamp(value: Float): Float {
        if (!value.isFinite()) return MIN_SCALE
        return value.coerceIn(MIN_SCALE, MAX_SCALE)
    }

    /**
     * 손을 뗄 때 맞출 배율.
     *
     * @param zoom 지금 배율
     * @param fillScale 화면을 꽉 채우는 배율 (영상 비율과 화면 비율로 계산한 값, 보통 1.2~1.6)
     */
    fun snapTarget(zoom: Float, fillScale: Float): Float {
        val z = clamp(zoom)
        if (z <= 1.02f) return MIN_SCALE
        val fill = fillScale.coerceIn(1.05f, MAX_SCALE)
        // 원본과 꽉찬화면 사이에서 조금만 움직였으면 원본으로 돌아갑니다.
        if (z < MIN_SCALE + (fill - MIN_SCALE) * TO_ORIGINAL) return MIN_SCALE
        // 꽉찬화면 언저리면 꽉찬화면에 맞춥니다(최대 배율 근처는 그대로).
        if (z < fill * TO_FILL && z < MAX_SCALE * 0.9f) return fill
        return z
    }

    /** 두 손가락을 벌리던 중의 다음 배율(8배를 넘지 않게). */
    fun duringPinch(zoom: Float, factor: Float): Float {
        if (!factor.isFinite() || factor <= 0f) return clamp(zoom)
        return clamp(zoom * factor)
    }

    /**
     * 손가락을 벌리기 시작한 뒤 **누적 배율**로 이번 배율을 정합니다 (v2.2.2, 요구사항 3).
     *
     * v2.2.1 까지는 [duringPinch] 로 매 순간의 배율을 곱해 갔습니다. 그러면 손가락이 거의
     * 움직이지 않아도 1.001 씩 곱해진 값이 어긋나 쌓여, 조금만 만져도 배율이 튀고
     * `꽉찬화면` 언저리에서 붙잡기 어려웠습니다. 시작 배율 × 누적 배율로 계산하면
     * 손을 떼기 전까지 값이 한 방향으로만 움직입니다. 아주 작은 떨림(±5%)은 없는 것으로 봅니다.
     *
     * @param startZoom 벌리기 시작한 순간의 배율
     * @param cumulative 벌리기 시작한 뒤의 누적 배율(1.0 = 그대로)
     */
    fun duringPinchFrom(startZoom: Float, cumulative: Float): Float {
        if (!cumulative.isFinite() || cumulative <= 0f) return clamp(startZoom)
        val stable = if (cumulative > DEAD_ZONE_LOW && cumulative < DEAD_ZONE_HIGH) 1f else cumulative
        return clamp(clamp(startZoom) * stable)
    }

    /**
     * 손을 맨 뒤 화면 가운데에 잠깐 띄우는 안내 (v2.2.2, 요구사항 3).
     * 웹 전체화면과 재생 창이 같은 문구를 씁니다.
     */
    fun zoomLabel(zoom: Float, fillScale: Float): String {
        val z = clamp(zoom)
        val fill = fillScale.coerceIn(1.05f, MAX_SCALE)
        return when {
            z <= 1.02f -> "원본 크기"
            z >= MAX_SCALE - 0.1f -> "×" + Math.round(MAX_SCALE) + " 최대"
            Math.abs(z - fill) < 0.05f -> "꽉찬화면"
            else -> "×" + String.format(java.util.Locale.KOREA, "%.1f", z)
        }
    }

    /** 화면 비율과 영상 비율로 "꽉찬화면" 배율을 계산합니다(레터박스 기준). */
    fun fillScaleFor(holderWidth: Float, holderHeight: Float, videoAspect: Float): Float {
        val w = holderWidth.coerceAtLeast(1f)
        val h = holderHeight.coerceAtLeast(1f)
        val aspect = if (videoAspect.isFinite() && videoAspect > 0.01f) videoAspect else 16f / 9f
        val holderRatio = w / h
        val fittedW: Float
        val fittedH: Float
        if (aspect >= holderRatio) {
            fittedW = w
            fittedH = w / aspect
        } else {
            fittedH = h
            fittedW = h * aspect
        }
        var fill = maxOf(w / fittedW.coerceAtLeast(1f), h / fittedH.coerceAtLeast(1f))
        // 16:9 영상이 20:9 처럼 긴 화면에 들어오면 1.25배보다 작게 잡히지 않게 합니다.
        if (aspect in 1.5f..2.0f && holderRatio > 1.9f && fill < 1.25f) fill = 1.25f
        return fill.coerceIn(MIN_SCALE, MAX_SCALE)
    }
}
