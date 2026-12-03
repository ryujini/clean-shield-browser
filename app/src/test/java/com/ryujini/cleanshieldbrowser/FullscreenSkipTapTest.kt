package com.ryujini.cleanshieldbrowser

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * v2.3.2 (수정 4): 티비몬 cross-origin 플레이어의 `오프닝 건너뛰기` 가 실제로 +40초를 하도록,
 * 오른쪽 화면에 **진짜 두 번 톡을 4회** 보내는지 확인합니다.
 *
 * 사용자 확인: 티비몬 플레이어는 오른쪽 화면 두 번 톡 = +10초. 방향키(`DPAD_RIGHT`)는 무시.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FullscreenSkipTapTest {

    @Test
    fun fourDoubleTapsAtTheRightSide() {
        val steps = FullscreenSkipTap.steps(1000, 500)
        assertEquals("두 번 톡 4회 = 누름·뗌 8번", 16, steps.size)

        // 첫 쌍: 누름 0ms, 뗌 40ms, 누름 80ms, 뗌 120ms
        assertEquals(0L, steps[0].at)
        assertTrue(steps[0].down)
        assertEquals(40L, steps[1].at)
        assertFalse(steps[1].down)
        assertEquals(80L, steps[2].at)
        assertTrue(steps[2].down)
        assertEquals(120L, steps[3].at)
        assertFalse(steps[3].down)

        // 다음 쌍은 280ms 뒤
        assertEquals(280L, steps[4].at)
        assertEquals(560L, steps[8].at)
        assertEquals(840L, steps[12].at)

        // 오른쪽 82%, 가운데
        assertEquals(820f, steps[0].x, 0.01f)
        assertEquals(250f, steps[0].y, 0.01f)

        // 마지막 뗌이 960ms
        assertEquals(960L, FullscreenSkipTap.durationMs(1000, 500))
    }

    @Test
    fun nothingToSendWhenTheViewHasNoSize() {
        assertTrue(FullscreenSkipTap.steps(0, 500).isEmpty())
        assertTrue(FullscreenSkipTap.steps(1000, 0).isEmpty())
        assertEquals(0L, FullscreenSkipTap.durationMs(0, 0))
    }

    @Test
    fun dispatchSendsRealTouchEventsToThePlayerView() {
        val seen = ArrayList<Pair<Int, Float>>()
        val view = object : View(org.robolectric.RuntimeEnvironment.getApplication()) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                seen.add(event.actionMasked to event.x)
                return true
            }
        }
        val handler = Handler(Looper.getMainLooper())
        assertTrue(FullscreenSkipTap.dispatch(handler, view, 1000, 500))
        // 예약된 동작을 모두 흘려보냅니다(약 1초).
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(2000))

        assertEquals("누름·뗌 8번이 뷰에 닿아야 합니다", 16, seen.size)
        assertEquals(MotionEvent.ACTION_DOWN, seen[0].first)
        assertEquals(MotionEvent.ACTION_UP, seen[1].first)
        assertEquals(MotionEvent.ACTION_DOWN, seen[2].first)
        assertEquals(820f, seen[0].second, 0.01f)
    }
}
