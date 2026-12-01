package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 세로 → 가로 회전에서 자동 전체화면을 청하는 규칙 검증 (v2.2.2, 요구사항 5).
 *
 * 정립 세로에서 출발해 가로가 되고 1초 동안 가로 그대로일 때만 청합니다. 데드존은 무시하고,
 * 다시 세로로 돌아오면 예약을 취소합니다. 가로에서 시작한 경우(폰을 눕힌 채 앱을 연 경우)에는
 * 걸리지 않습니다.
 */
class RotateToFullscreenGuardTest {

    @Test
    fun portraitThenLandscapeAsksToEnterFullscreen() {
        val guard = RotateToFullscreenGuard()
        guard.start()

        assertEquals(RotateToFullscreenGuard.Action.NONE, guard.onOrientation(3))
        assertEquals(
            "세로에서 가로로 돌리면 1초 뒤 확인을 예약합니다",
            RotateToFullscreenGuard.Action.SCHEDULE_ENTER,
            guard.onOrientation(90)
        )
        assertTrue("1초 뒤에도 가로면 전체화면으로 들어갑니다", guard.confirm(92))
        // 한 번 들어간 뒤에는 다시 청하지 않습니다(전체화면은 따로 멈춥니다).
        assertEquals(RotateToFullscreenGuard.Action.NONE, guard.onOrientation(95))
    }

    @Test
    fun aPhoneThatStartsInLandscapeNeverAutoEnters() {
        val guard = RotateToFullscreenGuard()
        guard.start()

        assertEquals(RotateToFullscreenGuard.Action.NONE, guard.onOrientation(90))
        assertFalse(guard.confirm(90))
    }

    @Test
    fun goingBackToPortraitCancelsTheEntry() {
        val guard = RotateToFullscreenGuard()
        guard.start()
        guard.onOrientation(0)
        assertEquals(RotateToFullscreenGuard.Action.SCHEDULE_ENTER, guard.onOrientation(270))
        assertEquals(
            "다시 세로로 돌아오면 예약을 취소합니다",
            RotateToFullscreenGuard.Action.CANCEL_ENTER,
            guard.onOrientation(358)
        )
        assertFalse("취소된 뒤에는 전체화면으로 가지 않습니다", guard.confirm(0))
    }

    @Test
    fun deadZoneDoesNotTrigger() {
        val guard = RotateToFullscreenGuard()
        guard.start()
        guard.onOrientation(0)
        // 세로에서 45도로 기울인 사이값은 가로로 세지 않습니다.
        assertEquals(RotateToFullscreenGuard.Action.NONE, guard.onOrientation(45))
        assertFalse(guard.confirm(45))
        // 거꾸로 든 세로도 세로로 세지 않습니다.
        assertEquals(RotateToFullscreenGuard.Action.NONE, guard.onOrientation(180))
        assertFalse(guard.confirm(180))
    }

    @Test
    fun stoppingWatchingClearsState() {
        val guard = RotateToFullscreenGuard()
        guard.start()
        guard.onOrientation(0)
        guard.stop()
        assertEquals(RotateToFullscreenGuard.Action.NONE, guard.onOrientation(90))
        assertFalse(guard.confirm(90))
    }
}
