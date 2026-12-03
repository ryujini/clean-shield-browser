package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * 전체화면 영상 위에 얹는 두 가지 작은 장식 (v2.3.0, 요구사항 13·14).
 *
 * 1. [LightningBorder] — 영상 테두리를 따라 **흰 빛이 한 바퀴 도는** 효과.
 *    `원본 ↔ 꽉찬화면` 처럼 배율이 한 단계 바뀔 때 한 번 번쩍입니다.
 * 2. [EdgeGauge] — 화면 **왼쪽 끝은 밝기**, **오른쪽 끝은 볼륨**을 세로 막대로 보여 줍니다.
 *    (지금은 가운데 HUD 글자만 떴습니다.)
 *
 * 두 클래스 모두 순수하게 그리기만 해서, 웹 전체화면([MainActivity.FullscreenHolder])과
 * 앱 안 재생 창([VideoPlayerDialog])이 같은 모양을 씁니다.
 */
class LightningBorder(context: Context) : View(context) {

    /** 빛이 도는 시간(ms). */
    private val duration = 900L

    private var startedAt = 0L
    private var running = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(4f)
        strokeCap = Paint.Cap.ROUND
    }

    private val white = Color.argb(235, 255, 255, 255)
    private val clear = Color.argb(0, 255, 255, 255)

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val elapsed = android.os.SystemClock.uptimeMillis() - startedAt
            if (elapsed >= duration) {
                running = false
                invalidate()
                return
            }
            invalidate()
            postOnAnimation(this)
        }
    }

    /** 테두리를 따라 빛을 한 바퀴 돌립니다. */
    fun flash() {
        startedAt = android.os.SystemClock.uptimeMillis()
        running = true
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!running) return
        val elapsed = (android.os.SystemClock.uptimeMillis() - startedAt).coerceAtLeast(0L)
        val t = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
        val inset = paint.strokeWidth / 2f
        val rect = RectF(inset, inset, width - inset, height - inset)
        if (rect.width() <= 0f || rect.height() <= 0f) return

        // 빛의 머리 위치를 둘레 비율로 옮기며, 꼬리는 지나온 자리에 점점 옅게 남습니다.
        val perimeter = 2f * (rect.width() + rect.height())
        val head = t * perimeter
        val tailLength = perimeter * 0.35f
        val steps = 24
        for (i in 0 until steps) {
            val from = head - tailLength * (i + 1) / steps
            val to = head - tailLength * i / steps
            val a = pointOnRect(rect, perimeter, from)
            val b = pointOnRect(rect, perimeter, to)
            val alpha = (1f - i.toFloat() / steps) * (1f - t * 0.6f)
            paint.color = Color.argb((255 * alpha).toInt().coerceIn(0, 255), 255, 255, 255)
            canvas.drawLine(a.first, a.second, b.first, b.second, paint)
        }
        // 지나간 뒤에는 아주 옅은 테두리만 남겨, 영상 위에 선이 계속 보이지 않게 합니다.
        if (t > 0.85f) {
            paint.color = Color.argb(((1f - t) / 0.15f * 90).toInt().coerceIn(0, 90), 255, 255, 255)
            canvas.drawRoundRect(rect, dp(14f), dp(14f), paint)
        }
    }

    /** 둘레 [distance] 위치의 좌표 (왼쪽 위 → 오른쪽 위 → 오른쪽 아래 → 왼쪽 아래). */
    private fun pointOnRect(rect: RectF, perimeter: Float, distance: Float): Pair<Float, Float> {
        var d = distance % perimeter
        if (d < 0f) d += perimeter
        val w = rect.width()
        val h = rect.height()
        return when {
            d < w -> rect.left + d to rect.top
            d < w + h -> rect.right to rect.top + (d - w)
            d < w * 2f + h -> rect.right - (d - w - h) to rect.bottom
            else -> rect.left to rect.bottom - (d - w * 2f - h)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

/**
 * 화면 가장자리에 세로로 뜨는 막대 (v2.3.0, 요구사항 14).
 *
 * [side] 가 [GestureZones.BRIGHTNESS] 면 왼쪽에 ☀️ 밝기, [GestureZones.VOLUME] 이면 오른쪽에 🔊 볼륨을
 * 그립니다. 값(0~1)에 따라 아래에서부터 막대가 차오르고, 위에 퍼센트 글자가 붙습니다.
 */
class EdgeGauge(context: Context) : FrameLayout(context) {

    private val label = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 11f
        gravity = Gravity.CENTER
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        background = Skin.rounded(0xAA151B24.toInt(), 10, context)
        setPadding(dp(8), dp(3), dp(8), dp(3))
    }

    private val bar = object : View(context) {
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 255, 255) }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        var value = 0.5f
        var vertical = true

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val r = width.toFloat()
            val track = RectF(0f, 0f, r, height.toFloat())
            canvas.drawRoundRect(track, r / 2f, r / 2f, trackPaint)
            val h = height * value.coerceIn(0f, 1f)
            val fill = RectF(0f, height - h, r, height.toFloat())
            canvas.drawRoundRect(fill, r / 2f, r / 2f, fillPaint)
        }
    }

    private var side = 0

    init {
        visibility = View.GONE
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        // v2.3.1: 막대를 게이지 가운데에 세우고, 위쪽 라벨(밝기/볼륨 %)과 겹치지 않게 조금 내립니다.
        addView(
            bar,
            LayoutParams(dp(5), LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(22)
            }
        )
    }

    /** [side] 쪽(1=밝기, 2=볼륨) 막대를 [value](0~1) 로 보여 줍니다. */
    fun show(side: Int, value: Float) {
        if (side == 0) return
        this.side = side
        val v = value.coerceIn(0f, 1f)
        bar.value = v
        bar.invalidate()
        label.text = when (side) {
            GestureZones.BRIGHTNESS -> "☀️ " + Math.round(v.coerceIn(0.05f, 1f) * 100) + "%"
            else -> "🔊 " + Math.round(v * 100) + "%"
        }
        visibility = View.VISIBLE
        alpha = 1f
        animate().cancel()
    }

    /** 손을 뗀 뒤 잠깐 뒤에 사라집니다. */
    fun hideSoon(delayMs: Long = 700L) {
        animate().alpha(0f).setStartDelay(delayMs).setDuration(220L).withEndAction {
            if (alpha < 0.05f) visibility = View.GONE
        }.start()
    }

    /** 밝기는 왼쪽, 볼륨은 오른쪽 — 화면 어느 쪽에 붙일지 정합니다. */
    fun place(gravity: Int) {
        (layoutParams as? LayoutParams)?.gravity = gravity
        requestLayout()
    }

    private fun dp(value: Int): Int = Skin.dp(context, value)
}

