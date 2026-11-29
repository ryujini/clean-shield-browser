package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
 * v2.1.3 (요청 2·5·6):
 * - **화면이 까맣게만 나오던 문제 수정.** VideoView(SurfaceView) 는 자기 표면에
 *   `setBackgroundColor(BLACK)` 이 걸리면 영상 위에 검은색이 덮여 소리만 났습니다.
 *   이제 **TextureView + MediaPlayer** 로 그립니다. 검은 배경은 뒤쪽 컨테이너에만 있고,
 *   영상은 그 위에 그려집니다.
 * - **홈으로 나가면 작은 창(PiP)** — 재생 중에 홈/다른 앱으로 가면 자동으로
 *   `enterPictureInPictureMode` 로 넘어가 계속 볼 수 있습니다.
 * - **오프닝 건너뛰기(+40초)** — 재생 초반 3분 안에 화면 오른쪽 아래에 넷플릭스 스타일
 *   단추가 떴다가, 누르면 40초 앞으로 가고 바로 사라집니다(15초 뒤 자동으로 사라짐).
 * - ⏪10 · 10⏩ · 배속(0.75x~2x) 단추를 더했습니다.
 *
 * - ▶ ⏸ · 남은 시간 · 끌어서 이동하는 막대
 * - 화면 왼쪽을 위아래로 끌면 밝기, 오른쪽을 끌면 소리 (가운데에 잠깐 안내)
 * - 두 손가락으로 확대·축소 (1~8배), 꽉찬화면보다 더 확대하면 한 손가락으로 끌어 이동
 * - 구석의 `⛶ 꽉찬화면` 단추(1배 → 꽉찬화면 → 8배, 2초 뒤에 저절로 사라짐) — 전체 화면 영상과 같습니다
 * - 화면을 톡 누르면 재생/멈춤
 * - 오른쪽 위 ✕ 로 닫으면 원래 밝기로 돌아가고 재생이 멈춥니다.
 *
 * v2.1.3 부터는 Dialog 가 아니라 **지금 화면(Activity) 위에 얹는 전체 화면 뷰** 입니다.
 * 그래야 PiP(작은 창)로 나갈 때 영상이 그대로 보입니다.
 */
