package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * 앱 안 재생 창([PlayerBox])의 터치·제스처 자동 검증 (v2.1.6, 요구사항 3).
 *
 * v2.1.5 의 버그를 그대로 재현할 수 있게, 재생 창을 **뒤쪽 화면(브라우저 하단 바)** 위에
 * 겹쳐 놓고 실제 `MotionEvent` 를 부모 화면에 던집니다. 상자가 ACTION_DOWN 을 소비하지 않으면
 * 안드로이드는 뒤쪽 뷰를 손짓의 주인으로 잡고, 두 번째 손가락·이동은 상자에 오지 않습니다.
 *
 * v2.1.7 (요구사항 5) 에서는 구석의 `⛶ 꽉찬화면` 단추를 없애고, 두 손가락만으로
 * `원본 → 꽉찬화면 → 최대 8배` 를 오갑니다. 손을 떼는 순간 알맞은 배율로 맞추는 일은
 * [PinchZoom] 이 하고, 이 상자는 그 순간([onPinchEnd])을 알려 줍니다.
 *
 * 검증하는 일곱 가지:
 *  1. [touchNeverReachesTheBrowserBehind]  — 뒤쪽 뷰 터치 미전달
 *  2. [twoFingerPinchZoomsTheVideo]        — 두 손가락 핀치 확대
 *  3. [doubleTapLeftRewindsAndRightForwards] — 좌/우 더블탭 ±10초
 *  4. [verticalDragOnLeftIsBrightnessAndOnRightIsVolume] — 좌/우 세로 드래그 밝기·볼륨
 *  5. [singleTapTogglesPlayback]           — 한 번 탭 재생/정지
 *  6. [pinchOutEndsOnTheFillScreenScale]   — 벌렸다 떼면 꽉찬화면 배율에 맞춰짐
 *  7. [pinchInFromEightReturnsToOriginal]  — 8배에서 오므렸다 떼면 원본으로 돌아옴
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlayerBoxTouchTest {

    private lateinit var context: Context
    private lateinit var host: FrameLayout
    private lateinit var behind: TextView
    private lateinit var box: PlayerBox

    private var behindClicks = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()

        host = FrameLayout(context)
        // 재생 창 뒤에 깔린 브라우저 하단 바의 🔊 단추를 흉내 냅니다.
        behind = TextView(context).apply {
            text = "🔊"
            isClickable = true
            setOnClickListener { behindClicks++ }
        }
        host.addView(
            behind,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        box = PlayerBox(context)
        host.addView(
            box,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // 화면 크기를 실제처럼 정해 두어야 왼쪽/오른쪽 절반 판단과 끌기 비율이 맞습니다.
        host.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        host.layout(0, 0, 1080, 1920)
    }

    // ------------------------------------------------------------ 1. 뒤쪽 화면 차단

    @Test
    fun touchNeverReachesTheBrowserBehind() {
        assertEquals(View.VISIBLE, box.visibility)

        val t = SystemClock.uptimeMillis()
        send(one(MotionEvent.ACTION_DOWN, 540f, 960f, t, t))
        send(one(MotionEvent.ACTION_MOVE, 545f, 965f, t, t + 20))
        send(one(MotionEvent.ACTION_UP, 545f, 965f, t, t + 40))
        idle(500)

        // 뒤쪽 🔊 단추는 절대 눌리지 않습니다.
        assertEquals("재생 창 뒤의 브라우저 단추가 눌렸습니다", 0, behindClicks)
        // 그리고 이 상자가 손짓을 받았습니다.
        assertTrue("PlayerBox 가 ACTION_DOWN 을 받지 못했습니다", box.receivedDowns >= 1)
    }

    // ------------------------------------------------------------ 2. 두 손가락 확대

    @Test
    fun twoFingerPinchZoomsTheVideo() {
        var zoom = 1f
        box.onZoom = { factor -> zoom *= factor }
        box.panAllowed = { false }

        val t = SystemClock.uptimeMillis()
        send(multi(MotionEvent.ACTION_DOWN, listOf(500f to 900f), t, t))
        // 두 번째 손가락: 여기가 오지 않으면(예전 버그) 확대가 아예 되지 않습니다.
        send(multi(MotionEvent.ACTION_POINTER_DOWN, listOf(500f to 900f, 700f to 900f), t, t + 16, 1))
        send(multi(MotionEvent.ACTION_MOVE, listOf(400f to 900f, 800f to 900f), t, t + 60))
        send(multi(MotionEvent.ACTION_MOVE, listOf(300f to 900f, 900f to 900f), t, t + 100))
        send(multi(MotionEvent.ACTION_MOVE, listOf(200f to 900f, 1000f to 900f), t, t + 140))
        send(multi(MotionEvent.ACTION_POINTER_UP, listOf(200f to 900f, 1000f to 900f), t, t + 180, 1))
        send(multi(MotionEvent.ACTION_UP, listOf(200f to 900f), t, t + 220))
        idle(500)

        assertEquals("두 번째 손가락(ACTION_POINTER_DOWN)이 재생 창에 오지 않았습니다", 1, box.receivedPointerDowns)
        assertTrue("두 손가락으로 벌렸는데 확대되지 않았습니다: $zoom", zoom > 1.2f)
        assertEquals("확대 중에는 뒤쪽 단추도 눌리지 않아야 합니다", 0, behindClicks)
    }

    // ------------------------------------------------------------ 3. 좌/우 더블탭 ±10초

    @Test
    fun doubleTapLeftRewindsAndRightForwards() {
        var seekMs = 0
        var lastLeft = false
        box.onDoubleTap = { left ->
            lastLeft = left
            seekMs = if (left) -10_000 else 10_000
        }

        doubleTapAt(200f, 900f)
        assertTrue("왼쪽 절반 더블탭이 왼쪽으로 오지 않았습니다", lastLeft)
        assertEquals(-10_000, seekMs)

        idle(700)
        seekMs = 0
        doubleTapAt(900f, 900f)
        assertEquals("오른쪽 절반 더블탭이 +10초로 오지 않았습니다", 10_000, seekMs)
    }

    // ------------------------------------------------------------ 4. 좌/우 세로 드래그

    @Test
    fun verticalDragOnLeftIsBrightnessAndOnRightIsVolume() {
        var startedSide = 0
        var side = 0
        var ratio = 0f
        box.adjustAllowed = { true }
        box.onAdjustStart = { s ->
            startedSide = s
            side = s
        }
        box.onAdjust = { s, r ->
            side = s
            ratio = r
        }

        // 왼쪽을 위로 끌면 밝기가 올라갑니다 (1 = 밝기).
        dragVertically(200f, 1200f, 600f)
        assertEquals("왼쪽 세로 드래그가 밝기(1)로 시작하지 않았습니다", 1, startedSide)
        assertEquals(1, side)
        assertTrue("위로 끌었는데 밝기가 올라가지 않았습니다: $ratio", ratio > 0.2f)

        startedSide = 0
        side = 0
        ratio = 0f
        // 오른쪽을 위로 끌면 소리가 올라갑니다 (2 = 소리).
        dragVertically(900f, 1200f, 600f)
        assertEquals("오른쪽 세로 드래그가 소리(2)로 시작하지 않았습니다", 2, startedSide)
        assertEquals(2, side)
        assertTrue("위로 끌었는데 소리가 올라가지 않았습니다: $ratio", ratio > 0.2f)

        // 아래로 끌면 줄어듭니다.
        ratio = 0f
        dragVertically(900f, 600f, 1200f)
        assertTrue("아래로 끌었는데 값이 줄지 않았습니다: $ratio", ratio < -0.2f)
        assertEquals("밝기·소리 조절 중에는 뒤쪽 단추가 눌리면 안 됩니다", 0, behindClicks)
    }

    // ------------------------------------------------------------ 4-2. 가운데 40% (v2.2.3)

    /**
     * 가운데 40%(여기서는 540px)를 위아래로 끌어도 밝기·볼륨이 바뀌지 않아야 합니다 (v2.2.3).
     * v2.2.2 까지는 정확히 반으로 갈라, 가운데를 스크롤해도 값이 바뀌었습니다.
     */
    @Test
    fun verticalDragInTheMiddleChangesNothing() {
        var adjustStarts = 0
        var adjustCalls = 0
        box.adjustAllowed = { true }
        box.onAdjustStart = { adjustStarts++ }
        box.onAdjust = { _, _ -> adjustCalls++ }

        dragVertically(540f, 1200f, 600f)

        assertEquals("가운데에서 밝기·볼륨 손짓이 시작되면 안 됩니다", 0, adjustStarts)
        assertEquals("가운데에서는 값이 바뀌면 안 됩니다", 0, adjustCalls)
        assertEquals(0, behindClicks)
    }

    // ------------------------------------------------------------ 5. 한 번 탭

    @Test
    fun singleTapTogglesPlayback() {
        var toggles = 0
        box.onSingleTap = { toggles++ }

        tapAt(540f, 900f)
        idle(500)
        assertEquals("한 번 톡 눌렀는데 재생/멈춤이 한 번 오지 않았습니다", 1, toggles)

        tapAt(540f, 900f)
        idle(500)
        assertEquals("두 번째 톡도 재생/멈춤으로 이어져야 합니다", 2, toggles)
        assertEquals(0, behindClicks)
    }

    // ------------------------------------------------------------ 6·7. 핀치만으로 배율 전환 (v2.1.7)

    /**
     * 손을 떼는 순간의 배율을 재생 창처럼 [PinchZoom] 으로 맞추는 상자를 만듭니다.
     * (실제 재생 창도 onPinchEnd 에서 같은 함수를 부릅니다.)
     */
    private fun installPinchSnap(fillScale: Float, startZoom: Float = 1f): () -> Float {
        var zoom = startZoom
        box.onZoom = { factor -> zoom = PinchZoom.duringPinch(zoom, factor) }
        box.onPinchEnd = { zoom = PinchZoom.snapTarget(zoom, fillScale) }
        box.panAllowed = { false }
        box.adjustAllowed = { false }
        return { zoom }
    }

    @Test
    fun pinchOutEndsOnTheFillScreenScale() {
        val fill = 1.3f
        val zoom = installPinchSnap(fill)
        var pinchEnds = 0
        val previous = box.onPinchEnd
        box.onPinchEnd = {
            pinchEnds++
            previous?.invoke()
        }

        // 1.0배에서 1.6배쯤 벌렸다가 손을 뗍니다: 꽉찬화면(1.3배)에 맞춰져야 합니다.
        pinch(540f, 400f, 640f)

        assertEquals("두 손가락을 떼는 순간(onPinchEnd)이 오지 않았습니다", 1, pinchEnds)
        assertEquals("꽉찬화면 배율에 맞춰져야 합니다", fill, zoom(), 0.02f)
        assertEquals(0, behindClicks)
    }

    @Test
    fun pinchInFromEightReturnsToOriginal() {
        val fill = 1.3f
        // 8배까지 확대해 둔 상태에서 오므립니다.
        val zoom = installPinchSnap(fill, startZoom = PinchZoom.MAX_SCALE)

        // 크게 오므리면 꽉찬화면이나 원본, 또는 그 사이 확대 중 하나에 맞춰집니다.
        pinch(540f, 900f, 260f)
        val afterFirst = zoom()
        assertTrue("오므린 뒤에도 8배 그대로입니다", afterFirst < 7.9f)
        assertEquals(0, behindClicks)

        // 한 번 더 오므리면 원본(1배)으로 돌아옵니다.
        pinch(540f, 900f, 150f)
        assertEquals("다 오므리면 원본(1배)으로 돌아와야 합니다", 1f, zoom(), 0.02f)
        assertEquals(0, behindClicks)
    }

    /** 재생 막대·✕ 위에서 시작한 누르기는 톡(재생/멈춤)으로 보지 않습니다. */
    @Test
    fun tapOnControlsDoesNotTogglePlayback() {
        var toggles = 0
        box.onSingleTap = { toggles++ }
        box.onOverlay = { _, y -> y > 1700f }

        tapAt(540f, 1800f)
        idle(500)
        assertEquals(0, toggles)
    }

    // ------------------------------------------------------------ 도구

    private fun send(event: MotionEvent) {
        try {
            host.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun idle(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    private fun one(action: Int, x: Float, y: Float, downTime: Long, eventTime: Long): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0)

    private fun multi(
        action: Int,
        points: List<Pair<Float, Float>>,
        downTime: Long,
        eventTime: Long,
        actionIndex: Int = 0
    ): MotionEvent {
        val properties = Array(points.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(points.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = points[index].first
                y = points[index].second
                pressure = 1f
                size = 1f
            }
        }
        val masked = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        } else {
            action
        }
        return MotionEvent.obtain(
            downTime,
            eventTime,
            masked,
            points.size,
            properties,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            0,
            0
        )
    }

    /** 가운데를 기준으로 두 손가락을 [fromSpan] → [toSpan] 만큼 벌리거나 오므립니다. */
    private fun pinch(centerX: Float, fromSpan: Float, toSpan: Float, steps: Int = 4) {
        val t = SystemClock.uptimeMillis()
        fun points(span: Float): List<Pair<Float, Float>> = listOf(
            (centerX - span / 2f) to 900f,
            (centerX + span / 2f) to 900f
        )
        send(multi(MotionEvent.ACTION_DOWN, listOf((centerX - fromSpan / 2f) to 900f), t, t))
        send(multi(MotionEvent.ACTION_POINTER_DOWN, points(fromSpan), t, t + 16, 1))
        var span = fromSpan
        var elapsed = 16L
        val step = (toSpan - fromSpan) / steps
        for (i in 1..steps) {
            span += step
            elapsed += 40
            send(multi(MotionEvent.ACTION_MOVE, points(span), t, t + elapsed))
        }
        send(multi(MotionEvent.ACTION_POINTER_UP, points(span), t, t + elapsed + 16, 1))
        send(multi(MotionEvent.ACTION_UP, listOf((centerX - span / 2f) to 900f), t, t + elapsed + 32))
        idle(500)
    }

    private fun tapAt(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        send(one(MotionEvent.ACTION_DOWN, x, y, t, t))
        send(one(MotionEvent.ACTION_UP, x, y, t, t + 40))
    }

    private fun doubleTapAt(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        send(one(MotionEvent.ACTION_DOWN, x, y, t, t))
        send(one(MotionEvent.ACTION_UP, x, y, t, t + 40))
        send(one(MotionEvent.ACTION_DOWN, x, y, t, t + 120))
        send(one(MotionEvent.ACTION_UP, x, y, t, t + 160))
        idle(500)
    }

    private fun dragVertically(x: Float, fromY: Float, toY: Float) {
        val t = SystemClock.uptimeMillis()
        send(one(MotionEvent.ACTION_DOWN, x, fromY, t, t))
        var y = fromY
        var elapsed = 0L
        val step = (toY - fromY) / 5f
        for (i in 1..5) {
            y += step
            elapsed += 20
            send(one(MotionEvent.ACTION_MOVE, x, y, t, t + elapsed))
        }
        send(one(MotionEvent.ACTION_UP, x, toY, t, t + elapsed + 20))
        idle(500)
    }
}
