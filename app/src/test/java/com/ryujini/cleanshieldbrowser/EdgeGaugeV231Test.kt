package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 밝기(왼쪽)·볼륨(오른쪽) 게이지가 **실제로** 그 쪽 끝에 붙는지 (v2.3.1).
 *
 * 신고된 버그: 볼륨 게이지(`gauge_right`)가 오른쪽이 아니라 왼쪽에 나타났습니다. 원인은
 * `place(gravity)` 로 정렬을 준 뒤 곧바로 새 `LayoutParams` 를 대입해 정렬값이 사라진 것.
 * 이 테스트는 게이지를 실제로 배치(measure/layout)해 보고 위치로 확인합니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EdgeGaugeV231Test {

    private val width = 1080
    private val height = 1920

    private fun place(context: Context, side: Int): FrameLayout {
        val root = FrameLayout(context)
        // 게이지는 평소 GONE 이라(손짓할 때만 보임) 그대로 두면 배치되지 않습니다.
        root.addView(edgeGauge(context, side, 0, 0, 2).apply { visibility = View.VISIBLE })
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, width, height)
        return root
    }

    @Test
    fun theVolumeGaugeSitsAtTheRightEdge() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = place(context, Gravity.END or Gravity.CENTER_VERTICAL)
        val gauge = root.getChildAt(0)
        val gaugeWidth = Skin.dp(context, 58)
        assertTrue(
            "볼륨 게이지가 오른쪽 끝에 붙어야 합니다: left=" + gauge.left + ", width=" + gauge.width,
            gauge.left >= width - gaugeWidth - Skin.dp(context, 4)
        )
    }

    @Test
    fun theBrightnessGaugeSitsAtTheLeftEdge() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = place(context, Gravity.START or Gravity.CENTER_VERTICAL)
        val gauge = root.getChildAt(0)
        assertTrue(
            "밝기 게이지가 왼쪽 끝에 붙어야 합니다: left=" + gauge.left,
            gauge.left <= Skin.dp(context, 4)
        )
    }

    @Test
    fun layoutParamsKeepsTheGravityAskedFor() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val right = edgeGauge(context, Gravity.END or Gravity.CENTER_VERTICAL, 92, 92, 2)
        val params = right.layoutParams as FrameLayout.LayoutParams
        assertTrue("정렬값이 LayoutParams 에 남아 있어야 합니다", (params.gravity and Gravity.END) != 0)
        assertTrue("오른쪽 여백", params.rightMargin > 0)
        assertTrue("위아래 여백", params.topMargin > 0 && params.bottomMargin > 0)
    }
}
