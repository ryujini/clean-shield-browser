package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 포커스 녹화 크기·화질 계산 검증 (v2.2.2, 요구사항 1).
 *
 * v2.2.1 까지는 부호화기 해상도가 화면 전체(예: 1080×2400)라 영상 아래·위에 검은 여백이
 * 담겼습니다. v2.2.2 는 잘라 낸 영상 크기(짝수 정렬)에 딱 맞추고, 비트레이트 3.5~4Mbps·
 * 키프레임 2초로 용량을 줄입니다.
 */
class RecordProfileTest {

    @Test
    fun encoderSizeIsTheCroppedVideoAreaNotTheWholeScreen() {
        // 1080×2400 화면 가운데의 1080×607 영상 → 짝수 정렬한 1080×606.
        val size = RecordProfile.encoderSize(1080, 2400, 1080, 607)
        assertEquals(1080, size[0])
        assertEquals(606, size[1])
    }

    @Test
    fun noCropKeepsTheWholeScreen() {
        val size = RecordProfile.encoderSize(1080, 2400, 0, 0)
        assertEquals(1080, size[0])
        assertEquals(2400, size[1])
    }

    @Test
    fun aCropThatIsAlmostTheWholeScreenKeepsTheWholeScreen() {
        val size = RecordProfile.encoderSize(1080, 2400, 1080, 2398)
        assertEquals(1080, size[0])
        assertEquals(2400, size[1])
    }

    @Test
    fun oddCropIsRoundedToEven() {
        val size = RecordProfile.encoderSize(1080, 2400, 1079, 601)
        assertEquals(1078, size[0])
        assertEquals(600, size[1])
    }

    @Test
    fun aTinyCropFallsBackToTheWholeScreen() {
        // 잘라 낼 영역이 부호화기 최소 크기보다 작으면 화면 전체를 씁니다.
        val size = RecordProfile.encoderSize(1080, 2400, 10, 10)
        assertEquals(1080, size[0])
        assertEquals(2400, size[1])
    }

    @Test
    fun cropIsNeverBiggerThanTheScreen() {
        val size = RecordProfile.encoderSize(1080, 1920, 1400, 2000)
        assertTrue(size[0] <= 1080)
        assertTrue(size[1] <= 1920)
    }

    @Test
    fun bitRateSitsBetweenThreePointFiveAndFourMbps() {
        assertEquals(4_000_000, RecordProfile.bitRate(1080, 1920))
        assertEquals(3_500_000, RecordProfile.bitRate(320, 240))
        assertEquals(3_500_000, RecordProfile.bitRate(1080, 606))
        assertTrue(RecordProfile.bitRate(1080, 606) in 3_500_000..4_000_000)
    }

    @Test
    fun keyFrameIntervalIsTwoToThreeSeconds() {
        assertTrue(RecordProfile.keyFrameSeconds() in 2..3)
    }

    @Test
    fun croppedRecordingIsAboutAQuarterOfTheScreenArea() {
        // 1080×2400 화면에서 1080×606 영상만 담으면 화면 전체의 1/4 입니다.
        val factor = RecordProfile.shrinkFactor(1080, 2400, 1080, 606)
        assertTrue("줄어든 배수가 3.5~4.5 사이여야 합니다: $factor", factor in 3.5f..4.5f)
        assertEquals(1f, RecordProfile.shrinkFactor(1080, 2400, 1080, 2400), 0.001f)
    }
}
