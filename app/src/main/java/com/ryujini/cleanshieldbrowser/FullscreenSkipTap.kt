package com.ryujini.cleanshieldbrowser

import android.os.Handler
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/**
 * v2.3.2 (VPN 아님 · 티비몬 `오프닝 건너뛰기` 수정 4): 사이트 플레이어에 **진짜 두 번 톡**을 보냅니다.
 *
 * ## 왜 필요한가
 *
 * 티비몬처럼 cross-origin iframe 안에 플레이어가 있으면 페이지 쪽에서 `<video>` 를 잡지 못해
 * `currentTime` 을 옮길 수 없습니다([Scripts.SKIP_OPENING_40] 이 빈 값을 돌려줌). v2.1.4 부터
 * 방향키(`DPAD_RIGHT`)를 보냈지만, 모바일 플레이어는 키를 무시해 아무 일도 일어나지 않았습니다.
 *
 * 사용자 확인: 티비몬 플레이어는 **오른쪽 화면을 두 번 톡(더블 탭)** 하면 10초 앞으로 갑니다.
 * 그래서 실제 `MotionEvent` 로 오른쪽 영역을 두 번 톡 ×4회(총 +40초) 보냅니다.
 *
 * ## 왜 `customView` 에 직접 보내나
 *
 * 웹 전체화면에서는 [android.webkit.WebChromeClient.onShowCustomView] 로 받은 `customView` 가
 * 실제 플레이어 뷰입니다. 바깥 `fullscreenHolder` 는 두 손가락 확대·두 번 톡 ±10초를 직접 잡는
 * 제스처 레이어라, 그쪽으로 보내면 우리 제스처가 먼저 먹습니다. `customView.dispatchTouchEvent`
 * 로 넣으면 플레이어(안쪽 WebView)가 그대로 받습니다.
 *
 * 시간·좌표 계산은 순수 함수로 떼어 두어 기기 없이 단위 테스트합니다([FullscreenSkipTapTest]).
 */
object FullscreenSkipTap {

    /** 오른쪽 영역을 몇 번 두 번 톡 할지 (10초 × 4 = 40초). */
    const val TAPS = 4

    /** 두 번 톡 안에서 첫 번째 톡과 두 번째 톡 사이. */
    const val INTRA_TAP_MS = 80L

    /** 한 번 톡에서 손가락을 대고 있는 시간(누름 → 뗌). */
    const val TAP_HOLD_MS = 40L

    /** 탭 쌍과 다음 탭 쌍 사이. */
    const val BETWEEN_PAIRS_MS = 280L

    /** 누를 가로 위치 (오른쪽 82%): 티비몬은 오른쪽 절반 두 번 톡이 +10초. */
    const val X_FRACTION = 0.82f

    /** 누를 세로 위치 (가운데). */
    const val Y_FRACTION = 0.50f

    /** 한 번의 터치 동작. [at] 은 첫 손가락을 댄 때로부터의 밀리초. */
    data class Step(val at: Long, val down: Boolean, val x: Float, val y: Float)

    /**
     * [width]×[height] 뷰에서 보낼 터치 동작 목록.
     *
     * 예) 한 쌍 = 누름 0ms · 뗌 40ms · 누름 80ms · 뗌 120ms, 다음 쌍은 280ms 뒤.
     * 4쌍이면 마지막 뗌이 960ms 입니다.
     */
    fun steps(width: Int, height: Int, taps: Int = TAPS): List<Step> {
        if (width <= 0 || height <= 0 || taps <= 0) return emptyList()
        val x = width * X_FRACTION
        val y = height * Y_FRACTION
        val out = ArrayList<Step>(taps * 4)
        for (i in 0 until taps) {
            val base = i * BETWEEN_PAIRS_MS
            out.add(Step(base, down = true, x = x, y = y))
            out.add(Step(base + TAP_HOLD_MS, down = false, x = x, y = y))
            out.add(Step(base + INTRA_TAP_MS, down = true, x = x, y = y))
            out.add(Step(base + INTRA_TAP_MS + TAP_HOLD_MS, down = false, x = x, y = y))
        }
        return out
    }

    /** 마지막 동작이 끝나는 시각(밀리초). 뷰 크기를 모르면 0. */
    fun durationMs(width: Int, height: Int, taps: Int = TAPS): Long =
        steps(width, height, taps).lastOrNull()?.at ?: 0L

    /**
     * [view] 에 [steps] 를 [handler] 로 차례로 보냅니다.
     * 뷰 크기를 아직 모르면(0) 보낼 수 없으므로 false 를 돌려줍니다.
     */
    fun dispatch(handler: Handler, view: View): Boolean {
        val width = view.width
        val height = view.height
        return dispatch(handler, view, width, height)
    }

    /**
     * [width]×[height] 기준으로 [view] 에 차례로 보냅니다.
     * `downTime` 은 첫 누름 시각으로 고정해, 안드로이드가 같은 손짓의 연속으로 보게 합니다.
     */
    fun dispatch(handler: Handler, view: View, width: Int, height: Int): Boolean {
        val steps = steps(width, height)
        if (steps.isEmpty()) return false
        val downTime = SystemClock.uptimeMillis()
        for (step in steps) {
            handler.postDelayed({
                dispatchOne(view, step, downTime, step.at)
            }, step.at)
        }
        return true
    }

    private fun dispatchOne(view: View, step: Step, downTime: Long, offsetMs: Long) {
        val eventTime = downTime + offsetMs
        val action = if (step.down) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP
        var event: MotionEvent? = null
        try {
            event = MotionEvent.obtain(downTime, eventTime, action, step.x, step.y, 0)
            view.dispatchTouchEvent(event)
        } catch (t: Throwable) {
            // 플레이어가 이미 사라졌으면 아무 일도 하지 않습니다.
        } finally {
            try {
                event?.recycle()
            } catch (t: Throwable) {
            }
        }
    }
}
