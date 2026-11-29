package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.Typeface
import android.media.AudioManager
import android.media.PlaybackParams
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
 * 앱 안 영상 재생 창 (v2.0.0 → v2.1.0 넷플릭스 스타일).
 *
 * 다운로드 목록의 영상(.mp4 .mkv .webm .mov .m4v .3gp .ts .avi .flv .wmv .mpg .mpeg .m2ts)을
 * 누르면 폰의 다른 앱 대신 이 창에서 바로 재생합니다. 잠근 영상은 비밀번호를 넣은 그 자리에서
 * 재생합니다.
 *
 * v2.1.0 에서는 넷플릭스처럼 어두운 화면에 꼭 필요한 조작만 남겼습니다.
 *  - 가운데: `↺ 10` · `▶/⏸` · `10 ↻` (화면 왼쪽·오른쪽을 두 번 누르면 ±10초)
 *  - 아래: 얇은 재생 막대 + `01:23 / 24:50`, 그 아래 `⚡ 1.0x` · `🔒 잠금` · `⛶ 원본/꽉찬화면`
 *  - 화면 왼쪽을 위아래로 끌면 밝기, 오른쪽을 끌면 소리 (세로 막대 게이지 + %)
 *  - 두 손가락으로 1배~5배 확대
 *  - 3초 동안 아무것도 안 하면 조작이 사라지고, 화면을 한 번 누르면 다시 나옵니다
 */
