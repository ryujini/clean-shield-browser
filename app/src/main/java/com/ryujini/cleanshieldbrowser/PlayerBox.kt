package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 앱 안 재생 창의 맨 아래 깔리는 화면 (v2.1.6).
 *
 * v2.1.5 까지는 이 상자가 [android.view.ViewGroup.dispatchTouchEvent] 만 덮어써서,
 *  - `ACTION_DOWN` 을 소비하지 않아(자식도 없고 `isClickable` 도 아니라 false 를 돌려줌)
 *    안드로이드가 상자를 손짓의 주인으로 잡지 않았고,
 *  - 그래서 두 번째 손가락(`ACTION_POINTER_DOWN`)과 `ACTION_MOVE` 가 아예 오지 않았으며,
 *  - 처음 누른 손가락은 상자 **뒤쪽**의 브라우저 하단 바(🔊 등)로 새어 나가 버렸습니다.
 *
 * v2.1.6 부터는
 *  - `isClickable = true`, `isFocusable = true` 로 스스로 손짓을 받는 뷰가 되고,
 *  - [dispatchTouchEvent] 가 **항상 true** 를 돌려주어 이 화면 위의 모든 터치를 여기서 끝냅니다.
 *    (뒤쪽 브라우저 단추는 절대 눌리지 않습니다.)
 *  - 자식(재생 막대·✕·배율 단추)에게는 먼저 터치를 넘겨 눌림을 그대로 살립니다.
 *
 * 손짓은 다섯 가지입니다.
 *  - 한 번 톡: [onSingleTap]  (재생/멈춤 + HUD)
 *  - 두 번 톡: [onDoubleTap]  (왼쪽 절반 -10초 / 오른쪽 절반 +10초)
 *  - 두 손가락 벌리기·오므리기: [onZoom] (1배~8배는 재생 창이 맞춥니다), 확대 중 끌기: [onPan]
 *  - 왼쪽 20% 위아래 끌기: 밝기, 오른쪽 20% 위아래 끌기: 소리 ([onAdjustStart] · [onAdjust]).
 *    v2.3.1 부터는 가장자리 20% 만 잡고, 가운데 60% 에서는 손짓을 잡지 않습니다([GestureZones]).
 *
 * 재생 창([VideoPlayerDialog])과 테스트([com.ryujini.cleanshieldbrowser.PlayerBoxTouchTest])가
 * 같은 이 상자를 씁니다. 이 파일은 그래서 MediaPlayer·Activity 와 상관없이 홀로 동작합니다.
 */
class PlayerBox(context: Context) : FrameLayout(context) {

    /** 화면을 한 번 톡 눌렀을 때. 재생 창의 단추·막대 위에서 시작한 누르기에는 오지 않습니다. */
    var onSingleTap: (() -> Unit)? = null

    /** 화면을 두 번 톡 눌렀을 때. true = 왼쪽 절반(-10초), false = 오른쪽 절반(+10초). */
    var onDoubleTap: ((Boolean) -> Unit)? = null

    /** 두 손가락으로 벌리거나 오므렸을 때의 배율(1보다 크면 확대). */
    var onZoom: ((Float) -> Unit)? = null

    /**
     * 두 손가락을 다 떼었을 때 (v2.1.7, 요구사항 5).
     * 재생 창은 이때 [PinchZoom.snapTarget] 으로 `원본 · 꽉찬화면 · 최대 8배` 중 알맞은 배율로
     * 부드럽게 맞춥니다.
     */
    var onPinchEnd: (() -> Unit)? = null

    /** 확대한 영상을 끌어 옮길 때의 이동 거리(px). */
    var onPan: ((Float, Float) -> Unit)? = null

    /** 지금 한 손가락 이동(팬)이 되는 배율인지. */
    var panAllowed: (() -> Boolean)? = null

    /** 지금 한 손가락 위아래로 밝기·소리를 바꿀 수 있는 상태인지. */
    var adjustAllowed: (() -> Boolean)? = null

