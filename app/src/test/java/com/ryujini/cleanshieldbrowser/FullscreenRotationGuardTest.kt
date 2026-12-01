package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 가로 → 세로 전환에서만 웹 전체화면을 빠져나오는 규칙 검증 (v2.1.8 → v2.2.2).
 *
 * v2.2.2 (요구사항 4): 가로(`60..120`, `240..300`)와 정립 세로(`0..25`, `335..359`) 사이에
 * 데드존을 두고, 확인 지연을 1.0초로 늘렸습니다. 기울인 자세·거꾸로 든 세로는 어느 쪽으로도
 * 세지 않습니다.
 */
class FullscreenRotationGuardTest {

    @Test
    fun landscapeThenPortraitAsksForAnExitCheck() {
        val guard = FullscreenRotationGuard()
        guard.start()

        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(90))
        assertEquals(
            "가로에서 세로로 돌리면 1초 뒤 확인을 예약합니다",
            FullscreenRotationGuard.Action.SCHEDULE_EXIT,
            guard.onOrientation(5)
        )
        // 1초 뒤에도 세로면 빠져나옵니다.
        assertTrue(guard.confirm(2))
        // 한 번 빠져나온 뒤에는 다시 예약하지 않습니다.
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(3))
    }

    @Test
    fun aVideoThatStartsInPortraitNeverJumpsOut() {
        val guard = FullscreenRotationGuard()
        guard.start()

        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(2))
        assertFalse("처음부터 세로인 영상은 빠져나오면 안 됩니다", guard.confirm(2))
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(350))
    }

    @Test
    fun goingBackToLandscapeCancelsTheExit() {
        val guard = FullscreenRotationGuard()
        guard.start()
        guard.onOrientation(270)
        assertEquals(FullscreenRotationGuard.Action.SCHEDULE_EXIT, guard.onOrientation(10))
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
        assertTrue(FullscreenRotationGuard.isLandscape(60))
        assertTrue(FullscreenRotationGuard.isLandscape(300))
        assertFalse("45도는 아직 기울인 사이값입니다", FullscreenRotationGuard.isLandscape(45))
        assertFalse(FullscreenRotationGuard.isLandscape(0))
        assertFalse(FullscreenRotationGuard.isLandscape(180))

        assertTrue(FullscreenRotationGuard.isPortrait(0))
        assertTrue(FullscreenRotationGuard.isPortrait(25))
        assertTrue(FullscreenRotationGuard.isPortrait(359))
        assertFalse("거꾸로 든 세로(180도)는 세로로 보지 않습니다", FullscreenRotationGuard.isPortrait(180))
        assertFalse(FullscreenRotationGuard.isPortrait(150))
        assertFalse(FullscreenRotationGuard.isPortrait(90))
    }

    @Test
    fun tiltedAndUpsideDownPositionsAreTheDeadZone() {
        // 폰을 들고 자세를 바꾸는 도중의 값 — 어느 쪽으로도 세지 않습니다.
        assertTrue(FullscreenRotationGuard.isDeadZone(30))
        assertTrue(FullscreenRotationGuard.isDeadZone(50))
        assertTrue(FullscreenRotationGuard.isDeadZone(130))
        assertTrue(FullscreenRotationGuard.isDeadZone(180))
        assertTrue(FullscreenRotationGuard.isDeadZone(320))
        assertFalse(FullscreenRotationGuard.isDeadZone(0))
        assertFalse(FullscreenRotationGuard.isDeadZone(90))
    }

    @Test
    fun aFlatPhoneOnTheTableIsIgnored() {
        val guard = FullscreenRotationGuard()
        guard.start()
        guard.onOrientation(90)
        // 센서가 알 수 없는 값(-1)을 주는 순간은 무시합니다.
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(-1))
        // 데드존(기울인 자세)에서도 예약하지 않습니다.
        assertEquals(FullscreenRotationGuard.Action.NONE, guard.onOrientation(35))
    }

    @Test
    fun confirmDelayIsOneSecond() {
        assertEquals(1000L, FullscreenRotationGuard.CONFIRM_DELAY_MS)
    }
}
