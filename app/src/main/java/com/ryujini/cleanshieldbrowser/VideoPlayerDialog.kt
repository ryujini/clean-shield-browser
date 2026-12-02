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
 * - 두 손가락만으로 `원본 → 꽉찬화면 → 최대 5배` (v2.1.7, 요구사항 5) — 별도 배율 단추 없음
 *   · 조금 벌리면 꽉찬화면 배율에 맞춰지고, 더 벌리면 최대 5배, 오므리면 원본으로 돌아옵니다
 *   · 꽉찬화면보다 더 확대하면 한 손가락으로 끌어 이동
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
     * v2.1.6: 🕒 최근 본 영상 목록에 이 영상을 남길지.
     * 잠금 보관함에서 연 비밀 영상은 일반 최근 기록에 남기지 않으려고 false 로 엽니다.
     */
    private val recordRecent: Boolean = true,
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
    private var skipBtn: TextView? = null
    private var speedBtn: TextView? = null
    private var playerBox: PlayerBox? = null

    /** v2.3.0 (요구사항 13): 배율이 한 단계 바뀔 때 테두리를 따라 도는 흰 빛. */
    private var lightning: LightningBorder? = null

    /** v2.3.0 (요구사항 14): 왼쪽 밝기·오른쪽 볼륨 세로 막대. */
    private var gaugeLeft: EdgeGauge? = null
    private var gaugeRight: EdgeGauge? = null

    /** v2.3.0 (요구사항 10): 처음 열 때 화면 크기에 맞춰(꽉찬화면) 크게 보여 주었는지. */
    private var autoFillDone = false

    /** v2.2.2 (요구사항 3): 벌리기 시작한 배율과 그 뒤의 누적 배율(작은 떨림을 무시). */
    private var pinchStartZoom = 1f
    private var pinchProduct = 1f

    /**
     * v2.1.8 (요구사항 5): 상단의 🔴 포커스 녹화 단추를 눌렀을 때.
     * 잘라 낼 영상 네모(화면 좌표)를 넘겨 줍니다. null 이면 화면 전체를 담습니다.
     */
    var onRecord: ((android.graphics.Rect?) -> Unit)? = null

    /** 포커스 녹화 중인지(단추·손짓을 잠근 상태). */
    private var focusRecording = false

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

    // v2.1.2: 확대한 영상을 끌어 옮길 때의 위치와, 꽉찬화면 배율.
    private var transX = 0f
    private var transY = 0f
    private var fillScale = 1.3f

    /** v2.1.7: 손을 뗀 뒤 배율을 부드럽게 옮기는 애니메이션. */
    private var zoomAnim: android.animation.ValueAnimator? = null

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

        // v2.3.0 (요구사항 13): 영상 테두리를 따라 흰 빛이 도는 장식. 터치는 잡지 않습니다.
        lightning = LightningBorder(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            isClickable = false
            isFocusable = false
        }
        root.addView(lightning)

        // v2.3.0 (요구사항 14): 왼쪽 끝 = 밝기, 오른쪽 끝 = 볼륨 세로 막대.
        gaugeLeft = EdgeGauge(activity).apply {
            place(Gravity.START or Gravity.CENTER_VERTICAL)
            layoutParams = FrameLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                leftMargin = dp(2)
                topMargin = dp(96)
                bottomMargin = dp(96)
            }
        }
        gaugeRight = EdgeGauge(activity).apply {
            place(Gravity.END or Gravity.CENTER_VERTICAL)
            layoutParams = FrameLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                rightMargin = dp(2)
                topMargin = dp(96)
                bottomMargin = dp(96)
            }
        }
        root.addView(gaugeLeft)
        root.addView(gaugeRight)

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
            text = "🔴"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(2), dp(9), dp(2))
            isClickable = true
            setOnClickListener { onRecord?.invoke(recordCrop()) }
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
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(9), dp(6), dp(9), dp(6))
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

        // v2.1.7 (요구사항 5): `⛶ 꽉찬화면` 단추를 없앴습니다. 두 손가락만으로
        // 원본 → 꽉찬화면 → 최대 5배를 오갑니다.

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

        // v2.1.6: 한 번 톡 = 재생/멈춤 + HUD, 두 번 톡 = 왼쪽 -10초 / 오른쪽 +10초.
        root.onSingleTap = {
            // v2.3.0 (요구사항 20): 화면을 톡 누르면 컨트롤 바가 다시 나옵니다.
            showControls()
            togglePlay()
            showHud(if (isPlaying()) "▶ 재생" else "⏸ 멈춤")
        }
        root.onDoubleTap = { left ->
            seekBy(if (left) -10_000 else 10_000)
            showHud(if (left) "⏪ -10초" else "+10초 ⏩")
        }
        root.onZoom = { factor ->
            // v2.2.2 (요구사항 3): 시작 배율 × 누적 배율 — 웹 전체화면과 같은 셈법입니다.
            // 손가락이 거의 안 움직였을 때 생기는 오차가 쌓여 배율이 튀지 않게 합니다.
            if (pinchProduct == 1f) pinchStartZoom = zoom
            if (factor.isFinite() && factor > 0f) pinchProduct *= factor
            setZoom(PinchZoom.duringPinchFrom(pinchStartZoom, pinchProduct))
        }
        root.onPinchEnd = {
            val before = zoom
            val target = PinchZoom.snapTarget(zoom, fillScale)
            animateZoomTo(target)
            // v2.3.0 (요구사항 13): 원본 ↔ 꽉찬화면처럼 한 단계 바뀔 때 문구를 조금 더 오래
            // 남기고, 테두리에 흰 빛을 한 바퀴 돌립니다.
            val jumped = Math.abs(target - before) > 0.35f
            showHud(zoomLabel(target), if (jumped) 1600L else 900L)
            if (jumped) lightning?.flash()
            pinchProduct = 1f
            showControls()
        }
        root.onPan = { dx, dy -> panBy(dx, dy) }
        root.panAllowed = { zoom > fillScale + 0.05f }
        root.adjustAllowed = { zoom <= fillScale + 0.05f }
        root.onOverlay = { x, y -> onOverlay(x, y) }
        // v2.2.3 (요구사항 1): 밝기·볼륨은 양쪽 30% 가장자리에서만 바뀝니다. 어느 쪽인지는
        // [PlayerBox] 가 [GestureZones] 로 정해 side(1=밝기, 2=볼륨)로 넘겨 줍니다. 가운데 40%
        // 에서는 side 가 오지 않아 값이 바뀌지 않습니다.
        root.onAdjust = { side, ratioFromStart ->
            val value = (if (side == GestureZones.BRIGHTNESS) startBrightness else startVolume) + ratioFromStart
            if (side == GestureZones.BRIGHTNESS) {
                setBrightness(value)
                // v2.3.0 (요구사항 14): 글자 대신 화면 왼쪽 끝의 세로 막대로 보여 줍니다.
                gaugeLeft?.show(GestureZones.BRIGHTNESS, value)
            } else {
                setVolume(value)
                gaugeRight?.show(GestureZones.VOLUME, value)
            }
            (if (side == GestureZones.BRIGHTNESS) gaugeLeft else gaugeRight)?.alpha = 1f
        }
        root.onAdjustStart = { side ->
            startBrightness = currentBrightness()
            startVolume = currentVolume()
            showControls()
            if (side == GestureZones.BRIGHTNESS) {
                gaugeLeft?.show(GestureZones.BRIGHTNESS, startBrightness)
            } else {
                gaugeRight?.show(GestureZones.VOLUME, startVolume)
            }
        }
        root.onAdjustEnd = {
            // 손을 뗀 뒤 잠깐 뒤에 막대를 사라지게 합니다(멈춰 있을 때만).
            gaugeLeft?.let { if (it.visibility == View.VISIBLE) it.hideSoon() else Unit }
            gaugeRight?.let { if (it.visibility == View.VISIBLE) it.hideSoon() else Unit }
            scheduleHideControls()
        }

        Skin.skin(root)
        host.addView(root)
        overlay = root
        active = this
        // v2.1.8 (요구사항 4): 재생 창도 툭 나타나지 않고 부드럽게 커지며 떠오릅니다.
        Pop.appear(root, 0.96f, 240L)

        // v2.1.6: 🕒 최근 본 영상 기록 (잠금 보관함의 비밀 영상은 남기지 않습니다).
        if (recordRecent) {
            try {
                RecentVideos.addFile(activity, title, uri.toString())
            } catch (t: Throwable) {
            }
        }

        try {
            savedBrightness = activity.window.attributes.screenBrightness
        } catch (t: Throwable) {
        }
        enterFullscreenWindow()

        startBrightness = currentBrightness()
        startVolume = currentVolume()
        hideControlsBriefly()

        // 창이 화면에 붙은 뒤에 SurfaceTexture 가 준비되므로, 여기서도 한 번 시도합니다.
        handler.post { prepareIfPossible() }
        try {
            handler.postDelayed({ prepareIfPossible() }, 300)
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- 포커스 녹화 (v2.1.8)

    /** 지금 영상이 그려지는 네모(화면 좌표). 검은 띠·단추는 잘려 나갑니다. */
    fun recordCrop(): android.graphics.Rect? = VideoRect.onScreen(texture, videoAspect)

    /** 영상을 그리는 뷰 (테스트·디버그용). */
    fun videoViewForRecord(): View? = texture

    /**
     * 포커스 녹화 모드로 들어가고 나올 때 (v2.1.8, 요구사항 5).
     * 녹화 중에는 위쪽 제목·✕·아래 막대·오프닝 건너뛰기·안내를 모두 숨겨, 영상만 남깁니다.
     * (그 위의 ⏹ 판이 따로 떠 있어 손짓은 어차피 잠깁니다.)
     */
    fun setFocusRecording(on: Boolean) {
        focusRecording = on
        if (on) {
            try {
                topBar?.visibility = View.GONE
                controls?.visibility = View.GONE
                skipBtn?.visibility = View.GONE
                hud?.visibility = View.GONE
            } catch (t: Throwable) {
            }
            return
        }
        try {
            topBar?.visibility = View.VISIBLE
            controls?.visibility = View.VISIBLE
        } catch (t: Throwable) {
        }
        hideControlsBriefly()
    }

    val isFocusRecording: Boolean
        get() = focusRecording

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
                // v2.3.0 (요구사항 10): 처음 열 때 "작게" 보이지 않게, 화면 크기에 맞춘
                // 꽉찬화면 배율로 시작합니다. (두 손가락으로 원본까지 줄일 수 있습니다.)
                if (!autoFillDone) {
                    autoFillDone = true
                    if (fillScale > 1.02f) {
                        zoom = fillScale
                        applyZoom()
                    }
                }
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
            gaugeLeft?.visibility = View.GONE
            gaugeRight?.visibility = View.GONE
            lightning?.visibility = if (isInPip) View.GONE else View.VISIBLE
        } catch (t: Throwable) {
        }
        if (isInPip) {
            handler.removeCallbacks(hideControls)
            try {
                skipBtn?.visibility = View.GONE
                hud?.visibility = View.GONE
            } catch (t: Throwable) {
            }
            // v2.3.0 (요구사항 18): 작은 창에서는 검은 띠 없이 영상이 창을 꽉 채웁니다.
            // (창 비율을 영상 비율로 맞춰 두었으므로, 늘리면 여백이 남지 않습니다.)
            try {
                val lp = texture?.layoutParams as? FrameLayout.LayoutParams
                if (lp != null) {
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                    texture?.layoutParams = lp
                }
            } catch (t: Throwable) {
            }
        } else {
            // 돌아오면 원래의 "비율 지켜 맞춤"으로 되돌립니다.
            handler.post { applyFit() }
            showControls()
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
        // 화면을 꽉 채우는 배율을 영상 비율로 다시 계산해 둡니다 (핀치로 맞출 기준).
        fillScale = PinchZoom.fillScaleFor(boxW, boxH, aspect)
    }

    /**
     * v2.3.0 (요구사항 20): 재생 중에 아무것도 만지지 않으면 컨트롤 바(위 제목·✕, 아래 막대)를
     * 스르르 감춥니다. 손이 닿으면 다시 나오고, 그때부터 3.5초를 다시 셉니다.
     * 일시정지·PiP·포커스 녹화 중에는 감추지 않습니다.
     */
    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControls)
        if (inPip || focusRecording) return
        handler.postDelayed(hideControls, 3500L)
    }

    private val hideControls = Runnable {
        if (inPip || focusRecording) return@Runnable
        if (!isPlaying()) return@Runnable
        try {
            topBar?.let { bar ->
                bar.animate().cancel()
                bar.animate().alpha(0f).setDuration(220).withEndAction(Runnable {
                    if (bar.alpha < 0.05f) bar.visibility = View.GONE
                }).start()
            }
            controls?.let { bar ->
                bar.animate().cancel()
                bar.animate().alpha(0f).setDuration(220).withEndAction(Runnable {
                    if (bar.alpha < 0.05f) bar.visibility = View.GONE
                }).start()
            }
        } catch (t: Throwable) {
        }
    }

    /** 위·아래 컨트롤을 다시 보여 주고, 3.5초 뒤 감출 시계를 새로 셉니다. */
    private fun showControls() {
        try {
            topBar?.let { bar ->
                bar.animate().cancel()
                bar.visibility = View.VISIBLE
                bar.alpha = 1f
            }
            controls?.let { bar ->
                bar.animate().cancel()
                bar.visibility = View.VISIBLE
                bar.alpha = 1f
            }
        } catch (t: Throwable) {
        }
        scheduleHideControls()
    }

    private fun hideControlsBriefly() {
        showControls()
    }

    /**
     * 배율을 바꾸고 영상을 다시 그립니다 (v2.1.2).
     * 1배로 돌아가면 끌어 둔 위치도 처음으로 돌립니다. 최대 5배.
     */
    private fun setZoom(value: Float) {
        zoom = PinchZoom.clamp(value)
        // v2.3.0 (요구사항 12): 꽉찬화면 이하에서는 끌어 옮기지 않습니다(그 배율에서는 한 손가락
        // 이동이 막혀 있음). 핀치 도중 손가락 중심이 아래로 움직여 영상이 밀려 내려가던 값도
        // 여기서 0으로 돌려, 손을 떼면 영상이 제자리(가운데)에 오게 합니다.
        val movable = fillScale + 0.05f
        if (zoom <= 1.02f) {
            zoom = 1f
            transX = 0f
            transY = 0f
        } else if (zoom <= movable) {
            transX = 0f
            transY = 0f
        }
        applyZoom()
    }

    /**
     * 손을 뗀 뒤 배율을 [target] 으로 부드럽게 옮깁니다 (v2.1.7, 요구사항 5).
     * 원본 → 꽉찬화면 → 확대가 순간이동하지 않고 스르르 이어지게 합니다.
     */
    private fun animateZoomTo(target: Float) {
        val to = PinchZoom.clamp(target)
        val from = zoom
        try {
            zoomAnim?.cancel()
        } catch (t: Throwable) {
        }
        if (Math.abs(to - from) < 0.01f) {
            setZoom(to)
            return
        }
        val anim = android.animation.ValueAnimator.ofFloat(from, to)
        anim.duration = 200L
        anim.interpolator = android.view.animation.DecelerateInterpolator()
        anim.addUpdateListener { value ->
            zoom = (value.animatedValue as Float).coerceIn(1f, PinchZoom.MAX_SCALE)
            applyZoom()
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                setZoom(to)
            }
        })
        zoomAnim = anim
        try {
            anim.start()
        } catch (t: Throwable) {
            setZoom(to)
        }
    }

    /** HUD 에 쓰는 배율 글 ("원본" · "꽉찬화면" · "×2.4"). */
    private fun zoomLabel(value: Float): String = PinchZoom.zoomLabel(value, fillScale)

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
    }

    /** 이 자리가 ✕·재생 막대·배율·건너뛰기 단추처럼 화면 위 부품 위인지 (v2.1.2). */
    private fun onOverlay(x: Float, y: Float): Boolean {
        return insideView(topBar, x, y) || insideView(controls, x, y) ||
            insideView(skipBtn, x, y)
    }

    private fun insideView(view: View?, x: Float, y: Float): Boolean {
        if (view == null || view.visibility != View.VISIBLE) return false
        return x >= view.left && x <= view.right && y >= view.top && y <= view.bottom
    }

    private fun showHud(text: String, durationMs: Long = 900L) {
        val label = hud ?: return
        label.text = text
        label.visibility = View.VISIBLE
        handler.removeCallbacks(hideHud)
        handler.postDelayed(hideHud, durationMs)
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
            // v2.3.0 (요구사항 3): 밝은 테마에서 하단 단추 아이콘이 보이도록 색을 되돌립니다.
            val dark = Skin.dark(activity)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
            activity.window.statusBarColor = Skin.bar(activity)
            activity.window.navigationBarColor = Skin.barSoft(activity)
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
        try {
            zoomAnim?.cancel()
        } catch (t: Throwable) {
        }
        zoomAnim = null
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
        handler.removeCallbacks(hideHud)
        handler.removeCallbacks(skipHide)
        handler.removeCallbacks(hideControls)
        if (root != null) {
            // v2.1.8 (요구사항 4): 닫힐 때도 흐려지며 조금 작아진 뒤 사라집니다.
            val parent = root.parent as? ViewGroup
            Pop.disappear(root, 180L) {
                try {
                    parent?.removeView(root)
                } catch (t: Throwable) {
                }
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

    /** v2.3.0 (요구사항 17): 아래 막대의 단추는 모두 같은 글자 크기·같은 여백을 씁니다. */
    private fun barButton(label: String, action: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(7), dp(8), dp(7), dp(8))
            isClickable = true
            setOnClickListener { action() }
        }
    }
}