    /** 밝기·소리 조절이 막 시작될 때 (1 = 밝기, 2 = 소리). */
    var onAdjustStart: ((Int) -> Unit)? = null

    /** 밝기·소리 조절값. 두 번째 값은 시작점에서 움직인 비율(-1 ~ 1, 위로 끌면 +). */
    var onAdjust: ((Int, Float) -> Unit)? = null

    /** v2.3.0 (요구사항 14): 밝기·소리 조절 손짓이 끝났을 때 (막대를 감추는 데 씁니다). */
    var onAdjustEnd: (() -> Unit)? = null

    /** 이 자리가 ✕·재생 막대·배율 단추처럼 재생 창의 부품 위인지. */
    var onOverlay: ((Float, Float) -> Boolean)? = null

    private val density = context.resources.displayMetrics.density
    private val panSlop = density * 10f
    private val adjustSlop = density * 14f

    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downAt = 0L
    private var maxMove = 0f
    private var side = 0
    private var dragging = false
    private var downOnOverlay = false

    /** 이번 손짓에서 두 손가락 확대를 했는지 (손을 뗄 때 톡으로 오해하지 않게). */
    private var pinched = false

    /** 이번 손짓에서 [onPinchEnd] 를 이미 알렸는지 (안드로이드가 두 번 알려도 한 번만). */
    private var pinchEndNotified = false
    private var pinchX = 0f
    private var pinchY = 0f

    /** 테스트에서 "이 상자가 손짓을 받았는지"를 세어 볼 때 씁니다. */
    var receivedDowns: Int = 0
        private set

    /** 테스트에서 "이 상자가 두 번째 손가락을 받았는지"를 세어 볼 때 씁니다. */
    var receivedPointerDowns: Int = 0
        private set

    init {
        // 이 두 줄이 v2.1.6 의 핵심입니다. 이게 없으면 안드로이드가 ACTION_DOWN 을
        // "아무도 안 받았다"고 보고 뒤쪽 화면으로 손짓을 넘깁니다.
        isClickable = true
        isFocusable = true
    }

