package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.WebView

/**
 * 백그라운드 재생용 WebView (v1.4.0 → v2.0.0).
 *
 * Chromium 은 WebView 가 화면에서 사라지면(다른 앱으로 전환, 화면 꺼짐) 미디어 스트림을
 * 멈춥니다. Activity.onPause() 에서 webView.onPause() 를 안 부르는 것만으로는 부족하고,
 * 창 가시성 변경(onWindowVisibilityChanged)까지 막아야 소리가 이어집니다.
 * 백그라운드 재생이 켜져 있고 유튜브를 보고 있을 때만 항상 "보이는" 상태로 알려 줍니다.
 *
 * v2.0.0 에서 탭마다 들고 있는 것이 늘었습니다.
 *  - [pageGen] : 페이지가 바뀔 때마다 1씩 늘어나는 번호. 늦게 도착한 영상 감지 결과가
 *    이전 페이지의 것으로 섞이지 않게 대조합니다 (요청 9).
 *  - [thumbnail] : 탭 바꾸기 화면에 보여 줄 지금 화면의 작은 그림 (요청 10).
 *  - [onScrollDelta] : 위아래 스크롤한 거리를 앱에 알려, 주소창·하단 바를 숨기고 보여 줍니다 (요청 11).
 */
class ShieldWebView(context: Context) : WebView(context) {

    /** 지금 백그라운드 재생을 유지해야 하는지 앱이 알려 줍니다. */
    var keepPlayingInBackground: () -> Boolean = { false }

    /** 페이지 세대 번호 (v2.0.0). 새 페이지를 열 때마다 1씩 늘어납니다. */
    @Volatile
    var pageGen: Long = 0L

    /** 탭 바꾸기 화면에 쓸 지금 화면의 축소 그림 (v2.0.0). */
    var thumbnail: Bitmap? = null

    /** 위아래로 스크롤한 거리(px). 앱이 주소창·하단 바를 숨기는 데 씁니다 (v2.0.0). */
    var onScrollDelta: ((Int) -> Unit)? = null

    override fun onWindowVisibilityChanged(visibility: Int) {
        val keep = try {
            keepPlayingInBackground()
        } catch (t: Throwable) {
            false
        }
        if (keep && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val delta = t - oldt
        if (delta == 0) return
        try {
            onScrollDelta?.invoke(delta)
        } catch (e: Throwable) {
        }
    }
}