class VideoPlayerDialog(
    private val activity: Activity,
    private val title: String,
    private val uri: Uri
) {

    private var dialog: Dialog? = null
    private var box: PlayerBox? = null
    private var video: VideoView? = null
    private var seek: SeekBar? = null
    private var playBtn: TextView? = null
    private var timeLabel: TextView? = null
    private var speedBtn: TextView? = null
    private var aspectBtn: TextView? = null
    private var lockPill: TextView? = null
    private var topBar: View? = null
    private var centerRow: View? = null
    private var bottomBox: View? = null
    private var notice: TextView? = null
    private var brightGauge: HudGauge? = null
    private var volumeGauge: HudGauge? = null

    private val handler = Handler(Looper.getMainLooper())
    private var savedBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    private var startBrightness = 0.5f
    private var startVolume = 0.5f
    private var prepared = false
    /** VideoView 가 만든 재생기. ⚡ 배속은 이 재생기에 겁니다 (v2.1.0). */
    private var player: android.media.MediaPlayer? = null
    private var zoom = 1f
    private var fill = false
    private var locked = false
    private var controlsShown = true
    private var seeking = false
    private var videoW = 16
    private var videoH = 9
    private var speedIndex = 0

    /** 넷플릭스 배속 순환 (⚡ 1.0x → 1.25x → 1.5x → 2.0x → 0.75x). */
    private val speeds = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.75f)

    fun show() {
        if (dialog != null) return

        val playerBox = PlayerBox(activity).apply {
            setBackgroundColor(Color.BLACK)
        }
        box = playerBox

        video = VideoView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
        }
        playerBox.addView(video)

        // --- 위쪽: 제목 + ✕ ---------------------------------------------------
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            setPadding(dp(14), dp(10), dp(4), dp(10))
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
            setPadding(dp(14), dp(2), dp(14), dp(2))
            isClickable = true
            setOnClickListener { dismiss() }
        })
        playerBox.addView(top)
        topBar = top

        // --- 가운데: ↺ 10 · ▶/⏸ · 10 ↻ ---------------------------------------
        val center = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        center.addView(circleButton("↺ 10") { seekBy(-10_000) })
        playBtn = circleButton("▶") {
            togglePlay()
            scheduleHide()
        }.apply {
            textSize = 22f
            layoutParams = (layoutParams as LinearLayout.LayoutParams).apply {
                leftMargin = dp(22)
                rightMargin = dp(22)
            }
        }
        center.addView(playBtn)
        center.addView(circleButton("10 ↻") { seekBy(10_000) })
        playerBox.addView(center)
        centerRow = center

        // --- 아래: 재생 막대 + 시간 + 단추 줄 --------------------------------
        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x8C000000.toInt())
            setPadding(dp(14), dp(10), dp(14), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }
        seek = SeekBar(activity).apply {
            max = 100
            progress = 0
            splitTrack = false
            background = null
            minimumHeight = dp(2)
            setPadding(0, dp(2), 0, dp(2))
            progressTintList = ColorStateList.valueOf(RED)
            progressBackgroundTintList = ColorStateList.valueOf(0x55FFFFFF)
            thumb = Skin.rounded(Color.WHITE, 4, activity).apply { setSize(dp(11), dp(11)) }
            thumbOffset = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    seeking = true
                    timeLabel?.text = clock(progress.toLong()) + " / " + clock(totalMs().toLong())
                }

                override fun onStartTrackingTouch(bar: SeekBar?) {
                    seeking = true
                    showControls()
                }

                override fun onStopTrackingTouch(bar: SeekBar?) {
                    seeking = false
                    try {
                        video?.seekTo(bar?.progress ?: 0)
                    } catch (t: Throwable) {
                    }
                    scheduleHide()
                }
            })
        }
        bottom.addView(seek)

        timeLabel = TextView(activity).apply {
            text = "00:00 / 00:00"
            textSize = 11f
            setTextColor(0xFFE6EAF0.toInt())
            setPadding(0, dp(4), 0, 0)
        }
        bottom.addView(timeLabel)

        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        speedBtn = bottomButton("⚡ 1.0x") { cycleSpeed() }
        buttons.addView(speedBtn)
        buttons.addView(bottomButton("🔒 잠금") { setLocked(true) })
        aspectBtn = bottomButton("⛶ 원본") { cycleAspect() }
        buttons.addView(aspectBtn)
        val spacer = View(activity)
        buttons.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        bottom.addView(buttons)
        playerBox.addView(bottom)
        bottomBox = bottom

        // --- 잠금 풀기 알약 (잠근 동안에만 오른쪽 위에) -------------------------
        lockPill = TextView(activity).apply {
            text = "🔓"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = Skin.rounded(0x8C000000.toInt(), 16, activity)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = dp(12)
                rightMargin = dp(12)
            }
            setOnClickListener { setLocked(false) }
        }
        playerBox.addView(lockPill)

        // --- 가운데 안내(↺ 10초) + 밝기·소리 게이지 ---------------------------
        notice = TextView(activity).apply {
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
        playerBox.addView(notice)

        brightGauge = HudGauge(activity, "☀️").apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        volumeGauge = HudGauge(activity, "🔊").apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        playerBox.addView(brightGauge)
        playerBox.addView(volumeGauge)

        playerBox.onTap = { x -> handleTap(x) }
        playerBox.onZoom = { factor ->
            zoom = (zoom * factor).coerceIn(1f, 5f)
            applyZoom()
        }
        playerBox.onAdjust = { side, ratioFromStart ->
            val value = (if (side == 1) startBrightness else startVolume) + ratioFromStart
            if (side == 1) {
                setBrightness(value)
                brightGauge?.showGauge(value.coerceIn(0.05f, 1f))
                volumeGauge?.visibility = View.GONE
            } else {
                setVolume(value)
                volumeGauge?.showGauge(value.coerceIn(0f, 1f))
                brightGauge?.visibility = View.GONE
            }
            removeGaugesSoon()
        }
        playerBox.onAdjustStart = { side ->
            startBrightness = currentBrightness()
            startVolume = currentVolume()
            if (side == 1) {
                volumeGauge?.visibility = View.GONE
            } else {
                brightGauge?.visibility = View.GONE
            }
        }

        val d = Dialog(activity)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(playerBox)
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
            handler.removeCallbacksAndMessages(null)
        }
        d.show()
        dialog = d

        try {
            savedBrightness = activity.window.attributes.screenBrightness
        } catch (t: Throwable) {
        }

        try {
            video?.setVideoURI(uri)
            video?.setOnPreparedListener { mp ->
                prepared = true
                player = mp
                mp.isLooping = false
                try {
                    if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                        videoW = mp.videoWidth
                        videoH = mp.videoHeight
                    }
                } catch (t: Throwable) {
                }
                val total = try {
                    mp.duration
                } catch (t: Throwable) {
                    0
                }
                if (total > 0) {
                    seek?.max = total
                }
                timeLabel?.text = clock(0L) + " / " + clock(total.toLong())
                video?.start()
                updatePlayButton()
                applyZoom()
                ticker.run()
                scheduleHide()
            }
            video?.setOnCompletionListener {
                updatePlayButton()
                showControls()
            }
            video?.setOnErrorListener { _, _, _ ->
                toast("이 영상은 앱 안에서 재생하지 못했어요")
                dismiss()
                true
            }
        } catch (t: Throwable) {
            toast("영상을 열지 못했어요")
        }

        Skin.skin(playerBox)
        startBrightness = currentBrightness()
        startVolume = currentVolume()
        showControls()
        scheduleHide()
    }

    // ------------------------------------------------------------ 조작

    private fun circleButton(label: String, onClick: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = Skin.rounded(0xB3101418.toInt(), 30, activity)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                onClick()
                showControls()
            }
        }
    }

    private fun bottomButton(label: String, onClick: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 11.5f
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = Skin.rounded(0x26FFFFFF, 12, activity)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6) }
            setOnClickListener {
                onClick()
                showControls()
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
        if (v.isPlaying) scheduleHide() else showControls()
    }

    private fun updatePlayButton() {
        val playing = try {
            video?.isPlaying == true
        } catch (t: Throwable) {
            false
        }
        playBtn?.text = if (playing) "⏸" else "▶"
    }

    /** 화면 가운데를 두 번 누르면 왼쪽은 10초 뒤로, 오른쪽은 10초 앞으로. */
    private fun handleTap(x: Float) {
        val now = SystemClock.uptimeMillis()
        if (now - lastTapAt < 320) {
            handler.removeCallbacks(singleTap)
            lastTapAt = 0
            val half = (box?.width ?: 1) / 2f
            seekBy(if (x < half) -10_000 else 10_000)
            return
        }
        lastTapAt = now
        handler.postDelayed(singleTap, 320)
    }

    private var lastTapAt = 0L
    private val singleTap = Runnable { toggleControls() }

    private fun seekBy(delta: Int) {
        val v = video ?: return
        val total = totalMs()
        val target = (v.currentPosition + delta).coerceIn(0, if (total > 0) total else Int.MAX_VALUE)
        try {
            v.seekTo(target)
        } catch (t: Throwable) {
        }
        seek?.progress = target
        timeLabel?.text = clock(target.toLong()) + " / " + clock(total.toLong())
        flash(if (delta < 0) "↺ 10초" else "10초 ↻")
        showControls()
    }

    /** ⚡ 배속 바꾸기. 일시정지 중이면 배속을 바꾼 뒤 다시 멈춰 둡니다. */
    private fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % speeds.size
        val speed = speeds[speedIndex]
        val wasPlaying = try {
            video?.isPlaying == true
        } catch (t: Throwable) {
            false
        }
        val applied = try {
            val mp = player ?: return
            mp.playbackParams = PlaybackParams().setSpeed(speed)
            true
        } catch (t: Throwable) {
            false
        }
        if (!applied) {
            toast("이 기기에서는 배속을 바꿀 수 없어요")
            speedIndex = 0
            speedBtn?.text = "⚡ 1.0x"
            return
        }
        if (!wasPlaying) {
            try {
                video?.pause()
            } catch (t: Throwable) {
            }
        }
        speedBtn?.text = "⚡ " + String.format(Locale.KOREA, "%s", formatSpeed(speed))
        flash("배속 " + formatSpeed(speed))
    }

    private fun formatSpeed(speed: Float): String =
        if (speed == speed.toInt().toFloat()) String.format(Locale.KOREA, "%.1fx", speed)
        else String.format(Locale.KOREA, "%sx", speed.toString().trimEnd('0').trimEnd('.'))

    /** ⛶ 원본 ↔ 꽉찬화면: 영상 비율은 그대로 두고 화면을 채우도록 잘라 보여 줍니다. */
    private fun cycleAspect() {
        fill = !fill
        aspectBtn?.text = if (fill) "⛶ 꽉찬화면" else "⛶ 원본"
        applyZoom()
        flash(if (fill) "꽉찬화면" else "원본 비율")
    }

    /** 🔒 잠금: 잘못 눌러도 멈추거나 넘어가지 않게 손가락을 막습니다. */
    private fun setLocked(on: Boolean) {
        locked = on
        if (on) {
            hideControls(force = true)
            lockPill?.visibility = View.VISIBLE
            flash("화면을 잠갔어요 · 🔓 를 누르면 풀려요")
        } else {
            lockPill?.visibility = View.GONE
            showControls()
        }
    }

    // ------------------------------------------------------------ 조작 표시

    private fun showControls() {
        if (locked) return
        controlsShown = true
        for (view in controlViews()) {
            view.visibility = View.VISIBLE
            view.animate().alpha(1f).setDuration(140).start()
        }
        scheduleHide()
    }

    private fun hideControls(force: Boolean = false) {
        if (!force && !controlsShown) return
        controlsShown = false
        handler.removeCallbacks(hideControlsRunnable)
        for (view in controlViews()) {
            view.animate().alpha(0f).setDuration(180).withEndAction {
                if (!controlsShown) view.visibility = View.GONE
            }.start()
        }
    }

    private fun toggleControls() {
        if (locked) return
        if (controlsShown) hideControls(force = true) else showControls()
    }

    private fun controlViews(): List<View> {
        val list = ArrayList<View>()
        topBar?.let { list.add(it) }
        centerRow?.let { list.add(it) }
        bottomBox?.let { list.add(it) }
        return list
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControlsRunnable)
        val playing = try {
            video?.isPlaying == true
        } catch (t: Throwable) {
            false
        }
        // v2.1.0: 재생 중에만 3초 뒤 조작을 숨깁니다 (멈춰 있으면 그대로 둡니다).
        if (playing && !locked) handler.postDelayed(hideControlsRunnable, 3000)
    }

    private val hideControlsRunnable = Runnable { hideControls() }

    private fun flash(text: String) {
        val label = notice ?: return
        label.text = text
        label.visibility = View.VISIBLE
        label.alpha = 1f
        handler.removeCallbacks(hideNotice)
        handler.postDelayed(hideNotice, 900)
    }

    private val hideNotice = Runnable {
        try {
            notice?.visibility = View.GONE
        } catch (t: Throwable) {
        }
    }

    private fun removeGaugesSoon() {
        handler.removeCallbacks(hideGauges)
        handler.postDelayed(hideGauges, 900)
    }

    private val hideGauges = Runnable {
        try {
            brightGauge?.visibility = View.GONE
            volumeGauge?.visibility = View.GONE
        } catch (t: Throwable) {
        }
    }

    // ------------------------------------------------------------ 재생 상태

    private val ticker = object : Runnable {
        override fun run() {
            try {
                val v = video ?: return
                if (v.isPlaying || prepared) {
                    val position = v.currentPosition
                    val total = v.duration
                    if (total > 0) {
                        seek?.max = total
                        if (!seeking) seek?.progress = position
                    }
                    if (!seeking) {
                        timeLabel?.text = clock(position.toLong()) + " / " +
                            clock(if (total > 0) total.toLong() else 0L)
                    }
                    updatePlayButton()
                }
            } catch (t: Throwable) {
            } finally {
                handler.postDelayed(this, 500)
            }
        }
    }

    private fun totalMs(): Int = try {
        video?.duration ?: 0
    } catch (t: Throwable) {
        0
    }

    // ------------------------------------------------------------ 확대 · 밝기 · 소리

    private fun applyZoom() {
        val v = video ?: return
        v.pivotX = v.width / 2f
        v.pivotY = v.height / 2f
        val scale = (if (fill) coverScale(v) else 1f) * zoom
        v.scaleX = scale
        v.scaleY = scale
    }

    /**
     * `꽉찬화면` 배율. VideoView 는 영상을 비율 그대로 화면 안에 넣어(레터박스) 그리므로,
     * 영상이 화면을 덮을 때까지 같은 배율로 키웁니다 (찌그러뜨리지 않음, 넘치는 부분은 잘림).
     */
    private fun coverScale(v: View): Float {
        if (v.width <= 0 || v.height <= 0) return 1f
        val videoRatio = if (videoH > 0) videoW.toFloat() / videoH else 16f / 9f
        val viewRatio = v.width.toFloat() / v.height
        val scale = if (videoRatio >= viewRatio) {
            (v.height * videoRatio) / v.width
        } else {
            v.width / (v.height * videoRatio)
        }
        return scale.coerceIn(1f, 5f)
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
        player = null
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
     * 영상 화면 자체. 한 손가락 위아래(왼쪽=밝기, 오른쪽=소리), 두 손가락 확대(1~5배),
     * 한 번 누르면 조작 표시, 두 번 누르면 ±10초. 잠근 동안에는 모든 손가락을 막습니다.
     */
    private inner class PlayerBox(context: Context) : FrameLayout(context) {

        var onTap: ((Float) -> Unit)? = null
        var onZoom: ((Float) -> Unit)? = null
        var onAdjust: ((Int, Float) -> Unit)? = null
        var onAdjustStart: ((Int) -> Unit)? = null

        private var side = 0
        private var startX = 0f
        private var startY = 0f
        private var dragging = false
        private var downAt = 0L

        private val scaleDetector =
            ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    onZoom?.invoke(detector.scaleFactor)
                    return true
                }
            })

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            // v2.1.0: 잠근 동안에는 🔓 단추만 받습니다 (잘못 눌러 멈추는 일이 없게).
            if (locked) {
                val pill = lockPill
                if (pill != null && pill.visibility == View.VISIBLE) {
                    val pad = dp(10)
                    if (ev.x >= pill.left - pad && ev.x <= pill.right + pad &&
                        ev.y >= pill.top - pad && ev.y <= pill.bottom + pad
                    ) {
                        return try {
                            super.dispatchTouchEvent(ev)
                        } catch (t: Throwable) {
                            true
                        }
                    }
                }
                return true
            }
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
                        // 조작 단추·막대를 누른 것은 "화면 누르기"로 치지 않습니다.
                        if (!dragging && System.currentTimeMillis() - downAt < 400 &&
                            !onControls(ev.x, ev.y)
                        ) {
                            onTap?.invoke(ev.x)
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

        /** 이 좌표가 조작 단추·재생 막대 위인지. */
        private fun onControls(x: Float, y: Float): Boolean {
            for (view in controlViews()) {
                if (view.visibility != View.VISIBLE) continue
                if (x >= view.left && x <= view.right && y >= view.top && y <= view.bottom) return true
            }
            return false
        }
    }

    companion object {
        /** 넷플릭스 느낌의 강조색 (재생 막대). */
        private val RED = 0xFFE50914.toInt()

        /**
         * 다운로드 목록에서 앱 안 재생 창으로 열 영상 파일인지 (v2.1.0: .ts .avi 등 모든 형식).
         *
         * v2.0.0 은 mp4·mkv·webm·mov·m4v·3gp 만 열었습니다. 사용자가 받은 .ts(방송 녹화)·.avi
         * 파일은 누르면 "열 수 있는 앱을 찾지 못했어요" 가 떴습니다.
         */
        fun isVideoFile(name: String): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext in setOf(
                "mp4", "mkv", "webm", "mov", "m4v", "3gp",
                "ts", "m2ts", "avi", "flv", "wmv", "mpg", "mpeg", "ogv"
            )
        }
    }
}
