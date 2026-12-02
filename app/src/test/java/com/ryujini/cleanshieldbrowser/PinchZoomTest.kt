package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 두 손가락만으로 `원본 → 꽉찬화면 → 최대 8배` 를 오가는 규칙 검증 (v2.1.7, 요구사항 5).
 *
 * v2.1.6 까지 있던 `⛶ 꽉찬화면` 단추를 없앴으므로, 단추 없이도 세 단계가 되는지를
 * 배율 계산만 따로 떼어 확인합니다.
 */
class PinchZoomTest {

    private val fill = 1.3f

    @Test
    fun originalStaysOriginal() {
        assertEquals(1f, PinchZoom.snapTarget(1f, fill), 0.001f)
        assertEquals(1f, PinchZoom.snapTarget(1.02f, fill), 0.001f)
    }

    @Test
    fun pinchOutJustALittleSnapsToFillScreen() {
        // 원본(1.0)과 꽉찬화면(1.3) 사이에서 조금만 벌리면 꽉찬화면에 맞춰집니다.
        assertEquals(fill, PinchZoom.snapTarget(1.2f, fill), 0.001f)
        assertEquals(fill, PinchZoom.snapTarget(1.3f, fill), 0.001f)
        // 꽉찬화면보다 조금 더 벌려도 손을 떼면 꽉찬화면으로 돌아옵니다.
        assertEquals(fill, PinchZoom.snapTarget(1.5f, fill), 0.001f)
    }

    @Test
    fun tinyWobbleFromOriginalGoesBackToOriginal() {
        // 1.0 에서 3% 만 흔들린 것은 확대로 보지 않습니다.
        assertEquals(1f, PinchZoom.snapTarget(1.1f, fill), 0.001f)
    }

    @Test
    fun pinchingFurtherKeepsTheBiggerZoom() {
        assertEquals(2.4f, PinchZoom.snapTarget(2.4f, fill), 0.001f)
        assertEquals(5f, PinchZoom.snapTarget(5f, fill), 0.001f)
    }

    @Test
    fun eightTimesIsTheCeiling() {
        assertEquals(PinchZoom.MAX_SCALE, PinchZoom.snapTarget(PinchZoom.MAX_SCALE, fill), 0.001f)
        assertEquals(PinchZoom.MAX_SCALE, PinchZoom.snapTarget(20f, fill), 0.001f)
        assertEquals(PinchZoom.MAX_SCALE, PinchZoom.duringPinch(4f, 10f), 0.001f)
    }

    @Test
    fun pinchingInFromEightStopsAtFillScreenThenOriginal() {
        // 8배에서 1.4배까지 오므리면 꽉찬화면에서 멈춥니다.
        assertEquals(fill, PinchZoom.snapTarget(1.4f, fill), 0.001f)
        // 더 오므려 1.05배가 되면 원본으로 돌아갑니다.
        assertEquals(1f, PinchZoom.snapTarget(1.05f, fill), 0.001f)
        // 8배에서 3배까지 오므리면 그 배율 그대로 둡니다.
        assertEquals(3f, PinchZoom.snapTarget(3f, fill), 0.001f)
    }

    @Test
    fun duringPinchFollowsTheFingersAndNeverExceedsEight() {
        assertEquals(1.5f, PinchZoom.duringPinch(1f, 1.5f), 0.001f)
        assertEquals(PinchZoom.MAX_SCALE, PinchZoom.duringPinch(6f, 2f), 0.001f)
        assertEquals(1f, PinchZoom.duringPinch(2f, 0.1f), 0.001f)
        // 이상한 값이 들어와도 배율이 망가지지 않습니다.
        assertEquals(1f, PinchZoom.duringPinch(1f, Float.NaN), 0.001f)
        assertEquals(1f, PinchZoom.duringPinch(1f, -3f), 0.001f)
    }

    @Test
    fun fillScaleFollowsScreenAndVideoShape() {
        // 16:9 영상이 20:9 처럼 긴 화면에 들어오면 위아래를 잘라 채우는 배율이 1.25배 이상입니다.
        val tall = PinchZoom.fillScaleFor(1080f, 2400f, 16f / 9f)
        assertTrue("꽉찬화면 배율이 너무 작습니다: $tall", tall >= 1.25f)
        // 영상과 화면 비율이 같으면 더 키울 필요가 없습니다.
        assertEquals(1f, PinchZoom.fillScaleFor(1920f, 1080f, 16f / 9f), 0.01f)
        // 알 수 없는 비율이어도 1~8배 안에서 답합니다.
        val weird = PinchZoom.fillScaleFor(1080f, 1920f, 0f)
        assertTrue(weird in 1f..PinchZoom.MAX_SCALE)
    }

    @Test
    fun fillScaleIsAtLeastOneSoPinchingNeverShrinksBelowOriginal() {
        assertEquals(1f, PinchZoom.clamp(0.2f), 0.001f)
        assertTrue(PinchZoom.fillScaleFor(1080f, 1920f, 16f / 9f) >= 1f)
    }

    // ---------------------------------------------------------------- v2.2.2 (요구사항 3)

    @Test
    fun cumulativePinchKeepsTheStartScaleAndIgnoresTinyWobble() {
        // 1.3배(꽉찬화면)에서 시작해 누적 1.5배가 되면 1.95배.
        assertEquals(1.95f, PinchZoom.duringPinchFrom(1.3f, 1.5f), 0.01f)
        // 1.3배에서 손가락이 3% 떨려도 배율이 튀지 않습니다.
        assertEquals(1.3f, PinchZoom.duringPinchFrom(1.3f, 1.03f), 0.001f)
        assertEquals(1.3f, PinchZoom.duringPinchFrom(1.3f, 0.97f), 0.001f)
        // 누적 1.9배는 그대로 반영됩니다.
        assertEquals(1.9f, PinchZoom.duringPinchFrom(1f, 1.9f), 0.001f)
    }

    @Test
    fun cumulativePinchStaysBetweenOneAndEight() {
        assertEquals(PinchZoom.MAX_SCALE, PinchZoom.duringPinchFrom(4f, 10f), 0.001f)
        assertEquals(1f, PinchZoom.duringPinchFrom(2f, 0.1f), 0.001f)
        assertEquals(1.3f, PinchZoom.duringPinchFrom(1.3f, Float.NaN), 0.001f)
        assertEquals(1.3f, PinchZoom.duringPinchFrom(1.3f, 0f), 0.001f)
    }

    @Test
    fun zoomLabelSaysFillScreenAndEightTimes() {
        assertEquals("원본 크기", PinchZoom.zoomLabel(1f, 1.3f))
        assertEquals("꽉찬화면", PinchZoom.zoomLabel(1.3f, 1.3f))
        assertEquals("×5 최대", PinchZoom.zoomLabel(PinchZoom.MAX_SCALE, 1.3f))
        assertEquals("×2.5", PinchZoom.zoomLabel(2.5f, 1.3f))
    }
}
