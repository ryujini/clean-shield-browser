package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.util.Locale

/**
 * 다운로드 목록의 영상을 지니브라우저 안에서 바로 재생하는 창 (v2.0.0, 요청 6).
 *
 * 예전에는 영상을 누르면 폰의 다른 앱(갤러리·플레이어)이 열렸고, 잠근 영상은 잠금을 풀어
 * Download 폴더로 옮겨야만 볼 수 있었습니다. 이제는 .mp4 .mkv .webm .mov .m4v .3gp .ts .m2ts
 * .avi .flv .wmv .mpg .mpeg .ogv 파일을
 * 누르면(잠근 파일은 4자리 비밀번호를 넣은 바로 그 자리에서) 앱 안 재생 창이 열립니다.
 * 파일이 `video/` 로 시작하는 MIME 으로 잡혔다면 확장자를 몰라도 이 창에서 엽니다.
 *
 * - ▶ ⏸ · 남은 시간 · 끌어서 이동하는 막대
 * - 화면 왼쪽을 위아래로 끌면 밝기, 오른쪽을 끌면 소리 (가운데에 잠깐 안내)
 * - 두 손가락으로 확대·축소 (1~5배)
 * - 오른쪽 위 ✕ 로 닫으면 원래 밝기로 돌아가고 재생이 멈춥니다.
 */
