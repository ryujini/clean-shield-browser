package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 밝기·볼륨 손짓 구역 (v2.2.3 → v2.3.1).
 *
 * v2.3.1: 왼쪽 20% = 밝기, 오른쪽 20% = 볼륨, 가운데 60% = 손짓 없음(페이지 스크롤).
 * v2.2.3 은 30%/30% 였는데, 사용자가 "페이지를 조작하려 해도 밝기·볼륨이 먹는다"고 해서
 * 가장자리를 20% 로 더 좁혔습니다.
 */
class GestureZonesTest {

    private val width = 1080

    @Test
    fun theLeftTwentyPercentIsBrightness() {
        assertEquals(GestureZones.BRIGHTNESS, GestureZones.zoneFor(0f, width))
        assertEquals(GestureZones.BRIGHTNESS, GestureZones.zoneFor(100f, width))
        // 0.20 * 1080 = 216 — 그 직전까지가 밝기입니다.
        assertEquals(GestureZones.BRIGHTNESS, GestureZones.zoneFor(215f, width))
    }

    @Test
    fun theRightTwentyPercentIsVolume() {
        assertEquals(GestureZones.VOLUME, GestureZones.zoneFor(1079f, width))
        assertEquals(GestureZones.VOLUME, GestureZones.zoneFor(900f, width))
        // 0.80 * 1080 = 864 — 그 다음부터가 볼륨입니다.
        assertEquals(GestureZones.VOLUME, GestureZones.zoneFor(865f, width))
    }

    @Test
    fun theMiddleSixtyPercentTakesNoGesture() {
        // 유튜브 설정 팝업을 스크롤하는 자리 — 여기서는 아무 값도 바뀌면 안 됩니다.
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(216f, width))
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(540f, width))
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(864f, width))
    }

    @Test
    fun theOldThirtyPercentEdgeIsNowThePage() {
        // v2.2.3 기준(0.30)이었던 자리는 이제 가운데 — 페이지 조작이 먹히지 않습니다.
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(324f, width))
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(756f, width))
    }

    @Test
    fun theHalfWidthIsAlwaysInTheMiddle() {
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(width / 2f, width))
    }

    @Test
    fun unknownWidthOrBrokenPositionTakesNoGesture() {
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(10f, 0))
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(Float.NaN, width))
    }

    @Test
    fun onlyTheEdgesAdjustBrightnessOrVolume() {
        assertTrue(GestureZones.isAdjust(GestureZones.BRIGHTNESS))
        assertTrue(GestureZones.isAdjust(GestureZones.VOLUME))
        assertFalse(GestureZones.isAdjust(GestureZones.NONE))
    }

    @Test
    fun theSummaryMatchesTheNewZones() {
        assertTrue(GestureZones.summary().contains("왼쪽 20%"))
        assertTrue(GestureZones.summary().contains("오른쪽 20%"))
        assertTrue(GestureZones.summary().contains("가운데 60%"))
    }

    @Test
    fun theZonesCoverTheWholeScreenInOrder() {
        var brightness = 0
        var volume = 0
        var middle = 0
        var x = 0
        while (x < width) {
            when (GestureZones.zoneFor(x.toFloat(), width)) {
                GestureZones.BRIGHTNESS -> brightness++
                GestureZones.VOLUME -> volume++
                else -> middle++
            }
            x += 1
        }
        // 1080 x 0.20 = 216 — float 반올림으로 ±1 픽셀 차이는 정상입니다.
        assertTrue("왼쪽 20% 가 밝기여야 합니다: " + brightness, Math.abs(brightness - 216) <= 2)
        assertTrue("오른쪽 20% 가 볼륨이어야 합니다: " + volume, Math.abs(volume - 216) <= 2)
        assertTrue("가운데 60% 는 손짓 없음이어야 합니다: " + middle, Math.abs(middle - 648) <= 2)
        assertEquals("빠진 픽셀이 없어야 합니다", width, brightness + volume + middle)
    }
}
