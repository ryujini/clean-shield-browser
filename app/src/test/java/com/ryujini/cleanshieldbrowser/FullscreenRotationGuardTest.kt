package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 가로 → 세로 전환에서만 웹 전체화면을 빠져나오는 규칙 검증 (v2.1.8, 요구사항 4).
 *
 * 처음부터 세로로 켠 영상은 절대 튕기면 안 되고, 가로로 보다가 폰을 세로로 돌렸을 때만
 * 0.5초 뒤에 웹 화면으로 돌아옵니다. 세로로 가는 도중 다시 가로가 되면 취소됩니다.
 */
class FullscreenRotationGuardTest {

    @Test
    fun landscapeThenPortraitAsksForAnExitCheck() {
        val guard = FullscreenRotationGuard()
        guard.start()

        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(90))
        assertEquals(
            "가로에서 세로로 돌리면 0.5초 뒤 확인을 예약합니다",
            FullscreenRotationGuard.Action.SCHEDULE_EXIT,
            guard.onOrientation(0)
        )
        // 0.5초 뒤에도 세로면 빠져나옵니다.
        assertTrue(guard.confirm(2))
        // 한 번 빠져나온 뒤에는 다시 예약하지 않습니다.
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(3))
    }

    @Test
    fun aVideoThatStartsInPortraitNeverJumpsOut() {
        val guard = FullscreenRotationGuard()
        guard.start()

        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(0))
        assertFalse("처음부터 세로인 영상은 빠져나오면 안 됩니다", guard.confirm(0))
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(350))
    }

    @Test
    fun goingBackToLandscapeCancelsTheExit() {
        val guard = FullscreenRotationGuard()
        guard.start()
        guard.onOrientation(270)
        assertEquals(FullscreenRotationGuard.Action.SCHEDULE_EXIT, guard.onOrientation(180))
        assertEquals(
            "다시 가로로 돌아오면 예약을 취소합니다",
            FullscreenRotationGuard.Action.CANCEL_EXIT,
            guard.onOrientation(90)
        )
        assertFalse("취소된 뒤에는 빠져나오지 않습니다", guard.confirm(90))
    }

    @Test
    fun leavingFullscreenStopsWatching() {
        val guard = FullscreenRotationGuard()
        guard.start()
        guard.onOrientation(90)
        guard.stop()
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(0))
        assertFalse(guard.confirm(0))
    }

    @Test
    fun orientationBuckets() {
        assertTrue(FullscreenRotationGuard.isLandscape(90))
        assertTrue(FullscreenRotationGuard.isLandscape(270))
        assertTrue(FullscreenRotationGuard.isLandscape(45))
        assertTrue(FullscreenRotationGuard.isLandscape(314))
        assertFalse(FullscreenRotationGuard.isLandscape(0))
        assertFalse(FullscreenRotationGuard.isLandscape(180))

        assertTrue(FullscreenRotationGuard.isPortrait(0))
        assertTrue(FullscreenRotationGuard.isPortrait(180))
        assertTrue(FullscreenRotationGuard.isPortrait(359))
        assertFalse(FullscreenRotationGuard.isPortrait(90))
    }

    @Test
    fun aFlatPhoneOnTheTableIsIgnored() {
        val guard = FullscreenRotationGuard()
        guard.start()
        guard.onOrientation(90)
        // 센서가 알 수 없는 값(-1)을 주는 순간은 무시합니다.
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(-1))
    }
}