/**
 * 전체화면·재생 창의 밝기(왼쪽)·볼륨(오른쪽) 게이지를 만듭니다 (v2.3.1).
 *
 * **gravity 는 LayoutParams 생성자에 넣어야 합니다.** 예전 코드는 `place(gravity)` 로 먼저
 * 정한 뒤 곧바로 새 `LayoutParams` 를 대입해, 정렬값이 사라지고 기본값(왼쪽)으로 붙었습니다.
 * 그 탓에 오른쪽 볼륨 게이지가 화면 왼쪽에 나타났습니다. 두 화면(웹 전체화면·앱 안 재생 창)이
 * 같은 방식으로 만들도록 여기 한 곳에 모았습니다.
 */
fun edgeGauge(
    context: Context,
    gravity: Int,
    topDp: Int,
    bottomDp: Int,
    sideMarginDp: Int
): EdgeGauge = EdgeGauge(context).apply {
    layoutParams = FrameLayout.LayoutParams(
        Skin.dp(context, 58),
        ViewGroup.LayoutParams.MATCH_PARENT,
        gravity
    ).apply {
        topMargin = Skin.dp(context, topDp)
        bottomMargin = Skin.dp(context, bottomDp)
        if ((gravity and Gravity.END) != 0) rightMargin = Skin.dp(context, sideMarginDp)
        if ((gravity and Gravity.START) != 0) leftMargin = Skin.dp(context, sideMarginDp)
    }
}