    private val scale = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinchX = detector.focusX
                pinchY = detector.focusY
                pinched = true
                side = 0
                dragging = false
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                if (factor.isFinite() && factor > 0f) onZoom?.invoke(factor)
                if (panAllowed?.invoke() == true) {
                    val dx = detector.focusX - pinchX
                    val dy = detector.focusY - pinchY
                    if (dx != 0f || dy != 0f) onPan?.invoke(dx, dy)
                }
                pinchX = detector.focusX
                pinchY = detector.focusY
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                pinched = true
                // v2.1.7: 손을 뗀 순간 원본/꽉찬화면/확대 중 알맞은 배율로 맞춥니다.
                // 안드로이드가 한 손짓에 두 번 알려 오므로 한 번만 부릅니다.
                if (!pinchEndNotified) {
                    pinchEndNotified = true
                    onPinchEnd?.invoke()
                }
            }
        }
    ).apply { isQuickScaleEnabled = false }

    private val taps = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (downOnOverlay || pinched) return false
                onSingleTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (downOnOverlay || pinched) return false
                onDoubleTap?.invoke(e.x < width / 2f)
                return true
            }
        }
    ).apply { setIsLongpressEnabled(false) }

    /**
     * 자식(재생 막대·단추)에게 먼저 터치를 넘겨 눌림을 살리고, 손짓을 본 다음 **항상 true**.
     * true 를 돌려주는 순간 안드로이드는 이 상자를 손짓의 주인으로 잡고, 이후의 MOVE·POINTER_DOWN·
     * UP 을 모두 여기로 보냅니다. 뒤쪽 브라우저 화면에는 아무것도 가지 않습니다.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        try {
            super.dispatchTouchEvent(ev)
        } catch (t: Throwable) {
        }
        try {
            handleGesture(ev)
        } catch (t: Throwable) {
        }
        return true
    }

    /**
     * 이 상자 자신도 터치를 삼킵니다(자식이 아무도 안 받았을 때의 마지막 그물).
     * 손짓 해석은 [dispatchTouchEvent] 한 곳에서만 합니다 — 여기서 또 하면 같은
     * MotionEvent 를 두 번 세게 되어 확대 배율이 두 배로 계산됩니다.
     */
    override fun onTouchEvent(ev: MotionEvent): Boolean = true

    private fun handleGesture(ev: MotionEvent) {
        scale.onTouchEvent(ev)
        taps.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                receivedDowns++
                side = 0
                dragging = false
                pinched = false
                pinchEndNotified = false
                maxMove = 0f
                downAt = ev.eventTime
                startX = ev.x
                startY = ev.y
                lastX = ev.x
                lastY = ev.y
                downOnOverlay = onOverlay?.invoke(ev.x, ev.y) == true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                receivedPointerDowns++
                // 두 손가락이 되면 밝기·소리·이동은 잠시 멈춥니다(확대만).
                pinched = true
                side = 0
                dragging = false
                if (ev.pointerCount > 0) {
                    startX = ev.getX(0)
                    startY = ev.getY(0)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount > 0) {
                    val moved = hypot((ev.x - startX).toDouble(), (ev.y - startY).toDouble()).toFloat()
                    if (moved > maxMove) maxMove = moved
                }
                // 두 손가락(확대) 중에는 밝기·소리·이동을 하지 않습니다.
                if (ev.pointerCount > 1 || scale.isInProgress) return
                // 부품 위에서 시작한 손짓은 그 부품(막대 등)에 맡깁니다.
                if (downOnOverlay) return
                if (adjustAllowed?.invoke() != false && !pinched) {
                    val dx = ev.x - startX
                    val dy = ev.y - startY
                    if (side == 0 && abs(dy) > adjustSlop && abs(dy) > abs(dx)) {
                        // v2.3.1: 양쪽 20% 만 밝기·소리입니다. 가운데 60% 에서는
                        // 손짓을 잡지 않아, 재생 창 가운데를 위아래로 끌어도 아무 값도 바뀌지 않습니다.
                        val zone = GestureZones.zoneFor(startX, width)
                        if (GestureZones.isAdjust(zone)) {
                            side = zone
                            onAdjustStart?.invoke(side)
                        }
                    }
                }
                if (side != 0) {
                    dragging = true
                    val ratio = -(ev.y - startY) / (height.coerceAtLeast(1) * 0.75f)
                    onAdjust?.invoke(side, ratio)
                    return
                }
                // 꽉찬화면보다 더 확대했을 때만, 그리고 10dp 넘게 움직인 뒤에만 한 손가락 이동.
                if (panAllowed?.invoke() == true && maxMove > panSlop) {
                    val dx = ev.x - lastX
                    val dy = ev.y - lastY
                    dragging = true
                    lastX = ev.x
                    lastY = ev.y
                    onPan?.invoke(dx, dy)
                    return
                }
                lastX = ev.x
                lastY = ev.y
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // 손가락 하나를 뗀 뒤에는 남은 손가락을 새 기준으로 삼아 화면이 튀지 않게 합니다.
                val remaining = if (ev.actionIndex == 0) 1 else 0
                if (remaining in 0 until ev.pointerCount) {
                    startX = ev.getX(remaining)
                    startY = ev.getY(remaining)
                    lastX = startX
                    lastY = startY
                }
                side = 0
                dragging = false
                maxMove = 0f
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (side != 0) {
                    // 밝기·소리를 바꾸던 손짓은 톡으로 보지 않습니다.
                    side = 0
                    dragging = false
                    // v2.3.0 (요구사항 14): 막대를 잠깐 뒤에 감추도록 알립니다.
                    try {
                        onAdjustEnd?.invoke()
                    } catch (t: Throwable) {
                    }
                    return
                }
                if (dragging) {
                    dragging = false
                }
                lastX = ev.x
                lastY = ev.y
            }
        }
    }
}
