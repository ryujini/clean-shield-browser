package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.view.View
import android.webkit.WebView

/**
 * 백그라운드 재생용 WebView (v1.4.0).
 *
 * Chromium 은 WebView 가 화면에서 사라지면(다른 앱으로 전환, 화면 꺼짐) 미디어 스트림을
 * 멈춥니다. Activity.onPause() 에서 webView.onPause() 를 안 부르는 것만으로는 부족하고,
 * 창 가시성 변경(onWindowVisibilityChanged)까지 막아야 소리가 이어집니다.
 * 백그라운드 재생이 켜져 있고 유튜브를 보고 있을 때만 항상 "보이는" 상태로 알려 줍니다.
 */
class ShieldWebView(context: Context) : WebView(context) {

    /** 지금 백그라운드 재생을 유지해야 하는지 앱이 알려 줍니다. */
    var keepPlayingInBackground: () -> Boolean = { false }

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
}
