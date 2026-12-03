package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 전체화면 `오프닝 건너뛰기` 단추 규칙 (v2.3.1, 요구사항 2).
 *
 * - 읽을 수 있는 페이지: 재생 중 + 0~180초 + 이번 세션에 아직 안 씀.
 * - 읽을 수 없는 cross-origin iframe(티비몬 등): 진입 1.2초 뒤 한 번, 세션에 한 번.
 */
class FullscreenSkipRuleTest {

    @Test
    fun readablePageShowsOnlyInTheOpeningWindow() {
        assertTrue(FullscreenSkipRule.shouldShowReadable(true, 0, used = false))
        assertTrue(FullscreenSkipRule.shouldShowReadable(true, 120, used = false))
        assertTrue(FullscreenSkipRule.shouldShowReadable(true, 180, used = false))
        assertFalse("3분을 넘긴 이어보기에는 뜨지 않습니다", FullscreenSkipRule.shouldShowReadable(true, 181, used = false))
        assertFalse("일시정지 상태에서는 뜨지 않습니다", FullscreenSkipRule.shouldShowReadable(false, 10, used = false))
        assertFalse("이번 세션에 이미 썼으면 다시 뜨지 않습니다", FullscreenSkipRule.shouldShowReadable(true, 10, used = true))
    }

    @Test
    fun negativePositionIsNotAnOpening() {
        assertFalse(FullscreenSkipRule.inOpeningWindow(-1))
        assertTrue(FullscreenSkipRule.inOpeningWindow(0))
        assertTrue(FullscreenSkipRule.inOpeningWindow(180))
        assertFalse(FullscreenSkipRule.inOpeningWindow(181))
    }

    @Test
    fun opaquePageWaitsThenShowsOnce() {
        assertFalse("너무 이르면 뜨지 않습니다", FullscreenSkipRule.shouldShowOpaque(0, false, false, false))
        assertFalse(FullscreenSkipRule.shouldShowOpaque(1199, false, false, false))
        assertTrue(FullscreenSkipRule.shouldShowOpaque(1200, false, false, false))
    }

    @Test
    fun opaquePageNeverShowsTwiceInOneSession() {
        assertFalse(FullscreenSkipRule.shouldShowOpaque(5000, used = true, seen = false, tried = false))
        assertFalse(FullscreenSkipRule.shouldShowOpaque(5000, used = false, seen = true, tried = false))
        assertFalse(FullscreenSkipRule.shouldShowOpaque(5000, used = false, seen = false, tried = true))
    }

    @Test
    fun theButtonLivesFifteenSeconds() {
        assertEquals(15000L, FullscreenSkipRule.SHOW_MS)
        assertEquals(1200L, FullscreenSkipRule.OPAQUE_DELAY_MS)
        assertEquals(180, FullscreenSkipRule.OPENING_WINDOW_SECONDS)
    }
}
