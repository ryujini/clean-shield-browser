package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 밝기·볼륨 손짓 구역 (v2.2.3, 요구사항 1).
 *
 * 왼쪽 30% = 밝기, 오른쪽 30% = 볼륨, 가운데 40% = 손짓 없음(페이지 스크롤).
 * v2.2.2 까지는 정확히 반(50%)으로 갈라, 가운데를 스크롤해도 값이 바뀌었습니다.
 */
class GestureZonesTest {

    private val width = 1080

    @Test
    fun theLeftThirtyPercentIsBrightness() {
        assertEquals(GestureZones.BRIGHTNESS, GestureZones.zoneFor(0f, width))
        assertEquals(GestureZones.BRIGHTNESS, GestureZones.zoneFor(100f, width))
        // 0.30 * 1080 = 324 — 그 직전까지가 밝기입니다.
        assertEquals(GestureZones.BRIGHTNESS, GestureZones.zoneFor(323f, width))
    }

    @Test
    fun theRightThirtyPercentIsVolume() {
        assertEquals(GestureZones.VOLUME, GestureZones.zoneFor(1079f, width))
        assertEquals(GestureZones.VOLUME, GestureZones.zoneFor(900f, width))
        // 0.70 * 1080 = 756 — 그 다음부터가 볼륨입니다.
        assertEquals(GestureZones.VOLUME, GestureZones.zoneFor(757f, width))
    }

    @Test
    fun theMiddleFortyPercentTakesNoGesture() {
        // 유튜브 설정 팝업을 스크롤하는 자리 — 여기서는 아무 값도 바뀌면 안 됩니다.
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(324f, width))
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(540f, width))
        assertEquals(GestureZones.NONE, GestureZones.zoneFor(756f, width))
    }

    @Test
    fun theHalfWidthIsNowInTheMiddle() {
        // 회귀 확인: 예전 기준(정확히 반)은 이제 가운데입니다.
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
        // 1080 x 0.30 = 324 — float 반올림으로 ±1 픽셀 차이는 정상입니다.
        assertTrue("왼쪽 30% 가 밝기여야 합니다: " + brightness, Math.abs(brightness - 324) <= 2)
        assertTrue("오른쪽 30% 가 볼륨이어야 합니다: " + volume, Math.abs(volume - 324) <= 2)
        assertTrue("가운데 40% 는 손짓 없음이어야 합니다: " + middle, Math.abs(middle - 432) <= 2)
        assertEquals("빠진 픽셀이 없어야 합니다", width, brightness + volume + middle)
    }
}
