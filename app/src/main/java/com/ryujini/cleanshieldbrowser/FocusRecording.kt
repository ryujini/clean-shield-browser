package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 지금 영상이 실제로 그려지는 네모 (v2.1.8, 요구사항 5).
 *
 * 영상 뷰는 화면을 꽉 채우지만, 영상은 비율을 지켜 가운데에 들어가고 남는 곳은 검은 띠입니다.
 * 녹화할 때 검은 띠·상태바·`⏹` 단추가 영상에 끼어들지 않도록, **영상이 차지하는 네모만**
 * 계산해 잘라 냅니다.
 *
 * 계산한 네모는 늘 화면 가운데를 기준으로 대칭이라, 녹화 표면이 뒤집혀도 같은 영역이 잘립니다.
 */
object VideoRect {

    /** [width]×[height] 상자 안에 비율 [aspect](가로/세로)로 가운데 맞춘 네모. 짝수 크기로 맞춥니다. */
    fun fitIn(width: Int, height: Int, aspect: Float): Rect {
        if (width < 16 || height < 16) return Rect(0, 0, 0, 0)
        val ratio = if (aspect.isNaN() || aspect <= 0.01f) 16f / 9f else aspect
        var w = width
        var h = Math.round(width / ratio)
        if (h > height) {
            h = height
            w = Math.round(height * ratio)
        }
        w = even(w).coerceIn(16, width)
        h = even(h).coerceIn(16, height)
        val left = (width - w) / 2
        val top = (height - h) / 2
        return Rect(left, top, left + w, top + h)
    }

    /** 뷰가 화면에서 차지하는 위치에 맞춘 네모(화면 좌표). 뷰가 없으면 null. */
    fun onScreen(view: View?, aspect: Float): Rect? {
        val target = view ?: return null
        if (target.width < 16 || target.height < 16) return null
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        val fit = fitIn(target.width, target.height, aspect)
        if (fit.width() < 16 || fit.height() < 16) return null
        fit.offset(location[0], location[1])
        return fit
    }

    private fun even(value: Int): Int = if (value % 2 == 0) value else value - 1
}

/**
 * 포커스 녹화 화면 (v2.1.8, 요구사항 5 — Aloha 스타일).
 *
 * 녹화가 시작되면 화면 전체를 덮는 투명한 판을 얹습니다.
 *  - 이 판이 모든 터치를 받아 버리므로, 뒤쪽의 탐색바·재생 단추·핀치 확대·두 번 톡 같은
 *    **모든 조작이 잠깁니다**(녹화 중에 화면을 잘못 건드려 영상이 멈추지 않게).
 *  - 남는 것은 **`⏹ 정지` 단추 하나**뿐입니다.
 *  - 3초 동안 손대지 않으면 그 단추가 반투명하게 흐려져 영상 감상을 방해하지 않습니다.
 *    화면을 다시 만지면 곧바로 선명해집니다.
 */
class RecordingOverlay(private val activity: Activity) {

    companion object {
        /** 손대지 않으면 흐려지는 시간. */
        const val FADE_AFTER_MS = 3000L

        /** 흐려졌을 때의 투명도. */
        const val FAINT_ALPHA = 0.3f

        /** 선명할 때의 투명도. */
        const val SOLID_ALPHA = 1f
    }

    private val handler = Handler(Looper.getMainLooper())

    /** 화면 전체를 덮는 판. 이 판이 터치를 모두 받습니다. */
    val root: FrameLayout = FrameLayout(activity)

    /** 남겨 두는 유일한 단추. */
    val stopButton: TextView = TextView(activity)

    /** ⏹ 를 눌렀을 때 할 일(녹화 정지). */
    var onStop: (() -> Unit)? = null

    private var attached = false
    private var faint = false

    private val fade = Runnable {
        faint = true
        try {
            stopButton.animate().alpha(FAINT_ALPHA).setDuration(250).start()
        } catch (t: Throwable) {
            stopButton.alpha = FAINT_ALPHA
        }
    }