class VideoPlayerDialog(
    private val activity: Activity,
    private val title: String,
    private val uri: Uri,
    /**
     * 창을 닫을 때(✕·재생 실패 포함) 한 번 불립니다 (v2.1.5).
     * 다운로드 탐색기의 📱 로 폰 영상을 열었을 때, 재생이 끝나면 목록으로 돌아오게 하는 데 씁니다.
     */
    private val onClosed: (() -> Unit)? = null
) {

    companion object {
        /** 지금 떠 있는 재생 창. PiP 전환·앱 종료 때 씁니다. */
        @Volatile
        var active: VideoPlayerDialog? = null
            private set

        /** 오프닝 건너뛰기 단추를 띄우는 구간 (0~3분). */
        private const val SKIP_WINDOW_MS = 180_000

        /** 누르지 않아도 사라지는 시간. */
        private const val SKIP_VISIBLE_MS = 15_000L

        /** 오프닝 건너뛰기가 앞으로 보내는 시간 (+40초). */
        private const val SKIP_STEP_MS = 40_000

        private val SPEEDS = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 2f)

        /** 다운로드 목록에서 앱 안 재생 창으로 열 영상 파일인지 (요청 6). */
        fun isVideoFile(name: String): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext in setOf(
                "mp4", "mkv", "webm", "mov", "m4v", "3gp",
                "ts", "m2ts", "avi", "flv", "wmv", "mpg", "mpeg", "ogv"
            )
        }
    }

    private var overlay: FrameLayout? = null
    private var texture: TextureView? = null
    private var player: MediaPlayer? = null
    private var seek: SeekBar? = null
    private var playBtn: TextView? = null
    private var timeLabel: TextView? = null
    private var durationLabel: TextView? = null
    private var hud: TextView? = null
    private var controls: View? = null
    private var topBar: View? = null
    private var pill: TextView? = null
    private var skipBtn: TextView? = null
    private var speedBtn: TextView? = null
    private var playerBox: PlayerBox? = null

    private val handler = Handler(Looper.getMainLooper())
    private var savedBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    private var prepared = false
    private var zoom = 1f
    private var inPip = false

    /** v2.1.3: 오프닝 건너뛰기 단추를 이미 썼는지(한 번만 뜨게). */
    private var skipUsed = false
    private var skipShownAt = 0L

    /** v2.1.5: 이 영상에서 `오프닝 건너뛰기` 를 한 번이라도 보여 줬는지(세션당 1회). */
    private var skipSeen = false

    /** v2.1.4: Android 12+ 자동 PiP 를 켜 둔 상태인지. */
    private var pipAutoEnterOn = false

    /**
     * v2.1.5: 폰 저장소에서 고른 동영상(content://...)을 MediaPlayer 가 바로 못 읽을 때
     * 앱 캐시로 한 번 복사해 재생합니다. 닫을 때 지웁니다.
     */
    private var cachedCopy: java.io.File? = null
    private var copyTried = false

    /** onClosed 를 두 번 부르지 않기 위한 표시 (v2.1.5). */
    private var closedNotified = false

    /** 재생 속도 (v2.1.3). */
    private var speed = 1f
    private var speedIndex = 1

    // v2.1.2: 확대한 영상을 끌어 옮길 때의 위치와, 꽉찬화면 배율·단추 차례.
    private var transX = 0f
    private var transY = 0f
    private var fillScale = 1.3f
    private var step = 0

    /** 영상의 가로/세로 비율. 꽉찬화면 배율을 실제 영상 비율로 계산할 때 씁니다. */
    private var videoAspect = 16f / 9f

    // ---------------------------------------------------------------- 열기

    fun show() {
        if (overlay != null) return
        val host = activity.findViewById<ViewGroup>(android.R.id.content)
        if (host == null) {
            toast("영상을 열지 못했어요")
            return
        }

        val root = PlayerBox(activity).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        playerBox = root

        // 영상은 TextureView 에 그립니다 (SurfaceView 와 달리 검은 배경이 덮이지 않습니다).
        texture = TextureView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
            )
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    prepareIfPossible()
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                    applyFit()
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    releasePlayer()
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
        root.addView(texture)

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
        topBar = top

        // 아래쪽: ⏸ · ⏪10 · 시간 · 막대 · 전체 길이 · 10⏩ · 배속
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            setPadding(dp(6), dp(6), dp(8), dp(6))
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
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
            setOnClickListener { togglePlay() }
        }
        bar.addView(playBtn)
        bar.addView(barButton("⏪10") { seekBy(-10_000) })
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
                        player?.seekTo(bar?.progress ?: 0)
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
            setPadding(dp(6), 0, dp(2), 0)
        }
        bar.addView(durationLabel)
        bar.addView(barButton("10⏩") { seekBy(10_000) })
        speedBtn = barButton("1x") { cycleSpeed() }
        bar.addView(speedBtn)
        root.addView(bar)
        controls = bar

        // v2.1.2: 전체 화면 영상과 같은 구석 배율 단추. 1배 → 꽉찬화면 → 8배로 돌고,
        // 2초 뒤에 저절로 사라집니다(들어올 때·확대할 때·단추를 누를 때·화면을 톡 누를 때 다시 나옵니다).
        val pillView = TextView(activity).apply {
            text = "⛶ 꽉찬화면"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = Skin.rounded(0x66000000, 15, activity)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            alpha = 0.9f
            isClickable = true
            setOnClickListener { cycleZoom() }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                rightMargin = dp(14)
                // 아래쪽 재생 막대를 가리지 않게 그 위에 얹습니다.
                bottomMargin = dp(54)
            }
        }
        root.addView(pillView)
        pill = pillView

        // v2.1.3 (요청 6): 넷플릭스 스타일 `오프닝 건너뛰기`. 누르면 +40초.
        val skip = TextView(activity).apply {
            text = "오프닝 건너뛰기"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = Skin.rounded(0xCC1B1B1B.toInt(), 8, activity)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            visibility = View.GONE
            alpha = 0f
            isClickable = true
            setOnClickListener { skipOpening() }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                rightMargin = dp(14)
                bottomMargin = dp(96)
            }
        }
        root.addView(skip)
        skipBtn = skip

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

        root.onTap = {
            showPill()
            togglePlay()
        }
        root.onZoom = { factor ->
            setZoom(zoom * factor)
            // 손가락으로 직접 키운 뒤에는 단추를 누르면 원래 크기로 돌아가게 합니다.
            step = if (zoom > 1.02f) 2 else 0
        }
        root.onPan = { dx, dy -> panBy(dx, dy) }
        root.panAllowed = { zoom > fillScale + 0.05f }
        root.adjustAllowed = { zoom <= fillScale + 0.05f }
        root.onOverlay = { x, y -> onOverlay(x, y) }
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

        Skin.skin(root)
        host.addView(root)
        overlay = root
        active = this

        try {
            savedBrightness = activity.window.attributes.screenBrightness
        } catch (t: Throwable) {
        }
        enterFullscreenWindow()

        startBrightness = currentBrightness()
        startVolume = currentVolume()
        hideControlsBriefly()
        handler.postDelayed({ showPill() }, 200)

        // 창이 화면에 붙은 뒤에 SurfaceTexture 가 준비되므로, 여기서도 한 번 시도합니다.
        handler.post { prepareIfPossible() }
        try {
            handler.postDelayed({ prepareIfPossible() }, 300)
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- 재생기

    /**
     * SurfaceTexture 가 준비되면 MediaPlayer 를 만들고 영상을 올립니다 (v2.1.3).
     * TextureView 는 준비 시점이 조금 늦을 수 있어 여러 번 불러도 한 번만 만듭니다.
     */
    private fun prepareIfPossible() {
        if (player != null || overlay == null) return
        val surfaceTexture = try {
            texture?.surfaceTexture
        } catch (t: Throwable) {
            null
        } ?: return
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            mp.setSurface(Surface(surfaceTexture))
            // v2.1.5: 파일 경로든 폰에서 고른 content:// 주소든 모두 재생합니다.
            // (캐시에 복사해 둔 경우에는 그 파일 경로로 엽니다.)
            val copy = cachedCopy
            if (copy != null) {
                mp.setDataSource(copy.absolutePath)
            } else {
                mp.setDataSource(activity, uri)
            }
            mp.setOnPreparedListener { prepared0 ->
                prepared = true
                try {
                    if (prepared0.videoWidth > 0 && prepared0.videoHeight > 0) {
                        videoAspect = prepared0.videoWidth.toFloat() / prepared0.videoHeight.toFloat()
                    }
                } catch (t: Throwable) {
                }
                applyFit()
                val total = try {
                    prepared0.duration
                } catch (t: Throwable) {
                    0
                }
                if (total > 0) {
                    seek?.max = total
                    durationLabel?.text = clock(total.toLong())
                }
                try {
                    prepared0.start()
                } catch (t: Throwable) {
                }
                // v2.1.4: 재생이 시작되면 Android 12+ 자동 PiP 를 켜 둡니다.
                setPipAutoEnter(true)
                updatePlayButton()
                ticker.run()
            }
            mp.setOnVideoSizeChangedListener { _, width, height ->
                if (width > 0 && height > 0) {
                    videoAspect = width.toFloat() / height.toFloat()
                    applyFit()
                }
            }
            mp.setOnCompletionListener {
                // v2.1.4: 영상이 끝나면 자동 PiP 를 끕니다.
                setPipAutoEnter(false)
                updatePlayButton()
            }
            mp.setOnErrorListener { _, _, _ ->
                // v2.1.5: content:// 주소를 제공자 쪽에서 바로 못 열어 주는 경우(클라우드·문서 제공자 등)
                // 앱 캐시로 한 번 복사해 다시 시도합니다.
                if (!copyTried && uri.scheme.equals("content", true) && cachedCopy == null) {
                    copyTried = true
                    releasePlayer()
                    retryWithCopy()
                    return@setOnErrorListener true
                }
                toast("이 영상은 앱 안에서 재생하지 못했어요")
                dismiss()
                true
            }
            player = mp
            mp.prepareAsync()
        } catch (t: Throwable) {
            toast("영상을 열지 못했어요")
            dismiss()
        }
    }

    /**
     * content:// 동영상을 앱 캐시로 한 번 복사한 뒤 다시 재생을 준비합니다 (v2.1.5).
     * 몇백 MB 짜리도 있을 수 있어 다른 스레드에서 복사하고, 끝나면 화면 스레드에서 이어 갑니다.
     */
    private fun retryWithCopy() {
        toast("이 영상을 준비하고 있어요…")
        Thread {
            val target = try {
                val dir = java.io.File(activity.cacheDir, "picked").apply { mkdirs() }
                val out = java.io.File(dir, "copy_" + System.currentTimeMillis() + ".mp4")
                val opened = activity.contentResolver.openInputStream(uri)
                if (opened == null) {
                    null
                } else {
                    opened.use { input ->
                        out.outputStream().use { sink -> input.copyTo(sink, 128 * 1024) }
                    }
                    if (out.length() > 0L) out else {
                        out.delete()
                        null
                    }
                }
            } catch (t: Throwable) {
                null
            }
            handler.post {
                if (overlay == null) {
                    try {
                        target?.delete()
                    } catch (t: Throwable) {
                    }
                    return@post
                }
                if (target == null) {
                    toast("이 영상은 앱 안에서 재생하지 못했어요")
                    dismiss()
                    return@post
                }
                cachedCopy = target
                prepareIfPossible()
            }
        }.start()
    }

    private fun releasePlayer() {
        val mp = player
        player = null
        prepared = false
        try {
            mp?.setOnPreparedListener(null)
        } catch (t: Throwable) {
        }
        try {
            mp?.stop()
        } catch (t: Throwable) {
        }
        try {
            mp?.release()
        } catch (t: Throwable) {
        }
    }

    private var startBrightness = 0.5f
    private var startVolume = 0.5f

    private val ticker = object : Runnable {
        override fun run() {
            try {
                val v = player ?: return
                if (prepared) {
                    val position = try {
                        v.currentPosition
                    } catch (t: Throwable) {
                        0
                    }
                    val total = try {
                        v.duration
                    } catch (t: Throwable) {
                        0
                    }
                    if (total > 0) {
                        seek?.max = total
                        seek?.progress = position
                        durationLabel?.text = clock(total.toLong())
                    }
                    timeLabel?.text = clock(position.toLong())
                    updatePlayButton()
                    updateSkipHint(position)
                }
            } catch (t: Throwable) {
            } finally {
                handler.postDelayed(this, 500)
            }
        }
    }

    private fun togglePlay() {
        val v = player ?: return
        try {
            if (v.isPlaying) v.pause() else v.start()
        } catch (t: Throwable) {
        }
        // v2.1.4: 재생할 때만 자동 PiP 를 켭니다.
        setPipAutoEnter(isPlaying())
        updatePlayButton()
        if (controls?.visibility != View.VISIBLE) {
            controls?.visibility = View.VISIBLE
            hideControlsBriefly()
        }
    }

    private fun updatePlayButton() {
        val playing = isPlaying()
        playBtn?.text = if (playing) "⏸" else "▶"
    }

    /** 지금 영상이 재생 중인지 (PiP 로 나갈지 판단할 때 씁니다). */
    fun isPlaying(): Boolean {
        return try {
            player?.isPlaying == true
        } catch (t: Throwable) {
            false
        }
    }

    /** 재생 창이 화면에 떠 있는지 (v2.1.4 — 멈춰 있어도 PiP 로 넘어가게). */
    fun isOpen(): Boolean = overlay != null

    /**
     * Android 12+ 자동 PiP 를 켜거나 끕니다 (v2.1.4).
     *
     * 재생이 시작될 때 미리 켜 두면, 제스처 내비게이션에서 위로 밀어 홈으로 나갈 때
     * `onUserLeaveHint()` 가 불리지 않아도 시스템이 알아서 작은 창으로 넘겨 줍니다.
     * 재생을 멈추거나 창을 닫으면 꺼 둡니다.
     */
    private fun setPipAutoEnter(on: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (pipAutoEnterOn == on) return
        if (inPip) return
        val params = pipParams(on) ?: return
        try {
            activity.setPictureInPictureParams(params)
            pipAutoEnterOn = on
        } catch (t: Throwable) {
        }
    }

    /** 앞뒤로 [deltaMs] 만큼 이동합니다 (±10초). */
    private fun seekBy(deltaMs: Int) {
        val v = player ?: return
        try {
            val total = if (prepared) v.duration else 0
            var target = v.currentPosition + deltaMs
            if (target < 0) target = 0
            if (total > 0 && target > total - 500) target = maxOf(0, total - 500)
            v.seekTo(target)
            timeLabel?.text = clock(target.toLong())
        } catch (t: Throwable) {
        }
        showPill()
    }

    /** 0.75x → 1x → 1.25x → 1.5x → 2x → 0.75x (v2.1.3). */
    private fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.size
        speed = SPEEDS[speedIndex]
        speedBtn?.text = if (speed == 1f) "1x" else String.format(Locale.KOREA, "%sx", trim(speed))
        applySpeed()
        showHud("⏩ 배속 " + trim(speed) + "배")
    }

    private fun trim(value: Float): String {
        return if (value == Math.round(value).toFloat()) {
            Math.round(value).toString()
        } else {
            String.format(Locale.KOREA, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    }

    /** 배속을 MediaPlayer 에 적용합니다. 멈춰 있던 영상이 저절로 재생되지 않게 되돌립니다. */
    private fun applySpeed() {
        val v = player ?: return
        if (!prepared) return
        val wasPlaying = isPlaying()
        try {
            val params = PlaybackParams()
            params.speed = speed
            params.pitch = 1f
            v.playbackParams = params
        } catch (t: Throwable) {
        }
        if (!wasPlaying) {
            try {
                v.pause()
            } catch (t: Throwable) {
            }
        }
        updatePlayButton()
    }

    // ---------------------------------------------------------------- 오프닝 건너뛰기

    /**
     * 재생 초반(0~3분)에 `오프닝 건너뛰기` 단추를 띄웁니다 (v2.1.3 → v2.1.5).
     *
     * v2.1.5 (추가 피드백): 한 영상 세션에 **최초 1회만**. 띄우는 순간 skipUsed 를 세워 두므로
     * 15초가 지나 사라지거나 눌러서 사라진 뒤에는 일시정지·재개해도 다시 뜨지 않고,
     * 3분을 넘긴 위치에서 시작한 이어보기에서도 뜨지 않습니다.
     */
    private fun updateSkipHint(position: Int) {
        val button = skipBtn ?: return
        if (inPip) {
            if (button.visibility == View.VISIBLE) hideSkip()
            return
        }
        // 이미 눌렀거나(썼거나) 한 번 보여 주고 사라진 뒤에는 다시 띄우지 않습니다.
        if (skipUsed || (skipSeen && button.visibility != View.VISIBLE)) {
            if (button.visibility == View.VISIBLE) hideSkip(true)
            return
        }
        if (position > SKIP_WINDOW_MS || position < 0) {
            if (button.visibility == View.VISIBLE) hideSkip(true)
            return
        }
        if (!isPlaying()) {
            if (button.visibility == View.VISIBLE) hideSkip()
            return
        }
        if (button.visibility == View.VISIBLE) {
            // 이미 떠 있으면 자동으로 사라지는 시각만 지킵니다.
            if (skipShownAt > 0 && System.currentTimeMillis() - skipShownAt > SKIP_VISIBLE_MS) {
                hideSkip(true)
            }
            return
        }
        // 세션당 한 번만 보여 줍니다.
        skipSeen = true
        skipShownAt = System.currentTimeMillis()
        button.animate().cancel()
        button.visibility = View.VISIBLE
        button.animate().alpha(1f).setDuration(180).start()
        handler.removeCallbacks(skipHide)
        handler.postDelayed(skipHide, SKIP_VISIBLE_MS)
    }

    private fun skipOpening() {
        val v = player ?: return
        skipUsed = true
        try {
            val total = if (prepared) v.duration else 0
            var target = v.currentPosition + SKIP_STEP_MS
            if (total > 0 && target > total - 500) target = maxOf(0, total - 500)
            v.seekTo(target)
            timeLabel?.text = clock(target.toLong())
            seek?.progress = target
        } catch (t: Throwable) {
        }
        hideSkip()
        showHud("⏩ 오프닝을 건너뛰었어요 (+40초)")
    }

    private fun hideSkip(remember: Boolean = false) {
        if (remember) skipUsed = true
        val button = skipBtn ?: return
        handler.removeCallbacks(skipHide)
        try {
            button.animate().cancel()
            button.animate().alpha(0f).setDuration(160).withEndAction(Runnable {
                try {
                    if (button.alpha < 0.05f) button.visibility = View.GONE
                } catch (t: Throwable) {
                }
            }).start()
        } catch (t: Throwable) {
            try {
                button.visibility = View.GONE
            } catch (t2: Throwable) {
            }
        }
    }

    private val skipHide = Runnable { hideSkip() }

    // ---------------------------------------------------------------- 작은 창(PiP)

    /** PiP 로 들어갈 때 쓸 화면 비율과 설정 (v2.1.3, 요청 5 / v2.1.4 자동 진입). */
    fun pipParams(autoEnter: Boolean = true): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        return try {
            val aspect = if (videoAspect > 0.01f) videoAspect else 16f / 9f
            // PiP 는 0.42 ~ 2.39 사이 비율만 받습니다.
            val width = 16
            var height = Math.round(width / aspect)
            if (height < 7) height = 7
            if (height > 38) height = 38
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(width, height))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(autoEnter)
            }
            builder.build()
        } catch (t: Throwable) {
            null
        }
    }

    /** PiP 로 들어가면 조작 단추를 모두 숨기고, 돌아오면 다시 보여 줍니다. */
    fun onPipMode(isInPip: Boolean) {
        inPip = isInPip
        val bar = if (isInPip) View.GONE else View.VISIBLE
        try {
            topBar?.visibility = bar
            controls?.visibility = bar
        } catch (t: Throwable) {
        }
        if (isInPip) {
            try {
                pill?.visibility = View.GONE
                skipBtn?.visibility = View.GONE
                hud?.visibility = View.GONE
            } catch (t: Throwable) {
            }
        } else {
            showPill()
        }
    }

    // ---------------------------------------------------------------- 화면 맞춤·확대

    /** 영상 비율을 지키며 화면 안에 맞춥니다(레터박스). 검은 배경은 뒤쪽 컨테이너가 칠합니다. */
    private fun applyFit() {
        val box = overlay ?: return
        val tv = texture ?: return
        val boxW = box.width.toFloat()
        val boxH = box.height.toFloat()
        if (boxW < dp(20).toFloat() || boxH < dp(20).toFloat()) return
        val aspect = if (videoAspect > 0.01f) videoAspect else 16f / 9f
        var width = boxW
        var height = boxW / aspect
        if (height > boxH) {
            height = boxH
            width = boxH * aspect
        }
        val w = Math.max(1, Math.round(width))
        val h = Math.max(1, Math.round(height))
        val lp = tv.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            lp.gravity = Gravity.CENTER
            tv.layoutParams = lp
        }
        applyZoom()
        // 화면을 꽉 채우는 배율을 영상 비율로 다시 계산해 둡니다.
        val fill = maxOf(boxW / w.toFloat(), boxH / h.toFloat())
        fillScale = if (fill.isFinite() && fill > 1f) fill.coerceIn(1f, 8f) else 1.3f
    }

    private fun hideControlsBriefly() {
        controls?.animate()?.alpha(1f)?.setDuration(120)?.start()
    }

    /**
     * 배율을 바꾸고 영상을 다시 그립니다 (v2.1.2).
     * 1배로 돌아가면 끌어 둔 위치도 처음으로 돌립니다. 최대 8배.
     */
    private fun setZoom(value: Float) {
        zoom = value.coerceIn(1f, 8f)
        if (zoom <= 1.02f) {
            zoom = 1f
            transX = 0f
            transY = 0f
            step = 0
        }
        applyZoom()
        showPill()
    }

    /** 확대한 영상을 한 손가락으로 끌어 옮깁니다. 영상 밖으로 나가지 않게 막습니다. */
    private fun panBy(dx: Float, dy: Float) {
        if (zoom <= 1.02f) return
        transX += dx
        transY += dy
        applyZoom()
    }

    private fun applyZoom() {
        val target = texture ?: return
        val boxW = (overlay?.width ?: target.width).toFloat()
        val boxH = (overlay?.height ?: target.height).toFloat()
        target.pivotX = target.width / 2f
        target.pivotY = target.height / 2f
        target.scaleX = zoom
        target.scaleY = zoom
        val maxX = ((zoom - 1f) * boxW.coerceAtLeast(1f)) / 2f
        val maxY = ((zoom - 1f) * boxH.coerceAtLeast(1f)) / 2f
        transX = transX.coerceIn(-maxX, maxX)
        transY = transY.coerceIn(-maxY, maxY)
        target.translationX = transX
        target.translationY = transY
        updatePillLabel()
    }

    private fun updatePillLabel() {
        val label = pill ?: return
        label.text = when {
            zoom <= 1.02f -> "⛶ 꽉찬화면"
            zoom >= 7.9f -> "1x 되돌리기"
            else -> "×" + String.format(Locale.KOREA, "%.1f", zoom)
        }
    }

    /**
     * 배율 단추: 1배 → 꽉찬화면 → 8배 → 1배 (v2.1.2).
     * 손가락으로 확대해 둔 상태에서 누르면 곧바로 1배로 돌아갑니다.
     */
    private fun cycleZoom() {
        when (step) {
            0 -> {
                step = 1
                applyFillZoom()
            }
            1 -> {
                step = 2
                setZoom(8f)
            }
            else -> {
                step = 0
                setZoom(1f)
            }
        }
        showPill()
    }

    /** 화면을 꽉 채우는 배율을 영상 비율과 화면 비율로 계산해 적용합니다. */
    private fun applyFillZoom() {
        val boxW = (overlay?.width ?: 0).toFloat()
        val boxH = (overlay?.height ?: 0).toFloat()
        if (boxW < dp(20).toFloat() || boxH < dp(20).toFloat()) {
            // 아직 크기를 재기 전이면 익숙한 정도로만 늘려 둡니다.
            setZoom(1.3f)
            step = if (zoom > 1.02f) 1 else 0
            return
        }
        val aspect = if (videoAspect > 0.01f) videoAspect else 16f / 9f
        val holderRatio = boxW / boxH
        val fittedW: Float
        val fittedH: Float
        if (aspect >= holderRatio) {
            fittedW = boxW
            fittedH = boxW / aspect
        } else {
            fittedH = boxH
            fittedW = boxH * aspect
        }
        var fill = maxOf(boxW / fittedW.coerceAtLeast(1f), boxH / fittedH.coerceAtLeast(1f))
        // 16:9 영상이 20:9 이상 긴 화면에 들어오면 1.25배보다 작게 잡히지 않게 합니다.
        if (aspect in 1.5f..2.0f && holderRatio > 1.9f && fill < 1.25f) fill = 1.25f
        fillScale = fill.coerceIn(1f, 8f)
        setZoom(fillScale)
        step = if (zoom > 1.02f) 1 else 0
    }

    /** 이 자리가 ✕·재생 막대·배율·건너뛰기 단추처럼 화면 위 부품 위인지 (v2.1.2). */
    private fun onOverlay(x: Float, y: Float): Boolean {
        return insideView(pill, x, y) || insideView(topBar, x, y) ||
            insideView(controls, x, y) || insideView(skipBtn, x, y)
    }

    private fun insideView(view: View?, x: Float, y: Float): Boolean {
        if (view == null || view.visibility != View.VISIBLE) return false
        return x >= view.left && x <= view.right && y >= view.top && y <= view.bottom
    }

    /** 배율 단추를 잠깐 보여 주고 2초 뒤에 스르르 숨깁니다. */
    private fun showPill() {
        val label = pill ?: return
        if (inPip) return
        try {
            label.animate().cancel()
            label.alpha = 0.9f
            label.visibility = View.VISIBLE
        } catch (t: Throwable) {
        }
        handler.removeCallbacks(pillHide)
        handler.postDelayed(pillHide, 2000)
    }

    private val pillHide = Runnable {
        val label = pill ?: return@Runnable
        if (inPip) return@Runnable
        try {
            label.animate().cancel()
            label.animate().alpha(0f).setDuration(180).withEndAction(Runnable {
                try {
                    if (label.alpha < 0.05f) label.visibility = View.GONE
                } catch (t: Throwable) {
                }
            }).start()
        } catch (t: Throwable) {
            try {
                label.visibility = View.GONE
            } catch (t2: Throwable) {
            }
        }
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

    // ---------------------------------------------------------------- 밝기·소리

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

    // ---------------------------------------------------------------- 창·정리

    private fun enterFullscreenWindow() {
        try {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } catch (t: Throwable) {
        }
        try {
            val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } catch (t: Throwable) {
        }
    }

    private fun exitFullscreenWindow() {
        try {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } catch (t: Throwable) {
        }
        try {
            val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            controller.show(WindowInsetsCompat.Type.systemBars())
        } catch (t: Throwable) {
        }
    }

    /** MainActivity 가 화면을 닫을 때(앱 종료 등) 재생을 멈추고 뷰를 걷어 냅니다. */
    fun close() {
        dismiss()
    }

    fun dismiss() {
        val root = overlay
        overlay = null
        if (active === this) active = null
        prepared = false
        releasePlayer()
        // v2.1.5: 폰 영상을 임시로 복사해 둔 파일은 닫을 때 지웁니다.
        try {
            cachedCopy?.delete()
        } catch (t: Throwable) {
        }
        cachedCopy = null
        // v2.1.4: 창을 닫으면 자동 PiP 도 끕니다.
        setPipAutoEnter(false)
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(pillHide)
        handler.removeCallbacks(hideHud)
        handler.removeCallbacks(skipHide)
        if (root != null) {
            try {
                (root.parent as? ViewGroup)?.removeView(root)
            } catch (t: Throwable) {
            }
        }
        restoreBrightness()
        exitFullscreenWindow()
        // v2.1.5: 📱 로 연 폰 영상이 끝나면 다운로드 탐색기로 돌아오게 합니다.
        if (root != null && !closedNotified) {
            closedNotified = true
            try {
                onClosed?.invoke()
            } catch (t: Throwable) {
            }
        }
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

    private fun barButton(label: String, action: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(7), dp(6), dp(7))
            isClickable = true
            setOnClickListener { action() }
        }
    }

    /**
     * 영상 화면 자체. 한 손가락 위아래(왼쪽=밝기, 오른쪽=소리), 두 손가락 확대,
     * 꽉찬화면보다 더 확대했을 때 한 손가락 이동(팬), 그리고 짧게 누르면 재생/멈춤입니다.
     */
    private inner class PlayerBox(context: Context) : FrameLayout(context) {

        var onTap: (() -> Unit)? = null
        var onZoom: ((Float) -> Unit)? = null
        var onPan: ((Float, Float) -> Unit)? = null

        /** 지금 꽉찬화면보다 더 확대해서 한 손가락 이동(팬)이 되는 상태인지. */
        var panAllowed: (() -> Boolean)? = null

        /** 지금 한 손가락 위아래로 밝기·소리를 바꿀 수 있는 상태인지. */
        var adjustAllowed: (() -> Boolean)? = null

        /** 이 자리가 ✕·재생 막대·배율 단추 같은 화면 위 부품인지. */
        var onOverlay: ((Float, Float) -> Boolean)? = null

        var onAdjust: ((Int, Float) -> Unit)? = null
        var onAdjustStart: ((Int) -> Unit)? = null

        private var side = 0
        private var startX = 0f
        private var startY = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var downX = 0f
        private var downY = 0f
        private var downOnOverlay = false
        private var dragging = false
        private var downAt = 0L
        private var maxMove = 0f
        private var pinchX = 0f
        private var pinchY = 0f

        /** 이번 손짓에서 두 손가락 확대를 했는지 (마지막 손가락을 뗄 때 짧은 누르기로 오해하지 않게). */
        private var pinched = false

        private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinchX = detector.focusX
                pinchY = detector.focusY
                pinched = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                onZoom?.invoke(detector.scaleFactor)
                // v2.1.2: 두 손가락 중심을 함께 옮기면 그만큼 영상을 끌어 옮깁니다.
                if (panAllowed?.invoke() == true) {
                    val dx = detector.focusX - pinchX
                    val dy = detector.focusY - pinchY
                    if (dx != 0f || dy != 0f) onPan?.invoke(dx, dy)
                }
                pinchX = detector.focusX
                pinchY = detector.focusY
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
                        downAt = ev.eventTime
                        startX = ev.x
                        startY = ev.y
                        downX = ev.x
                        downY = ev.y
                        lastX = ev.x
                        lastY = ev.y
                        maxMove = 0f
                        pinched = false
                        downOnOverlay = onOverlay?.invoke(ev.x, ev.y) == true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val moved = Math.hypot((ev.x - downX).toDouble(), (ev.y - downY).toDouble()).toFloat()
                        if (moved > maxMove) maxMove = moved
                        if (scaleDetector.isInProgress || ev.pointerCount > 1) return true
                        // 단추·막대 위에서 시작한 손짓은 그 부품에 맡깁니다.
                        if (downOnOverlay) {
                            return super.dispatchTouchEvent(ev)
                        }
                        if (adjustAllowed?.invoke() != false) {
                            val dx = ev.x - startX
                            val dy = ev.y - startY
                            if (side == 0 && Math.abs(dy) > dp(14) && Math.abs(dy) > Math.abs(dx)) {
                                side = if (startX < width / 2f) 1 else 2
                                onAdjustStart?.invoke(side)
                            }
                        }
                        if (side != 0) {
                            dragging = true
                            val ratio = -(ev.y - startY) / (height.coerceAtLeast(1) * 0.75f)
                            onAdjust?.invoke(side, ratio)
                            return true
                        }
                        // v2.1.2: 꽉찬화면보다 더 확대했을 때만, 그리고 10dp 넘게 움직인 뒤에만
                        // 한 손가락 이동(팬)을 합니다(살짝 흔들린 짧은 누르기는 그대로 살립니다).
                        if (panAllowed?.invoke() == true && maxMove > dp(10).toFloat()) {
                            val dx = ev.x - lastX
                            val dy = ev.y - lastY
                            dragging = true
                            lastX = ev.x
                            lastY = ev.y
                            onPan?.invoke(dx, dy)
                            return true
                        }
                        lastX = ev.x
                        lastY = ev.y
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (side != 0) {
                            side = 0
                            dragging = false
                            return true
                        }
                        if (dragging || maxMove >= dp(10).toFloat()) {
                            dragging = false
                            return true
                        }
                        // v2.1.2: 250ms 안에 10dp 도 움직이지 않은 짧은 누르기는
                        // 반드시 재생/멈춤으로 이어집니다.
                        val elapsed = ev.eventTime - downAt
                        if (ev.actionMasked == MotionEvent.ACTION_UP && ev.pointerCount == 1 &&
                            !downOnOverlay && !pinched && !scaleDetector.isInProgress &&
                            elapsed in 0L..249L
                        ) {
                            dragging = false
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
}
