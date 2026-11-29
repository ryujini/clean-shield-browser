package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * 넷플릭스 스타일 세로 막대 게이지 (v2.1.0).
 *
 * 전체 화면 영상과 앱 안 재생 창에서 화면 왼쪽을 위아래로 끌면 밝기(☀️), 오른쪽을 끌면
 * 소리(🔊)가 바뀝니다. 그때 화면 가운데에 잠깐 뜨는 표시입니다.
 *
 *   ☀️
 *   │        ← 둥근 세로 막대(6dp). 값만큼 아래에서부터 흰색으로 채워집니다.
 *   │
 *   65%
 *
 * 손가락을 가로채지 않도록 누를 수 없는(non-touch) 뷰입니다.
 */
class HudGauge(context: Context, icon: String) : LinearLayout(context) {

    private val fill = View(context)
    private val label = TextView(context)
    private val trackHeight = Skin.dp(context, 120)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = Skin.rounded(0xC4101418.toInt(), 16, context)
        setPadding(Skin.dp(context, 15), Skin.dp(context, 12), Skin.dp(context, 15), Skin.dp(context, 9))
        isClickable = false
        isFocusable = false
        visibility = GONE
        alpha = 0.96f

        addView(TextView(context).apply {
            text = icon
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            isClickable = false
        })

        val track = FrameLayout(context).apply {
            background = Skin.rounded(0x40FFFFFF, 3, context)
            clipToOutline = true
            isClickable = false
        }
        fill.setBackgroundColor(Color.WHITE)
        track.addView(
            fill,
            FrameLayout.LayoutParams(Skin.dp(context, 6), 0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        )
        addView(
            track,
            LinearLayout.LayoutParams(Skin.dp(context, 6), trackHeight).apply {
                topMargin = Skin.dp(context, 9)
            }
        )

        label.apply {
            text = "0%"
            textSize = 11f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = false
        }
        addView(label)
    }

    /** 0~1 값을 막대 높이와 퍼센트로 보여 줍니다. */
    fun setValue(value: Float) {
        val pct = value.coerceIn(0f, 1f)
        var height = (trackHeight * pct).toInt()
        if (pct > 0.01f) height = height.coerceAtLeast(Skin.dp(context, 3))
        val lp = fill.layoutParams as? FrameLayout.LayoutParams
        if (lp != null && lp.height != height) {
            lp.height = height
            fill.layoutParams = lp
        }
        label.text = String.format(Locale.KOREA, "%d%%", Math.round(pct * 100f))
    }

    fun showGauge(value: Float) {
        setValue(value)
        visibility = View.VISIBLE
    }
}