class VideoPlayerDialog(
    private val activity: Activity,
    private val title: String,
    private val uri: Uri
) {

    private var dialog: Dialog? = null
    private var video: VideoView? = null
    private var seek: SeekBar? = null
    private var playBtn: TextView? = null
    private var timeLabel: TextView? = null
    private var durationLabel: TextView? = null
    private var hud: TextView? = null
    private var controls: View? = null

    private val handler = Handler(Looper.getMainLooper())
    private var savedBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    private var prepared = false
    private var zoom = 1f

    fun show() {
        if (dialog != null) return

        val root = PlayerBox(activity).apply {
            setBackgroundColor(Color.BLACK)
        }

        video = VideoView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
        }
        root.addView(video)

        // 위쪽: 제목 + ✕
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            setPadding(dp(14), dp(10), dp(6), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }
        top.addView(TextView(activity).apply {
            text = title
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        top.addView(TextView(activity).apply {
            text = "✕"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(2), dp(12), dp(2))
            isClickable = true
            setOnClickListener { dismiss() }
        })
        root.addView(top)

        // 아래쪽: ⏸ · 시간 · 막대 · 전체 길이
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            setPadding(dp(8), dp(6), dp(12), dp(6))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }
        playBtn = TextView(activity).apply {
            text = "⏸"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            setOnClickListener { togglePlay() }
        }
        bar.addView(playBtn)
        timeLabel = TextView(activity).apply {
            text = "00:00"
            textSize = 11f
            setTextColor(Color.WHITE)
            setPadding(dp(2), 0, dp(6), 0)
        }
        bar.addView(timeLabel)
        seek = SeekBar(activity).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    timeLabel?.text = clock(progress.toLong())
                }

                override fun onStartTrackingTouch(bar: SeekBar?) {}

                override fun onStopTrackingTouch(bar: SeekBar?) {
                    try {
                        video?.seekTo(bar?.progress ?: 0)
                    } catch (t: Throwable) {
                    }
                }
            })
        }
        bar.addView(seek)
        durationLabel = TextView(activity).apply {
            text = "00:00"
            textSize = 11f
            setTextColor(0xFFB9C2CE.toInt())
            setPadding(dp(6), 0, 0, 0)
        }
        bar.addView(durationLabel)
        root.addView(bar)
        controls = bar

        hud = TextView(activity).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = Skin.rounded(0xCC151B24.toInt(), 18, activity)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            visibility = View.GONE
            isClickable = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        root.addView(hud)

        root.onTap = { togglePlay() }
        root.onZoom = { factor ->
            zoom = (zoom * factor).coerceIn(1f, 5f)
            applyZoom()
        }
        root.onAdjust = { side, ratioFromStart ->
            val value = (if (side == 1) startBrightness else startVolume) + ratioFromStart
            if (side == 1) {
                setBrightness(value)
                showHud("☀️ 밝기 " + Math.round(value.coerceIn(0.05f, 1f) * 100) + "%")
            } else {
                setVolume(value)
                showHud("🔊 볼륨 " + Math.round(value.coerceIn(0f, 1f) * 100) + "%")
            }
        }
        root.onAdjustStart = { side ->
            startBrightness = currentBrightness()
            startVolume = currentVolume()
            if (side == 1) hideControlsBriefly() else hideControlsBriefly()
        }

        val d = Dialog(activity)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        d.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        // 상태바·내비게이션 바를 숨겨 영상 화면을 넓게 씁니다 (닫으면 되돌아갑니다).
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        d.setOnDismissListener {
            stop()
            restoreBrightness()
            handler.removeCallbacks(ticker)
        }
        d.show()
        dialog = d

        try {
            savedBrightness = activity.window.attributes.screenBrightness
        } catch (t: Throwable) {
        }

        try {
            video?.setVideoURI(uri)
            video?.setOnPreparedListener { player ->
                prepared = true
                player.isLooping = false
                val total = try {
                    player.duration
                } catch (t: Throwable) {
                    0
                }
                if (total > 0) {
                    seek?.max = total
                    durationLabel?.text = clock(total.toLong())
                }
                video?.start()
                updatePlayButton()
                ticker.run()
            }
            video?.setOnCompletionListener {
                updatePlayButton()
            }
            video?.setOnErrorListener { _, _, _ ->
                toast("이 영상은 앱 안에서 재생하지 못했어요. 다른 플레이어로 열어 볼게요")
                dismiss()
                true
            }
        } catch (t: Throwable) {
            toast("영상을 열지 못했어요")
        }

        Skin.skin(root)
        // 기본 밝기는 지금 것을 그대로 쓰고, 제스처로만 바꿉니다.
        startBrightness = currentBrightness()
        startVolume = currentVolume()
        // 잠깐 뒤 조작 막대를 숨겨 화면을 가리지 않게 합니다 (화면을 누르면 다시 나옵니다).
        hideControlsBriefly()
    }

    private var startBrightness = 0.5f
    private var startVolume = 0.5f

    private val ticker = object : Runnable {
        override fun run() {
            try {
                val v = video ?: return
                if (v.isPlaying || prepared) {
                    val position = v.currentPosition
                    val total = v.duration
                    if (total > 0) {
                        seek?.max = total
                        seek?.progress = position
                        durationLabel?.text = clock(total.toLong())
                    }
                    timeLabel?.text = clock(position.toLong())
                    updatePlayButton()
                }
            } catch (t: Throwable) {
            } finally {
                handler.postDelayed(this, 500)
            }
        }
    }

    private fun togglePlay() {
        val v = video ?: return
        try {
            if (v.isPlaying) v.pause() else v.start()
        } catch (t: Throwable) {
        }
        updatePlayButton()
        if (controls?.visibility != View.VISIBLE) {
            controls?.visibility = View.VISIBLE
            hideControlsBriefly()
        }
    }

    private fun updatePlayButton() {
        val playing = try {
            video?.isPlaying == true
        } catch (t: Throwable) {
            false
        }
        playBtn?.text = if (playing) "⏸" else "▶"
    }

    private fun hideControlsBriefly() {
        controls?.animate()?.alpha(1f)?.setDuration(120)?.start()
    }

    private fun applyZoom() {
        val target = video ?: return
        target.pivotX = target.width / 2f
        target.pivotY = target.height / 2f
        target.scaleX = zoom
        target.scaleY = zoom
    }

    private fun showHud(text: String) {
        val label = hud ?: return
        label.text = text
        label.visibility = View.VISIBLE
        handler.removeCallbacks(hideHud)
        handler.postDelayed(hideHud, 900)
    }

    private val hideHud = Runnable {
        try {
            hud?.visibility = View.GONE
        } catch (t: Throwable) {
        }
    }

    private fun currentBrightness(): Float {
        val value = activity.window.attributes.screenBrightness
        if (value >= 0f) return value
        return try {
            android.provider.Settings.System.getInt(
                activity.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS
            ) / 255f
        } catch (t: Throwable) {
            0.5f
        }
    }

    private fun setBrightness(value: Float) {
        try {
            val attrs = activity.window.attributes
            attrs.screenBrightness = value.coerceIn(0.05f, 1f)
            activity.window.attributes = attrs
        } catch (t: Throwable) {
        }
    }

    private fun restoreBrightness() {
        try {
            val attrs = activity.window.attributes
            attrs.screenBrightness = savedBrightness
            activity.window.attributes = attrs
        } catch (t: Throwable) {
        }
    }

    private fun audio(): AudioManager? = try {
        activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    } catch (t: Throwable) {
        null
    }

    private fun currentVolume(): Float {
        val manager = audio() ?: return 0.5f
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return manager.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
    }

    private fun setVolume(value: Float) {
        val manager = audio() ?: return
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val index = (value.coerceIn(0f, 1f) * max).toInt().coerceIn(0, max)
        try {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0)
        } catch (t: Throwable) {
        }
    }

    private fun stop() {
        try {
            video?.stopPlayback()
        } catch (t: Throwable) {
        }
        try {
            video?.setOnPreparedListener(null)
        } catch (t: Throwable) {
        }
    }

    private fun dismiss() {
        try {
            dialog?.dismiss()
        } catch (t: Throwable) {
        }
        dialog = null
    }

    private fun clock(millis: Long): String {
        val total = (millis.coerceAtLeast(0L)) / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) {
            String.format(Locale.KOREA, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.KOREA, "%02d:%02d", minutes, seconds)
        }
    }

    private fun toast(message: String) {
        try {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
        }
    }

    private fun dp(value: Int): Int = Skin.dp(activity, value)

    /**
     * 영상 화면 자체. 한 손가락 위아래(왼쪽=밝기, 오른쪽=소리), 두 손가락 확대,
     * 한 번 누르면 재생/멈춤을 앱에 알려 줍니다.
     */
    private inner class PlayerBox(context: Context) : FrameLayout(context) {

        var onTap: (() -> Unit)? = null
        var onZoom: ((Float) -> Unit)? = null
        var onAdjust: ((Int, Float) -> Unit)? = null
        var onAdjustStart: ((Int) -> Unit)? = null

        private var side = 0
        private var startX = 0f
        private var startY = 0f
        private var dragging = false
        private var downAt = 0L

        private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                onZoom?.invoke(detector.scaleFactor)
                return true
            }
        })

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            try {
                scaleDetector.onTouchEvent(ev)
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        side = 0
                        dragging = false
                        startX = ev.x
                        startY = ev.y
                        downAt = System.currentTimeMillis()
                    }

                    MotionEvent.ACTION_MOVE -> {
                        if (scaleDetector.isInProgress || ev.pointerCount > 1) {
                            return true
                        }
                        val dx = ev.x - startX
                        val dy = ev.y - startY
                        if (side == 0 && Math.abs(dy) > dp(14) && Math.abs(dy) > Math.abs(dx)) {
                            side = if (startX < width / 2f) 1 else 2
                            onAdjustStart?.invoke(side)
                        }
                        if (side != 0) {
                            dragging = true
                            val ratio = -dy / (height.coerceAtLeast(1) * 0.75f)
                            onAdjust?.invoke(side, ratio)
                            return true
                        }
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (side != 0) {
                            side = 0
                            dragging = false
                            return true
                        }
                        if (!dragging && System.currentTimeMillis() - downAt < 400) {
                            onTap?.invoke()
                        }
                        dragging = false
                    }
                }
            } catch (t: Throwable) {
            }
            return try {
                super.dispatchTouchEvent(ev)
            } catch (t: Throwable) {
                true
            }
        }
    }

    companion object {
        /** 다운로드 목록에서 앱 안 재생 창으로 열 영상 파일인지 (요청 6). */
        fun isVideoFile(name: String): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext in setOf(
                "mp4", "mkv", "webm", "mov", "m4v", "3gp",
                "ts", "m2ts", "avi", "flv", "wmv", "mpg", "mpeg", "ogv"
            )
        }
    }
}
