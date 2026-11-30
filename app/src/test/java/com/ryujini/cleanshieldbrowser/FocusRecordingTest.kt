package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * 포커스 녹화 화면과 잘라 낼 영역 검증 (v2.1.8, 요구사항 5 — Aloha 스타일).
 *
 * 녹화가 시작되면 화면 전체를 덮는 판이 터치를 모두 받아 다른 조작을 잠그고, `⏹ 정지` 하나만
 * 남습니다. 3초 동안 손대지 않으면 그 단추가 흐려지고, 다시 만지면 선명해집니다.
 * 녹화에 담기는 영역([VideoRect])은 영상이 실제로 그려지는 가운데 네모입니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FocusRecordingTest {

    // ------------------------------------------------------------- 잘라 낼 영역

    @Test
    fun cropIsTheVideoRectCenteredInTheScreen() {
        // 2400x1080 가로 화면에 16:9 영상 → 위아래가 아니라 좌우에 검은 띠가 생기고,
        // 영상은 1920x1080 으로 가운데에 놓입니다.
        val rect = VideoRect.fitIn(2400, 1080, 16f / 9f)

        assertEquals(1920, rect.width())
        assertEquals(1080, rect.height())
        assertEquals("가운데에 놓여야 합니다", 240, rect.left)
        assertEquals("가운데에 놓여야 합니다", 240, 2400 - rect.right)
        assertTrue("화면 크기를 넘지 않습니다", rect.right <= 2400 && rect.bottom <= 1080)
    }

    @Test
    fun cropIsSymmetricSoAFlipCannotChangeIt() {
        val rect = VideoRect.fitIn(1080, 2400, 16f / 9f)
        assertEquals(1080, rect.width())
        assertEquals(608, rect.height())
        assertEquals(
            "위아래 여백이 같아야(대칭) 녹화 화면이 뒤집혀도 같은 영역입니다",
            rect.top,
            2400 - rect.bottom
        )
    }

    @Test
    fun oddSizesBecomeEvenForTheEncoder() {
        val rect = VideoRect.fitIn(1001, 999, 1.5f)
        assertEquals("부호화기는 짝수 크기를 요구합니다", 0, rect.width() % 2)
        assertEquals(0, rect.height() % 2)
    }

    @Test
    fun aViewThatIsNotLaidOutGivesNoCrop() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = View(activity)
        assertEquals(null, VideoRect.onScreen(view, 16f / 9f))
        assertNotNull(VideoRect.fitIn(1920, 1080, 16f / 9f))
    }

    // ------------------------------------------------------------- 포커스 화면

    @Test
    fun theOnlyControlIsTheStopButtonAndItIsSolidAtFirst() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val overlay = RecordingOverlay(activity)
        overlay.attach()

        assertTrue(overlay.isAttached)
        assertEquals("⏹ 정지", overlay.stopButton.text.toString())
        assertEquals(1f, overlay.stopAlpha, 0.01f)
        assertFalse(overlay.isFaint)
    }

    @Test
    fun afterThreeSecondsWithoutTouchTheStopButtonFadesAndATouchBringsItBack() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val overlay = RecordingOverlay(activity)
        overlay.attach()

        // 2초까지는 그대로입니다.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000))
        assertFalse("2초 만에는 흐려지면 안 됩니다", overlay.isFaint)

        // 3초가 지나면 흐려집니다.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_200))
        assertTrue("3초 동안 손대지 않으면 흐려져야 합니다", overlay.isFaint)

        // 화면을 다시 만지면 곧바로 선명해집니다.
        val down = MotionEvent.obtain(
            SystemClock.uptimeMillis(), SystemClock.uptimeMillis(),
            MotionEvent.ACTION_DOWN, 5f, 5f, 0
        )
        overlay.root.dispatchTouchEvent(down)
        down.recycle()

        assertFalse("만지면 다시 선명해야 합니다", overlay.isFaint)
        assertEquals(1f, overlay.stopAlpha, 0.01f)
    }

    @Test
    fun touchesNeverReachTheControlsBehind() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        var behindTouched = 0
        val behind = View(activity).apply {
            isClickable = true
            setOnTouchListener { _, _ ->
                behindTouched++
                false
            }
        }
        host.addView(behind)

        val overlay = RecordingOverlay(activity)
        var stops = 0
        overlay.onStop = { stops++ }
        overlay.attach()

        // 판 위를 문질러도 뒤쪽 뷰는 손대지 못합니다.
        val down = MotionEvent.obtain(
            SystemClock.uptimeMillis(), SystemClock.uptimeMillis(),
            MotionEvent.ACTION_DOWN, 5f, 5f, 0
        )
        overlay.root.dispatchTouchEvent(down)
        down.recycle()

        assertEquals("뒤쪽 컨트롤은 잠겨야 합니다", 0, behindTouched)

        overlay.stopButton.performClick()
        assertEquals("⏹ 를 누르면 녹화를 멈춥니다", 1, stops)

        overlay.detach()
        assertFalse(overlay.isAttached)
    }
}