    init {
        root.setBackgroundColor(Color.TRANSPARENT)
        root.isClickable = true
        root.isFocusable = true
        // 뒤쪽 컨트롤로 터치가 새지 않게 모두 여기서 먹습니다. 만지면 다시 선명해집니다.
        root.setOnTouchListener { _, _ ->
            wake()
            true
        }
        stopButton.text = "⏹ 정지"
        stopButton.textSize = 15f
        stopButton.setTextColor(Color.WHITE)
        stopButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        stopButton.gravity = Gravity.CENTER
        stopButton.background = Skin.rounded(0xD91B2130.toInt(), 22, activity)
        stopButton.setPadding(dp(18), dp(10), dp(18), dp(10))
        stopButton.alpha = SOLID_ALPHA
        stopButton.isClickable = true
        stopButton.setOnClickListener {
            wake()
            onStop?.invoke()
        }
        root.addView(
            stopButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = dp(18) }
        )
    }

    /** 화면 맨 위에 얹습니다. */
    fun attach() {
        if (attached) return
        val host = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        host.addView(
            root,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        attached = true
        wake()
    }

    /** 판을 걷어 냅니다. */
    fun detach() {
        handler.removeCallbacks(fade)
        try {
            (root.parent as? ViewGroup)?.removeView(root)
        } catch (t: Throwable) {
        }
        attached = false
        faint = false
    }

    /** 손이 닿았을 때: 단추를 다시 선명하게 하고 3초 시계를 새로 셉니다. */
    fun wake() {
        faint = false
        handler.removeCallbacks(fade)
        try {
            stopButton.animate().cancel()
        } catch (t: Throwable) {
        }
        stopButton.alpha = SOLID_ALPHA
        handler.postDelayed(fade, FADE_AFTER_MS)
    }

    val isAttached: Boolean
        get() = attached

    /** 지금 흐려진 상태인지 (테스트에서 3초 규칙을 확인할 때 씁니다). */
    val isFaint: Boolean
        get() = faint

    val stopAlpha: Float
        get() = stopButton.alpha

    private fun dp(value: Int): Int = Skin.dp(activity, value)
}

/**
 * 가로로 보다가 세로로 돌리면 웹 전체화면에서 빠져나오게 하는 규칙 (v2.1.8, 요구사항 4).
 *
 * 화면 방향 센서는 값이 바뀔 때만 알려 주므로, 세로가 된 뒤 **0.5초 동안 그대로**일 때만
 * 빠져나옵니다(자세를 바꾸는 도중 지나가는 값으로 튕기지 않게).
 *
 * 처음부터 세로로 켠 영상은 여기서 걸리지 않습니다 — **가로를 한 번이라도 본 뒤**에만
 * 세로 전환을 "돌아가기"로 봅니다.
 */
class FullscreenRotationGuard {

    enum class Action {
        /** 아무 일도 하지 않습니다. */
        NONE,

        /** 0.5초 뒤에 [confirm] 으로 한 번 더 확인해 볼 것을 청합니다. */
        SCHEDULE_EXIT,

        /** 세로에서 다시 가로로 돌아왔으니, 예약해 둔 확인을 취소합니다. */
        CANCEL_EXIT
    }

    private var active = false

    /** 이번 전체화면에서 가로 화면을 한 번이라도 봤는지. */
    private var sawLandscape = false

    /** 세로 전환 확인을 기다리는 중인지. */
    private var settling = false

    fun start() {
        active = true
        sawLandscape = false
        settling = false
    }

    fun stop() {
        active = false
        sawLandscape = false
        settling = false
    }

    val isActive: Boolean
        get() = active

    /** 방향 센서 값(0~359)이 바뀔 때마다 부릅니다. */
    fun onOrientation(degrees: Int): Action {
        if (!active) return Action.NONE
        // ORIENTATION_UNKNOWN(-1) 처럼 알 수 없는 값은 무시합니다.
        if (degrees < 0) return Action.NONE
        val landscape = isLandscape(degrees)
        val portrait = isPortrait(degrees)
        if (!landscape && !portrait) return Action.NONE
        if (landscape) {
            val wasSettling = settling
            sawLandscape = true
            settling = false
            return if (wasSettling) Action.CANCEL_EXIT else Action.NONE
        }
        if (!sawLandscape || settling) return Action.NONE
        settling = true
        return Action.SCHEDULE_EXIT
    }

    /**
     * 0.5초 뒤에 부릅니다. 그때도 세로라면(그리고 가로에서 넘어온 상태라면) true —
     * 전체화면을 빠져나올 때입니다.
     */
    fun confirm(degrees: Int): Boolean {
        if (!active) return false
        val exit = sawLandscape && isPortrait(degrees)
        if (exit) sawLandscape = false
        settling = false
        return exit
    }

    companion object {
        fun isLandscape(degrees: Int): Boolean {
            val d = ((degrees % 360) + 360) % 360
            return d in 45..134 || d in 225..314
        }

        fun isPortrait(degrees: Int): Boolean {
            val d = ((degrees % 360) + 360) % 360
            return d in 0..44 || d in 136..224 || d in 315..359
        }
    }
}
