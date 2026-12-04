package com.ryujini.cleanshieldbrowser

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.Parcelable
import android.os.SystemClock
import android.provider.MediaStore
import android.text.TextUtils
import android.text.InputType
import android.util.TypedValue
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.view.animation.LinearInterpolator
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {

    // ---------------------------------------------------------------- palette
    //
    // v1.6.0: 색은 Skin 이 정합니다. 다크모드를 켜면 이 값들이 어두운 색으로 바뀌고,
    // MainActivity 를 새로 만들면 화면 전체가 그 색으로 다시 그려집니다.

    private val accent get() = Skin.ACCENT
    private val barBg get() = Skin.bar(this)
    private val barBgSoft get() = Skin.barSoft(this)
    private val pillBg get() = Skin.pill(this)
    private val barText get() = Skin.text(this)
    private val muted get() = Skin.muted(this)
    private val ink get() = Skin.text(this)
    private val inkSoft get() = Skin.muted(this)

    // ---------------------------------------------------------------- views

    private lateinit var root: LinearLayout
    private lateinit var contentHolder: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var urlBar: EditText
    private lateinit var shieldBtn: TextView
    private lateinit var lockIcon: TextView
    private lateinit var adBadge: TextView
    /** v2.0.0: ⬇ 아이콘 + 작은 동그란 숫자 배지 (요청 13). */
    private lateinit var downloadBtn: FrameLayout
    private lateinit var downloadIcon: TextView
    private lateinit var downloadBadge: TextView
    /** v2.3.0: ☰ 유튜브 대기열 단추 + 대기 개수 배지. */
    private lateinit var ytQueueBtn: FrameLayout
    private lateinit var ytQueueIcon: TextView
    private lateinit var ytQueueBadge: TextView
    private lateinit var translateBtn: TextView
    private lateinit var enBtn: TextView
    private lateinit var ttsBtn: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var tabBtn: TextView

    // v1.8.0: 여러 탭. 화면에 보이는 탭이 activeIndex 이고, 코드의 `webView` 는 그 탭입니다.
    private val tabs = ArrayList<ShieldWebView>()
    private var activeIndex = 0
    private var webConfigured = false
    private val webView: ShieldWebView get() = tabs[activeIndex]
    private fun activeTabOrNull(): ShieldWebView? = tabs.getOrNull(activeIndex)

    /** 지금 보이는 탭에서 온 콜백인지. (배경 탭의 페이지 로드가 화면을 건드리지 않게) */
    private fun isActiveView(view: WebView?): Boolean = view == null || view === activeTabOrNull()

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    /** 전체 화면 영상용 껍데기(확대·이동·꽉 찬 화면 단추). */
    private var fullscreenHolder: FullscreenHolder? = null

    // v2.1.3 (요청 6): 전체 화면 영상의 오프닝 건너뛰기 단추.
    private var fullscreenSkip: TextView? = null
    /** v2.1.8 (요구사항 5): 전체화면 영상의 🔴 포커스 녹화 단추. */
    private var fullscreenRecord: TextView? = null
    private var fullscreenSkipUsed = false
    private var fullscreenSkipShownAt = 0L

    /** v2.1.5: 이 영상에서 `오프닝 건너뛰기` 를 한 번이라도 보여 줬는지(세션당 1회). */
    private var fullscreenSkipSeen = false

    /** 전체 화면 영상이 지금 재생 중인지·화면 비율(1초마다 페이지에 물어 갱신). */
    @Volatile
    private var fullscreenVideoPlaying = false
    @Volatile
    private var fullscreenVideoAspect = 16f / 9f

    /** 설치 허용을 켜고 돌아왔을 때 이어서 물어볼 버전 (v2.2.4). */
    private var pendingUpdateVersion: String? = null

    // ---------------------------------------------------------------- state

    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("clean_shield", Context.MODE_PRIVATE) }
    private val blockedTotal = AtomicInteger(0)
    private val allowedOnce = HashSet<String>()
    private val allowedHosts = HashSet<String>()

    private var adBlockOn = true

    /**
     * v2.3.0 (공통 요구사항 1): 외부 인터넷 연결 허용 (기본 켜짐).
     * 끄면 웹·AI·번역·업데이트·내려받기·VPN 이 모두 멈춥니다([NetGate]).
     */
    private var internetOn = true

    private var redirectGuardOn = true
    private var ytAdBlockOn = true
    private var backgroundPlayOn = true
    private var httpsFirstOn = true

    /** 통신사 SNI 차단을 피해 로컬 프록시로 연결할지 (기본 켜짐). */
    private var sniBypassOn = true

    /** 화면 양 끝에서 옆으로 밀어 뒤로·앞으로 가기 (v1.7.0, 기본 켜짐). */
    private var swipeBackOn = true

    /** 지금 진행 중인 에지 스와이프: 1 = 뒤로, 2 = 앞으로, 0 = 없음. */
    private var swipeDir = 0
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeActive = false
    private var swipePill: TextView? = null

    /** 주소창을 누를 때 바로 아래에 뜨는 플로팅 즐겨찾기·TOP 5 카드 (v1.8.0). */
    private var quickPanel: View? = null

    /** 127.0.0.1 에서 도는 SNI 우회 프록시. 꺼져 있으면 null. */
    private var sniProxy: SniBypassProxy? = null
    private var proxyActive = false

    /** v2.0.0 → v2.1.0: 링크를 꾹 눌렀을 때 뜨는 플로팅 미리보기(Peek). */
    private var peekPanel: View? = null
    private var peekWeb: WebView? = null
    private var peekTimer: ValueAnimator? = null
    private var peekBlurView: WebView? = null

    /** 페이지가 "지금 링크를 누르고 있다"고 알려 온 상태 (그동안 WebView 기본 길게 누르기를 막습니다). */
    @Volatile
    private var peekHoldActive = false
    @Volatile
    private var peekHoldAt = 0L

    /** v2.0.0: 스크롤할 때 주소창·하단 바를 숨겼는지와, 그 판단에 쓰는 누적 거리(px). */
    private var barsHidden = false
    private var scrollAccum = 0

    /**
     * v2.3.1: 스크롤할 때 주소창·하단 툴바를 숨길지 (기본 꺼짐).
     *
     * 사용자 신고: 유튜브처럼 페이지 **안쪽 상자**가 스크롤되는 화면(쇼츠 등)에서는 위로 쓸어
     * 올려도 바가 돌아오지 않아 주소창·툴바가 영영 사라졌습니다. 그래서 기본값을 "숨기지 않음"으로
     * 두고, 숨기기를 원하는 사람만 설정에서 켜게 했습니다. 켠 경우에도 화면 맨 위·아래 가장자리를
     * 한 번 터치하면 [showBars] 로 바로 돌아옵니다.
     */
    private var barsAutoHideOn = false

    /** v2.3.1: 숨겨진 바를 가장자리 터치로 되살릴 때 쓰는 두께. */
    private val barsEdgeDp = 28

    /** v2.0.0: 읽어 주기가 본문을 요약해서 읽을지 (기본 켜짐). */
    private var ttsSummaryOn = true

    /** v2.1.7 (요구사항 1): ⚡ 멀티스레드 고속 다운로드 (기본 켜짐). */
    private var multiThreadDownloadOn = true

    /** v2.1.8 (요구사항 3 서비스): 화면 녹화에 앱 소리도 담을 수 있는지(마이크 권한 허용 여부). */
    private var recordAudioAllowed = true

    /** v2.0.0: 취침 타이머 콤보 박스가 처음 값을 고르는 중인지 (알림이 잘못 뜨지 않게). */
    private var sleepSpinnerReady = false
    private var sleepSpinnerIndex = 0

    /** Hosts lifted from http:// to https:// this session, so a failure can fall back once. */
    private val httpsUpgradedHosts = HashSet<String>()

    /** Hosts whose https:// attempt failed: opened as http:// from then on, without looping. */
    private val httpFallbackHosts = HashSet<String>()
    private var translated = false
    private var translating = false
    private var translatingSearch = false
    private var ttsBusy = false

    /** 읽어 주기 요청을 무효화하는 번호. 페이지를 옮기거나 멈출 때 증가합니다. */
    private var ttsToken = 0

    private val ttsReader by lazy { TtsReader(this) { handler.post { updateTtsButton() } } }

    /**
     * v2.3.4 (사용자 실기기 크래시 1): shouldInterceptRequest 는 Chromium 의 백그라운드 스레드
     * (ThreadPoolForeg)에서 불립니다. 그 안에서 `webView.url`(WebView.getUrl) 같은 WebView 메서드를
     * 부르면 Android 17 에서 RuntimeError 로 앱이 즉시 죽었습니다. 그래서 화면 쪽에서 주소가 바뀔
     * 때마다 이 사본에 적어 두고, 백그라운드에서는 이 값만 읽습니다.
     */
    @Volatile
    private var interceptorPageUrl: String = ""

    private var pageUrl: String = ""
        set(value) {
            field = value
            interceptorPageUrl = value
        }

    private var userAgentString: String = ""

    /** 주소창이 마지막으로 포커스를 잃은 시각. EN 버튼이 "방금 주소창에 입력했는지" 판단합니다. */
    private var urlBarFocusLostAt = 0L

    /** 주소창에 포커스한 뒤 사용자가 직접 고쳤는지 (v1.7.0: 안 고쳤으면 누를 때 전체 선택). */
    private var urlEditedSinceFocus = false

    /** 첫 화면 "자주 가는 사이트 TOP 5" 재료. */
    private val visitStats by lazy { VisitStats(this) }

    /** 실시간 인기 검색어 (v1.6.0). */
    private var trending: List<String> = emptyList()
    private var trendingSource: String = ""
    private var trendingLoading = false

    /** 열려 있는 다운로드 목록 창. 잠금 확인 뒤 새로 그릴 때 씁니다. */
    private var downloadsSheet: DownloadsSheet? = null

    /**
     * v2.1.8 (요구사항 1): 열려 있는 모달 창들(설정·영상 다운로드·목록·탭 격자).
     * 목록 열기·영상 열기에서 이 그릇을 통째로 비워, 뒤에 창이 남는 문제를 없앱니다.
     */
    private val modals = ModalStack()

    /** 🛡 설정 창 (v2.1.8: 📁 다운로드 목록 열기 때 함께 닫습니다). */
    private var settingsDialog: AlertDialog? = null

    /** v2.3.2: 설정 창이 닫힐 때 풀어야 하는 알림·리스너들(예: VPN 상태 줄 갱신). */
    private val settingsDismissHooks = ArrayList<() -> Unit>()

    /**
     * v2.3.0: 유튜브 로컬 대기열. 앱을 다시 열어도 남도록 SharedPreferences 에 적어 둡니다.
     * 지금 탭의 유튜브 영상이 끝나면 맨 앞 영상을 꺼내 이어서 재생합니다.
     */
    private val ytQueue = YouTubeQueue()

    /** 열려 있는 ☰ 유튜브 대기열 창. */
    private var ytQueueDialog: AlertDialog? = null

    /**
     * v2.3.0: 대기열이 넘긴 다음 영상의 ID. 그 페이지가 다 열리면 [Scripts.YT_AUTOPLAY] 로
     * 재생을 한 번 더 밀어 줍니다(유튜브가 스스로 재생을 시작하지 않을 때 대비).
     */
    private var pendingYtAutoplay: String? = null

    /** 같은 영상의 ended 알림이 연달아 와서 두 번 넘어가지 않게 하는 기록. */
    private var lastYtEndedId = ""
    private var lastYtEndedAt = 0L

    /**
     * v2.3.4: 유튜브가 실행되기 직전(0ms)에 걸어 둔 스크립트 핸들. 탭을 닫거나 스위치를
     * 끄면 [ScriptHandler.remove] 로 걷어 냅니다.
     */
    private val ytDocumentScripts = HashMap<ShieldWebView, ScriptHandler>()

    /**
     * v2.3.5 (사용자 지시 1-1): 유튜브의 `visibilityState` 방어를 **문서 시작(0ms)** 부터 걸어 둔
     * 스크립트 핸들. PiP 나 배경 재생이 켜져 있을 때만 걸고, 스위치를 끄면 걷어 냅니다.
     */
    private val visibilityScripts = HashMap<ShieldWebView, ScriptHandler>()

    // ---------------------------------------------------------------- 세로 영상 바 (v2.3.4)

    /** 세로 모드에서 영상이 재생 중일 때 화면 오른쪽 가운데에 뜨는 반투명 바. */
    private var portraitBar: LinearLayout? = null
    private var portraitPlayerButton: TextView? = null
    private var portraitDownloadButton: TextView? = null

    /** ✕ 나 다른 단추를 눌러 닫아 둔 영상·세션의 열쇠. */
    private var portraitBarDismissedKey: String? = null

    /** 2초마다 영상이 재생 중인지 살펴보는 시계. */
    private val portraitBarWatch = object : Runnable {
        override fun run() {
            try {
                checkPortraitVideoBar()
            } catch (t: Throwable) {
            }
            handler.postDelayed(this, PORTRAIT_BAR_POLL_MS)
        }
    }

    /** 앱이 화면에 떠 있는 동안에만 영상 바를 살핍니다 (배터리). */
    private var appResumed = false

    /** ⬇ 영상 다운로드 창 (v2.1.8: 📁 다운로드 목록 열기 때 함께 닫습니다). */
    private var videoSheetDialog: AlertDialog? = null

    /** v2.1.6: 탭마다 마지막으로 알려진 페이지 제목 (탭 복원과 최근 영상 기록에 씁니다). */
    private val tabTitles = HashMap<ShieldWebView, String>()

    /** v2.1.6: 탭마다 마지막으로 알려진 주소 (아직 불러오는 중이라 tab.url 이 빌 때 씁니다). */
    private val tabUrls = HashMap<ShieldWebView, String>()

    /** v2.0.0: 탭 바꾸기 카드 격자 창. 탭을 하나 닫은 뒤 격자를 다시 그릴 때 씁니다. */
    private var tabSwitcherDialog: AlertDialog? = null

    /** 잠근 파일의 원본을 지우려고 안드로이드 확인을 기다리는 주소들. */
    private var pendingLockUris: List<Uri> = emptyList()

    /** v1.8.0: AI 채팅의 🎤 로 열어 둔 음성 인식 결과를 받을 창. */
    private var voiceChat: AiChatDialog? = null


    /** 글꼴·크기 변경을 화면에 바로 반영하기 위한 WebView 자산 통로. */
    private val assetLoader: WebViewAssetLoader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v2.1.9: 예기치 않게 꺼졌을 때의 기록을 파일로 남기는 처리기를 가장 먼저 답니다.
        // 화면을 만들다가 죽는 경우까지 잡으려면 다른 무엇보다 앞서야 합니다.
        CrashLog.install(this)
        adBlockOn = prefs.getBoolean("adblock", true)
        // v2.3.0 (공통 요구사항 1): 외부 인터넷 연결 허용 — 기본 켜짐.
        internetOn = NetGate.allowed(this)
        redirectGuardOn = prefs.getBoolean("guard", true)
        ytAdBlockOn = prefs.getBoolean("ytadblock", true)
        // v2.3.3: 동영상 작은 창(PiP) 스위치. 기본은 켜짐입니다.
        pipOn = prefs.getBoolean("pip", true)
        backgroundPlayOn = prefs.getBoolean("bgplay", true)
        // v2.3.1: 기본은 "바를 숨기지 않음". (숨겼다가 안 돌아오던 문제를 기본값에서 없앱니다)
        barsAutoHideOn = prefs.getBoolean("hide_bars_on_scroll", false)
        httpsFirstOn = prefs.getBoolean("httpsfirst", true)
        sniBypassOn = prefs.getBoolean("snibypass", true)
        swipeBackOn = prefs.getBoolean("swipeback", true)
        ttsSummaryOn = prefs.getBoolean("tts_summary", true)
        multiThreadDownloadOn = prefs.getBoolean(DownloadService.PREF_MULTI_THREAD, true)
        prefs.getStringSet("allowed_hosts", null)?.let { allowedHosts.addAll(it) }
        // v2.3.0: 지난번에 담아 둔 유튜브 대기열을 되살립니다.
        loadYtQueue()

        window.statusBarColor = barBg
        window.navigationBarColor = barBgSoft

        buildUi()
        configureWebView()
        applyWebTheme()
        askNotificationPermission()
        ttsReader.init()
        if (sniBypassOn) applySniBypass(true, false)
        handler.post(sleepTicker)
        loadTrendingIfNeeded()
        // v2.3.4: 세로 영상 플로팅 바 감시를 켭니다(2초마다 영상이 재생 중인지 살펴봄).
        handler.postDelayed(portraitBarWatch, PORTRAIT_BAR_POLL_MS)

        if (savedInstanceState != null && !reloadHomeOnCreate) {
            // v1.8.0: 여러 탭이면 탭을 먼저 되살려 지금 탭을 정한 뒤, 그 탭에 WebView 상태를 복원합니다.
            // (그래야 화면을 다시 만들 때 지금 보던 탭이 제자리에 돌아옵니다.)
            // v2.3.4 (사용자 실기기 크래시 2): WebView 상태가 너무 커서(Binder 한도 초과)
            // 저장 단계에서 걷어 냈다면, 같은 상태를 복원하려 들지 않고 적어 둔 주소로 다시 엽니다.
            restoreTabs(savedInstanceState)
            val pruned = try {
                savedInstanceState.getBoolean(KEY_WEBVIEW_STATE_PRUNED, false)
            } catch (t: Throwable) {
                false
            }
            if (pruned) loadSavedActiveTab(savedInstanceState) else webView.restoreState(savedInstanceState)
        } else {
            // 테마·글꼴·글자 크기를 바꾸러 화면을 새로 만들었고 그때 첫 화면을 보고 있었다면,
            // 예전 HTML 이 되살아나지 않게 새 설정으로 첫 화면을 다시 그립니다 (v1.7.0).
            reloadHomeOnCreate = false
            // v2.1.6 (요청 1): 앱을 완전히 껐다 켰거나 새 버전을 덮어 설치한 뒤에는
            // 지난번에 열어 두었던 탭들을 그대로 되살립니다.
            if (savedInstanceState != null || !restoreTabSession()) {
                webView.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
            }
        }

        // 테마·글꼴·글자 크기를 바꿔 화면을 새로 만든 경우, 설정 창을 다시 열어 줍니다.
        if (reopenSettingsOnCreate) {
            reopenSettingsOnCreate = false
            handler.postDelayed({ showShieldSettings() }, 250)
        }

        // v2.1.9: 지난번 실행에서 앱이 예기치 않게 꺼졌다면 그 기록을 보여 줍니다.
        showLastCrashIfAny()

        // v2.2.1 (요구사항 3): 다운로드 완료 알림을 눌러 들어왔으면 앱 안 목록을 바로 엽니다.
        openDownloadsIfAsked(intent)

        // v2.2.4 (요구사항 1): 새 버전은 앱이 직접 받아 두고(cacheDir/updates), 다 받으면 앱 안
        // 알림창으로 [업데이트] 한 번에 설치 화면을 엽니다. 앱이 떠 있는 동안만 받는 완료를 알립니다.
        Updater.listener = { info ->
            handler.post { onUpdateReady(info) }
        }
        Updater.cleanStaleFiles(this, BuildConfig.VERSION_NAME)
        // 새 버전이 있으면 사용자가 누르지 않아도 조용히 미리 받아 둡니다(전경 서비스).
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) Updater.autoCheck(this)
        }, 1500L)
        // 알림바의 완료 알림로 들어온 경우(설치 허용이 꺼져 있을 때) 안내 창을 띄웁니다.
        openUpdateIfAsked(intent)
    }

    /**
     * v2.2.1 (요구사항 3): 이미 앱이 떠 있는 상태에서 완료 알림을 눌렀을 때.
     * (launchMode=singleTop 이라 onCreate 대신 여기가 불립니다.)
     */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        openDownloadsIfAsked(intent)
        openUpdateIfAsked(intent)
    }

    /** v2.2.4 (요구사항 1): 알림이 `update_ready` 를 들고 왔으면 그 버전 업데이트 창을 엽니다. */
    private fun openUpdateIfAsked(intent: Intent?) {
        if (intent == null) return
        val version = try {
            intent.getStringExtra(EXTRA_UPDATE_READY)
        } catch (t: Throwable) {
            null
        }
        if (version.isNullOrBlank()) return
        try {
            intent.removeExtra(EXTRA_UPDATE_READY)
        } catch (t: Throwable) {
        }
        handler.postDelayed({
            if (!isFinishing) showUpdateReadyDialog(version)
        }, 600L)
    }

    /** 알림이 `open_downloads` 를 들고 왔으면 잠깐 뒤에 앱 안 다운로드 목록을 엽니다. */
    private fun openDownloadsIfAsked(intent: Intent?) {
        if (intent == null) return
        val asked = try {
            intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)
        } catch (t: Throwable) {
            false
        }
        if (!asked) return
        // 같은 인텐트로 화면을 다시 만들 때 또 열리지 않도록 표시를 지웁니다.
        try {
            intent.removeExtra(EXTRA_OPEN_DOWNLOADS)
        } catch (t: Throwable) {
        }
        this@MainActivity.handler.postDelayed({
            try {
                showDownloadsList()
            } catch (t: Throwable) {
                CrashLog.record(this, t, "완료 알림에서 다운로드 목록 열기")
            }
        }, 350)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // v2.3.4 (사용자 실기기 크래시 2): WebView 의 내비게이션·SPA 상태(`WEBVIEW_CHROMIUM_STATE`)는
        // 유튜브·OTT 에서 700KB 를 넘습니다. 화면 상태(Bundle)는 Binder(1MB 남짓)로 시스템에
        // 넘어가는데, 이 상태가 그 한도를 넘기면 TransactionTooLargeException 으로 앱이 죽습니다.
        // 상태가 작을 때(보던 자리 그대로 복원)는 그대로 두고, 커지면 통째로 걷어 낸 뒤
        // 아래에 적어 둔 탭 주소로 다시 열게 합니다.
        try {
            webView.saveState(outState)
        } catch (t: Throwable) {
        }
        if (savedStateSizeBytes(outState) > MAX_SAVED_STATE_BYTES) {
            removeWebViewState(outState)
            outState.putBoolean(KEY_WEBVIEW_STATE_PRUNED, true)
        }
        // v1.8.0: 열려 있던 다른 탭의 주소도 적어 두었다가 화면을 다시 만들 때 되살립니다.
        try {
            val urls = JSONArray()
            for (tab in tabs) urls.put(tab.url ?: "")
            outState.putString("tab_urls", urls.toString())
            outState.putInt("tab_active", activeIndex)
        } catch (t: Throwable) {
        }
        // v2.1.6: 앱을 완전히 껐다 켜도 되살릴 수 있도록 지금 탭을 적어 둡니다.
        saveTabSession()
    }

    /**
     * 화면 상태(Bundle)의 크기를 메모리 안에서만 재어 봅니다.
     * Binder 로 넘기기 전에 미리 알아, 한도(1MB 남짓)를 넘길 상태를 걸러 내기 위한 것입니다.
     */
    private fun savedStateSizeBytes(state: Bundle): Int {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(state)
            parcel.dataSize()
        } catch (t: Throwable) {
            0
        } finally {
            try {
                parcel.recycle()
            } catch (t: Throwable) {
            }
        }
    }

    /**
     * v2.3.4: 화면 상태에서 WebView 의 거대한 상태(`WEBVIEW_CHROMIUM_STATE`)를 걷어 냅니다.
     * 걷어 낸 뒤에는 [loadSavedActiveTab] 이 적어 둔 주소로 지금 탭을 다시 엽니다.
     */
    private fun removeWebViewState(state: Bundle) {
        try {
            for (key in ArrayList(state.keySet())) {
                if (isWebViewStateKey(key)) state.remove(key)
            }
            @Suppress("UNCHECKED_CAST")
            val hierarchy = state.get("android:viewHierarchyState") as? android.util.SparseArray<Parcelable>
            if (hierarchy != null) {
                var i = hierarchy.size() - 1
                while (i >= 0) {
                    val value = hierarchy.valueAt(i)
                    val saved = value as? Bundle
                    if (saved != null && saved.keySet().any { isWebViewStateKey(it) }) {
                        hierarchy.removeAt(i)
                    }
                    i--
                }
            }
        } catch (t: Throwable) {
        }
    }

    private fun isWebViewStateKey(key: String): Boolean {
        return key.contains("WEBVIEW", ignoreCase = true) || key.contains("CHROMIUM", ignoreCase = true)
    }

    /** WebView 상태를 걷어 냈을 때, 적어 둔 주소로 지금 탭을 다시 엽니다 (v2.3.4). */
    private fun loadSavedActiveTab(state: Bundle) {
        val raw = try {
            state.getString("tab_urls") ?: ""
        } catch (t: Throwable) {
            ""
        }
        val urls = try {
            JSONArray(raw)
        } catch (t: Throwable) {
            null
        }
        val url = if (urls != null && activeIndex in 0 until urls.length()) urls.optString(activeIndex) else ""
        val tab = activeTabOrNull() ?: return
        if (url.isBlank() || url.startsWith("data:") || url.startsWith(START_ORIGIN)) {
            tab.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
        } else {
            tab.loadUrl(url)
        }
    }

    override fun onPause() {
        super.onPause()
        appResumed = false
        // v2.3.4: 화면이 내려가면 세로 영상 바는 감춥니다(올라오면 2초 안에 다시 살펴봅니다).
        hidePortraitVideoBar()
        // v2.2.2 (요구사항 5): 화면이 내려가면 방향 감지를 꺼 둡니다(배터리).
        handler.removeCallbacks(rotateEnterFullscreenCheck)
        try {
            orientationListener?.disable()
        } catch (t: Throwable) {
        }
        // YouTube background play: WebView.onPause() freezes timers and audio. 화면만
        // 내려가도 소리가 이어지도록 WebView 는 계속 활성 상태로 두고, 앱이 얼지 않도록
        // 전경 서비스를 띄웁니다. 취침 타이머가 도는 동안에도 같은 이유로 살려 둡니다.
        // v2.3.3: 작은 창(PiP)에서는 영상이 보이는 중이므로 WebView 를 쉬게 하지 않습니다.
        val pipNow = inPip || isInPipNow() || System.currentTimeMillis() - pipRequestAt < 3000L
        val keepAlive = pipNow || (backgroundPlayOn && isYouTubePage()) || sleepRemainingMs() > 0
        // v2.1.6 (요청 1): 화면이 내려갈 때마다 지금 열린 탭을 적어 둡니다(앱이 꺼져도 되살림).
        saveTabSession()
        if (keepAlive) {
            try {
                for (tab in tabs) tab.onResume()
            } catch (t: Throwable) {
            }
            if (pipNow) {
                // 작은 창에서는 타이머까지 살려 유튜브가 스스로 멈추지 않게 합니다.
                for (tab in tabs) {
                    try {
                        tab.resumeTimers()
                    } catch (t: Throwable) {
                    }
                }
                // v2.3.5 (사용자 지시 1-3): 작은 창에서는 웹뷰를 재우지 않고, 영상이 멈춰 있으면
                // 한 번 더 재생을 밀어 줍니다(사이트가 hidden 을 보고 멈춘 경우).
                if (pipKeepPlaying || pipFilledTab != null) {
                    try {
                        activeTabOrNull()?.evaluateJavascript(Scripts.PIP_RESUME, null)
                    } catch (t: Throwable) {
                    }
                }
            } else {
                startBackgroundPlayService()
            }
        } else {
            for (tab in tabs) {
                try {
                    tab.onPause()
                } catch (t: Throwable) {
                }
            }
            stopBackgroundPlayService()
        }
    }

    override fun onResume() {
        super.onResume()
        appResumed = true
        // v2.2.2 (요구사항 5): 앱이 화면에 있는 동안 방향을 지켜봅니다.
        // (웹 화면에서 세로 → 가로로 돌리면 재생 중인 영상을 전체화면에 넣습니다)
        if (fullscreenHolder == null) rotateToFullscreenGuard.start()
        if (this::topBar.isInitialized) watchOrientation()
        // v2.2.4 (요구사항 1): 설치 허용을 켜고 돌아왔으면 업데이트를 이어서 물어봅니다.
        val pendingUpdate = pendingUpdateVersion
        if (pendingUpdate != null && Updater.canInstall(this)) {
            pendingUpdateVersion = null
            handler.postDelayed({
                if (!isFinishing && !isDestroyed) showUpdateReadyDialog(pendingUpdate)
            }, 400L)
        }
        for (tab in tabs) {
            try {
                tab.onResume()
            } catch (t: Throwable) {
            }
        }
        if (sleepRemainingMs() <= 0) stopBackgroundPlayService()
        // v2.3.1 (요구사항 5): VPN 이 켜져 있으면 화면에 있는 동안 서버를 다시 따져 봅니다.
        if (VpnTunnel.isOn(this) && NetGate.allowed(this)) startVpnWatch()
    }

    override fun onDestroy() {
        handler.removeCallbacks(sleepTicker)
        handler.removeCallbacks(fullscreenWatch)
        handler.removeCallbacks(fullscreenSkipHide)
        // v2.3.4: 세로 영상 바 감시를 멈춥니다.
        handler.removeCallbacks(portraitBarWatch)
        // v2.3.4: 탭마다 걸어 둔 유튜브 문서 시작 스크립트를 걷어 냅니다.
        for (tab in tabs) removeYouTubeDocumentScripts(tab)
        // v2.3.5: visibility 잠금 스크립트도 함께 걷어 냅니다.
        for (tab in tabs) removeVisibilityLock(tab)
        // v2.3.5: 작은 창을 나가지 못한 채 앱이 꺼져도 씌웠던 CSS 는 걷어 냅니다.
        unfillPageForPip()
        // v2.2.4: 업데이트 완료를 앱 화면으로 넘기던 통로와 영상 상태 확인을 정리합니다.
        Updater.listener = null
        // v2.3.1: VPN 서버 감시와 창 상태 알림을 정리합니다. (터널 자체는 엔진이 계속 돌립니다.)
        stopVpnWatch()
        VpnTunnel.removeListener(vpnPhaseWatcher)
        // v2.2.2: 방향 감지와 돌려서 전체화면 예약도 함께 정리합니다.
        try {
            orientationListener?.disable()
        } catch (t: Throwable) {
        }
        orientationListener = null
        handler.removeCallbacks(rotateEnterFullscreenCheck)
        handler.removeCallbacks(rotationExitCheck)
        // v2.1.3: 앱을 닫으면 떠 있던 재생 창도 재생을 멈추고 걷어 냅니다.
        try {
            VideoPlayerDialog.active?.close()
        } catch (t: Throwable) {
        }
        try {
            ttsReader.shutdown()
        } catch (t: Throwable) {
        }
        try {
            if (sleepRemainingMs() <= 0) stopBackgroundPlayService()
        } catch (t: Throwable) {
        }
        try {
            sniProxy?.stop()
        } catch (t: Throwable) {
        }
        sniProxy = null
        for (tab in tabs) {
            try {
                tab.destroy()
            } catch (t: Throwable) {
            }
        }
        tabs.clear()
        tabTitles.clear()
        tabUrls.clear()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (peekPanel != null) {
            hidePeek()
            return
        }
        if (quickPanel != null) {
            hideQuickPanel()
            return
        }
        if (fullscreenHolder != null) {
            exitFullscreen()
            return
        }
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------- edge swipe (v1.7.0)

    /**
     * 화면 양 끝에서 옆으로 미는 제스처.
     * 왼쪽 끝에서 오른쪽으로 밀면 뒤로, 오른쪽 끝에서 왼쪽으로 밀면 앞으로 갑니다.
     * 페이지 쪽으로 터치는 그대로 넘겨 주고(소비하지 않음), 움직임만 지켜보다가
     * 충분히 밀렸을 때 반투명 ◀ · ▶ 표시를 띄우고 손을 떼면 이동합니다.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        try {
            if (swipeBackOn) watchEdgeSwipe(ev)
        } catch (t: Throwable) {
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun watchEdgeSwipe(ev: MotionEvent) {
        if (fullscreenHolder != null) return
        // v2.1.6: 재생 창이 떠 있는 동안에는 옆으로 밀어 뒤로 가기가 끼어들지 않게 합니다.
        if (VideoPlayerDialog.active != null) return
        if (!this::contentHolder.isInitialized) return
        val edge = dp(56)
        val trigger = dp(40)
        val loc = IntArray(2)
        contentHolder.getLocationInWindow(loc)
        val top = loc[1]
        val bottom = top + contentHolder.height
        val direction = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeActive = false
                swipeDir = 0
                if (ev.y < top || ev.y > bottom) return
                val x = ev.x
                val width = contentHolder.width
                if (x <= edge && webView.canGoBack()) {
                    swipeDir = 1
                    swipeStartX = x
                    swipeStartY = ev.y
                } else if (x >= width - edge && webView.canGoForward()) {
                    swipeDir = 2
                    swipeStartX = x
                    swipeStartY = ev.y
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (swipeDir == 0) return
                val dx = (ev.x - swipeStartX) * direction
                val dy = ev.y - swipeStartY
                if (!swipeActive && Math.abs(dy) > Math.abs(dx)) {
                    // 위아래로 끄는 손짓(스크롤)이면 그냥 넘깁니다.
                    swipeDir = 0
                    return
                }
                val far = if (swipeDir == 1) dx > trigger else dx < -trigger
                if (far) {
                    swipeActive = true
                    showSwipePill(swipeDir)
                } else if (swipeActive) {
                    hideSwipePill()
                    swipeActive = false
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val fired = swipeActive
                val made = swipeDir
                hideSwipePill()
                swipeActive = false
                swipeDir = 0
                if (!fired) return
                try {
                    if (made == 1 && webView.canGoBack()) webView.goBack()
                    if (made == 2 && webView.canGoForward()) webView.goForward()
                } catch (t: Throwable) {
                }
            }
        }
    }

    private fun showSwipePill(direction: Int) {
        if (swipePill != null) return
        val pill = TextView(this).apply {
            text = if (direction == 1) "◀" else "▶"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Skin.rounded(0x99151B24.toInt(), 22, this@MainActivity)
            isClickable = false
            isFocusable = false
            alpha = 0.9f
            layoutParams = FrameLayout.LayoutParams(
                dp(44), dp(76),
                (if (direction == 1) Gravity.START else Gravity.END) or Gravity.CENTER_VERTICAL
            ).apply {
                leftMargin = dp(6)
                rightMargin = dp(6)
            }
        }
        swipePill = pill
        try {
            contentHolder.addView(pill)
        } catch (t: Throwable) {
            swipePill = null
        }
    }

    private fun hideSwipePill() {
        val pill = swipePill ?: return
        swipePill = null
        try {
            contentHolder.removeView(pill)
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- quick panel (v1.8.0 → v2.3.0)

    /** 주소창 아래 즐겨찾기 칸 한 줄에 놓는 개수 (v2.3.0, 요구사항 4). */
    private val quickPanelColumns = 4

    /**
     * 주소창을 누르면 topBar 바로 아래에 즐겨찾기와 자주 가는 TOP 5 를 띄웁니다.
     * 하나를 누르면 그 주소가 지금 탭에서 열리고, 바깥을 누르거나 주소를 보내면 사라집니다.
     *
     * v2.3.0 (요구사항 4): 즐겨찾기 칸이 **찌그러져 두 줄로 뭉개지던** 문제를 고쳤습니다.
     *  - 줄마다 높이를 34dp 로 못 박고, 칸은 4개씩 똑같은 폭으로 나눕니다.
     *  - 마지막 줄이 덜 찼으면 보이지 않는 빈 칸으로 메워, 칸 폭이 위 줄과 같게 합니다.
     *  - 이름은 한 줄로만 그리고 길면 `…` 로 줄입니다(여러 줄로 접히지 않음).
     *  - 즐겨찾기가 많아도 화면을 넘지 않게, 카드에 높이 제한과 스크롤을 두었습니다.
     */
    private fun showQuickPanel() {
        hideQuickPanel()
        if (isFinishing || isDestroyed) return
        if (!this::contentHolder.isInitialized) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Skin.rounded(Skin.dialogBg(this@MainActivity), 18, this@MainActivity)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            elevation = dp(8).toFloat()
        }

        val favs = try {
            favorites()
        } catch (t: Throwable) {
            emptyList()
        }
        val tops = try {
            visitStats.top(5)
        } catch (t: Throwable) {
            emptyList()
        }

        if (favs.isEmpty() && tops.isEmpty()) {
            card.addView(TextView(this).apply {
                text = "즐겨찾기나 자주 가는 사이트가 아직 없어요"
                textSize = 12f
                setTextColor(muted)
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
        }

        if (favs.isNotEmpty()) {
            card.addView(panelLabel("⭐ 즐겨찾기"))
            var row: LinearLayout? = null
            for ((index, fav) in favs.withIndex()) {
                if (index % quickPanelColumns == 0) {
                    row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }.also { card.addView(it) }
                }
                row?.addView(panelChip(fav.label, fav.url))
            }
            // 마지막 줄을 빈 칸으로 메워, 남은 칸이 늘어나며 뭉개지지 않게 합니다.
            val rest = favs.size % quickPanelColumns
            if (rest != 0 && row != null) {
                for (i in rest until quickPanelColumns) {
                    row.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                            leftMargin = dp(3)
                            rightMargin = dp(3)
                        }
                    })
                }
            }
        }

        if (tops.isNotEmpty()) {
            card.addView(panelLabel("🔥 자주 가는 사이트 TOP 5"))
            for ((index, item) in tops.withIndex()) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(7), dp(4), dp(7))
                    isClickable = true
                    setOnClickListener { openFromQuickPanel(item.url) }
                }
                row.addView(TextView(this).apply {
                    text = (index + 1).toString()
                    textSize = 11f
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(accent)
                    gravity = Gravity.CENTER
                    background = rounded(pillBg, dp(9))
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) }
                })
                row.addView(TextView(this).apply {
                    text = item.title.ifBlank { item.host }
                    textSize = 12.5f
                    setTextColor(ink)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(TextView(this).apply {
                    text = item.count.toString() + "회"
                    textSize = 10.5f
                    setTextColor(muted)
                    setPadding(dp(8), 0, 0, 0)
                })
                card.addView(row)
            }
        }

        // 바깥을 누르면 닫히도록, 카드 뒤에 투명한 판을 깔아 둡니다.
        val layer = FrameLayout(this)
        layer.addView(View(this).apply {
            isClickable = true
            setOnClickListener { hideQuickPanel() }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // 즐겨찾기가 많아도 화면을 넘지 않게 높이를 제한하고 그 안에서 스크롤합니다.
        // (MaxHeightScroll 은 내용이 짧으면 내용 높이만큼만 차지합니다.)
        val maxHeight = (contentHolder.height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels) * 62 / 100
        val scroller = MaxHeightScroll(this, maxHeight).apply {
            isFillViewport = false
            addView(card)
        }
        layer.addView(
            scroller,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
                topMargin = dp(6)
            }
        )
        layer.setOnClickListener { hideQuickPanel() }
        contentHolder.addView(
            layer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        quickPanel = layer
        Skin.skin(card)
    }

    private fun panelLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 11.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(muted)
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
    }

    /**
     * 즐겨찾기 칸 하나 (v2.3.0, 요구사항 4).
     * 높이를 34dp 로 못 박고, 글자는 한 줄만 그립니다. 칸 폭은 줄마다 똑같이 4등분합니다.
     */
    private fun panelChip(label: String, url: String): TextView {
        return TextView(this).apply {
            text = label.ifBlank { AdBlocker.hostOfUrl(url) }.trim()
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(ink)
            background = Skin.stroked(Skin.pill(this@MainActivity), Skin.divider(this@MainActivity), 12, this@MainActivity)
            setPadding(dp(6), 0, dp(6), 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                leftMargin = dp(3)
                rightMargin = dp(3)
            }
            setOnClickListener { openFromQuickPanel(url) }
        }
    }

    /** 플로팅 카드에서 고른 주소를 지금 탭에서 엽니다. */
    private fun openFromQuickPanel(url: String) {
        hideQuickPanel()
        try {
            urlBar.clearFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(urlBar.windowToken, 0)
        } catch (t: Throwable) {
        }
        // v2.3.0 (공통 요구사항 1): 인터넷이 꺼져 있으면 열지 않고 이유를 보여 줍니다.
        if (!NetGate.allowed(this)) {
            toast(NetGate.offMessage())
            showInternetOffPage()
            return
        }
        urlBar.setText(compactUrl(url))
        webView.loadUrl(url)
    }

    private fun hideQuickPanel() {
        val view = quickPanel ?: return
        quickPanel = null
        try {
            contentHolder.removeView(view)
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- link peek (v2.0.0 → v2.1.0)

    /**
     * 링크를 0.5초 꾹 누르면 뜨는 플로팅 미리보기 카드 (v2.1.0, 요청 2·3).
     *
     * 화면의 84% 폭 · 62% 높이 둥근 카드에 그 주소를 미리 읽어 보여 주고, 맨 위 가는 막대가
     * 3초 동안 차오릅니다. 단추는 없습니다.
     *  - 계속 누르고 있으면 3.0초에 그 주소로 이동 ([commitPeek])
     *  - 손을 떼거나 움직이면 즉시 닫힘 ([hidePeek])
     * 카드는 손가락을 가로채지 않습니다(dispatchTouchEvent → false). 그래야 WebView 가 계속
     * 같은 손가락을 받아 touchend 를 페이지 스크립트에 알려 줄 수 있습니다.
     * 미리보기가 떠 있는 동안 뒤의 원본 화면은 흐려지고 어두운 막이 깔립니다.
     */
    private fun showPeek(url: String, title: String, source: WebView?) {
        if (isFinishing || isDestroyed) return
        if (!this::contentHolder.isInitialized) return
        if (url.isBlank() || !url.startsWith("http")) return
        hidePeek()

        val cardWidth = (contentHolder.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels) * 84 / 100
        val cardHeight = (contentHolder.height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels) * 62 / 100

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Skin.rounded(0xFF12161D.toInt(), 20, this@MainActivity)
            elevation = dp(12).toFloat()
            clipToOutline = true
        }

        // 3초 타이머 막대 (카드 맨 위 가는 선). 3초 동안 왼쪽에서 오른쪽으로 찹니다.
        val timer = View(this).apply {
            setBackgroundColor(accent)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3))
            pivotX = 0f
            scaleX = 0f
        }
        card.addView(timer)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        header.addView(TextView(this).apply {
            text = title.ifBlank { compactUrl(url) }.take(70)
            textSize = 12.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        header.addView(TextView(this).apply {
            text = compactUrl(url).take(90)
            textSize = 10.5f
            setTextColor(0xFF9AA6B6.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(0, dp(2), 0, 0)
        })
        card.addView(header)

        val frame = FrameLayout(this).apply {
            setBackgroundColor(0xFF0F1218.toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val preview = object : WebView(this@MainActivity) {
            // 미리보기는 보여 주기만 합니다. 손가락을 받지 않아야 아래 페이지가 계속 같은
            // 손가락(touchend)을 받아 "3초 유지 / 손 떼면 닫힘" 을 알 수 있습니다.
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean = false
        }.apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0xFF0F1218.toInt())
        }
        try {
            val settings = preview.settings
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.mediaPlaybackRequiresUserGesture = true
            settings.userAgentString = userAgentString.ifBlank { settings.userAgentString }
        } catch (t: Throwable) {
        }
        preview.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                // 카드 위 타이머 막대는 3초 유지 시간을 보여 주므로, 페이지 진행률은 쓰지 않습니다.
            }
        }
        preview.webViewClient = object : WebViewClient() {
            // 미리보기 안에서 다른 곳으로 넘어가지 않고, 이 링크만 보여 줍니다.
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, target: String?): Boolean = true
        }
        frame.addView(preview)
        card.addView(frame)

        card.addView(TextView(this).apply {
            text = "계속 누르고 있으면 열려요 · 손을 떼면 닫혀요"
            textSize = 10.5f
            setTextColor(0xFF9AA6B6.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, dp(9))
        })

        // 카드와 막 모두 손가락을 받지 않습니다 (아래 WebView 가 계속 손가락을 받도록).
        val layer = object : FrameLayout(this@MainActivity) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean = false
        }
        layer.addView(View(this).apply {
            setBackgroundColor(0xB3000000.toInt())
            isClickable = false
        }, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        layer.addView(card, FrameLayout.LayoutParams(cardWidth, cardHeight, Gravity.CENTER))
        contentHolder.addView(layer, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        peekPanel = layer
        peekWeb = preview
        Skin.skin(card)

        // 원본 화면을 흐리게 (Android 12+ RenderEffect / 10~11 CSS) + 어두운 막.
        setPeekBlur(true, source)

        try {
            peekTimer = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 3000L
                interpolator = LinearInterpolator()
                addUpdateListener { timer.scaleX = it.animatedValue as Float }
                start()
            }
        } catch (t: Throwable) {
        }

        try {
            preview.loadUrl(url)
        } catch (t: Throwable) {
        }
    }

    /**
     * 미리보기가 떠 있는 동안 뒤의 원본 화면만 흐리게 합니다 (요청 3).
     *
     * Android 12(S) 이상은 WebView 에 직접 블러(RenderEffect)를 걸고, Android 10~11 에서는
     * 페이지에 CSS filter 를 넣습니다. 미리보기가 닫히는 즉시 걷어 냅니다.
     */
    private fun setPeekBlur(on: Boolean, source: WebView?) {
        val target = source ?: activeTabOrNull() ?: return
        if (on) peekBlurView = target
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: 창 안의 WebView 자체를 흐리게 합니다.
            try {
                val effect = if (on) {
                    RenderEffect.createBlurEffect(20f, 20f, Shader.TileMode.CLAMP)
                } else {
                    null
                }
                target.setRenderEffect(effect)
            } catch (t: Throwable) {
            }
        } else {
            // Android 10~11: 페이지에 CSS filter 를 넣습니다.
            try {
                target.evaluateJavascript(
                    if (on) Scripts.PEEK_BLUR_ON else Scripts.PEEK_BLUR_OFF, null
                )
            } catch (t: Throwable) {
            }
        }
        if (!on) {
            // 어떤 안드로이드 버전에서든 남아 있을 수 있는 CSS 블러를 함께 걷어 냅니다.
            try {
                target.evaluateJavascript(Scripts.PEEK_BLUR_OFF, null)
            } catch (t: Throwable) {
            }
        }
    }

    /** 3.0초를 넘게 누르고 있었을 때: 미리보기를 닫고 그 주소를 지금 탭에서 엽니다. */
    private fun commitPeek(url: String) {
        hidePeek()
        if (url.isBlank()) return
        allowedOnce.add(url)
        try {
            urlBar.clearFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(urlBar.windowToken, 0)
        } catch (t: Throwable) {
        }
        urlBar.setText(compactUrl(url))
        webView.loadUrl(url)
    }

    /** 미리보기를 곧바로 닫고 블러·막을 걷어 냅니다 (손을 떼면 바로 불립니다). */
    private fun hidePeek() {
        val panel = peekPanel ?: return
        peekPanel = null
        try {
            peekTimer?.cancel()
        } catch (t: Throwable) {
        }
        peekTimer = null
        val preview = peekWeb
        peekWeb = null
        val blurView = peekBlurView
        peekBlurView = null
        try {
            contentHolder.removeView(panel)
        } catch (t: Throwable) {
        }
        try {
            preview?.stopLoading()
            preview?.destroy()
        } catch (t: Throwable) {
        }
        setPeekBlur(false, blurView)
    }

    // ---------------------------------------------------------------- scroll bars (v2.0.0)

    /** 이 탭이 지금 그 페이지를 계속 보여 주고 있는지. (늦게 온 영상 감지 결과를 버리는 기준) */
    private fun isStillCurrent(view: WebView?, gen: Long): Boolean {
        val tab = view as? ShieldWebView ?: return true
        return tab.pageGen == gen
    }

    /**
     * 페이지를 위아래로 스크롤할 때 주소창·하단 바를 숨기거나 보여 줍니다 (요청 11).
     * 첫 화면·주소창에 입력 중일 때·전체 화면 영상에서는 건드리지 않습니다.
     */
    private fun onContentScroll(delta: Int) {
        if (fullscreenHolder != null) return
        // v2.3.1: 설정에서 켜 두었을 때만 숨깁니다(기본은 늘 보이는 상태).
        if (!barsAutoHideOn) {
            if (barsHidden) showBars()
            return
        }
        if (isHomePage() || urlBar.hasFocus() || quickPanel != null || peekPanel != null) {
            showBars()
            return
        }
        if (delta > 0) {
            scrollAccum = (scrollAccum + delta).coerceAtMost(dp(160))
            if (!barsHidden && scrollAccum > dp(18)) hideBars()
        } else {
            scrollAccum = (scrollAccum + delta).coerceAtLeast(-dp(160))
            if (barsHidden && scrollAccum < -dp(12)) showBars()
        }
        try {
            if (webView.scrollY <= 0 && scrollAccum < 0) showBars()
        } catch (t: Throwable) {
        }
    }

    private fun hideBars() {
        if (barsHidden) return
        // 작은 창(PiP) 안에서는 바를 만지지 않습니다(v2.3.3).
        if (pipChromeHidden) return
        if (!this::topBar.isInitialized || !this::bottomBar.isInitialized) return
        if (topBar.visibility != View.VISIBLE && bottomBar.visibility != View.VISIBLE) return
        barsHidden = true
        val topHeight = topBar.height.toFloat()
        val bottomHeight = bottomBar.height.toFloat()
        topBar.animate().translationY(-if (topHeight > 0f) topHeight else dp(52).toFloat())
            .setDuration(170).withEndAction {
                if (barsHidden) topBar.visibility = View.GONE
            }.start()
        bottomBar.animate().translationY(if (bottomHeight > 0f) bottomHeight else dp(54).toFloat())
            .setDuration(170).withEndAction {
                if (barsHidden) bottomBar.visibility = View.GONE
            }.start()
    }

    private fun showBars() {
        scrollAccum = 0
        // 작은 창(PiP) 안에서는 페이지가 새로 그려져도 바를 되살리지 않습니다(v2.3.3).
        if (pipChromeHidden) return
        if (!barsHidden) return
        if (!this::topBar.isInitialized || !this::bottomBar.isInitialized) return
        barsHidden = false
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE
        topBar.animate().translationY(0f).setDuration(170).start()
        bottomBar.animate().translationY(0f).setDuration(170).start()
    }

    /** 전체 화면에서 나올 때처럼 바를 바로 제자리에 돌려놓습니다. */
    private fun resetBars() {
        barsHidden = false
        scrollAccum = 0
        // 작은 창(PiP) 안에서는 바를 되살리지 않습니다(v2.3.3).
        if (pipChromeHidden) return
        if (!this::topBar.isInitialized || !this::bottomBar.isInitialized) return
        topBar.animate().cancel()
        bottomBar.animate().cancel()
        topBar.translationY = 0f
        bottomBar.translationY = 0f
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE
    }

    // ---------------------------------------------------------------- ui construction

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Skin.bg(this@MainActivity))
        }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barBg)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
        }

        shieldBtn = barButton("🛡", 19f, 40)
        shieldBtn.setOnClickListener { showShieldSettings() }

        urlBar = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            setTextColor(barText)
            setHintTextColor(muted)
            hint = "주소 또는 검색어"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = rounded(pillBg, dp(18))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            // v1.7.0: 주소창을 누르면 주소 전체가 골라져 바로 새 주소를 칠 수 있게 합니다.
            setSelectAllOnFocus(true)
        }
        // 이미 포커스가 있는데 한 번 더 누르면(아직 고치지 않았을 때) 다시 전체 선택합니다.
        // v1.8.0: 누르면 바로 아래에 즐겨찾기·TOP 5 플로팅 카드를 띄웁니다.
        urlBar.setOnClickListener {
            if (!urlEditedSinceFocus) {
                try {
                    urlBar.selectAll()
                } catch (t: Throwable) {
                }
            }
            handler.postDelayed({ if (urlBar.hasFocus()) showQuickPanel() }, 80)
        }
        urlBar.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                // 사용자가 직접 고친 뒤에는 커서를 옮기는 누르기를 방해하지 않습니다.
                if (urlBar.hasFocus() && (count > 0 || before > 0)) urlEditedSinceFocus = true
            }

            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        urlBar.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enter) {
                goFromAddressBar()
                true
            } else {
                false
            }
        }
        // EN 버튼을 누르면 주소창 포커스가 풀리므로, 언제 빠졌는지 적어 둡니다.
        urlBar.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                urlBarFocusLostAt = System.currentTimeMillis()
                hideQuickPanel()
            } else {
                handler.postDelayed({ if (urlBar.hasFocus()) showQuickPanel() }, 180)
            }
            urlEditedSinceFocus = false
        }

        adBadge = TextView(this).apply {
            text = "0"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rounded(if (Skin.dark(this@MainActivity)) 0xFF2A3346.toInt() else 0xFF5A6577.toInt(), dp(9))
            setPadding(dp(6), dp(2), dp(6), dp(2))
            setOnClickListener { showShieldSettings() }
        }
        val badgeWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), 0, dp(2), 0)
            addView(adBadge)
        }

        // v2.0.0 (요청 13): ⬇ 아이콘 오른쪽 아래에 작은 동그란 숫자 배지를 붙입니다.
        // 두 자리(24)·세 자리(99+)도 배지가 글자에 맞춰 늘어나 잘리지 않습니다.
        downloadIcon = TextView(this).apply {
            text = "⬇"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(barText)
            isClickable = false
            layoutParams = FrameLayout.LayoutParams(
                dp(32), dp(40), Gravity.START or Gravity.CENTER_VERTICAL
            )
        }
        downloadBadge = TextView(this).apply {
            text = ""
            textSize = 8.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = rounded(accent, dp(8))
            includeFontPadding = false
            setPadding(dp(2), 0, dp(2), 0)
            minWidth = dp(15)
            minHeight = dp(15)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.BOTTOM
            ).apply {
                rightMargin = dp(1)
                bottomMargin = dp(3)
            }
        }
        downloadBtn = FrameLayout(this).apply {
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(40))
            addView(downloadIcon)
            addView(downloadBadge)
            setOnClickListener { showVideoSheet() }
        }

        // v2.3.0 (요구사항 1-2): ☰ 유튜브 대기열 단추. ⬇ 와 같은 모양으로 오른쪽 아래에 대기
        // 개수 배지를 달고, 유튜브를 보는 중이거나 담아 둔 영상이 있을 때만 보입니다.
        ytQueueIcon = TextView(this).apply {
            text = "☰"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(barText)
            isClickable = false
            layoutParams = FrameLayout.LayoutParams(
                dp(32), dp(40), Gravity.START or Gravity.CENTER_VERTICAL
            )
        }
        ytQueueBadge = TextView(this).apply {
            text = ""
            textSize = 8.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = rounded(accent, dp(8))
            includeFontPadding = false
            setPadding(dp(2), 0, dp(2), 0)
            minWidth = dp(15)
            minHeight = dp(15)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.BOTTOM
            ).apply {
                rightMargin = dp(1)
                bottomMargin = dp(3)
            }
        }
        ytQueueBtn = FrameLayout(this).apply {
            isClickable = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(40))
            addView(ytQueueIcon)
            addView(ytQueueBadge)
            setOnClickListener { showYtQueueSheet() }
        }

        lockIcon = TextView(this).apply {
            text = ""
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xFF4CAF50.toInt())
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(40))
            setOnClickListener { showConnectionInfo() }
        }

        topBar.addView(shieldBtn)
        topBar.addView(lockIcon)
        topBar.addView(urlBar)
        topBar.addView(badgeWrap)
        topBar.addView(ytQueueBtn)
        topBar.addView(downloadBtn)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
        }

        contentHolder = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        // v1.8.0: 첫 번째 탭을 만듭니다(설정은 onCreate 의 configureWebView 에서).
        createTab(visible = true)
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barBgSoft)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54))
        }

        // v2.3.0 (요구사항 23): 하단 툴바 아이콘의 크기·굵기·색을 한 가지로 통일했습니다.
        //  - 이동·새로고침·홈·즐겨찾기: 같은 글자 크기(GLYPH_SP)와 같은 색(barText)
        //  - 글자가 있는 단추(🌐한·EN)와 소리(🔊)는 활자 크기를 작게, 강조색은 그대로
        //  - 모든 칸이 같은 폭(가중치 1)과 같은 높이(54dp 바 전체)를 씁니다.
        val glyphSp = 17f
        bottomBar.addView(bottomButton("◀", glyphSp) {
            if (webView.canGoBack()) webView.goBack() else toast("뒤로 갈 페이지가 없어요")
        })
        bottomBar.addView(bottomButton("▶", glyphSp) {
            if (webView.canGoForward()) webView.goForward() else toast("앞으로 갈 페이지가 없어요")
        })
        bottomBar.addView(bottomButton("↻", glyphSp) { webView.reload() })
        bottomBar.addView(bottomButton("⌂", glyphSp) { goHome() })

        // v1.9.0: 탭 개수 단추 — 크롬처럼 둥근 네모 테두리 안에 숫자만 넣고, 하단 바 가운데에 둡니다.
        // (역할은 v1.8.0 그대로: 누르면 탭 바꾸기 창이 열립니다.)
        tabBtn = TextView(this).apply {
            text = tabs.size.toString()
            textSize = 11f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(muted)
            background = tabBox(muted)
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            setOnClickListener { showTabSwitcher() }
        }
        val tabWrap = FrameLayout(this).apply {
            // 글자 상자(22dp)보다 넓은 누름 영역을 주어, 가운데 배치하면서도 누르기 쉽게 합니다.
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            isClickable = true
            setOnClickListener { showTabSwitcher() }
            addView(tabBtn)
        }
        bottomBar.addView(tabWrap)

        bottomBar.addView(bottomButton("★", glyphSp) { showBookmarks() })

        translateBtn = bottomButton("🌐한", 11.5f) { onTranslateTap() }
        translateBtn.setTextColor(accent)
        bottomBar.addView(translateBtn)

        enBtn = bottomButton("EN", 11.5f) { onEnTap() }
        enBtn.setTextColor(accent)
        bottomBar.addView(enBtn)

        ttsBtn = bottomButton("🔊", 15f) { onTtsTap() }
        ttsBtn.setTextColor(accent)
        bottomBar.addView(ttsBtn)

        root.addView(topBar)
        root.addView(progressBar)
        root.addView(contentHolder)
        root.addView(bottomBar)

        setContentView(root)
        updateShieldIcon()
        updateDownloadButton()
        updateYtQueueButton()
        updateTtsButton()
        Skin.skin(root)
        // 글자 크기 배율을 Skin 이 먼저 적용한 뒤에 탭 단추 글자를 맞춥니다(v1.9.0).
        updateTabButton()
    }

    private fun barButton(label: String, sizeSp: Float, widthDp: Int): TextView {
        return TextView(this).apply {
            text = label
            textSize = sizeSp
            gravity = Gravity.CENTER
            setTextColor(barText)
            isClickable = true
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(40))
        }
    }

    /**
     * 하단 툴바 단추 하나 (v2.3.0, 요구사항 23).
     * 모든 칸이 같은 폭(가중치 1)·같은 높이를 쓰고, 아이콘이 위아래 가운데에 오도록 여백을 맞춥니다.
     * 이모지(🏠)와 기호(◀)가 섞이면 크기가 달라 보여, 기호·글자 모두 같은 방식으로 그립니다.
     */
    private fun bottomButton(label: String, sizeSp: Float, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = sizeSp
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(barText)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            isClickable = true
            setPadding(dp(2), 0, dp(2), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { onClick() }
        }
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = radius.toFloat()
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
    }

    // ---------------------------------------------------------------- webview

    // ---------------------------------------------------------------- tabs (v1.8.0)

    /** 탭 하나를 만들어 contentHolder 에 넣습니다. */
    private fun createTab(visible: Boolean = false): ShieldWebView {
        val view = ShieldWebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(if (Skin.dark(this@MainActivity)) 0xFF0F1218.toInt() else Color.WHITE)
            // v2.3.4 (사용자 실기기 크래시 2): WebView 의 내비게이션·SPA 상태(`WEBVIEW_CHROMIUM_STATE`)는
            // 유튜브·OTT 에서 700KB 넘게 불어나, Activity 상태(Bundle)에 담겨 Binder 로 넘어갈 때
            // TransactionTooLargeException 으로 앱이 죽었습니다. 열어 둔 탭 주소는 앱이 직접 적어
            // 두므로, 뷰 계층의 자동 상태 저장은 꺼 둡니다.
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            keepPlayingInBackground = { (backgroundPlayOn && isYouTubePage()) || sleepRemainingMs() > 0 }
            visibility = if (visible) View.VISIBLE else View.GONE
            // v2.0.0 (요청 11): 이 탭을 위아래로 스크롤하면 주소창·하단 바를 숨기거나 보여 줍니다.
            onScrollDelta = { delta -> if (this@MainActivity.tabs.getOrNull(activeIndex) === this) onContentScroll(delta) }
            // v2.3.1 (요구사항 1): 바가 숨겨진 뒤에는 화면 맨 위·아래 가장자리를 터치하면
            // 곧바로 돌아옵니다. (유튜브처럼 안쪽 상자만 스크롤되는 화면에서 바가 잠기지 않게)
            // false 를 돌려주어 손가락은 그대로 페이지에 전달합니다.
            setOnTouchListener { _, event ->
                try {
                    if (barsHidden && event.actionMasked == MotionEvent.ACTION_DOWN) {
                        val edge = dp(barsEdgeDp)
                        val h = height
                        val y = event.y
                        if (y <= edge || (h > 0 && y >= h - edge)) showBars()
                    }
                } catch (t: Throwable) {
                }
                false
            }
        }
        contentHolder.addView(view)
        tabs.add(view)
        if (visible) activeIndex = tabs.size - 1
        if (webConfigured) configureTab(view)
        return view
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        if (tabs.isEmpty()) createTab(visible = true)
        webConfigured = true
        for (tab in tabs) configureTab(tab)
        updateTabButton()
    }

    /** 탭 하나의 설정·클라이언트·다운로드 연결을 맞춥니다. 새 탭을 만들 때마다 한 번씩 부릅니다. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun configureTab(target: ShieldWebView) {
        val settings = target.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(true)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.defaultTextEncodingName = "UTF-8"

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(target, true)
        if (userAgentString.isBlank()) userAgentString = settings.userAgentString ?: ""

        // 첫 화면에서는 길게 누르기가 글자 선택 대신 우리 메뉴를 띄우도록, WebView 의 기본
        // 길게 누르기(선택·이미지 저장 메뉴)를 첫 화면에서만 막습니다 (v1.6.0).
        // v2.1.0: 링크를 꾹 누르고 있는 동안(peekArmed)에는 실제 웹페이지에서도 막아,
        //         글자 선택 도구가 미리보기 카드 위에 뜨지 않게 합니다.
        target.setOnLongClickListener {
            val url = target.url ?: ""
            // v2.3.3: 유튜브 카드는 글자를 꾹 누르면 글자 선택 도구가 먼저 떠 대기열 메뉴를 가렸습니다.
            // 유튜브 페이지에서는 기본 선택 도구 대신, 손가락 자리의 영상 카드로 대기열 메뉴를 엽니다.
            if (AdBlocker.isYouTubeHost(AdBlocker.hostOfUrl(url))) {
                try {
                    target.evaluateJavascript(Scripts.YT_QUEUE_LONG_PRESS, null)
                } catch (t: Throwable) {
                }
                return@setOnLongClickListener true
            }
            url.isBlank() || url.startsWith(START_ORIGIN) || url.startsWith("data:") ||
                (peekHoldActive && System.currentTimeMillis() - peekHoldAt < 6000)
        }

        target.addJavascriptInterface(Bridge(target), "CS")
        target.webViewClient = BrowserClient()
        target.webChromeClient = ChromeClient()

        target.setDownloadListener { url, _, _, _, _ ->
            if (url.isNullOrBlank()) return@setDownloadListener
            val kind = VideoRegistry.kindOf(url)
            if (kind != null) {
                VideoRegistry.add(VideoRegistry.Item(url, kind, "페이지 링크"))
                updateDownloadButton()
                toast("영상을 찾았어요. 위 ⬇ 아이콘을 눌러 주세요.")
            } else {
                val ua = target.settings.userAgentString ?: ""
                val cookie = CookieManager.getInstance().getCookie(url) ?: ""
                val ok = DownloadHelper.startDirect(this, url, target.url ?: pageUrl, ua, cookie)
                if (ok) toast("파일을 내려받기 시작했어요") else toast("다운로드를 시작하지 못했어요")
            }
        }

        // v2.3.4 (사용자 지시): 유튜브 스크립트가 실행되기 전(0ms)에 광고 정보를 지우는 스크립트를
        // 이 탭에 걸어 둡니다. 스위치가 꺼져 있으면 아무것도 걸지 않습니다.
        installYouTubeDocumentScripts(target)
        // v2.3.5 (사용자 지시 1-1): PiP·배경 재생 중에 유튜브가 스스로 멈추지 않도록 문서 시작
        // 잠금도 함께 걸어 둡니다.
        installVisibilityLock(target)
    }

    /** 탭 단추에 지금 탭 개수를 보여 줍니다. */
    private fun updateTabButton() {
        if (!::tabBtn.isInitialized) return
        tabBtn.text = tabs.size.toString()
        val color = if (tabs.size > 1) accent else muted
        tabBtn.setTextColor(color)
        tabBtn.background = tabBox(color)
        // 두 자리 숫자도 22dp 상자 안에 들어가게 조금 줄입니다 (사용자의 글자 크기 배율 반영).
        tabBtn.textSize = (if (tabs.size > 9) 9.5f else 11f) * Skin.scale(this)
    }

    /** v1.9.0: 탭 개수 단추의 둥근 네모 테두리 (1.6dp 선, 모서리 5dp). */
    private fun tabBox(color: Int): GradientDrawable {
        val stroke = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 1.6f, resources.displayMetrics
        ).toInt().coerceAtLeast(1)
        val radius = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 5f, resources.displayMetrics
        )
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.TRANSPARENT)
            cornerRadius = radius
            setStroke(stroke, color)
        }
    }

    /** 지금 탭의 상태(주소·보안 표시·번역 단추·다운로드 배지)를 화면에 맞춥니다. */
    private fun refreshActiveTabUi() {
        val view = activeTabOrNull() ?: return
        showBars()
        pageUrl = view.url ?: ""
        translated = false
        translating = false
        updateTranslateButton()
        updateSecurityIcon(pageUrl)
        stopReadingQuietly()
        clearDetectedMedia()
        updateTabButton()
        updateYtQueueButton()
        applyWebTheme()
        applyTextZoom()
        if (!urlBar.hasFocus()) {
            urlBar.setText(
                when {
                    pageUrl.startsWith("data:") -> ""
                    pageUrl.startsWith(START_ORIGIN) -> ""
                    else -> compactUrl(pageUrl)
                }
            )
        }
    }

    /** 탭을 바꿉니다. 보이던 탭은 GONE, 새 탭은 VISIBLE. */
    private fun switchTab(index: Int) {
        if (index !in tabs.indices || index == activeIndex) return
        hideQuickPanel()
        hidePeek()
        val previous = activeTabOrNull()
        // v2.0.0 (요청 10): 떠나기 전에 그 탭의 지금 화면을 작은 그림으로 담아 둡니다.
        captureThumbnail(previous)
        previous?.visibility = View.GONE
        activeIndex = index
        val target = tabs[index]
        target.visibility = View.VISIBLE
        // v2.3.5 (사용자 제보): 새로 보이는 탭이 세로 영상 바를 덮지 않게 맨 위로 올립니다.
        portraitBar?.bringToFront()
        refreshActiveTabUi()
        // v2.1.6: 고른 탭을 기억해 둡니다.
        saveTabSession()
    }

    /** 탭의 지금 화면을 0.35배로 줄여 [ShieldWebView.thumbnail] 에 담습니다 (요청 10). */
    private fun captureThumbnail(tab: ShieldWebView?) {
        val view = tab ?: return
        if (view.visibility != View.VISIBLE) return
        if (view.width <= 0 || view.height <= 0) return
        try {
            val scale = 0.35f
            val w = (view.width * scale).toInt().coerceAtLeast(1)
            val h = (view.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.scale(scale, scale)
            view.draw(canvas)
            view.thumbnail = bitmap
        } catch (t: Throwable) {
        }
    }

    /** + 새 탭: 첫 화면으로 시작하는 탭을 하나 더 엽니다. [url] 을 주면 그 주소로 시작합니다. */
    private fun openNewTab(url: String? = null) {
        if (tabs.size >= MAX_TABS) {
            toast("탭은 " + MAX_TABS + "개까지 열 수 있어요")
            return
        }
        // v2.3.0 (공통 요구사항 1): 인터넷이 꺼져 있으면 바깥 주소는 열지 않습니다.
        if (!url.isNullOrBlank() && !NetGate.allowed(this)) {
            toast(NetGate.offMessage())
            showInternetOffPage()
            return
        }
        hideQuickPanel()
        hidePeek()
        val previous = activeTabOrNull()
        val view = createTab(visible = false)
        previous?.visibility = View.GONE
        activeIndex = tabs.indexOf(view)
        view.visibility = View.VISIBLE
        // v2.3.5 (사용자 제보): 새 탭이 세로 영상 바를 덮지 않게 맨 위로 올립니다.
        portraitBar?.bringToFront()
        pageUrl = START_ORIGIN
        updateSecurityIcon(null)
        urlBar.setText("")
        updateTabButton()
        applyWebTheme()
        applyTextZoom()
        if (url.isNullOrBlank()) {
            view.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
        } else {
            view.loadUrl(url)
        }
        // v2.1.6: 새 탭도 바로 적어 둡니다.
        saveTabSession()
    }

    /**
     * 탭을 닫습니다. 닫은 탭이 지금 탭이면 옆 탭으로, 남은 탭이 없으면 첫 화면 탭을 새로 엽니다.
     */
    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val closing = tabs.removeAt(index)
        // v2.1.6: 닫은 탭의 제목·주소 기억은 지웁니다.
        tabTitles.remove(closing)
        tabUrls.remove(closing)
        // v2.3.4: 닫은 탭에 걸어 둔 문서 시작 스크립트도 함께 걷어 냅니다.
        removeYouTubeDocumentScripts(closing)
        // v2.3.5: visibility 잠금 스크립트도 걷어 냅니다.
        removeVisibilityLock(closing)
        try {
            contentHolder.removeView(closing)
        } catch (t: Throwable) {
        }
        try {
            closing.stopLoading()
            closing.destroy()
        } catch (t: Throwable) {
        }
        if (tabs.isEmpty()) {
            activeIndex = 0
            val fresh = createTab(visible = true)
            pageUrl = START_ORIGIN
            updateSecurityIcon(null)
            urlBar.setText("")
            updateTabButton()
            fresh.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
            saveTabSession()
            return
        }
        if (index < activeIndex) {
            activeIndex--
        } else if (index == activeIndex) {
            activeIndex = index.coerceAtMost(tabs.size - 1)
        }
        for (i in tabs.indices) tabs[i].visibility = if (i == activeIndex) View.VISIBLE else View.GONE
        refreshActiveTabUi()
        // v2.1.6: 닫은 탭을 빼고 다시 적어 둡니다.
        saveTabSession()
    }

    /**
     * 탭 바꾸기 창 (v2.0.0, 요청 10).
     *
     * v1.9.0 까지는 글자 목록이었습니다. 이제는 삼성 인터넷처럼 탭마다 그 화면을 작은 그림으로
     * 보여 주는 카드 격자입니다. 휴대폰은 2열, 태블릿(600dp 이상)은 4열이고, 지금 탭은
     * 강조색 테두리로 구분합니다. 카드 오른쪽 위 ✕ 로 닫고, 아래 ＋ 새 탭으로 하나 더 엽니다.
     */
    private fun showTabSwitcher() {
        if (isFinishing || isDestroyed) return
        hidePeek()
        captureThumbnail(activeTabOrNull())

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val columns = if (resources.configuration.screenWidthDp >= 600) 4 else 2

        var row: LinearLayout? = null
        for ((index, tab) in tabs.withIndex()) {
            if (index % columns == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                }
                body.addView(row)
            }
            row?.addView(tabCard(index, tab, columns))
        }
        // 마지막 줄을 카드 수에 맞춰 빈 칸으로 메워, 카드 폭이 위 줄과 같게 합니다.
        val rest = tabs.size % columns
        if (rest != 0) {
            for (i in rest until columns) {
                row?.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                        leftMargin = dp(4)
                        rightMargin = dp(4)
                    }
                })
            }
        }

        body.addView(TextView(this).apply {
            text = "＋ 새 탭"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(accent)
            background = Skin.stroked(pillBg, Skin.divider(this@MainActivity), 14, this@MainActivity)
            setPadding(0, dp(11), 0, dp(11))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
                topMargin = dp(6)
            }
            setOnClickListener {
                try {
                    tabSwitcherDialog?.dismiss()
                } catch (t: Throwable) {
                }
                openNewTab()
            }
        })

        tabSwitcherDialog = trackModal(
            "tabs",
            Dialogs.show(
                this,
                "탭 " + tabs.size + "개",
                body,
                listOf(DlgButton("닫기", DlgButton.Role.PRIMARY)),
                maxHeightFraction = 0.8f
            )
        )
    }

    /** 탭 하나를 카드(그림 + 제목 + ✕)로 그립니다. */
    private fun tabCard(index: Int, tab: ShieldWebView, columns: Int): View {
        val active = index == activeIndex
        val home = isTabHome(tab)
        val title = tab.title?.takeIf { it.isNotBlank() } ?: if (home) "첫 화면" else "새 탭"
        val thumbHeight = if (columns >= 4) dp(150) else dp(122)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
                topMargin = dp(3)
                bottomMargin = dp(4)
            }
        }

        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, thumbHeight)
            background = if (active) {
                Skin.stroked(Skin.pill(this@MainActivity), accent, 13, this@MainActivity)
            } else {
                Skin.stroked(Skin.pill(this@MainActivity), Skin.divider(this@MainActivity), 13, this@MainActivity)
            }
            clipToOutline = true
        }

        val shot = tab.thumbnail
        if (shot != null) {
            frame.addView(android.widget.ImageView(this).apply {
                setImageBitmap(shot)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            })
        } else {
            // 아직 그림이 없는 탭(방금 연 탭·홈)은 제목 첫 글자와 🌐 로 채웁니다.
            val placeholder = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            placeholder.addView(TextView(this).apply {
                text = if (home) "🏠" else "🌐"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(muted)
            })
            placeholder.addView(TextView(this).apply {
                text = title.take(12)
                textSize = 10.5f
                gravity = Gravity.CENTER
                setTextColor(muted)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            frame.addView(placeholder)
        }

        // 카드 오른쪽 위 동그로운 ✕ (누르면 그 탭을 닫습니다).
        frame.addView(TextView(this).apply {
            text = "✕"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(0xAA1B2130.toInt(), dp(11))
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
                rightMargin = dp(4)
                topMargin = dp(4)
            }
            isClickable = true
            setOnClickListener {
                try {
                    tabSwitcherDialog?.dismiss()
                } catch (t: Throwable) {
                }
                closeTab(index)
                // 하나 닫은 뒤에도 격자를 이어서 보여 주어 여러 탭을 연달아 닫을 수 있게 합니다.
                // v2.2.1: 이 코드는 TextView 의 apply 블록 안이라 `handler` 가 View.getHandler() 로
                // 잡힙니다. 창을 닫으며 뷰가 떨어져 나가면 null 이 되어 앱이 꺼졌습니다.
                this@MainActivity.handler.postDelayed({ if (!isFinishing && !isDestroyed) showTabSwitcher() }, 200)
            }
        })

        frame.setOnClickListener {
            try {
                tabSwitcherDialog?.dismiss()
            } catch (t: Throwable) {
            }
            switchTab(index)
        }
        card.addView(frame)

        card.addView(TextView(this).apply {
            text = (if (active) "● " else "") + title
            textSize = 11.5f
            setTypeface(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (active) accent else ink)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), dp(5), dp(2), 0)
        })
        return card
    }

    private fun isTabHome(tab: ShieldWebView): Boolean {
        val url = tab.url ?: ""
        return url.isBlank() || url.startsWith(START_ORIGIN) || url.startsWith("data:")
    }

    /** 화면을 다시 만들 때(회전·테마 변경) 열려 있던 탭 주소를 되살립니다. */
    private fun restoreTabs(state: Bundle) {
        val raw = try {
            state.getString("tab_urls") ?: ""
        } catch (t: Throwable) {
            ""
        }
        if (raw.isBlank()) return
        val urls = try {
            JSONArray(raw)
        } catch (t: Throwable) {
            return
        }
        if (urls.length() <= 1) return
        val wantedActive = state.getInt("tab_active", 0)
        for (i in 1 until urls.length()) {
            if (tabs.size >= MAX_TABS) break
            val tab = createTab(visible = false)
            // 지금 탭은 위에서 saveState 로 복원되므로 주소를 또 불러오지 않습니다.
            if (i == wantedActive) continue
            val url = urls.optString(i)
            if (url.isNotBlank() && !url.startsWith("data:")) {
                if (url.startsWith(START_ORIGIN)) {
                    tab.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
                } else {
                    tab.loadUrl(url)
                }
            }
        }
        if (wantedActive in tabs.indices) {
            tabs[activeIndex].visibility = View.GONE
            activeIndex = wantedActive
            tabs[activeIndex].visibility = View.VISIBLE
            refreshActiveTabUi()
        }
    }

    // ---------------------------------------------------------------- 탭 기억 (v2.1.6, 요청 1)

    /**
     * 지금 열려 있는 탭(주소·제목·고른 탭 번호)을 SharedPreferences 에 JSON 으로 적어 둡니다.
     *
     * 탭을 더하거나 닫을 때, 탭을 바꿀 때, 페이지가 열릴 때, 앱이 화면에서 내려갈 때마다 불립니다.
     * 앱을 완전히 껐다 켜거나 새 버전 APK 를 덮어 설치해도(패키지 데이터는 그대로이므로)
     * 다음에 열 때 [restoreTabSession] 이 이 기록을 그대로 되살립니다.
     */
    private fun saveTabSession() {
        try {
            if (tabs.isEmpty()) return
            val array = JSONArray()
            for (tab in tabs) {
                val url = (tab.url ?: "").ifBlank { tabUrls[tab] ?: "" }
                array.put(
                    JSONObject().apply {
                        put("url", url)
                        put("title", tabTitles[tab] ?: "")
                    }
                )
            }
            val root = JSONObject().apply {
                put("tabs", array)
                put("active", activeIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)))
                put("at", System.currentTimeMillis())
            }
            prefs.edit().putString(TAB_SESSION_KEY, root.toString()).apply()
        } catch (t: Throwable) {
        }
    }

    /**
     * 지난번에 열어 둔 탭을 되살립니다. 되살릴 것이 없으면 false (그때는 첫 화면을 그립니다).
     * 첫 화면만 하나 있던 경우는 굳이 되살리지 않고 새 첫 화면을 그립니다.
     */
    private fun restoreTabSession(): Boolean {
        val raw = try {
            prefs.getString(TAB_SESSION_KEY, null)
        } catch (t: Throwable) {
            null
        } ?: return false

        val urls = ArrayList<String>()
        val titles = ArrayList<String>()
        var wantedActive = 0
        try {
            val root = JSONObject(raw)
            val array = root.optJSONArray("tabs") ?: return false
            for (i in 0 until array.length()) {
                val row = array.optJSONObject(i) ?: continue
                val url = row.optString("url")
                if (url.isBlank() || url.startsWith("data:")) continue
                urls.add(url)
                titles.add(row.optString("title"))
            }
            wantedActive = root.optInt("active", 0)
        } catch (t: Throwable) {
            return false
        }
        if (urls.isEmpty()) return false
        if (urls.size == 1 && isHomeUrl(urls[0])) return false
        if (urls.size == 1 && urls[0].isBlank()) return false

        for ((index, url) in urls.withIndex()) {
            if (index >= MAX_TABS) break
            val tab = if (index == 0) {
                activeTabOrNull() ?: continue
            } else {
                if (tabs.size >= MAX_TABS) break
                createTab(visible = false)
            }
            tabTitles[tab] = titles.getOrElse(index) { "" }
            loadTabUrl(tab, url)
        }
        val target = wantedActive.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        for (i in tabs.indices) tabs[i].visibility = if (i == target) View.VISIBLE else View.GONE
        activeIndex = target
        refreshActiveTabUi()
        return true
    }

    /** 되살린 탭의 주소를 엽니다. 첫 화면 주소면 앱 안 HTML 을 다시 그립니다. */
    private fun loadTabUrl(tab: ShieldWebView, url: String) {
        if (isHomeUrl(url)) {
            tab.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
        } else {
            tab.loadUrl(url)
        }
    }

    private fun isHomeUrl(url: String): Boolean =
        url.isBlank() || url.startsWith(START_ORIGIN) || url.startsWith("data:")


    /**
     * 테마에 맞춰 WebView 배경과 다크모드를 맞춥니다 (v1.6.0).
     * 최신 WebView 는 알고리즘 다크모드(색을 알아서 어둡게), 그 전 것은 FORCE_DARK 를 씁니다.
     */
    private fun applyWebTheme() {
        val dark = Skin.dark(this)
        // v2.3.0 (요구사항 3): 밝은 테마에서는 하단 내비게이션 바(뒤로·홈) 아이콘을 **어둗게**
        // 그려야 보입니다. 테마를 바꾸거나 화면을 다시 만들 때마다 같이 맞춥니다.
        applySystemBars()
        try {
            webView.setBackgroundColor(if (dark) 0xFF0F1218.toInt() else Color.WHITE)
        } catch (t: Throwable) {
        }
        try {
            val settings = webView.settings
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, dark)
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                WebSettingsCompat.setForceDark(
                    settings,
                    if (dark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
                )
            }
        } catch (t: Throwable) {
        }
    }

    /**
     * v2.3.0 (요구사항 3): 상태바·하단 내비게이션 바의 글자/아이콘 색을 배경에 맞춥니다.
     *
     * v2.2.5 까지는 밝은 테마에서도 시스템이 **흰 아이콘**을 그려, 연한 회색 바 위에서
     * 뒤로·홈 단추가 거의 보이지 않았습니다. (다크모드에서도 같은 일이 반대 방향으로 생길 수
     * 있어 두 경우를 모두 맞춥니다.)
     *  - 밝은 테마 → 바 배경을 밝게, 아이콘을 어둗게 (isAppearanceLight* = true)
     *  - 어두운 테마 → 바 배경을 어둗게, 아이콘을 밝게 (false)
     * Android 10+ 의 자동 대비 음영(contrast scrim)은 두지 않아, 바 색이 제각기 변하지 않습니다.
     */
    private fun applySystemBars() {
        val dark = Skin.dark(this)
        try {
            window.statusBarColor = barBg
            window.navigationBarColor = barBgSoft
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        } catch (t: Throwable) {
        }
    }

    private inner class BrowserClient : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            // v2.3.4 (사용자 실기기 크래시 1): 이 함수는 Chromium 이 백그라운드 스레드(ThreadPoolForeg)
            // 에서 부릅니다. 여기서 WebView 메서드(getUrl 등)를 부르면 Android 17 에서
            // `RuntimeException: A WebView method was called on thread 'ThreadPoolForeg'` 로 앱이 죽습니다.
            // 판단에 필요한 값은 화면 쪽이 적어 둔 스레드 안전한 사본만 쓰고, 그래도 무슨 일이
            // 생기면 페이지가 평소처럼 열리도록 한 번 더 감싸 둡니다.
            return try {
                interceptRequest(view, request)
            } catch (t: Throwable) {
                null
            }
        }

        /**
         * [shouldInterceptRequest] 의 본체.
         * **이 안에서는 WebView 메서드를 절대 부르지 않습니다** (v2.3.4).
         */
        private fun interceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            if (request == null) return null
            val url = request.url?.toString() ?: return null
            // v2.3.0 (공통 요구사항 1): 외부 인터넷 연결이 꺼져 있으면 밖으로 나가는 요청을
            // 하나도 내보내지 않습니다. 앱 안 첫 화면·글꼴(assetLoader)만 그대로 통과합니다.
            if (!NetGate.allowed(this@MainActivity) && !NetGate.canOpenWeb(this@MainActivity, url)) {
                if (request.isForMainFrame) {
                    val html = NetGate.blockedPageHtml(Skin.dark(this@MainActivity))
                    return WebResourceResponse(
                        "text/html", "utf-8", 200, "OK",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
                    )
                }
                return blockedResponse()
            }
            val method = try {
                request.method ?: "GET"
            } catch (t: Throwable) {
                "GET"
            }
            // 글꼴 파일은 앱 안 assets / filesDir 에서 https 주소로 내줍니다(웹페이지 @font-face 용).
            // v1.7.0: 외부 사이트(m.pann.nate.com 등)가 이 글꼴을 받아 쓰려면 응답에
            // Access-Control-Allow-Origin 이 있어야 합니다. 없으면 Chromium 이 글꼴을 버립니다.
            if (url.startsWith(ASSET_ORIGIN)) {
                if (method.equals("OPTIONS", true)) return corsEmptyResponse()
                val downloaded = downloadedFontResponse(url)
                if (downloaded != null) return downloaded
                try {
                    val asset = assetLoader.shouldInterceptRequest(request.url)
                    if (asset != null) return withCors(asset)
                } catch (t: Throwable) {
                }
            }
            // yadongkorea21 계열의 자체 광고: 목록을 빈 배열로 돌려주고 배너 그림을 막습니다.
            if (adBlockOn && AdBlocker.isYadongAdsJson(url)) {
                countBlocked("ad")
                return emptyAdsResponse()
            }
            if (adBlockOn && AdBlocker.isYadongAdAsset(url)) {
                countBlocked("ad")
                return blockedResponse()
            }
            // v2.3.4: 유튜브 광고 차단은 HTML 을 다시 받아 고치던 방식을 걷어 냈습니다
            // (사용자 지시). 이제 문서가 시작되는 0ms 에 [Scripts.YOUTUBE_AD_HOOK] 를 걸어
            // 광고 정보를 지우므로, 여기서는 요청을 가로채지 않습니다(페이지가 빠르게 열림).
            val youtubeAdsAllowed = !ytAdBlockOn &&
                (isYouTubeRequestPage(request) || AdBlocker.isYouTubeAdServer(url))
            if (AdBlocker.isBlocked(url, adBlockOn, keepYouTubeAds = youtubeAdsAllowed)) {
                countBlocked("ad")
                return blockedResponse()
            }
            if (ytAdBlockOn && AdBlocker.isYouTubeAd(url)) {
                countBlocked("ad")
                return blockedResponse()
            }
            // v2.3.4: (예전에 있던 유튜브 HTML 재요청·재작성 통로는 이 자리에서 걷어 냈습니다.)
            if (adBlockOn && isActiveView(view)) {
                val genAtRequest = (view as? ShieldWebView)?.pageGen ?: 0L
                if (VideoRegistry.detectNetwork(url) && isStillCurrent(view, genAtRequest)) {
                    handler.post { if (isStillCurrent(view, genAtRequest)) updateDownloadButton() }
                }
            }
            // Playlists that carry no ".m3u8" in their address are checked by content.
            val genNow = (view as? ShieldWebView)?.pageGen ?: 0L
            StreamProbe.maybeProbe(
                request,
                pageUrl,
                userAgentString,
                genNow,
                { gen -> isStillCurrent(view, gen) },
                { target -> CookieManager.getInstance().getCookie(target) }
            ) {
                handler.post { updateDownloadButton() }
            }
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            if (request == null) return false
            return handleNavigation(request)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            // v2.0.0 (요청 9): 이 탭의 페이지 세대 번호를 올려, 늦게 도착한 이전 페이지의
            // 영상 감지 결과가 지금 페이지에 섞이지 않게 합니다.
            (view as? ShieldWebView)?.let {
                it.pageGen = it.pageGen + 1
                // v2.1.6: 로딩이 끝나기 전에도 탭 주소를 기억해 둡니다(탭 복원용).
                if (!url.isNullOrBlank()) tabUrls[it] = url
            }
            // v2.2.3 (요구사항 2): 유튜브 광고 0초. 유튜브 스크립트가 재생 정보를 받아 가기
            // 전에 문을 잠급니다(fetch·XMLHttpRequest·JSON.parse·ytInitialPlayerResponse). 배경 탭에도
            // 넣어야 탭을 바꿔 바로 재생할 때도 광고가 붙지 않으므로 아래 isActiveView 검사보다
            // 앞에 둡니다.
            // v2.3.4: 새 페이지로 가면 세로 영상 바를 곧바로 닫습니다(2초 기다리지 않게).
            hidePortraitVideoBar()
            if (ytAdBlockOn && view != null && url != null &&
                AdBlocker.isYouTubeHost(AdBlocker.hostOfUrl(url))
            ) {
                try {
                    // v2.3.4 (사용자 지시): 유튜브 스크립트보다 먼저(0ms) 걸어 광고 정보를 지웁니다.
                    // 문서 시작 스크립트를 지원하는 WebView 에서는 이미 걸려 있으므로,
                    // 지원하지 않는 기기에서만 여기서 예전처럼 넣습니다.
                    if (!ytDocumentStartSupported()) {
                        view.evaluateJavascript(Scripts.YOUTUBE_AD_HOOK, null)
                    }
                    // v2.2.4 (요구사항 3): 광고 숨김 CSS 를 첫 페인트 전에 심습니다.
                    // (문서 시작 스크립트로도 넣지만, 목록·배너가 나중에 그려질 때를 대비합니다.)
                    view.evaluateJavascript(Scripts.YOUTUBE_EARLY_STYLE, null)
                    // v2.3.1 (요구사항 2): 첫 영상에서 광고가 "잠깐 멈춰 있다 넘어가던" 문제.
                    // 예전에는 광고를 끝으로 밀어 넘기는 감시(tick)가 onPageFinished 뒤에야 시작돼,
                    // 로딩 중 먼저 물려 들어온 광고가 멈칫했습니다. 이제 문서가 만들어진 직후
                    // (120ms)부터 감시를 켭니다. 스크립트 안의 __csYtBooted 잠금장치 덕에
                    // onPageFinished 에서 다시 넣어도 두 번 돌지 않습니다.
                    val bootView = view
                    val bootGen = (view as? ShieldWebView)?.pageGen ?: 0L
                    view.postDelayed({
                        try {
                            if (!isStillCurrent(bootView, bootGen)) return@postDelayed
                            if (!ytAdBlockOn || !NetGate.allowed(this@MainActivity)) return@postDelayed
                            bootView.evaluateJavascript(Scripts.youtube(backgroundPlayOn), null)
                        } catch (t: Throwable) {
                        }
                    }, 120L)
                } catch (t: Throwable) {
                }
            }
            // 새 페이지로 가면 주소창·하단 바를 다시 보여 주고, 감지해 둔 영상을 비웁니다.
            if (isActiveView(view)) {
                showBars()
            }
            // 배경 탭은 화면(주소창·번역 단추·보안 표시)을 건드리지 않습니다 (v1.8.0).
            if (!isActiveView(view)) return
            // v2.2.2 (요구사항 5): 영상만 크게 보던 중 다른 페이지로 가면 그 화면을 걷어냅니다.
            if (cinemaMode) exitCinemaMode()
            pageUrl = url ?: ""
            updateSecurityIcon(pageUrl)
            // 광고 문(gate) 스크립트보다 먼저 "광고 봤음" 표시를 심어 둡니다.
            applyYadongGateCookie(pageUrl)
            stopReadingQuietly()
            clearDetectedMedia()
            translated = false
            translating = false
            updateTranslateButton()
            // v2.3.0: 유튜브 페이지로 들어가면 ☰ 대기열 단추를 바로 보여 줍니다.
            updateYtQueueButton()
            applyTextZoom()
            if (!urlBar.hasFocus()) {
                urlBar.setText(
                    when {
                        pageUrl.startsWith("data:") -> ""
                        pageUrl.startsWith(START_ORIGIN) -> ""
                        else -> compactUrl(pageUrl)
                    }
                )
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (!isActiveView(view)) {
                // 배경 탭에도 스크립트를 넣어 두면, 탭을 바꿔 바로 쓰면 됩니다.
                if (view != null) injectScripts(view)
                saveTabSession()
                return
            }
            if (!url.isNullOrBlank()) pageUrl = url
            updateSecurityIcon(pageUrl)
            injectScripts()
            rememberVisit(view?.title)
            // v2.3.0: 유튜브 페이지인지·담긴 개수가 바뀌었는지에 맞춰 ☰ 단추를 갱신합니다.
            updateYtQueueButton()
            // v2.1.6: 페이지가 열릴 때마다 지금 탭 주소를 적어 둡니다.
            saveTabSession()
            applyYadongGateCookie(pageUrl)
        }

        /**
         * 한 페이지 안에서 주소만 바뀌는 이동(history.pushState / 리다이렉트)에서도
         * 감지해 둔 영상 목록을 바로 비웁니다 (v1.6.0, 요청 15).
         */
        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            // v2.1.6: 한 페이지 안에서 주소만 바뀐 경우도 탭 복원용으로 기억합니다.
            try {
                val tab = view as? ShieldWebView
                if (tab != null && !url.isNullOrBlank()) tabUrls[tab] = url
            } catch (t: Throwable) {
            }
            if (!isActiveView(view)) return
            if (url.isNullOrBlank() || isReload) return
            if (url == pageUrl) return
            // 한 페이지 안에서 주소만 바꾼 이동도 새 페이지로 보고 세대 번호를 올립니다 (요청 9).
            (view as? ShieldWebView)?.let { it.pageGen = it.pageGen + 1 }
            pageUrl = url
            clearDetectedMedia()
            updateSecurityIcon(pageUrl)
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            super.onReceivedError(view, request, error)
            if (request == null || !request.isForMainFrame) return
            if (!isActiveView(view)) return
            // v2.3.4 (사용자 지시): 앱이 유튜브 HTML 을 대신 받아 고치던 방식을 걷어 냈으므로,
            // 화면이 안 뜰 때 HTML 손질을 잠시 끄고 다시 불러오던 처리도 함께 없앴습니다.
            fallBackToHttp(request.url?.toString() ?: "")
        }

        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
            val url = error?.url ?: ""
            val host = AdBlocker.hostOfUrl(url)
            // An https:// we only tried because of HTTPS-우선 연결: retry once over http://.
            if (host.isNotEmpty() && httpsUpgradedHosts.contains(host)) {
                handler?.cancel()
                fallBackToHttp(url)
                return
            }
            handler?.cancel()
            toast("이 사이트의 보안 인증서에 문제가 있어 연결을 막았어요")
        }
    }

    private inner class ChromeClient : WebChromeClient() {

        override fun onReceivedTitle(view: WebView?, title: String?) {
            super.onReceivedTitle(view, title)
            // v2.1.6: 탭별 제목을 기억해 탭 복원과 🕒 최근 영상 기록에 씁니다.
            try {
                val tab = view as? ShieldWebView
                if (tab != null && !title.isNullOrBlank()) tabTitles[tab] = title
            } catch (t: Throwable) {
            }
            if (!isActiveView(view)) {
                saveTabSession()
                return
            }
            retitleVisit(title)
        }

        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
            countBlocked("popup")
            return false
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            if (!isActiveView(view)) return
            progressBar.progress = newProgress
            progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            // A browser does not need camera/mic for this app's purpose; deny quietly.
            try {
                request.deny()
            } catch (t: Throwable) {
            }
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view == null || callback == null) return
            if (customView != null) {
                callback.onCustomViewHidden()
                return
            }
            customView = view
            customViewCallback = callback

            // 영상 위에 손가락 두 개로 확대(최대 5배)·한 손가락 이동을 얹습니다.
            // v2.1.7 (요구사항 5): 구석의 `꽉찬화면` 단추는 없앴습니다.
            val holder = FullscreenHolder(this@MainActivity)
            holder.setBackgroundColor(Color.BLACK)
            holder.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            // v2.1.7 (요구사항 5): 구석의 `⛶ 꽉찬화면` 단추 없이 두 손가락만으로 배율을 바꿉니다.
            // v2.1.3 (요청 6): 재생 초반에 뜨는 넷플릭스 스타일 `오프닝 건너뛰기` 단추.
            holder.addView(fullscreenSkipButton())
            // v2.1.8 (요구사항 5): 전체화면 안에서 바로 누르는 🔴 포커스 녹화 단추.
            // v2.3.0 (요구사항 15): 처음에는 숨겨 두고, 영상을 톡 눌러 컨트롤이 나올 때만 보입니다.
            holder.addView(fullscreenRecordButton())
            // v2.3.0 (요구사항 13·14): 테두리를 도는 빛과 좌우 밝기·볼륨 막대.
            holder.addView(LightningBorder(this@MainActivity).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                isClickable = false
                isFocusable = false
                tag = "lightning"
            })
            // v2.3.0 (요구사항 14): 왼쪽 끝 = 밝기, 오른쪽 끝 = 볼륨 세로 막대.
            // v2.3.1: layoutParams 를 새로 만들 때 gravity 를 **그 안에** 넣습니다.
            // (예전에는 place() 로 gravity 를 준 뒤 바로 새 LayoutParams 로 덮어써, 오른쪽 볼륨
            //  게이지가 기본값(왼쪽)으로 붙어 왼쪽에 나타났습니다.)
            holder.addView(edgeGauge(this@MainActivity, Gravity.START or Gravity.CENTER_VERTICAL, 92, 92, 2).apply {
                tag = "gauge_left"
            })
            holder.addView(edgeGauge(this@MainActivity, Gravity.END or Gravity.CENTER_VERTICAL, 92, 92, 2).apply {
                tag = "gauge_right"
            })
            holder.bindVideo(view)
            fullscreenHolder = holder
            // v2.3.4: 전체 화면에서는 세로 영상 바를 보이지 않게 합니다.
            hidePortraitVideoBar()
            contentHolder.addView(
                holder,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            // v2.1.8 (요구사항 4): 전체화면도 살짝 흐리게 떠오르게 합니다.
            Pop.fadeIn(holder, 200L)
            // v1.8.0: 전체 화면에서 바꿀 수 있는 밝기를, 나갈 때 되돌리기 위해 기억해 둡니다.
            try {
                savedScreenBrightness = window.attributes.screenBrightness
            } catch (t: Throwable) {
            }
            topBar.visibility = View.GONE
            bottomBar.visibility = View.GONE
            progressBar.visibility = View.GONE
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            enterImmersive()
            // v2.1.3: 영상 위치·재생 여부를 1초마다 확인해 오프닝 건너뛰기 단추를 띄웁니다.
            startFullscreenWatch()
            // v2.1.6 (요청 2): 웹 전체 화면으로 본 영상의 페이지를 🕒 최근 본 영상에 적어 둡니다.
            recordFullscreenWebVideo()
            // v2.1.8 (요구사항 4): 가로로 보다가 세로로 돌리면 웹 화면으로 돌아오게 지켜봅니다.
            startRotationWatch()
        }

        override fun onHideCustomView() {
            exitFullscreen()
        }
    }

    /**
     * v2.1.6 (요청 2): 웹 전체 화면으로 본 영상을 🕒 최근 본 영상에 적습니다.
     * 영상 자체의 주소는 잡기 어려우므로, 그 영상이 있던 **페이지의 제목과 주소**를 남기고
     * 🕒 목록에서 누르면 그 페이지로 갑니다.
     */
    private fun recordFullscreenWebVideo() {
        try {
            val tab = activeTabOrNull()
            val url = pageUrl.ifBlank { tab?.url ?: "" }
            if (url.isBlank()) return
            val known = if (tab != null) tabTitles[tab] else null
            val title = known?.trim()?.takeIf { it.isNotEmpty() }
                ?: tab?.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: compactUrl(url)
            RecentVideos.addWeb(this, title, url)
        } catch (t: Throwable) {
        }
    }

    /**
     * 🕒 최근 본 영상에서 웹 영상을 골랐을 때 (v2.1.6).
     * 탐색기는 이미 닫혀 있고, 지금 첫 화면을 보고 있으면 그 탭에서, 다른 페이지를 보고 있으면
     * 보던 페이지를 잃지 않도록 새 탭에서 그 주소를 엽니다.
     */
    private fun openRecentWebVideo(url: String) {
        if (url.isBlank()) return
        handler.post {
            if (isFinishing || isDestroyed) return@post
            try {
                hideQuickPanel()
                if (isHomePage()) {
                    webView.loadUrl(url)
                } else {
                    openNewTab(url)
                }
            } catch (t: Throwable) {
                toast("페이지를 열지 못했어요")
            }
        }
    }

    /** 전체 화면에 들어갈 때 저장해 둔 창 색·컷아웃 설정 (v1.7.0). */
    private var savedNavBarColor = 0
    private var savedStatusBarColor = 0
    private var savedCutoutMode = 0

    // ---------------------------------------------------------------- 방향 감지 (v2.1.8 → v2.2.2)

    /** 가로 → 세로 전환에서만 전체화면을 빠져나오는 규칙. */
    private val rotationGuard = FullscreenRotationGuard()

    /** v2.2.2 (요구사항 5): 세로 → 가로 전환에서 재생 중인 영상을 전체화면에 넣는 규칙. */
    private val rotateToFullscreenGuard = RotateToFullscreenGuard()

    private var orientationListener: OrientationEventListener? = null
    private var lastOrientationDegrees = 0

    /** v2.2.2 (요구사항 5): 페이지가 전체화면을 거절했을 때 영상만 크게 보는 중인지. */
    private var cinemaMode = false

    /** v2.2.2: 앱의 바·몰입 모드를 실제로 바꿔 두었는지 (바꾸지 않았으면 되돌리지도 않습니다). */
    private var cinemaChromeShown = false
    private var cinemaExitButton: TextView? = null

    /** v2.3.2: 시네아 모드에 들어가기 전의 창 바탕 (되돌릴 때 씁니다). */
    private var cinemaSavedDecorBg: android.graphics.drawable.Drawable? = null
    private var cinemaSavedCutout: Int? = null

    /** 세로가 된 뒤 1.0초가 지나도 그대로인지 마지막으로 확인하는 일. */
    private val rotationExitCheck = Runnable {
        if (fullscreenHolder == null) return@Runnable
        if (rotationGuard.confirm(lastOrientationDegrees)) {
            toast("세로로 돌려서 웹 화면으로 돌아왔어요")
            exitFullscreen()
        }
    }

    /** v2.2.2 (요구사항 5): 가로가 된 뒤 1.0초가 지나도 가로면 영상을 전체화면에 넣습니다. */
    private val rotateEnterFullscreenCheck = Runnable {
        if (fullscreenHolder != null || customView != null || cinemaMode) return@Runnable
        if (!rotateToFullscreenGuard.confirm(lastOrientationDegrees)) return@Runnable
        enterFullscreenForRotatedVideo()
    }

    /**
     * 화면 방향을 지켜보는 리스너 하나를 만들어(없으면) 켭니다 (v2.1.8 → v2.2.2).
     *
     * 전체화면일 때는 "가로 → 세로"로 빠져나오기, 아닐 때는 "세로 → 가로"로 재생 중인 영상을
     * 전체화면에 넣기를 맡습니다. 두 규칙 모두 데드존을 무시하고 1.0초 안정화를 거칩니다.
     */
    private fun watchOrientation() {
        val listener = orientationListener ?: object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                lastOrientationDegrees = orientation
                if (fullscreenHolder != null) {
                    when (rotationGuard.onOrientation(orientation)) {
                        FullscreenRotationGuard.Action.SCHEDULE_EXIT -> {
                            handler.removeCallbacks(rotationExitCheck)
                            handler.postDelayed(
                                rotationExitCheck,
                                FullscreenRotationGuard.CONFIRM_DELAY_MS
                            )
                        }
                        FullscreenRotationGuard.Action.CANCEL_EXIT ->
                            handler.removeCallbacks(rotationExitCheck)
                        else -> {
                        }
                    }
                    return
                }
                // 영상만 크게 보던 중 세로로 돌리면 원래 화면으로 돌아옵니다.
                if (cinemaMode) {
                    if (FullscreenRotationGuard.isPortrait(orientation)) {
                        handler.postDelayed({ exitCinemaMode() }, 120L)
                    }
                    return
                }
                when (rotateToFullscreenGuard.onOrientation(orientation)) {
                    RotateToFullscreenGuard.Action.SCHEDULE_ENTER -> {
                        handler.removeCallbacks(rotateEnterFullscreenCheck)
                        handler.postDelayed(
                            rotateEnterFullscreenCheck,
                            FullscreenRotationGuard.CONFIRM_DELAY_MS
                        )
                    }
                    RotateToFullscreenGuard.Action.CANCEL_ENTER ->
                        handler.removeCallbacks(rotateEnterFullscreenCheck)
                    else -> {
                    }
                }
            }
        }.also { orientationListener = it }
        try {
            if (listener.canDetectOrientation()) listener.enable()
        } catch (t: Throwable) {
        }
    }

    /**
     * 전체화면 동안 화면 방향을 지켜봅니다 (v2.1.8, 요구사항 4).
     * 처음부터 세로로 켠 영상은 그대로 두고, **가로를 본 뒤 세로로 돌릴 때만** 빠져나옵니다.
     */
    private fun startRotationWatch() {
        rotationGuard.start()
        // 전체화면 동안에는 세로 → 가로 자동 전체화면을 청하지 않습니다.
        rotateToFullscreenGuard.stop()
        handler.removeCallbacks(rotateEnterFullscreenCheck)
        watchOrientation()
    }

    /** 전체화면을 나가면 방향 감지를 멈춥니다(웹 화면에서는 세로 → 가로만 지켜봅니다). */
    private fun stopRotationWatch() {
        rotationGuard.stop()
        rotateToFullscreenGuard.start()
        handler.removeCallbacks(rotationExitCheck)
        // 리스너는 웹 화면에서도 세로 → 가로를 지켜봐야 하므로 그대로 둡니다
        // (앱이 뒤로 가면 onPause 에서 끕니다).
        watchOrientation()
    }

    // ---------------------------------------------------------------- 돌려서 전체화면 (v2.2.2)

    /**
     * v2.2.2 (요구사항 5): 세로로 보다가 가로로 돌렸을 때 재생 중인 영상을 전체화면에 넣습니다.
     *
     * 페이지에 전체화면을 청하고(`<video>.requestFullscreen`), 사이트가 받아 주면
     * [onShowCustomView] 로 들어와 지금까지의 전체화면 기능(두 번 톡 ±10초·핀치·회전 복귀)을
     * 그대로 씁니다.
     *
     * v2.3.3 (사용자 지시): 사이트가 전체화면을 거절하거나 브라우저가 막으면 **아무것도 하지
     * 않습니다**. 예전에는 대신 시네아 모드(영상만 화면에 고정)로 띄웠는데, 돌리기만 해도
     * 앱 화면이 제멋대로 바뀌어 불편하다는 지적에 따라 그 폴백을 걷어 냈습니다.
     */
    private fun enterFullscreenForRotatedVideo() {
        if (fullscreenHolder != null || customView != null || cinemaMode) return
        if (isHomePage()) return
        val tab = activeTabOrNull() ?: return
        try {
            tab.evaluateJavascript(Scripts.AUTO_FULLSCREEN) { raw ->
                when (decodeJsString(raw)) {
                    // v2.3.2: 지금 유튜브 광고가 재생 중이면 광고를 키우지 않고,
                    // 본 영상이 시작된 뒤 다시 시도합니다(최대 몇 초).
                    "A" -> scheduleCinemaAfterAd()
                    // v2.3.3: 사이트 전체화면이 열렸으면(onShowCustomView 가 처리) 더 할 일이 없고,
                    // 거절·차단이면 아무것도 하지 않습니다(시네아 모드 폴백 제거).
                    else -> {
                    }
                }
            }
        } catch (t: Throwable) {
        }
    }

    /** 광고 뒤 본 영상이 시작되기를 기다렸다가 전체화면·시네아 모드를 다시 시도합니다 (v2.3.2). */
    private var cinemaAdRetries = 0

    private val cinemaAdRetry = Runnable {
        if (fullscreenHolder != null || customView != null || cinemaMode) {
            cinemaAdRetries = 0
            return@Runnable
        }
        // 가로 상태가 아니게 되었으면 그만둡니다.
        val landscape = try {
            resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        } catch (t: Throwable) {
            false
        }
        if (!landscape) {
            cinemaAdRetries = 0
            return@Runnable
        }
        enterFullscreenForRotatedVideo()
    }

    private fun scheduleCinemaAfterAd() {
        if (cinemaAdRetries >= CINEMA_AD_RETRIES) {
            cinemaAdRetries = 0
            return
        }
        cinemaAdRetries++
        handler.removeCallbacks(cinemaAdRetry)
        handler.postDelayed(cinemaAdRetry, CINEMA_AD_RETRY_MS)
    }

    /**
     * 사이트가 전체화면을 거절했을 때의 대신 방법 (v2.2.2, 요구사항 5).
     * 재생 중인 영상만 화면에 고정해 꽉 차게 보여 주고, 오른쪽 위 ✕ 나 세로로 돌리기로
     * 원래 화면으로 돌아옵니다.
     */
    private fun enterCinemaMode() {
        if (cinemaMode) return
        val tab = activeTabOrNull() ?: return
        cinemaMode = true
        try {
            tab.evaluateJavascript(Scripts.CINEMA_FILL) { raw ->
                when (decodeJsString(raw)) {
                    // v2.3.2 (시네아 모드 수정 3): 아직 광고가 재생 중이면 광고를 키우지 않고,
                    // 본 영상이 시작된 뒤 다시 시도합니다.
                    "A" -> {
                        cinemaMode = false
                        scheduleCinemaAfterAd()
                    }
                    "C" -> showCinemaChrome()
                    else -> {
                        // 페이지에서 영상을 잡지 못했습니다 (v2.3.5: 화면은 그대로 두고 이유를 알려 줍니다).
                        exitCinemaMode()
                        toast("이 페이지에서는 꽉 찬 화면으로 띄울 영상을 찾지 못했어요")
                        restorePortraitBarAfterFailure()
                    }
                }
            }
        } catch (t: Throwable) {
            exitCinemaMode()
        }
    }

    /**
     * v2.3.2 (시네아 모드 수정 1): 시네아 모드 동안 화면 바탕을 검게 칠해, 노치·홀·시스템 바
     * 자리로 흰 바탕이 비치지 않게 합니다. 원래 바탕색은 [restoreCinemaBackdrop] 이 되돌립니다.
     */
    private fun applyCinemaBackdrop() {
        cinemaSavedDecorBg = try {
            window.decorView.background
        } catch (t: Throwable) {
            null
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cinemaSavedCutout = window.attributes.layoutInDisplayCutoutMode
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        } catch (t: Throwable) {
        }
        try {
            if (this::root.isInitialized) root.setBackgroundColor(Color.BLACK)
            if (this::contentHolder.isInitialized) contentHolder.setBackgroundColor(Color.BLACK)
            window.decorView.setBackgroundColor(Color.BLACK)
        } catch (t: Throwable) {
        }
    }

    /** 시네아 모드 화면 바탕을 원래대로 돌립니다 (v2.3.2). */
    private fun restoreCinemaBackdrop() {
        try {
            if (this::root.isInitialized) root.setBackgroundColor(Skin.bg(this))
            if (this::contentHolder.isInitialized) {
                contentHolder.setBackgroundColor(
                    if (Skin.dark(this)) 0xFF0F1218.toInt() else Color.WHITE
                )
            }
            cinemaSavedDecorBg?.let { window.decorView.background = it }
        } catch (t: Throwable) {
        }
        cinemaSavedDecorBg = null
        try {
            val cutout = cinemaSavedCutout
            if (cutout != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = cutout }
            }
        } catch (t: Throwable) {
        }
        cinemaSavedCutout = null
    }

    /** 영상만 보는 동안 앱의 위·아래 바를 숨기고, 빠져나올 ✕ 단추를 둡니다 (v2.2.2). */
    private fun showCinemaChrome() {
        cinemaChromeShown = true
        // v2.3.4: 꽉 찬 화면에서도 세로 영상 바는 감춥니다.
        hidePortraitVideoBar()
        applyCinemaBackdrop()
        try {
            topBar.visibility = View.GONE
            bottomBar.visibility = View.GONE
            progressBar.visibility = View.GONE
            enterImmersive()
        } catch (t: Throwable) {
        }
        if (cinemaExitButton != null || !this::contentHolder.isInitialized) return
        val button = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            // v2.3.2 (시네아 모드 수정 4): 유튜브 `⋮` 와 겹쳐 눌리지 않도록 반투명 원형 배경을
            // 살짝 진하게 하고, 단추를 유튜브 상단 바 아래로 내립니다(topMargin 28 → 56dp).
            background = Skin.rounded(0xCC1B1B1B.toInt(), 18, this@MainActivity)
            setPadding(dp(11), dp(7), dp(11), dp(7))
            isClickable = true
            setOnClickListener { exitCinemaMode() }
        }
        try {
            contentHolder.addView(
                button,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    rightMargin = dp(12)
                    // 유튜브 상단 바(뒤로·⋮)는 높이가 약 48dp 라, 그 아래로 내려야 겹치지 않습니다.
                    topMargin = dp(56)
                }
            )
            cinemaExitButton = button
        } catch (t: Throwable) {
        }
    }

    /** v2.2.2 (요구사항 5): 영상만 크게 보던 화면을 원래대로 돌립니다. */
    private fun exitCinemaMode() {
        if (!cinemaMode) return
        cinemaMode = false
        handler.removeCallbacks(rotateEnterFullscreenCheck)
        try {
            activeTabOrNull()?.evaluateJavascript(Scripts.CINEMA_RESTORE) { }
        } catch (t: Throwable) {
        }
        try {
            cinemaExitButton?.let { contentHolder.removeView(it) }
        } catch (t: Throwable) {
        }
        cinemaExitButton = null
        // 앱의 바·몰입 모드를 바꿔 두었을 때만 되돌립니다. (페이지에서 영상을 못 잡아
        // 아무것도 바꾸지 않았는데 되돌리면, 검게 칠한 바가 남을 수 있습니다.)
        if (cinemaChromeShown) {
            cinemaChromeShown = false
            try {
                exitImmersive()
            } catch (t: Throwable) {
            }
        }
        // v2.3.2 (시네아 모드 수정 1): 검게 칠한 화면 바탕을 원래대로 돌립니다.
        restoreCinemaBackdrop()
        if (this@MainActivity::topBar.isInitialized) {
            try {
                Pop.fadeIn(topBar, 200L)
                Pop.fadeIn(bottomBar, 200L)
            } catch (t: Throwable) {
            }
        }
        resetBars()
        rotateToFullscreenGuard.start()
    }

    /** 전체 화면에 들어가기 전 창 밝기. 나올 때 되돌립니다 (v1.8.0). */
    private var savedScreenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE

    /**
     * 전체 화면(영상)으로 들어갑니다 (v1.7.0, 요청 10).
     *
     * v1.6.0 까지는 상태바·내비게이션 바 영역을 창이 덮지 않아 오른쪽에 흰 띠가 남았습니다.
     * 이제는 창이 시스템 바·디스플레이 컷아웃 아래까지 늘어나고, 그 사이 배경을 모두 검게 칠해
     * 영상이 화면 끝까지 채워집니다. 나올 때는 원래 색과 설정으로 되돌립니다.
     */
    @Suppress("DEPRECATION")
    private fun enterImmersive() {
        try {
            savedNavBarColor = window.navigationBarColor
            savedStatusBarColor = window.statusBarColor
            savedCutoutMode = window.attributes.layoutInDisplayCutoutMode
            window.navigationBarColor = Color.BLACK
            window.statusBarColor = Color.BLACK
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = attrs
            // 창 내용이 시스템 바·컷아웃 영역까지 늘어나게 합니다.
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.decorView.setBackgroundColor(Color.BLACK)
            root.setBackgroundColor(Color.BLACK)
            contentHolder.setBackgroundColor(Color.BLACK)
        } catch (t: Throwable) {
        }
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } catch (t: Throwable) {
        }
        try {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } catch (t: Throwable) {
            // 아주 오래된 WebView/코어에서는 예전 방식으로 내려갑니다.
            try {
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    )
            } catch (t2: Throwable) {
            }
        }
    }

    /** 전체 화면에서 나올 때 창 색·배경·컷아웃 설정을 되돌립니다 (v1.7.0). */
    @Suppress("DEPRECATION")
    private fun exitImmersive() {
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.navigationBarColor = savedNavBarColor
            window.statusBarColor = savedStatusBarColor
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode = savedCutoutMode
            window.attributes = attrs
            WindowCompat.setDecorFitsSystemWindows(window, true)
            window.decorView.setBackgroundColor(Color.TRANSPARENT)
            root.setBackgroundColor(Skin.bg(this))
            contentHolder.setBackgroundColor(Color.TRANSPARENT)
        } catch (t: Throwable) {
        }
        try {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.show(WindowInsetsCompat.Type.systemBars())
        } catch (t: Throwable) {
            try {
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            } catch (t2: Throwable) {
            }
        }
        // v2.3.0 (요구사항 3): 전체화면을 나온 뒤에도 바 아이콘 색을 테마에 맞춥니다.
        applySystemBars()
    }

    private fun exitFullscreen() {
        try {
            fullscreenHolder?.let { holder -> holder.cancelZoomAnimation() }
        } catch (t: Throwable) {
        }
        val holder = fullscreenHolder ?: return
        stopFullscreenWatch()
        // v2.1.8 (요구사항 4): 방향 감지도 함께 끝냅니다.
        stopRotationWatch()
        // v2.1.8: 전체화면 속에서 녹화 중이었다면 포커스 화면도 걷어 냅니다(녹화는 계속).
        if (focusOverlay != null) exitFocusRecording()
        val view = customView
        try {
            holder.removeAllViews()
        } catch (t: Throwable) {
        }
        try {
            contentHolder.removeView(holder)
        } catch (t: Throwable) {
        }
        fullscreenHolder = null
        customView = null
        fullscreenRecord = null
        try {
            customViewCallback?.onCustomViewHidden()
        } catch (t: Throwable) {
        }
        customViewCallback = null
        resetBars()
        // v1.8.0: 손으로 바꾼 밝기를 원래 창 밝기로 되돌립니다.
        try {
            val attrs = window.attributes
            attrs.screenBrightness = savedScreenBrightness
            window.attributes = attrs
        } catch (t: Throwable) {
        }
        exitImmersive()
        // v2.1.8 (요구사항 4): 웹 화면(위·아래 바)이 흐리게 떠오르듯 돌아옵니다.
        if (this@MainActivity::topBar.isInitialized) {
            Pop.fadeIn(topBar, 200L)
            Pop.fadeIn(bottomBar, 200L)
        }
        // 확대를 걸어 둔 채 나가면 다음에 또 확대된 채로 보이므로 되돌립니다.
        try {
            if (view != null) {
                view.scaleX = 1f
                view.scaleY = 1f
                view.translationX = 0f
                view.translationY = 0f
            }
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- 오프닝 건너뛰기 (v2.1.3)

    /** 전체 화면 영상의 `오프닝 건너뛰기` 단추. 처음엔 숨김이고, 재생 초반 3분 안에 나타납니다. */
    private fun fullscreenSkipButton(): TextView {
        val button = TextView(this).apply {
            text = "오프닝 건너뛰기"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = Skin.rounded(0xCC1B1B1B.toInt(), 8, this@MainActivity)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            visibility = View.GONE
            alpha = 0f
            isClickable = true
            setOnClickListener { skipOpeningInFullscreen() }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                rightMargin = dp(14)
                // 배율 단추(아래에서 20dp)보다 위에 앉힙니다.
                bottomMargin = dp(58)
            }
        }
        fullscreenSkip = button
        return button
    }

    /**
     * v2.1.8 (요구사항 5): 전체화면 영상 오른쪽 위의 `🔴` 포커스 녹화 단추.
     * 누르면 안드로이드의 화면 녹화 허용 창을 거쳐, 영상 영역만 녹화하는 포커스 모드로 들어갑니다.
     */
    private fun fullscreenRecordButton(): TextView {
        val button = TextView(this).apply {
            text = "🔴"
            textSize = 15f
            gravity = Gravity.CENTER
            background = Skin.rounded(0x881B1B1B.toInt(), 18, this@MainActivity)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            // v2.3.0 (요구사항 15): 늘 떠 있지 않고, 영상을 톡 눌렀을 때만 3초쯤 보입니다.
            visibility = View.GONE
            alpha = 0f
            isClickable = true
            setOnClickListener { startFocusRecording(fullscreenRecordCrop()) }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                rightMargin = dp(12)
                topMargin = dp(12)
            }
        }
        fullscreenRecord = button
        return button
    }

    private val fullscreenWatch = object : Runnable {
        override fun run() {
            if (fullscreenHolder == null) return
            try {
                webView.evaluateJavascript(Scripts.FULLSCREEN_VIDEO_STATE) { raw ->
                    val state = decodeJsString(raw)
                    if (state.isNotBlank()) {
                        onFullscreenVideoState(state)
                    } else {
                        // v2.3.1 (요구사항 2): cross-origin iframe(티비몬 등)은 <video> 를 읽지
                        // 못해 상태가 빈 문자열입니다. 그때도 오프닝 건너뛰기 단추를 띄웁니다.
                        showSkipForOpaqueFullscreen()
                    }
                }
            } catch (t: Throwable) {
                showSkipForOpaqueFullscreen()
            }
            handler.postDelayed(this, 1000)
        }
    }

    /** 전체화면에 들어온 시각 · cross-origin 추정으로 단추를 한 번 띄웠는지 (v2.3.1). */
    private var fullscreenEnteredAt = 0L
    private var fullscreenSkipOpaqueTried = false

    private fun startFullscreenWatch() {
        fullscreenSkipUsed = false
        fullscreenSkipSeen = false
        fullscreenSkipShownAt = 0L
        fullscreenSkipOpaqueTried = false
        fullscreenEnteredAt = System.currentTimeMillis()
        fullscreenVideoPlaying = false
        fullscreenVideoAspect = 16f / 9f
        handler.removeCallbacks(fullscreenWatch)
        // v2.1.5 (요청 1): 전체 화면에 들어왔다고 무조건 단추를 띄우지 않습니다.
        // cross-origin iframe 플레이어(tvmon 등)에서는 바깥에서 <video> 시간을 읽지도,
        // 옮기지도 못해 누르면 "영상을 못 찾았어요"만 떴습니다. 이제 1.2초 뒤부터 페이지에
        // 물어본 상태가 유효할 때(= <video> 를 실제로 찾았고 3분 이내)만 띄웁니다.
        handler.postDelayed(fullscreenWatch, 1200)
    }

    /**
     * `오프닝 건너뛰기` 를 띄우고 15초 뒤 숨깁니다 (v2.1.4 → v2.1.5).
     *
     * v2.1.5: 한 영상 세션에 **최초 1회만** 뜹니다. 띄우는 순간 fullscreenSkipUsed 를 세워
     * 두므로, 15초가 지나 스르르 사라지거나 눌러서 사라진 뒤에는 일시정지·재개를 해도,
     * 이어보기로 위치가 3분을 넘어도 다시 나오지 않습니다.
     */
    private fun showFullscreenSkipForOpening() {
        val button = fullscreenSkip ?: return
        if (fullscreenSkipUsed || fullscreenSkipSeen) return
        fullscreenSkipSeen = true
        fullscreenSkipShownAt = System.currentTimeMillis()
        try {
            button.animate().cancel()
            button.visibility = View.VISIBLE
            button.alpha = 0f
            button.animate().alpha(1f).setDuration(180).start()
        } catch (t: Throwable) {
        }
        handler.removeCallbacks(fullscreenSkipHide)
        handler.postDelayed(fullscreenSkipHide, FullscreenSkipRule.SHOW_MS)
    }

    private fun stopFullscreenWatch() {
        handler.removeCallbacks(fullscreenWatch)
        handler.removeCallbacks(fullscreenSkipHide)
        fullscreenSkip = null
        fullscreenVideoPlaying = false
    }

    /** "P:12:1920:1080" 을 읽어 재생 여부·위치·비율을 기억하고 단추를 띄웁니다. */
    private fun onFullscreenVideoState(state: String) {
        if (state.isBlank()) return
        val parts = state.split(":")
        if (parts.size < 2) return
        val playing = parts[0] == "P"
        val position = parts[1].toIntOrNull() ?: 0
        val width = parts.getOrNull(2)?.toIntOrNull() ?: 0
        val height = parts.getOrNull(3)?.toIntOrNull() ?: 0
        fullscreenVideoPlaying = playing
        if (width > 0 && height > 0) fullscreenVideoAspect = width.toFloat() / height.toFloat()
        updateFullscreenSkip(playing, position)
    }

    /**
     * `<video>` 를 읽을 수 없는 cross-origin iframe 전체화면에서도 오프닝 건너뛰기를 띄웁니다
     * (v2.3.1, 요구사항 2).
     *
     * 사용자 신고: 티비몬처럼 외부 도메인 iframe 안에서 영상이 도는 사이트에서는 오프닝 건너뛰기
     * 단추가 아예 뜨지 않았습니다. 바깥 페이지에서는 iframe 안의 `<video>` 에 접근할 수 없어
     * 재생 여부·위치를 읽지 못했기 때문입니다. (누르면 쓰이던 키 입력 폴백
     * [skipOpeningByKeys] 는 이미 있었지만, 단추가 없어 쓸 수가 없었습니다.)
     *
     * 이제 전체화면에 들어온 지 1.2초가 지나도 상태를 못 읽으면, 이번 전체화면 세션에서
     * 아직 보여 주지 않았을 때 **한 번만** 띄웁니다(15초 뒤 사라짐). 읽을 수 있는 사이트는
     * 기존 [updateFullscreenSkip] 규칙(0~180초에서만)을 그대로 씁니다.
     */
    private fun showSkipForOpaqueFullscreen() {
        if (fullscreenHolder == null) return
        val elapsed = System.currentTimeMillis() - fullscreenEnteredAt
        if (!FullscreenSkipRule.shouldShowOpaque(elapsed, fullscreenSkipUsed, fullscreenSkipSeen, fullscreenSkipOpaqueTried)) {
            return
        }
        fullscreenSkipOpaqueTried = true
        showFullscreenSkipForOpening()
    }

    /**
     * 재생 초반(0~3분)에 `오프닝 건너뛰기` 를 띄웁니다 (v2.1.3 → v2.1.5).
     *
     * v2.1.5 (요청 1 + 추가 피드백):
     *  - 이 함수는 **페이지에서 <video> 상태를 실제로 읽었을 때만** 불립니다. cross-origin
     *    iframe 처럼 읽을 수 없으면 [showSkipForOpaqueFullscreen] 이 따로 한 번 띄웁니다(v2.3.1).
     *  - 재생 위치가 0~180초일 때만 띄웁니다(3분을 넘긴 이어보기에서는 아예 뜨지 않음).
     *  - 한 영상 세션에 최초 1회만: 띄우는 순간 used 를 세워, 15초 뒤 사라지거나 눌러서
     *    사라진 뒤에는 일시정지·재개와 상관없이 다시 뜨지 않습니다.
     */
    private fun updateFullscreenSkip(playing: Boolean, positionSeconds: Int) {
        val button = fullscreenSkip ?: return
        // 한 번 보여 주고 숨긴 뒤에는 다시 띄우지 않습니다(세션당 1회).
        if (fullscreenSkipUsed || (fullscreenSkipSeen && button.visibility != View.VISIBLE)) {
            if (button.visibility == View.VISIBLE) hideFullscreenSkip(true)
            return
        }
        // 오프닝이 이미 지났으면(이어보기) 띄우지 않습니다. (0~180초만)
        if (!FullscreenSkipRule.inOpeningWindow(positionSeconds)) {
            if (button.visibility == View.VISIBLE) hideFullscreenSkip(true)
            return
        }
        if (button.visibility == View.VISIBLE) {
            if (fullscreenSkipShownAt > 0 &&
                System.currentTimeMillis() - fullscreenSkipShownAt > FullscreenSkipRule.SHOW_MS
            ) {
                hideFullscreenSkip(true)
            }
            return
        }
        // 상태를 읽을 수 있는 사이트에서 재생이 시작된 뒤에 한 번 띄웁니다.
        // 15초 타이머는 showFullscreenSkipForOpening 이 걸어 줍니다.
        if (!playing) return
        showFullscreenSkipForOpening()
    }

    private fun hideFullscreenSkip(remember: Boolean) {
        if (remember) fullscreenSkipUsed = true
        val button = fullscreenSkip ?: return
        handler.removeCallbacks(fullscreenSkipHide)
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

    private val fullscreenSkipHide = Runnable { hideFullscreenSkip(false) }

    /**
     * 오프닝 건너뛰기를 눌렀을 때: 사이트 영상을 40초 앞으로 보내고 단추를 바로 지웁니다.
     *
     * v2.1.4: 영상이 cross-origin iframe 안에 있어 페이지 쪽에서 `<video>` 를 손대지 못하면
     * (SKIP_OPENING_40 이 빈 문자열을 돌려주면) 사이트 플레이어에 방향키·빨리감기 키를 보내
     * 최대한 점프시킵니다.
     *
     * v2.3.2 (수정 4): 티비몬처럼 모바일 플레이어가 방향키를 무시하는 곳에서는 키가 통하지
     * 않았습니다. 사용자가 확인한 **오른쪽 화면 두 번 톡(+10초)** 을 실제 터치로 4회 보내
     * +40초를 만든 뒤([FullscreenSkipTap]), 예전처럼 키도 한 번 더 보냅니다(둘 다 통하는
     * 플레이어는 거의 없어 실제로는 한쪽만 먹습니다).
     */
    private fun skipOpeningInFullscreen() {
        fullscreenSkipUsed = true
        hideFullscreenSkip(true)
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val fallback = Runnable {
            if (done.compareAndSet(false, true)) skipOpeningByTouchAndKeys()
        }
        // 페이지가 응답하지 않아도 0.7초 뒤에는 터치·키 폴백을 보냅니다.
        handler.postDelayed(fallback, 700)
        try {
            webView.evaluateJavascript(Scripts.SKIP_OPENING_40) { raw ->
                val moved = decodeJsString(raw).toIntOrNull() != null
                if (done.compareAndSet(false, true)) {
                    handler.removeCallbacks(fallback)
                    if (!moved) skipOpeningByTouchAndKeys()
                }
            }
        } catch (t: Throwable) {
            if (done.compareAndSet(false, true)) {
                handler.removeCallbacks(fallback)
                skipOpeningByTouchAndKeys()
            }
        }
    }

    /**
     * v2.3.2 (수정 4): 실제 플레이어 뷰에 오른쪽 두 번 톡 ×4(+40초)를 보내고, 이어서 예전의
     * 방향키 폴백을 보냅니다. 터치가 통하는 플레이어(티비몬·유튜브 모바일)에서는 터치만,
     * 키가 통하는 플레이어에서는 키만 실제로 먹습니다.
     */
    private fun skipOpeningByTouchAndKeys() {
        val target = customView ?: fullscreenHolder ?: webView
        val sent = try {
            FullscreenSkipTap.dispatch(handler, target)
        } catch (t: Throwable) {
            false
        }
        if (!sent) {
            skipOpeningByKeys()
            return
        }
        toast("오른쪽을 두 번 톡 해 40초 앞으로 보냈어요")
        // 터치가 끝난 뒤(약 1초)에 키 폴백을 한 번 더 보냅니다(플레이어가 키를 받는 경우 대비).
        handler.postDelayed({
            if (fullscreenHolder != null) skipOpeningByKeys(quiet = true)
        }, FullscreenSkipTap.durationMs(target.width, target.height) + 260L)
    }

    /**
     * `<video>` 를 손댈 수 없을 때의 폴백 (v2.1.4):
     * 전체 화면 뷰·페이지에 `KEYCODE_DPAD_RIGHT` 를 4번, 이어서 `KEYCODE_MEDIA_FAST_FORWARD` 를
     * 보냅니다. 사이트 플레이어가 키를 받으면 앞으로 건너뛰고, 아니면 아무 일도 일어나지 않습니다.
     */
    private fun skipOpeningByKeys(quiet: Boolean = false) {
        val targets = ArrayList<View>(3)
        customView?.let { targets.add(it) }
        fullscreenHolder?.let { targets.add(it) }
        targets.add(webView)
        try {
            webView.requestFocus()
        } catch (t: Throwable) {
        }
        val codes = intArrayOf(
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        )
        for (code in codes) {
            for (target in targets) {
                try {
                    val now = android.os.SystemClock.uptimeMillis()
                    target.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
                    target.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
                } catch (t: Throwable) {
                }
            }
        }
        if (!quiet) toast("영상을 찾지 못해 플레이어에 빨리감기를 보냈어요")
    }

    // ---------------------------------------------------------------- 두 번 톡 ±10초 (v2.2.2)

    /**
     * v2.2.2 (요구사항 2): 웹 전체화면에서 왼쪽/오른쪽을 두 번 톡 하면 지금 영상을
     * 10초 뒤로(-10)/앞으로(+10) 옮깁니다. 재생 창([VideoPlayerDialog])과 같은 손짓입니다.
     *
     * 페이지에서 `<video>` 를 찾아 `currentTime` 을 옮기고, cross-origin iframe 처럼 손댈 수 없으면
     * `오프닝 건너뛰기` 와 같은 방식으로 방향키를 보냅니다(최선의 시도).
     */
    private fun seekWebVideo(seconds: Int) {
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val fallback = Runnable {
            if (done.compareAndSet(false, true)) seekWebVideoByKeys(seconds)
        }
        // 페이지가 응답하지 않아도 0.5초 뒤에는 키 폴백을 보냅니다.
        handler.postDelayed(fallback, 500L)
        try {
            webView.evaluateJavascript(Scripts.seekBySeconds(seconds)) { raw ->
                val moved = decodeJsString(raw).toIntOrNull() != null
                if (done.compareAndSet(false, true)) {
                    handler.removeCallbacks(fallback)
                    if (!moved) seekWebVideoByKeys(seconds)
                }
            }
        } catch (t: Throwable) {
            if (done.compareAndSet(false, true)) {
                handler.removeCallbacks(fallback)
                seekWebVideoByKeys(seconds)
            }
        }
    }

    /** `<video>` 를 손댈 수 없을 때: 전체화면 뷰·페이지에 방향키를 한 번 보내 봅니다 (v2.2.2). */
    private fun seekWebVideoByKeys(seconds: Int) {
        val code = if (seconds < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val targets = ArrayList<View>(3)
        customView?.let { targets.add(it) }
        fullscreenHolder?.let { targets.add(it) }
        targets.add(webView)
        try {
            webView.requestFocus()
        } catch (t: Throwable) {
        }
        for (target in targets) {
            try {
                val now = android.os.SystemClock.uptimeMillis()
                target.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
                target.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
            } catch (t: Throwable) {
            }
        }
    }

    // ---------------------------------------------------------------- 작은 창(PiP) (v2.3.3)

    /**
     * 설정의 `동영상 작은 창(PiP)` 스위치 (v2.3.3).
     *
     * v2.3.2 까지의 PiP 는 조각이 많았습니다(자동 진입 · 페이지 고정 · 지켜보는 고리 · 깃발).
     * 그 조각들이 서로 어긋나 작은 창이 꺼졌다 켜지고 화면이 가려졌습니다. v2.3.3 에서는 그 코드를
     * **전부 걷어 내고** 필요한 세 가지만 다시 만들었습니다.
     *  1. 홈으로 나가려 할 때([onPictureInPictureModeChanged] 로 들어갈 때) 영상이 재생 중이면 진입
     *  2. 작은 창 안에서는 브라우저 바를 숨기고([applyPipChrome]) WebView 를 깨워 둘
     *  3. 돌아오면 바를 되돌림
     * 꺼 두면 [onUserLeaveHint] 에서 아무것도 하지 않습니다.
     */
    private var pipOn = true

    /** 지금 작은 창 안에 있는지. */
    private var inPip = false

    /** 작은 창 진입을 청한 시각. onPause 가 먼저 오는 경우를 메우는 데 씁니다. */
    private var pipRequestAt = 0L

    /** 작은 창 동안 브라우저 바를 숨겨 둔 상태인지 (숨긴 동안에는 스크롤이 바를 되살리지 않게). */
    private var pipChromeHidden = false

    /**
     * v2.3.4 (사용자 제보): 유튜브는 작은 창으로 바뀌며 visibilityState 가 hidden 이 되면
     * 스스로 영상을 멈춥니다. 이번 작은 창에서 영상을 깨워 둘지 기억합니다.
     */
    private var pipKeepPlaying = false

    /** tryEnterPip 에서 페이지 영상이 실제로 재생 중임을 확인했는지. */
    private var pipPagePlaying = false

    /**
     * v2.3.5 (사용자 지시 1-2): PiP 동안 페이지에 '영상만 꽉 채우기' CSS 를 씌워 둔 탭.
     * 작은 창에서 나오면 [Scripts.PIP_UNFILL] 로 씌웠던 클래스만 걷어 냅니다.
     */
    private var pipFilledTab: ShieldWebView? = null

    /**
     * v2.3.5: 플로팅 바가 읽어 둔 지금 페이지 영상의 가로:세로 비율. PiP 창 모양을 맞추는 데
     * 씁니다(세로 영상이면 세로로 긴 작은 창). 0 이면 아직 모릅니다.
     */
    private var pageVideoAspect = 0f

    /** 시스템이 보는 작은 창 상태 (onPause 안에서도 믿을 수 있는 값). */
    private fun isInPipNow(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return try {
            isInPictureInPictureMode
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 홈·다른 앱으로 나가려 할 때 (v2.3.3).
     * 스위치가 켜져 있고 **영상이 실제로 보이고 있을 때만** 작은 창으로 넘깁니다.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        tryEnterPip()
    }

    private fun tryEnterPip() {
        if (!pipOn) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (inPip || isInPipNow()) return
        pipPagePlaying = false
        // v2.3.5 (사용자 지시 1-3): 페이지에 재생 중인지 묻는 동안(수십 ms) onPause 가 먼저 올 수
        // 있습니다. 그 틈에 웹뷰를 재우지 않도록 진입을 청한 시각을 미리 적어 둡니다.
        pipRequestAt = System.currentTimeMillis()
        // 1) 웹 전체화면 영상이면 그대로 작은 창으로.
        if (customView != null || fullscreenHolder != null) {
            enterPip()
            return
        }
        // 2) 앱 안 재생 창이 재생 중이면 그대로 작은 창으로.
        val player = VideoPlayerDialog.active
        if (player != null) {
            if (player.isPlaying()) enterPip()
            return
        }
        // 3) 페이지 안의 <video> 가 실제로 재생 중이면 작은 창으로. (작은 미리보기 영상 제외)
        val tab = activeTabOrNull() ?: return
        if (isHomePage()) return
        try {
            tab.evaluateJavascript(Scripts.PIP_PLAYING) { raw ->
                if (decodeJsString(raw) == "P" && !isFinishing && !isDestroyed) {
                    pipPagePlaying = true
                    enterPip()
                }
            }
        } catch (t: Throwable) {
        }
    }

    /** 영상 비율로 작은 창을 엽니다. 실패해도 앱 화면은 그대로 둡니다. */
    private fun enterPip() {
        try {
            val ratio = PipVideo.clampRatio(
                if (pageVideoAspect > 0.2f) pageVideoAspect else fullscreenVideoAspect
            )
            // PiP 는 0.42 ~ 2.39 사이 비율만 받습니다.
            val height = Math.round(16f / ratio).coerceIn(7, 38)
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, height))
                .build()
            pipKeepPlaying = armYouTubeForPip()
            fillPageForPip()
            pipRequestAt = System.currentTimeMillis()
            // v2.3.5: 작은 창이 열리지 못했으면 씌운 CSS 를 곧바로 걷습니다(화면이 커진 채 남지 않게).
            if (!enterPictureInPictureMode(params)) unfillPageForPip()
        } catch (t: Throwable) {
            // 작은 창을 지원하지 않는 기기·런처에서는 그냥 넘어갑니다.
            unfillPageForPip()
        }
    }

    /**
     * v2.3.5 (사용자 지시 1-2): 작은 창에 들어가기 직전에, 페이지의 재생 중인 영상만 화면에
     * 꽉 채우는 CSS 를 씌웁니다. 세로 모드에서 바로 홈으로 나가도 작은 창에는 유튜브 영상만
     * 꽉 차서 나오고, 상단 바·추천 목록은 함께 줄어들지 않습니다.
     *
     * 페이지에서 영상을 찾지 못해도(크로스 오리진 재생기 등) PiP 진입을 막지는 않습니다.
     */
    private fun fillPageForPip() {
        // 웹 전체화면(customView)에서는 그 화면 자체가 작은 창에 들어가므로 페이지는 건드리지 않습니다.
        if (customView != null || fullscreenHolder != null) return
        val tab = activeTabOrNull() ?: return
        pipFilledTab = tab
        try {
            tab.evaluateJavascript(Scripts.PIP_FILL) { raw ->
                // 답이 늦게 와도, 그사이 작은 창이 꺼지지 않았으면 비율만 다시 맞춥니다.
                val size = PipVideo.parseFill(decodeJsString(raw)) ?: return@evaluateJavascript
                pageVideoAspect = size.ratio
                if (inPip || isInPipNow()) updatePipAspect()
            }
        } catch (t: Throwable) {
        }
    }

    /** 작은 창에 이미 들어가 있을 때, 읽어 둔 영상 비율로 창 모양을 다시 맞춥니다 (v2.3.5). */
    private fun updatePipAspect() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            setPictureInPictureParams(
                PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, PipVideo.rationalHeight(pageVideoAspect)))
                    .build()
            )
        } catch (t: Throwable) {
        }
    }

    /** v2.3.5: PiP 에서 나오거나 페이지를 옮길 때 씌웠던 CSS 클래스를 걷어 원래 화면으로 돌립니다. */
    private fun unfillPageForPip() {
        val tab = pipFilledTab ?: return
        pipFilledTab = null
        try {
            tab.evaluateJavascript(Scripts.PIP_UNFILL, null)
        } catch (t: Throwable) {
        }
    }

    /**
     * v2.3.5 (사용자 지시 1-1): 유튜브가 스스로 "페이지가 숨었다"고 판단하지 않게 문서 시작
     * 잠금을 켜고 끕니다. PiP 에 들어갈 때 켜고, 나올 때 끕니다.
     */
    private fun setPageVisibilityLock(on: Boolean) {
        try {
            activeTabOrNull()?.evaluateJavascript(Scripts.pipVisibility(on), null)
        } catch (t: Throwable) {
        }
    }

    /**
     * v2.3.4 (사용자 제보): 유튜브는 작은 창으로 바뀌면 `visibilityState` 가 hidden 이 되어
     * 스스로 영상을 멈춥니다. 들어가기 직전에 배경 재생 잠금을 다시 켜 두고, 작은 창이 된 뒤
     * ([onPictureInPictureModeChanged]) 한 번 더 재생을 밀어 줍니다.
     *
     * 사용자가 직접 멈춰 둔 영상은 [tryEnterPip] 에서 걸러지므로, 여기서는 "작은 창 때문에
     * 멈추는" 유튜브만 되살립니다. 다른 사이트는 건드리지 않습니다.
     */
    private fun armYouTubeForPip(): Boolean {
        val keep = isYouTubePage() &&
            (pipPagePlaying || fullscreenVideoPlaying || customView != null || fullscreenHolder != null)
        pipPagePlaying = false
        if (keep) {
            try {
                activeTabOrNull()?.evaluateJavascript(Scripts.bgToggle(true), null)
            } catch (t: Throwable) {
            }
        }
        return keep
    }

    /**
     * 작은 창에 들어가면 주소창·툴바·진행 막대를 숨기고, 돌아오면 되돌립니다 (v2.3.3).
     * 페이지는 건드리지 않습니다 — 영상만 남기고 나머지 UI 는 앱이 숨깁니다.
     */
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            // WebView 가 영상을 멈추지 않도록 탭을 깨워 두고 타이머를 살립니다.
            for (tab in tabs) {
                try {
                    tab.onResume()
                    tab.resumeTimers()
                } catch (t: Throwable) {
                }
            }
            applyPipChrome(true)
            // v2.3.5 (사용자 지시 1): 문서 시작 잠금을 켜고, 영상 채우기 CSS 를 한 번 더 확인합니다.
            // (진입 직전에 보낸 스크립트가 아직 실행되지 않았을 수 있습니다.)
            setPageVisibilityLock(true)
            if (pipFilledTab == null) fillPageForPip()
            // v2.3.4 (사용자 제보): 유튜브에서만 작은 창이 잘 안 되던 문제.
            // 유튜브는 hidden/visibilitychange 를 보고 스스로 영상을 멈추거나 전체화면을 풉니다.
            // 배경 재생 잠금을 다시 켜고, 멈춰 있으면 한 번 더 재생을 밀어 줍니다.
            if (pipKeepPlaying) {
                val tab = activeTabOrNull()
                try {
                    tab?.onResume()
                    tab?.resumeTimers()
                    tab?.evaluateJavascript(Scripts.bgToggle(true), null)
                    tab?.evaluateJavascript(Scripts.PIP_RESUME, null)
                } catch (t: Throwable) {
                }
            } else if (pipFilledTab != null) {
                // v2.3.5: 유튜브가 아니어도, 사이트가 스스로 멈췄으면 한 번 재생을 밀어 줍니다.
                try {
                    pipFilledTab?.evaluateJavascript(Scripts.PIP_RESUME, null)
                } catch (t: Throwable) {
                }
            }
        } else {
            applyPipChrome(false)
            if (fullscreenHolder == null && !cinemaMode) resetBars()
            // v2.3.5: 씌웠던 '영상만 채우기' CSS 를 걷어 원래 화면(댓글·추천 목록)으로 돌립니다.
            unfillPageForPip()
            setPageVisibilityLock(false)
            if (pipKeepPlaying) {
                pipKeepPlaying = false
                // 작은 창을 나오면 유튜브 배경 재생 잠금을 사용자가 고른 값으로 되돌립니다.
                try {
                    activeTabOrNull()?.evaluateJavascript(Scripts.bgToggle(backgroundPlayOn), null)
                } catch (t: Throwable) {
                }
            }
        }
    }

    /** 작은 창 동안 브라우저 UI 를 감추거나(hidden=true) 되돌립니다. */
    private fun applyPipChrome(hidden: Boolean) {
        if (!this::topBar.isInitialized || !this::bottomBar.isInitialized) return
        pipChromeHidden = hidden
        try {
            topBar.animate().cancel()
            bottomBar.animate().cancel()
            if (hidden) {
                barsHidden = false
                scrollAccum = 0
                topBar.visibility = View.GONE
                bottomBar.visibility = View.GONE
                progressBar.visibility = View.GONE
                fullscreenSkip?.visibility = View.GONE
                fullscreenRecord?.visibility = View.GONE
                handler.removeCallbacks(fullscreenSkipHide)
                // 떠 있던 즐겨찾기 카드·링크 미리보기는 작은 창에 두지 않습니다.
                if (quickPanel != null) hideQuickPanel()
                if (peekPanel != null) hidePeek()
            } else {
                topBar.translationY = 0f
                bottomBar.translationY = 0f
                if (fullscreenHolder == null) {
                    topBar.visibility = View.VISIBLE
                    bottomBar.visibility = View.VISIBLE
                    progressBar.visibility = View.VISIBLE
                }
            }
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- fullscreen zoom

    /**
     * 전체 화면 영상 확대 (v1.6.0, 요청 2).
     *
     * 손가락 두 개로 1배에서 8배까지 확대하고, 확대된 동안에는 한 손가락으로 끌어 옮깁니다.
     * 사이트 플레이어가 핀치를 가로채는 경우가 있어 구석에 단추도 두었습니다.
     * 단추는 1배 → 꽉 찬 화면 → 8배 순서로 돕니다(v2.1.2).
     *
     * v2.1.2: 단추는 계속 떠 있지 않고 2초 뒤에 사라집니다. 그리고 250ms 안에 10dp 도
     * 움직이지 않은 짧은 누르기는 여기서 삼키지 않고 사이트 플레이어에 그대로 넘겨,
     * 화면을 톡 누르면 재생/멈춤이 되게 했습니다.
     */
    private inner class FullscreenHolder(context: Context) : FrameLayout(context) {

        var zoom = 1f
            private set

        private var transX = 0f
        private var transY = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var moving = false

        /** v2.1.7: 손을 뗀 뒤 배율을 부드럽게 옮기는 애니메이션. */
        private var zoomAnim: android.animation.ValueAnimator? = null

        // v2.1.2: 짧은 누르기(사이트에 그대로 넘길지)를 가늠하려고 두는 값들.
        private var downAt = 0L
        private var downX = 0f
        private var downY = 0f
        private var maxMove = 0f

        /** 이번 손짓에서 두 손가락 확대를 했는지 (마지막 손가락을 뗄 때 짧은 누르기로 오해하지 않게). */
        private var pinched = false

        private var videoView: View? = null

        /**
         * v1.9.0: `꽉찬화면` 배율(1.25~1.35배). 이 배율까지는 한 손가락 위아래로
         * 왼쪽=밝기, 오른쪽=볼륨을 바꾸고, 이보다 더 확대했을 때만 한 손가락 이동(팬)입니다.
         */
        private var fillScale = 1f

        /** 두 손가락 중심점의 직전 위치 (v1.7.0: 두 손가락 이동). */
        private var pinchX = 0f
        private var pinchY = 0f

        /** v2.2.2 (요구사항 3): 벌리기 시작한 배율과 그 뒤의 누적 배율(작은 떨림을 무시). */
        private var pinchStartZoom = 1f
        private var pinchProduct = 1f

        /** v2.2.2 (요구사항 3): 핀치가 시작될 때 자식(페이지)이 잡고 있던 터치를 한 번 끊었는지. */
        private var childTouchesCancelled = false

        /**
         * v2.2.2 (요구사항 2): 재생 창([PlayerBox])과 같은 좌우 두 번 톡 ±10초.
         * 한 번 톡은 예전처럼 사이트 플레이어(재생/멈춤)에 그대로 넘깁니다.
         */
        private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (pinched) return false
                val left = e.x < width / 2f
                seekWebVideo(if (left) -10 else 10)
                showHud(if (left) "⏪ -10초" else "+10초 ⏩")
                return true
            }
        }).apply { setIsLongpressEnabled(false) }

        // v1.8.0: 밝기(화면 왼쪽) · 소리(오른쪽) 상하 제스처.
        /**
         * 0 = 없음, [GestureZones.BRIGHTNESS] (왼쪽 30%) = 밝기, [GestureZones.VOLUME]
         * (오른쪽 30%) = 소리. 가운데 40% 는 0 그대로 두어 페이지 스크롤을 막지 않습니다 (v2.2.3).
         */
        private var gestureMode = 0
        private var gestureStartX = 0f
        private var gestureStartY = 0f
        private var gestureBase = 0f
        private var hud: TextView? = null

        /** v2.3.0: 테두리 빛과 좌우 막대 (onShowCustomView 가 tag 로 붙여 둡니다). */
        private val lightningView: LightningBorder?
            get() = try {
                findViewWithTag<View>("lightning") as? LightningBorder
            } catch (t: Throwable) {
                null
            }

        private fun gaugeFor(side: Int): EdgeGauge? = try {
            findViewWithTag<View>(if (side == GestureZones.BRIGHTNESS) "gauge_left" else "gauge_right") as? EdgeGauge
        } catch (t: Throwable) {
            null
        }

        /** v2.3.0 (요구사항 15): 🔴 단추를 3초만 보여 주기 위한 시계. */
        private val recordHide = Runnable {
            val button = fullscreenRecord ?: return@Runnable
            try {
                button.animate().cancel()
                button.animate().alpha(0f).setDuration(200).withEndAction(Runnable {
                    if (button.alpha < 0.05f) button.visibility = View.GONE
                }).start()
            } catch (t: Throwable) {
                button.visibility = View.GONE
            }
        }

        /** 영상을 톡 눌렀을 때: 🔴 단추를 3초만 띄웁니다. */
        private fun showRecordBriefly() {
            val button = fullscreenRecord ?: return
            try {
                button.animate().cancel()
                button.visibility = View.VISIBLE
                button.alpha = 0f
                button.animate().alpha(1f).setDuration(150).start()
            } catch (t: Throwable) {
                button.visibility = View.VISIBLE
                button.alpha = 1f
            }
            removeCallbacks(recordHide)
            postDelayed(recordHide, 3000L)
        }

        private val hudHide = Runnable {
            try {
                hud?.visibility = View.GONE
            } catch (t: Throwable) {
            }
        }

        /** 지금 창 밝기(0~1). 창 밝기가 -1(시스템 따름)이면 시스템 설정 값을 씁니다. */
        private fun currentBrightness(): Float {
            val value = window.attributes.screenBrightness
            if (value >= 0f) return value
            return try {
                android.provider.Settings.System.getInt(
                    contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS
                ) / 255f
            } catch (t: Throwable) {
                0.5f
            }
        }

        private fun applyBrightness(value: Float) {
            val level = value.coerceIn(0.05f, 1f)
            try {
                val attrs = window.attributes
                attrs.screenBrightness = level
                window.attributes = attrs
            } catch (t: Throwable) {
            }
        }

        private fun mediaAudio(): android.media.AudioManager? {
            return try {
                context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            } catch (t: Throwable) {
                null
            }
        }

        private fun currentVolume(): Float {
            val audio = mediaAudio() ?: return 0.5f
            val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            return audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / max.toFloat()
        }

        private fun applyVolume(value: Float) {
            val audio = mediaAudio() ?: return
            val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val index = (value.coerceIn(0f, 1f) * max).toInt().coerceIn(0, max)
            try {
                audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, index, 0)
            } catch (t: Throwable) {
            }
        }

        /** 화면 가운데에 잠깐 뜨는 반투명 안내 (☀️ 밝기 65% / 🔊 볼륨 50%). */
        private fun showHud(text: String, durationMs: Long = 900L) {
            val label = hud ?: TextView(context).apply {
                textSize = 13f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                background = Skin.rounded(0xCC151B24.toInt(), 18, context)
                setPadding(dp(16), dp(9), dp(16), dp(9))
                isClickable = false
                isFocusable = false
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }.also {
                hud = it
                addView(it)
            }
            label.text = text
            label.visibility = View.VISIBLE
            label.alpha = 0.95f
            removeCallbacks(hudHide)
            postDelayed(hudHide, durationMs)
        }

        private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinchX = detector.focusX
                pinchY = detector.focusY
                pinched = true
                // v2.2.2 (요구사항 3): 이번 벌리기의 시작 배율을 기억합니다.
                pinchStartZoom = zoom
                pinchProduct = 1f
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                // v2.2.2 (요구사항 3): 시작 배율 × 누적 배율로 셈해, 손가락이 거의 안 움직였을 때
                // 생기는 오차가 쌓이지 않게 합니다(작은 떨림은 무시, 최대 5배).
                val factor = detector.scaleFactor
                if (factor.isFinite() && factor > 0f) pinchProduct *= factor
                setZoom(PinchZoom.duringPinchFrom(pinchStartZoom, pinchProduct))
                // v1.7.0 (요청 11): 두 손가락을 함께 옴기면 그 움직임만큼 영상을 끌어 옮깁니다.
                // (손가락 두 개로 확대하면서 동시에 이동하는, 사진 앱과 같은 방식)
                if (zoom > 1f) {
                    val dx = detector.focusX - pinchX
                    val dy = detector.focusY - pinchY
                    if (dx != 0f || dy != 0f) {
                        transX += dx
                        transY += dy
                        applyTransform()
                    }
                }
                pinchX = detector.focusX
                pinchY = detector.focusY
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                // 손을 떼면 원본 ↔ 꽉찬화면 ↔ 확대 중 알맞은 배율로 부드럽게 맞춥니다.
                val before = zoom
                val target = PinchZoom.snapTarget(zoom, fillScale)
                animateZoomTo(target)
                // v2.2.2 (요구사항 3): `꽉찬화면`·`×5 최대` 를 재생 창과 같은 문구로 알려 줍니다.
                // v2.3.0 (요구사항 13): 한 단계 바뀌면 문구를 조금 더 오래 두고, 테두리에 흰 빛을 돌립니다.
                val jumped = Math.abs(target - before) > 0.35f
                showHud(PinchZoom.zoomLabel(target, fillScale), if (jumped) 1600L else 900L)
                if (jumped) lightningView?.flash()
            }
        })

        fun bindVideo(view: View) {
            videoView = view
            // v2.1.7 (요구사항 5): 꽉찬화면 배율을 미리 재 두어야, 두 손가락을 벌렸을 때
            // 곧바로 그 배율에 맞출 수 있습니다.
            measureFillScale()
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (changed && width >= dp(20) && height >= dp(20)) measureFillScale()
            applyTransform()
        }

        /**
         * 화면을 꽉 채우는 배율(꽉찬화면)을 영상 비율로 계산해 둡니다 (v2.1.7, 요구사항 5).
         * 단추 대신 두 손가락으로 그 배율에 맞추므로, 들어올 때·화면 크기가 바뀔 때 재 둡니다.
         */
        fun measureFillScale() {
            if (width < dp(20) || height < dp(20)) return
            webView.evaluateJavascript(Scripts.VIDEO_ASPECT) { raw ->
                val text = decodeJsString(raw)
                var videoW = 0f
                var videoH = 0f
                val parts = text.split("x")
                if (parts.size == 2) {
                    videoW = parts[0].toFloatOrNull() ?: 0f
                    videoH = parts[1].toFloatOrNull() ?: 0f
                }
                if (videoW <= 0f || videoH <= 0f) {
                    videoW = 16f
                    videoH = 9f
                }
                fillScale = PinchZoom.fillScaleFor(
                    width.toFloat(),
                    height.toFloat(),
                    videoW / videoH
                )
            }
        }

        fun setZoom(value: Float) {
            zoom = PinchZoom.clamp(value)
            // v2.3.0 (요구사항 12): 꽉찬화면 이하에서는 끌어 옮기지 않으므로, 핀치 도중 손가락
            // 중심이 내려가며 생긴 이동값을 0으로 돌려 영상이 아래로 밀려 내려가지 않게 합니다.
            if (zoom <= 1.02f) {
                zoom = 1f
                transX = 0f
                transY = 0f
            } else if (zoom <= fillScale + 0.05f) {
                transX = 0f
                transY = 0f
            }
            applyTransform()
        }

        /**
         * 손을 뗀 뒤 알맞은 배율(원본 · 꽉찬화면 · 확대)로 부드럽게 옮깁니다 (v2.1.7, 요구사항 5).
         */
        fun animateZoomTo(target: Float) {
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
                applyTransform()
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

        /** 전체 화면을 나갈 때 남아 있는 배율 애니메이션을 멈춥니다. */
        fun cancelZoomAnimation() {
            try {
                zoomAnim?.cancel()
            } catch (t: Throwable) {
            }
            zoomAnim = null
        }

        private fun applyTransform() {
            val target = videoView ?: return
            // 화면 가운데를 기준으로 늘립니다 (v1.7.0, 요청 10).
            target.pivotX = if (target.width > 0) target.width / 2f else width / 2f
            target.pivotY = if (target.height > 0) target.height / 2f else height / 2f
            target.scaleX = zoom
            target.scaleY = zoom
            val maxX = ((zoom - 1f) * width) / 2f
            val maxY = ((zoom - 1f) * height) / 2f
            transX = transX.coerceIn(-maxX, maxX)
            transY = transY.coerceIn(-maxY, maxY)
            target.translationX = transX
            target.translationY = transY
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(ev)
            // v2.2.2 (요구사항 2): 두 번 톡(왼쪽 -10초 / 오른쪽 +10초)을 알아챕니다.
            tapDetector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) childTouchesCancelled = false
            // v2.2.2 (요구사항 3): 두 손가락 손짓(핀치)은 아래 페이지·영상 뷰로 흘리지 않습니다.
            // (페이지가 같이 확대되거나 스크롤되면 핀치 배율이 두 번 먹습니다.)
            val blockChild = ev.pointerCount > 1 || scaleDetector.isInProgress || pinched
            if (blockChild) {
                if (!childTouchesCancelled) {
                    childTouchesCancelled = true
                    cancelChildTouches(ev)
                }
            } else {
                try {
                    super.dispatchTouchEvent(ev)
                } catch (t: Throwable) {
                }
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = ev.x
                    lastY = ev.y
                    downX = ev.x
                    downY = ev.y
                    downAt = ev.eventTime
                    maxMove = 0f
                    pinched = false
                    moving = false
                    gestureMode = 0
                    gestureStartX = ev.x
                    gestureStartY = ev.y
                }
                MotionEvent.ACTION_MOVE -> {
                    // v2.1.2: 짧은 누르기인지 가늠하려고 손가락이 움직인 최대 거리를 잽니다.
                    val moved = Math.hypot((ev.x - downX).toDouble(), (ev.y - downY).toDouble()).toFloat()
                    if (moved > maxMove) maxMove = moved
                    // v1.8.0: 확대되지 않은 상태에서 한 손가락을 위아래로 끌면
                    // 왼쪽은 밝기, 오른쪽은 소리를 바꿉니다.
                    // v1.9.0: `꽉찬화면`(1.25~1.35배)까지도 밝기·볼륨이 되도록 기준을 꽉찬화면 배율로 옮겼습니다.
                    // v2.2.3 (요구사항 1): 화면을 반으로 가르던 기준을 양쪽 30% 로 좁혔습니다.
                    // 가운데 40% 에서는 손짓을 잡지 않아, 유튜브 설정 팝업·목록을 스크롤해도
                    // 밝기·볼륨이 따라 움직이지 않고 터치가 그대로 페이지로 갑니다([GestureZones]).
                    if (zoom <= fillScale + 0.05f && !scaleDetector.isInProgress && ev.pointerCount == 1) {
                        val dx = ev.x - gestureStartX
                        val dy = ev.y - gestureStartY
                        if (gestureMode == 0 && Math.abs(dy) > dp(12) && Math.abs(dy) > Math.abs(dx)) {
                            val zone = GestureZones.zoneFor(gestureStartX, width)
                            if (GestureZones.isAdjust(zone)) {
                                gestureMode = zone
                                gestureBase = if (gestureMode == GestureZones.BRIGHTNESS) {
                                    currentBrightness()
                                } else {
                                    currentVolume()
                                }
                                gaugeFor(gestureMode)?.show(gestureMode, gestureBase)
                            }
                        }
                        if (gestureMode != 0) {
                            val ratio = -dy / (height.coerceAtLeast(1) * 0.75f)
                            val value = (gestureBase + ratio).coerceIn(0f, 1f)
                            if (gestureMode == GestureZones.BRIGHTNESS) {
                                applyBrightness(value)
                                // v2.3.0 (요구사항 14): 가운데 글자 대신 왼쪽 끝의 세로 막대.
                                gaugeFor(GestureZones.BRIGHTNESS)?.show(GestureZones.BRIGHTNESS, value)
                            } else {
                                applyVolume(value)
                                gaugeFor(GestureZones.VOLUME)?.show(GestureZones.VOLUME, value)
                            }
                            return true
                        }
                    }
                    // v1.9.0: 한 손가락 이동(팬)은 꽉찬화면보다 더 확대했을 때만 합니다.
                    // v2.1.2: 10dp 를 넘게 움직인 뒤에만 팬으로 잡아, 살짝 흔들린
                    // 짧은 누르기가 여기서 삼켜지지 않게 했습니다.
                    if (!scaleDetector.isInProgress && zoom > fillScale + 0.05f &&
                        ev.pointerCount == 1 && maxMove > dp(10).toFloat()
                    ) {
                        val dx = ev.x - lastX
                        val dy = ev.y - lastY
                        moving = true
                        lastX = ev.x
                        lastY = ev.y
                        transX += dx
                        transY += dy
                        applyTransform()
                        return true
                    }
                    lastX = ev.x
                    lastY = ev.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (gestureMode != 0) {
                        val used = gestureMode
                        gestureMode = 0
                        removeCallbacks(hudHide)
                        postDelayed(hudHide, 900)
                        // v2.3.0 (요구사항 14): 손을 뗀 뒤 막대를 잠깐 뒤에 감춥니다.
                        try {
                            gaugeFor(used)?.hideSoon()
                        } catch (t: Throwable) {
                        }
                        return true
                    }
                    if (moving) {
                        moving = false
                        return true
                    }
                    // v2.1.2: 250ms 안에 10dp 도 움직이지 않은 짧은 누르기는 여기서
                    // 삼키지 않고 사이트 플레이어에 그대로 넘깁니다(재생/멈춤).
                    // 배율 단추만 잠깐 다시 보여 줍니다.
                    val elapsed = ev.eventTime - downAt
                    if (ev.actionMasked == MotionEvent.ACTION_UP && ev.pointerCount == 1 &&
                        !pinched && !scaleDetector.isInProgress &&
                        elapsed in 0L..249L && maxMove < dp(10).toFloat()
                    ) {
                        // 짧은 누르기는 사이트 플레이어가 받아 재생/멈춤이 됩니다.
                        // v2.3.0 (요구사항 15): 이때만 🔴 녹화 단추를 3초 보여 줍니다.
                        showRecordBriefly()
                    }
                }

                MotionEvent.ACTION_POINTER_UP -> {
                    // 손가락 하나를 떼면 남은 손가락 위치에서 이어서 끌 수 있게 합니다.
                    if (ev.pointerCount > 0) {
                        lastX = ev.getX(0)
                        lastY = ev.getY(0)
                    }
                    pinchX = ev.x
                    pinchY = ev.y
                }
            }
            return true
        }

        /**
         * v2.2.2 (요구사항 3): 핀치가 시작되면 자식(영상 뷰·단추)이 잡고 있던 터치를 정리합니다.
         * 정리하지 않으면 자식이 눌린 채로 남아 있다가 손을 뗄 때 엉뚱한 단추가 눌립니다.
         */
        private fun cancelChildTouches(ev: MotionEvent) {
            try {
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            } catch (t: Throwable) {
            }
        }
    }

    private fun blockedResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    /**
     * 광고 목록 요청(ads.json)에 돌려주는 빈 목록 (v1.5.0).
     *
     * 빈 파일을 돌려주면 페이지 스크립트가 JSON 을 읽다가 멈춰 화면이 비어 버립니다. 그래서
     * 형식은 그대로 두고 배열만 비운 JSON 을 정상 응답으로 보냅니다.
     */
    private fun emptyAdsResponse(): WebResourceResponse {
        val body = "{\"ok\":true,\"banners\":[]}".toByteArray(Charsets.UTF_8)
        return WebResourceResponse("application/json", "utf-8", ByteArrayInputStream(body))
    }

    // ---------------------------------------------------------------- fonts over https

    /** 글꼴 응답에 붙이는 CORS 허용 헤더 (v1.7.0). */
    private fun corsHeaders(): Map<String, String> {
        return mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "GET, OPTIONS",
            "Access-Control-Allow-Headers" to "*",
            "Cross-Origin-Resource-Policy" to "cross-origin",
            "Cache-Control" to "public, max-age=86400"
        )
    }

    /**
     * 웹페이지의 @font-face 요청에 CORS 헤더를 붙입니다.
     * 없으면 Chromium 이 "다른 출처라서" 글꼴을 버려서, 판 같은 외부 사이트에 글꼴이 안 먹혔습니다.
     */
    private fun withCors(response: WebResourceResponse): WebResourceResponse {
        return try {
            response.responseHeaders = corsHeaders()
            response
        } catch (t: Throwable) {
            response
        }
    }

    /** @font-face 사전 요청(OPTIONS)에 돌려주는 빈 응답. */
    private fun corsEmptyResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            corsHeaders(),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    /**
     * 사용자가 골라 내려받은 글꼴(filesDir/fonts)을 https 주소로 내줍니다 (v1.7.0).
     * 주소는 https://appassets.androidplatform.net/assets/downloaded/<파일이름> 입니다.
     */
    private fun downloadedFontResponse(url: String): WebResourceResponse? {
        val prefix = ASSET_ORIGIN + "downloaded/"
        if (!url.startsWith(prefix)) return null
        var name = url.removePrefix(prefix)
        name = name.substringBefore('?').substringBefore('#')
        if (name.isBlank() || name.contains('/') || name.contains("..")) return null
        val file = File(Skin.fontDir(this), name)
        if (!file.isFile || file.length() == 0L) return null
        return try {
            val mime = if (name.endsWith(".otf", true)) "font/otf" else "font/ttf"
            WebResourceResponse(mime, null, 200, "OK", corsHeaders(), FileInputStream(file))
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * yd-vad-gate.js 가 영상 앞에 광고를 끼워 넣지 않도록, 이 사이트에서는 "광고를 이미 봤다"
     * 표시(yd-vad12-seen=1)를 미리 심어 둡니다. 영상 재생 주소는 건드리지 않습니다.
     */
    private fun applyYadongGateCookie(url: String) {
        if (url.isBlank() || !url.startsWith("http")) return
        if (!AdBlocker.isYadongHost(url)) return
        try {
            val cookies = CookieManager.getInstance()
            cookies.setCookie(url, "yd-vad12-seen=1; path=/")
            cookies.flush()
        } catch (t: Throwable) {
        }
        try {
            webView.evaluateJavascript(
                "try{document.cookie='yd-vad12-seen=1; path=/';}catch(e){}",
                null
            )
        } catch (t: Throwable) {
        }
    }

    /** 페이지 스크립트를 넣습니다. 배경 탭에도 넣을 수 있게 대상을 고를 수 있습니다 (v1.8.0). */
    private fun injectScripts(target: WebView = webView) {
        try {
            target.evaluateJavascript(Scripts.POPUP, null)
            target.evaluateJavascript(Scripts.guard(), null)
            target.evaluateJavascript(Scripts.VIDEO, null)
            target.evaluateJavascript(Scripts.TRANSLATE, null)
            target.evaluateJavascript(Scripts.TTS_EXTRACT, null)
            target.evaluateJavascript(Scripts.EN_FIELD, null)
            // v2.0.0: 실제 웹페이지에서만 링크를 꾹 눌러 미리보기(Peek)를 쓸 수 있게 합니다.
            // (우리 첫 화면의 카드는 앱이 직접 길게 누르기를 받으므로 빠집니다.)
            val peekPage = target.url ?: pageUrl
            if (!peekPage.startsWith(START_ORIGIN) && !peekPage.startsWith("data:")) {
                target.evaluateJavascript(Scripts.PEEK, null)
            }
            val page = target.url ?: pageUrl
            if (AdBlocker.isYouTubeHost(AdBlocker.hostOfUrl(page))) {
                // v2.2.3 (요구사항 2): 페이지 안에서 주소만 바뀌는 이동(SPA)에서도 광고 문을 잠급니다.
                // (이미 잠갔으면 스크립트 스스로 아무 일도 하지 않습니다.)
                if (ytAdBlockOn) target.evaluateJavascript(Scripts.YOUTUBE_AD_HOOK, null)
                // v2.2.4 (요구사항 3): 광고 숨김 CSS 는 HTML 과 함께 못 넣었어도 여기서 한 번 더 심어
                // 두어, 다음 페이지 이동 없이 목록·배너가 새로 그려지는 경우에도 번쩍이지 않게 합니다.
                if (ytAdBlockOn) target.evaluateJavascript(Scripts.YOUTUBE_EARLY_STYLE, null)
                // v2.3.3: 스위치가 꺼져 있으면 광고 숨김·건너뛰기를 넣지 않습니다.
                // 배경 재생 잠금만 켜 두어, 광고를 보면서도 화면을 꺼도 소리가 이어집니다.
                target.evaluateJavascript(
                    Scripts.youtube(backgroundPlayOn, ads = ytAdBlockOn),
                    null
                )
                // v2.3.0 (요구사항 2): 영상이 끝나면 알려 주는 감시와, 길게 누르기 때 대기열 메뉴를
                // 여는 통로를 함께 심습니다.
                target.evaluateJavascript(Scripts.YOUTUBE_QUEUE, null)
                // 대기열이 넘겨준 영상이 이 페이지면 이어서 재생을 한 번 밀어 줍니다.
                val pending = pendingYtAutoplay
                if (pending != null && YouTubeQueue.videoIdOf(page) == pending) {
                    pendingYtAutoplay = null
                    target.evaluateJavascript(Scripts.YT_AUTOPLAY, null)
                }
            }
        } catch (t: Throwable) {
        }
        applyPageFont(target)
        applySiteCss(target)
    }

    /** 고른 글꼴을 이 페이지에도 입힙니다 (v1.6.0, 요청 13). */
    private fun applyPageFont(target: WebView = webView) {
        val asset = Skin.fontAsset(this)
        val css = if (asset == null) "" else Scripts.fontCss(ASSET_ORIGIN + asset)
        try {
            target.evaluateJavascript(Scripts.applyStyle("__cs_font_style", JSONObject.quote(css)), null)
        } catch (t: Throwable) {
        }
    }

    /** 사이트별 광고 배너 숨김 (v1.6.0, 요청 8). */
    private fun applySiteCss(target: WebView = webView) {
        val page = target.url ?: pageUrl
        val css = if (AdBlocker.isTvmonHost(page)) Scripts.tvmonCss() else ""
        try {
            target.evaluateJavascript(Scripts.applyStyle("__cs_tvmon_css", JSONObject.quote(css)), null)
        } catch (t: Throwable) {
        }
    }

    /** 글자 크기는 웹페이지 본문에만 적용합니다(첫 화면은 자기 CSS 로 이미 조절됨). */
    private fun applyTextZoom() {
        try {
            val home = pageUrl.startsWith(START_ORIGIN) || pageUrl.startsWith("data:") || pageUrl.isBlank()
            webView.settings.textZoom = if (home) 100 else Skin.scalePercent(this)
        } catch (t: Throwable) {
        }
    }

    private fun isYouTubePage(): Boolean {
        val host = AdBlocker.hostOfUrl(pageUrl.ifBlank { webView.url ?: "" })
        return AdBlocker.isYouTubeHost(host)
    }

    /**
     * v2.3.4 (사용자 실기기 크래시 1): `shouldInterceptRequest`(백그라운드 스레드)에서 쓰는 판별.
     * WebView 를 건드리지 않고 화면이 적어 둔 주소 사본과 요청 Referer 만 봅니다.
     */
    private fun isYouTubeRequestPage(request: WebResourceRequest?): Boolean {
        val referer = try {
            request?.requestHeaders?.get("Referer")
        } catch (t: Throwable) {
            null
        }
        return AdBlocker.isYouTubeRequestPage(interceptorPageUrl, referer)
    }

    /**
     * 문서 시작 스크립트(`WebViewCompat.addDocumentStartJavaScript`)를 쓸 수 있는 WebView 인지.
     * Chromium 105 이상에서만 쓸 수 있어, 아니면 `onPageStarted` 에서 넣는 예전 길로 갑니다.
     */
    private fun ytDocumentStartSupported(): Boolean {
        return try {
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * v2.3.4 (사용자 지시): 유튜브 스크립트가 **실행되기 직전(0ms)** 에 광고 정보를 지우는 스크립트를
     * 탭마다 걸어 둡니다. 이렇게 하면 광고가 붙기 전에 재생 정보가 비어 있어, 광고가 1~2초
     * 멈춰 선 화면이 보였다가 넘어가는 일이 없습니다.
     *
     * `유튜브 광고 차단` 스위치가 꺼져 있으면 핸들을 걸지 않고(또는 걷어 내) **아무것도 하지 않습니다.**
     * 첫 영상이든 탭 안에서 갈아탄 두 번째·세 번째 영상이든 광고 JSON·광고 서버를 건드리지 않습니다.
     */
    private fun installYouTubeDocumentScripts(tab: ShieldWebView) {
        removeYouTubeDocumentScripts(tab)
        if (!ytAdBlockOn) return
        if (!ytDocumentStartSupported()) return
        try {
            val handler = WebViewCompat.addDocumentStartJavaScript(
                tab,
                Scripts.YOUTUBE_AD_HOOK,
                setOf("*")
            )
            ytDocumentScripts[tab] = handler
        } catch (t: Throwable) {
        }
    }

    /** 탭에 걸어 둔 문서 시작 스크립트를 걷어 냅니다 (스위치를 끄거나 탭을 닫을 때). */
    private fun removeYouTubeDocumentScripts(tab: ShieldWebView) {
        try {
            ytDocumentScripts.remove(tab)?.remove()
        } catch (t: Throwable) {
        }
    }

    /**
     * v2.3.5 (사용자 지시 1-1): 작은 창(PiP)이나 배경 재생을 쓰는 동안에는, 유튜브가
     * `visibilityState` 를 보고 영상을 멈추지 않도록 **문서가 시작되는 순간(0ms)** 부터 잠금
     * 스크립트를 걸어 둡니다.
     *
     * 유튜브 스크립트(`Scripts.youtube`)는 페이지 로딩이 끝난 뒤에 들어가므로, 그 전에 유튜브가
     * 먼저 `hidden` 을 보고 영상을 멈춰 버리는 틈이 있었습니다. 이 스크립트는 그 틈을 메웁니다.
     * 두 스위치가 모두 꺼져 있으면 걸지 않습니다(유튜브도 평소처럼 동작).
     */
    private fun installVisibilityLock(tab: ShieldWebView) {
        removeVisibilityLock(tab)
        if (!pipOn && !backgroundPlayOn) return
        if (!ytDocumentStartSupported()) return
        try {
            visibilityScripts[tab] = WebViewCompat.addDocumentStartJavaScript(
                tab,
                Scripts.YOUTUBE_VISIBLE_LOCK,
                setOf("*")
            )
        } catch (t: Throwable) {
        }
    }

    /** 탭에 걸어 둔 visibility 잠금 스크립트를 걷어 냅니다 (v2.3.5). */
    private fun removeVisibilityLock(tab: ShieldWebView) {
        try {
            visibilityScripts.remove(tab)?.remove()
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- https · downloads

    /** 🔒 / ⚠ beside the address bar, reflecting how the page is actually connected. */
    private fun updateSecurityIcon(url: String?) {
        val page = url ?: ""
        val label = when {
            page.startsWith("https://") -> "🔒"
            page.startsWith("http://") -> "⚠"
            else -> ""
        }
        lockIcon.text = label
        lockIcon.setTextColor(if (label == "⚠") 0xFFFFB300.toInt() else 0xFF4CAF50.toInt())
    }

    private fun showConnectionInfo() {
        val url = pageUrl.ifBlank { webView.url ?: "" }
        val body = when {
            url.startsWith("https://") ->
                "🔒 보안 연결(HTTPS)로 열려 있어요. 주고받는 내용이 암호화됩니다.\n\n" + compactUrl(url).take(160)
            url.startsWith("http://") ->
                "⚠ 보안 연결이 아니에요(HTTP). 이 페이지에서 입력한 내용은 암호화되지 않습니다.\n\n" + compactUrl(url).take(160)
            else -> "지금은 지니브라우저 첫 화면이에요."
        }
        Dialogs.note(this, "연결 상태", body)
    }

    /**
     * HTTPS 우선 연결: an http:// address that can be served over TLS is lifted to https://
     * before it loads. Localhost and bare IPs are skipped (they usually have no certificate),
     * and a host that already failed over https is left alone so the two schemes cannot
     * bounce against each other.
     */
    private fun httpsUpgradeFor(target: String): String? {
        if (!httpsFirstOn) return null
        if (target.isBlank()) return null
        val uri = try {
            Uri.parse(target)
        } catch (t: Throwable) {
            return null
        }
        if (uri.scheme?.lowercase() != "http") return null
        if (isLocalTarget(uri)) return null
        val port = explicitPort(uri)
        if (port != -1 && port != 80) return null
        val host = uri.host?.lowercase() ?: return null
        if (httpFallbackHosts.contains(host)) return null
        httpsUpgradedHosts.add(host)
        // Uri.Builder 에는 port() 가 없어서 authority 로 다시 세웁니다(포트 80 은 사라집니다).
        return uri.buildUpon().scheme("https").authority(host).build().toString()
    }

    /** Uri 에는 port 를 읽는 속성이 없어 authority 에서 직접 꺼냅니다. 없으면 -1. */
    private fun explicitPort(uri: Uri): Int {
        val authority = uri.authority ?: return -1
        val idx = authority.lastIndexOf(':')
        if (idx < 0) return -1
        return authority.substring(idx + 1).toIntOrNull() ?: -1
    }

    private fun isLocalTarget(uri: Uri): Boolean {
        val host = uri.host?.lowercase() ?: return true
        if (host.isEmpty()) return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
        if (host.startsWith("[") || host.contains(':')) return true
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host)) return true
        if (!host.contains('.')) return true
        return false
    }

    /**
     * Comes back down to http:// once for a host whose upgraded https:// attempt failed, so a
     * site without TLS still opens instead of showing an error page or reloading in a loop.
     */
    private fun fallBackToHttp(url: String) {
        if (url.isBlank()) return
        val uri = try {
            Uri.parse(url)
        } catch (t: Throwable) {
            return
        }
        if (uri.scheme?.lowercase() != "https") return
        val host = uri.host?.lowercase() ?: return
        if (!httpsUpgradedHosts.remove(host)) return
        if (!httpFallbackHosts.add(host)) return
        val port = explicitPort(uri)
        val authority = if (port <= 0 || port == 443) host else host + ":" + port
        val plain = uri.buildUpon().scheme("http").authority(authority).build().toString()
        toast("이 사이트는 HTTPS를 지원하지 않아 일반 연결로 열었어요")
        handler.post { if (!isFinishing && !isDestroyed) webView.loadUrl(plain) }
    }

    private fun openDownloadsFolder() {
        DownloadsFolder.open(this)
    }

    // ---------------------------------------------------------------- 오류 기록 (v2.1.9)

    /**
     * 지난번 실행에서 앱이 예기치 않게 꺼졌다면, 그 기록을 창으로 보여 줍니다.
     *
     * 스택 기록이 있으면 그것을, 스택 없이 꺼졌으면(네이티브 오류 등) 꺼지기 직전에 하던 일을
     * 보여 줍니다. 창의 `복사` 로 클립보드에, `파일로 저장` 으로 폰의 Download/CleanShield 폴더에
     * 사본을 낼 수 있습니다. 기록 파일은 앱 안(`filesDir/crashlogs`)에도 남아 있습니다.
     */
    private fun showLastCrashIfAny() {
        val crash = CrashLog.peek(this)
        val step = CrashLog.peekStep(this)
        if (crash == null && step == null) return
        // 첫 화면을 다 그린 뒤에 띄웁니다. 화면을 만드는 도중에 창을 띄우면 그 자체가 문제가 됩니다.
        handler.postDelayed({
            try {
                showCrashLogDialog(crash, step)
            } catch (t: Throwable) {
            }
        }, 700)
    }

    private fun showCrashLogDialog(crash: String?, step: String?) {
        if (isFinishing || isDestroyed) return
        val body = crash ?: (
            "스택 기록 없이 꺼졌어요(네이티브 오류일 수 있어요).\n" +
                "앱이 예외를 남기지 못하고 종료됐습니다.\n\n" +
                "지난번 마지막 동작:\n" + (step ?: "(메모 없음)")
            )
        val message = if (crash != null) {
            "앱이 예기치 않게 종료됐어요. 아래 내용을 [복사] 하거나 [파일로 저장] 해 보내 주시면 원인을 찾을 수 있어요." +
                (if (step != null) "\n\n지난번 마지막 동작: " + step else "")
        } else {
            "앱이 아무 스택도 남기지 못하고 꺼졌어요. 위 내용을 [복사] · [파일로 저장] 해 보내 주세요."
        }
        val view = android.widget.TextView(this).apply {
            text = body
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Skin.text(this@MainActivity))
            setTextIsSelectable(true)
            setLineSpacing(Skin.dp(this@MainActivity, 2).toFloat(), 1f)
            setPadding(0, 0, 0, Skin.dp(this@MainActivity, 6))
        }
        Dialogs.show(
            activity = this,
            title = "🛠 지난번 오류 기록",
            content = view,
            buttons = listOf(
                DlgButton("복사", DlgButton.Role.PRIMARY) { copyCrashLog(body) },
                DlgButton("파일로 저장") { saveCrashLog(body) },
                DlgButton("닫기")
            ),
            message = message,
            maxHeightFraction = 0.72f,
            // 창을 닫으면 보여 줄 기록만 지웁니다. crashlogs 폴더의 사본은 그대로 둡니다.
            onDismiss = { CrashLog.clear(this) }
        )
    }

    /** 오류 기록을 클립보드로. 사용자가 직접 보내기 전에는 어디로도 가지 않습니다. */
    private fun copyCrashLog(text: String) {
        try {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("지니브라우저 오류 기록", text))
            toast("오류 기록을 복사했어요")
        } catch (t: Throwable) {
            toast("복사하지 못했어요")
        }
    }

    /** 오류 기록을 폰의 Download/CleanShield 폴더에 txt 파일로 저장합니다. */
    private fun saveCrashLog(text: String) {
        val name = CrashLog.export(this, text)
        if (name != null) {
            toast("Download/CleanShield 폴더에 저장했어요: " + name)
        } else {
            toast("파일로 저장하지 못했어요. [복사] 로 보내 주세요")
        }
    }

    /**
     * v2.1.8 (요구사항 1): 열려 있는 모달 창을 모두 닫습니다.
     * 목록 열기·영상 열기처럼 화면을 크게 바꾸는 순간에 불러, 부모 창이 뒤에 남지 않게 합니다.
     */
    private fun closeAllModals() {
        try {
            downloadsSheet?.dismiss()
        } catch (t: Throwable) {
        }
        downloadsSheet = null
        try {
            settingsDialog?.dismiss()
        } catch (t: Throwable) {
        }
        settingsDialog = null
        try {
            videoSheetDialog?.dismiss()
        } catch (t: Throwable) {
        }
        videoSheetDialog = null
        try {
            tabSwitcherDialog?.dismiss()
        } catch (t: Throwable) {
        }
        tabSwitcherDialog = null
        try {
            ytQueueDialog?.dismiss()
        } catch (t: Throwable) {
        }
        ytQueueDialog = null
        // 위에서 직접 닫은 것들 말고도 그릇에 남은 창이 있으면 한 번 더 닫습니다.
        modals.closeAll()
    }

    /** 창 하나를 그릇에 올리고, 닫힐 때 스스로 빠지게 합니다. */
    private fun trackModal(tag: String, dialog: AlertDialog): AlertDialog {
        modals.register(tag) {
            try {
                dialog.dismiss()
            } catch (t: Throwable) {
            }
        }
        dialog.setOnDismissListener { modals.forget(tag) }
        return dialog
    }

    /** Android 12 이하에서 예전 공개 파일까지 보여 주려고 파일 읽기 권한을 **한 번만** 묻습니다. */
    private var askedLegacyStorage = false

    private fun requestLegacyStorageOnce() {
        if (askedLegacyStorage) return
        askedLegacyStorage = true
        try {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
        } catch (t: Throwable) {
        }
    }

    /**
     * ⬇ 시트·첫 화면·🛡 설정에서 여는 앱 안 다운로드 목록 (v1.5.0 → v2.1.8).
     * v2.1.8 (요구사항 1): 열기 전에 열려 있는 다른 창(설정·영상 다운로드·목록)을 **모두** 닫습니다.
     */
    private fun showDownloadsList() {
        if (isFinishing || isDestroyed) return
        closeAllModals()
        // v2.1.8 (요구사항 2): 새로 받은 파일은 앱 보관함에 있어 권한이 없어도 보입니다.
        // Android 12 이하에서 **예전에 공개 Download 폴더에 받아 둔 파일**까지 함께 보려면
        // 파일 읽기 권한이 필요하므로, 한 번만 조용히 묻고 거절해도 목록은 엽니다.
        if (DownloadsStore.needsLegacyPermission(this)) requestLegacyStorageOnce()
        try {
            val sheet = DownloadsSheet(
                activity = this,
                onNeedsDeleteApproval = { uris -> requestPublicDelete(uris) },
                onPickPhoneVideo = { pickPhoneVideo() },
                // v2.1.6 (요청 2): 🕒 최근 본 영상에서 웹 영상을 고르면 그 페이지로 갑니다.
                onOpenWeb = { url -> openRecentWebVideo(url) },
                // v2.1.8 (요구사항 5): 재생 창의 🔴 로 포커스 녹화를 시작합니다.
                onRecordVideo = { rect -> startFocusRecording(rect) }
            )
            // 창이 닫히면 앱이 들고 있는 참조도 비웁니다(뒤에 창이 남지 않게).
            sheet.onClosed = { if (downloadsSheet === sheet) downloadsSheet = null }
            downloadsSheet = sheet
            sheet.show()
        } catch (t: Throwable) {
            // v2.2.0: 목록을 열다 낸 예외는 삼키지 말고 기록해 둡니다(다음 실행에서 창으로 보여 줌).
            CrashLog.record(this, t, "다운로드 목록 창 만들기")
            toast("다운로드 목록을 열지 못했어요")
        }
    }

    /**
     * 다운로드 탐색기의 `📱 폰 영상` (v2.1.5, 요청 3).
     *
     * 안드로이드 파일 선택기(ACTION_OPEN_DOCUMENT)를 video 타입으로 열어, 휴대폰에 저장된 동영상을
     * 고르면(content://...) 바로 앱 안 재생 창([VideoPlayerDialog])으로 엽니다.
     */
    private fun pickPhoneVideo() {
        // v2.1.7 (요구사항 4): 영상을 고르러 가기 전에 목록 창을 확실히 닫고 참조도 비웁니다.
        // 그래야 재생을 마치고 돌아와도 뒤에 목록 창이 다시 남지 않습니다.
        // v2.1.8 (요구사항 1): 설정·영상 다운로드 창이 함께 떠 있어도 모두 닫습니다.
        closeAllModals()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQ_PICK_VIDEO)
        } catch (t: Throwable) {
            toast("폰의 파일 선택기를 열지 못했어요")
        }
    }

    /** 폰에서 고른 동영상을 앱 안 재생 창으로 열고, 다 보면 다운로드 탐색기로 돌아옵니다. */
    private fun openPhoneVideo(uri: Uri) {
        var name = "폰 동영상"
        try {
            val cursor = contentResolver.query(uri, null, null, null, null)
            cursor?.use { c ->
                val index = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && c.moveToFirst()) {
                    val found = c.getString(index)
                    if (!found.isNullOrBlank()) name = found
                }
            }
        } catch (t: Throwable) {
        }
        // 📱 로 고른 영상도 앱 안 재생 창(확대·오프닝 건너뛰기)에서 그대로 봅니다.
        // v2.1.7 (요구사항 4): 여기서도 한 번 더 닫아, 어떤 경로로 들어와도 목록 창이 남지 않게 합니다.
        // v2.1.8 (요구사항 1): 설정·영상 다운로드 창까지 모두 닫습니다.
        closeAllModals()
        try {
            // v2.1.6 (요청 2·4): 고른 폰 영상을 🕒 최근 본 영상에서 다시 열 수 있도록,
            // 안드로이드에 "이 주소를 계속 읽어도 된다"고 적어 둡니다.
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (t: Throwable) {
            }
            // v2.1.6: 재생 창을 닫아도 뒤에 탐색기가 다시 뜨지 않습니다(요청 4).
            // v2.1.8 (요구사항 5): 재생 창 안의 🔴 로 포커스 녹화를 시작할 수 있습니다.
            val player = VideoPlayerDialog(this, name, uri)
            player.onRecord = { rect -> startFocusRecording(rect) }
            player.show()
        } catch (t: Throwable) {
            toast("영상을 열지 못했어요")
        }
    }

    /**
     * 잠근 파일의 공개 사본을 지우려면 안드로이드 확인이 필요할 때가 있습니다.
     * Android 11+ 는 시스템 확인 창을 띄우고, 그 전에는 파일 삭제를 한 번 더 시도합니다.
     */
    private fun requestPublicDelete(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                pendingLockUris = uris
                val pending = MediaStore.createDeleteRequest(contentResolver, uris)
                startIntentSenderForResult(pending.intentSender, REQ_LOCK_DELETE, null, 0, 0, 0)
                return
            } catch (t: Throwable) {
            }
        }
        val gone = LockedStore.retryDelete(this, uris)
        toast(if (gone) "원본을 지웠어요. '내 파일'에서도 사라집니다" else "원본을 지우지 못했어요")
        downloadsSheet?.reload()
    }

    // ---------------------------------------------------------------- 포커스 녹화 (v2.1.8)

    /** 포커스 녹화 화면(⏹ 정지 단추 하나만 남는 판). */
    private var focusOverlay: RecordingOverlay? = null

    /** 녹화를 시작하기 전에 계산해 둔, 잘라 낼 영상 네모(화면 좌표). */
    private var pendingRecordCrop: android.graphics.Rect? = null

    /** 녹화가 밖에서(알림의 ⏹) 끝났을 때 포커스 화면도 같이 걷어 내려고 도는지 확인. */
    private val focusWatch = object : Runnable {
        override fun run() {
            if (focusOverlay == null) return
            if (!ScreenRecordService.isRecording) {
                exitFocusRecording()
                return
            }
            handler.postDelayed(this, 700)
        }
    }

    /**
     * 🔴 포커스 녹화 시작 (v2.1.8, 요구사항 5).
     * 영상 전체화면·재생 창 안의 🔴 를 누를 때 불립니다. 앱 소리까지 담는 권한이 없으면 먼저 묻고,
     * 안드로이드의 "화면 녹화를 시작할까요?" 창을 띄웁니다. 허용하면 [ScreenRecordService] 가
     * [crop] 영역만 녹화합니다.
     */
    private fun startFocusRecording(crop: android.graphics.Rect?) {
        if (ScreenRecordService.isRecording) {
            toast("지금 녹화 중이에요. ⏹ 정지 로 끝낼 수 있어요")
            return
        }
        pendingRecordCrop = crop
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO)
            return
        }
        askScreenRecordPermission()
    }

    /** 녹화를 시작한 뒤 화면을 포커스 녹화 모드로 바꿉니다(⏹ 하나만 남김). */
    private fun enterFocusRecording() {
        if (focusOverlay != null) return
        val overlay = RecordingOverlay(this)
        overlay.onStop = { stopFocusRecording() }
        focusOverlay = overlay
        overlay.attach()
        // 앱 안 재생 창이 떠 있으면 그쪽 단추·손짓도 잠급니다.
        try {
            VideoPlayerDialog.active?.setFocusRecording(true)
        } catch (t: Throwable) {
        }
        // 녹화 중에 화면이 돌아가면 잘라 낼 네모가 어긋나므로 방향을 잠깁니다.
        try {
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } catch (t: Throwable) {
        }
        handler.removeCallbacks(focusWatch)
        handler.postDelayed(focusWatch, 700)
    }

    /** ⏹ 정지: 녹화를 끝내고 포커스 화면을 걷어 냅니다. */
    private fun stopFocusRecording() {
        val name = ScreenRecordService.lastName
        try {
            ScreenRecordService.stop(this)
        } catch (t: Throwable) {
            toast("녹화를 멈추지 못했어요")
        }
        exitFocusRecording()
        toast(
            if (name.isNotBlank()) "녹화를 저장했어요 · 다운로드 탐색기의 🔴 Recording 폴더에 있어요"
            else "녹화를 멈췄어요"
        )
    }

    /** 포커스 녹화 화면을 걷어 내고 원래 조작을 돌려줍니다. */
    private fun exitFocusRecording() {
        handler.removeCallbacks(focusWatch)
        try {
            focusOverlay?.detach()
        } catch (t: Throwable) {
        }
        focusOverlay = null
        try {
            VideoPlayerDialog.active?.setFocusRecording(false)
        } catch (t: Throwable) {
        }
        try {
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } catch (t: Throwable) {
        }
    }

    /** 안드로이드의 화면 캡처 허용 창을 띄웁니다. */
    private fun askScreenRecordPermission() {
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            startActivityForResult(manager.createScreenCaptureIntent(), REQ_SCREEN_RECORD)
        } catch (t: Throwable) {
            Dialogs.note(
                this,
                "화면 녹화를 시작하지 못했어요",
                "이 폰에서는 화면 녹화 권한 창을 열지 못했어요.\n잠시 뒤에 다시 시도해 주세요."
            )
        }
    }

    /**
     * v2.3.0 (요구사항 19): 3·2·1 카운트다운이 끝나고 화면에서 글자가 완전히 사라진 뒤 녹화를 켭니다.
     *
     * - 카운트다운 동안 재생 창·전체화면의 단추(🔴·⏹ 안내 포함)를 먼저 감춥니다.
     * - 안드로이드 녹화는 **화면에 그려진 것**을 그대로 담으므로, 숫자를 지운 뒤 120ms 를 더 기다려
     *   한 프레임도 남지 않게 한 다음 시작합니다.
     * - 실패하면 아무것도 남기지 않고 안내만 합니다.
     */
    private fun startRecordingAfterCountdown(resultCode: Int, data: Intent) {
        if (isFinishing || isDestroyed) return
        val crop = pendingRecordCrop
        pendingRecordCrop = null
        // 녹화 중이 될 화면의 단추·안내를 미리 걷어 둡니다.
        try {
            VideoPlayerDialog.active?.setFocusRecording(true)
        } catch (t: Throwable) {
        }
        topBar.visibility = View.GONE
        bottomBar.visibility = View.GONE
        fullscreenRecord?.visibility = View.GONE
        fullscreenSkip?.visibility = View.GONE

        val number = TextView(this).apply {
            textSize = 64f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = Skin.rounded(0xCC151B24.toInt(), 96, this@MainActivity)
            setPadding(dp(30), dp(14), dp(30), dp(14))
        }
        val caption = TextView(this).apply {
            text = "녹화를 시작해요"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = Skin.rounded(0xAA151B24.toInt(), 12, this@MainActivity)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { topMargin = dp(120) }
        }
        val layer = FrameLayout(this).apply {
            isClickable = true
            addView(number, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ))
            addView(caption)
            alpha = 0f
        }
        try {
            contentHolder.addView(layer, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            Pop.fadeIn(layer, 140L)
        } catch (t: Throwable) {
            toast("화면 녹화를 시작하지 못했어요")
            return
        }

        // 3 → 2 → 1 (1초씩). 마지막 숫자는 0.6초만 보여 주고 걷어 냅니다.
        val steps = listOf(3, 2, 1)
        for ((index, value) in steps.withIndex()) {
            handler.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                number.text = value.toString()
                try {
                    number.animate().cancel()
                    number.scaleX = 1.15f
                    number.scaleY = 1.15f
                    number.animate().scaleX(1f).scaleY(1f).setDuration(600L).start()
                } catch (t: Throwable) {
                }
            }, (index * 1000).toLong())
        }
        handler.postDelayed({
            // 안내 글자·숫자를 완전히 걷어 냅니다.
            try {
                Pop.disappear(layer, 140L) {
                    try {
                        contentHolder.removeView(layer)
                    } catch (t: Throwable) {
                    }
                }
            } catch (t: Throwable) {
                try {
                    contentHolder.removeView(layer)
                } catch (t2: Throwable) {
                }
            }
            // 글자가 화면에서 사라진 뒤 한 프레임 더 기다렸다가 녹화를 켭니다.
            handler.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                try {
                    ScreenRecordService.start(
                        this,
                        resultCode,
                        data,
                        withAudio = recordAudioAllowed,
                        crop = crop
                    )
                    enterFocusRecording()
                } catch (t: Throwable) {
                    toast("화면 녹화를 시작하지 못했어요")
                    showBars()
                }
            }, 220L)
        }, (steps.size * 1000).toLong())
    }

    /** 전체화면 영상에서 잘라 낼 네모(가운데 기준, 영상 비율). */
    private fun fullscreenRecordCrop(): android.graphics.Rect? {
        val view = customView ?: fullscreenHolder ?: return null
        return VideoRect.onScreen(view, fullscreenVideoAspect)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted) {
                recordAudioAllowed = true
                askScreenRecordPermission()
            } else {
                recordAudioAllowed = false
                // 소리를 담지 못해도 화면은 녹화할 수 있습니다(조용한 영상).
                Dialogs.show(
                    this,
                    "앱 소리 없이 녹화할까요?",
                    null,
                    listOf(
                        DlgButton("화면만 녹화", DlgButton.Role.PRIMARY) {
                            recordAudioAllowed = false
                            askScreenRecordPermission()
                        },
                        DlgButton("취소")
                    ),
                    "녹화하려면 마이크 권한이 필요해요. 이 권한은 앱에서 나는 **소리**를 담는 데만 쓰고, " +
                        "마이크로 주변 소리를 녹음하지는 않습니다.\n허용하지 않으면 화면만 녹화됩니다."
                )
            }
            return
        }
        if (requestCode != REQ_STORAGE) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (granted) {
            // 권한이 생겼으면 열려 있는 목록을 예전 공개 파일까지 다시 그립니다.
            if (downloadsSheet != null) downloadsSheet?.reload() else showDownloadsList()
        } else {
            toast("예전에 공개 폴더에 받은 파일은 목록에 안 보일 수 있어요")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_VIDEO) {
            if (resultCode != RESULT_OK) return
            val uri = data?.data ?: return
            // 다음에 또 열 수 있도록 읽기 권한을 기억해 둡니다(제공자가 허용할 때만).
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (t: Throwable) {
            }
            openPhoneVideo(uri)
            return
        }
        if (requestCode == REQ_SCREEN_RECORD) {
            if (resultCode != RESULT_OK || data == null) {
                pendingRecordCrop = null
                toast("화면 녹화를 취소했어요")
                return
            }
            // v2.3.0 (요구사항 19): 바로 녹화를 켜면 "시작했어요" 안내·컨트롤이 영상에 찍혔습니다.
            // 이제 3·2·1 을 화면에 띄운 뒤, 그 글자가 **완전히 사라진 다음** 녹화를 시작합니다.
            startRecordingAfterCountdown(resultCode, data)
            return
        }
        if (requestCode == REQ_VPN_PERMISSION) {
            // v2.3.1 (요구사항 3): 안드로이드 VPN 권한 팝업의 답.
            val server = pendingVpnServer
            pendingVpnServer = null
            if (resultCode == RESULT_OK && server != null) {
                startVpn(server)
            } else if (resultCode == RESULT_OK) {
                toast("서버를 다시 골라 주세요")
            } else {
                toast("VPN 권한을 허용하지 않아 연결하지 않았어요")
            }
            return
        }
        if (requestCode == REQ_VOICE) {
            val chat = voiceChat
            voiceChat = null
            if (resultCode == RESULT_OK && data != null) {
                val results = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                val heard = results?.firstOrNull().orEmpty().trim()
                if (heard.isNotEmpty()) chat?.setVoiceText(heard) else toast("말을 알아듣지 못했어요")
            }
            return
        }
        if (requestCode != REQ_LOCK_DELETE) return
        val uris = pendingLockUris
        pendingLockUris = emptyList()
        val gone = LockedStore.retryDelete(this, uris)
        toast(
            when {
                gone -> "원본을 지웠어요. '내 파일'에서도 사라집니다"
                resultCode == RESULT_OK -> "잠갔어요. 원본은 안드로이드 확인 뒤에도 남아 있어요"
                else -> "원본 지우기를 취소했어요. 파일은 앱 안에만 잠겨 있어요"
            }
        )
        downloadsSheet?.reload()
    }

    // ---------------------------------------------------------------- navigation guard

    /**
     * Every top-level navigation passes here.
     *
     * 1. Non-web schemes (intent://, market://...) are stopped: they hand the phone to an app.
     * 2. Link-shortener gateways (clk.sh and friends) are never opened; the real address is
     *    decoded out of the wrapper and offered instead.
     * 3. With "외부 이동 차단" on, any cross-site move - tapped or not - asks first and shows
     *    the host, so the user can see whether it is a real file host or an ad site. Real file
     *    hosts, sites the user chose to always allow, and links followed from a search engine
     *    result page go straight through.
     */
    private fun handleNavigation(request: WebResourceRequest): Boolean {
        val uri = request.url ?: return false
        val target = uri.toString()
        val scheme = uri.scheme?.lowercase() ?: ""

        // v2.3.0 (공통 요구사항 1): 인터넷이 꺼져 있으면 바깥 주소로 가지 않습니다.
        if (!NetGate.allowed(this) && !NetGate.canOpenWeb(this, target)) {
            toast(NetGate.offMessage())
            showInternetOffPage()
            return true
        }

        if (scheme != "http" && scheme != "https") {
            countBlocked("app")
            toast("외부 앱으로 넘어가는 링크를 막았어요")
            return true
        }

        if (request.isForMainFrame) {
            val upgraded = httpsUpgradeFor(target)
            if (upgraded != null) {
                handler.post { if (!isFinishing && !isDestroyed) webView.loadUrl(upgraded) }
                return true
            }
        }

        if (adBlockOn && AdBlocker.isAdGateway(target)) {
            val real = AdBlocker.unwrapGateway(target)
            countBlocked("ad")
            handler.post { showGatewayBlocked(target, real) }
            return true
        }

        if (!redirectGuardOn) return false
        if (!request.isForMainFrame) return false

        val current = pageUrl.ifBlank { webView.url ?: "" }
        if (current.isBlank()) return false
        // Our own start page: its cards are bookmarks the user picked on purpose.
        if (current.startsWith(START_ORIGIN)) return false

        val currentHost = AdBlocker.hostOfUrl(current)
        val targetHost = uri.host ?: ""
        if (currentHost.isBlank() || targetHost.isBlank()) return false
        if (AdBlocker.rootDomain(currentHost) == AdBlocker.rootDomain(targetHost)) return false
        // 검색 결과에서 링크를 눌러 다른 사이트로 가는 것은 정상 동작이라 묻지 않습니다 (v1.6.0).
        if (AdBlocker.isSearchEngineHost(currentHost)) return false
        if (allowedOnce.remove(target)) return false
        if (AdBlocker.isCleanFileHost(targetHost)) return false
        if (isHostAllowed(targetHost)) return false

        countBlocked("redirect")
        handler.post { showExternalPrompt(target, targetHost) }
        return true
    }

    private fun isHostAllowed(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        if (h.isEmpty()) return false
        if (allowedHosts.contains(h)) return true
        for (allowed in allowedHosts) {
            if (h.endsWith("." + allowed)) return true
        }
        return false
    }

    private fun allowHost(host: String) {
        val h = AdBlocker.rootDomain(host.lowercase())
        if (h.isBlank()) return
        allowedHosts.add(h)
        prefs.edit().putStringSet("allowed_hosts", HashSet(allowedHosts)).apply()
    }

    private fun showExternalPrompt(target: String, host: String) {
        if (isFinishing || isDestroyed) return
        val adSuspect = AdBlocker.isAdUrl(target)
        val kind = when {
            AdBlocker.isCleanFileHost(host) -> "파일 저장 사이트"
            adSuspect -> "⚠ 광고 사이트로 보입니다"
            else -> "다른 사이트"
        }
        Dialogs.show(
            this,
            "외부 사이트로 이동",
            null,
            listOf(
                DlgButton("이동", DlgButton.Role.PRIMARY) {
                    allowedOnce.add(target)
                    webView.loadUrl(target)
                },
                DlgButton("항상 허용") {
                    allowHost(host)
                    allowedOnce.add(target)
                    webView.loadUrl(target)
                },
                DlgButton("취소")
            ),
            host + "\n\n" + kind + "\n\n이 사이트로 이동할까요?"
        )
    }

    private fun showGatewayBlocked(target: String, real: String?) {
        if (isFinishing || isDestroyed) return
        val gateway = AdBlocker.hostOfUrl(target)
        if (real == null) {
            toast("광고 경유 링크를 막았어요 (" + gateway + ")")
            return
        }
        val realHost = AdBlocker.hostOfUrl(real)
        Dialogs.show(
            this,
            "광고를 건너뜁니다",
            null,
            listOf(
                DlgButton("실제 주소로 이동", DlgButton.Role.PRIMARY) {
                    allowedOnce.add(real)
                    webView.loadUrl(real)
                },
                DlgButton("취소")
            ),
            gateway + " 광고 페이지 대신 실제 주소로 바로 갈 수 있어요.\n\n" +
                realHost + "\n" + real.take(140)
        )
    }

    // ---------------------------------------------------------------- address bar

    private fun goFromAddressBar() {
        val text = urlBar.text?.toString()?.trim() ?: ""
        if (text.isEmpty()) return
        hideQuickPanel()
        urlBar.clearFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(urlBar.windowToken, 0)
        // v2.3.0 (공통 요구사항 1): 외부 인터넷이 꺼져 있으면 열지 않고 이유를 보여 줍니다.
        if (!NetGate.allowed(this)) {
            toast(NetGate.offMessage())
            showInternetOffPage()
            return
        }
        // v2.3.0 (요구사항 5): 주소를 치고 이동할 때 **보고 있던 탭을 덮어쓰지 않습니다.**
        // 첫 화면을 보고 있었다면 그 탭에서 바로 열고, 실제 페이지를 보고 있었다면 새 탭으로 엽니다.
        val target = normalizeAddress(text)
        if (isHomePage()) {
            webView.loadUrl(target)
        } else {
            openNewTab(target)
        }
    }

    /**
     * v2.3.0 (공통 요구사항 1): 외부 인터넷이 꺼졌을 때 보여 주는 앱 안 안내 화면.
     * 받아 둔 파일은 그대로 볼 수 있다는 것까지 이 화면에서 알려 줍니다.
     */
    private fun showInternetOffPage() {
        hideQuickPanel()
        hidePeek()
        showBars()
        pageUrl = START_ORIGIN
        updateSecurityIcon(null)
        urlBar.setText("")
        try {
            webView.stopLoading()
        } catch (t: Throwable) {
        }
        try {
            webView.loadDataWithBaseURL(
                START_ORIGIN,
                NetGate.blockedPageHtml(Skin.dark(this)),
                "text/html",
                "UTF-8",
                null
            )
        } catch (t: Throwable) {
            toast(NetGate.offMessage())
        }
    }

    private fun normalizeAddress(input: String): String {
        val text = input.trim()
        if (text.startsWith("https://")) return text
        if (text.startsWith("http://")) return httpsUpgradeFor(text) ?: text
        if (text.startsWith("about:") || text.startsWith("file:")) return text
        val looksLikeHost = text.contains('.') && !text.contains(' ')
        if (looksLikeHost) return "https://" + text
        return "https://www.google.com/search?q=" + Uri.encode(text)
    }

    private fun compactUrl(url: String): String {
        return url.removePrefix("https://").removePrefix("http://").removeSuffix("/")
    }

    /** 🏠: back to the browser's own start page (the one shown when the app opens). */
    private fun goHome() {
        hideQuickPanel()
        hidePeek()
        clearDetectedMedia()
        // v2.0.0 (요청 9): 홈으로 가면 세대 번호를 올려 이전 페이지의 감지 결과를 버립니다.
        activeTabOrNull()?.let { it.pageGen = it.pageGen + 1 }
        showBars()
        translated = false
        translating = false
        updateTranslateButton()
        pageUrl = START_ORIGIN
        updateSecurityIcon(null)
        urlBar.setText("")
        urlBar.clearFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(urlBar.windowToken, 0)
        applyTextZoom()
        // v2.3.0 (공통 요구사항 1): 인터넷이 꺼져 있으면 첫 화면 대신 안내를 보여 줍니다.
        if (!NetGate.allowed(this)) {
            showInternetOffPage()
            return
        }
        webView.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
    }

    private fun isHomePage(): Boolean {
        val url = pageUrl.ifBlank { webView.url ?: "" }
        return url.isBlank() || url.startsWith(START_ORIGIN) || url.startsWith("data:text/html")
    }

    /** 홈을 보고 있을 때만 첫 화면을 새로 그립니다(즐겨찾기·순위가 바뀌었을 때). */
    private fun refreshHomeIfShown() {
        if (!isHomePage()) return
        try {
            webView.loadDataWithBaseURL(START_ORIGIN, homeHtml(), "text/html", "UTF-8", null)
        } catch (t: Throwable) {
        }
    }

    /** 첫 화면 HTML. 홈으로 올 때마다 자주 가는 사이트 순위와 인기 검색어를 새로 그립니다. */
    private fun homeHtml(): String {
        val params = HomePage.Params(
            dark = Skin.dark(this),
            fontStack = Skin.webFontStack(this),
            fontFace = homeFontFace(),
            fontScale = Skin.scalePercent(this),
            favorites = favorites(),
            top = try {
                visitStats.top(5)
            } catch (t: Throwable) {
                emptyList()
            },
            trending = trending,
            trendingSource = trendingSource
        )
        return try {
            HomePage.html(params)
        } catch (t: Throwable) {
            HomePage.html(params.copy(favorites = emptyList(), top = emptyList(), trending = emptyList(), fontFace = ""))
        }
    }

    /** 홈 HTML 에 넣을 글꼴 정의. 기본 글꼴이면 빈 문자열입니다. */
    private fun homeFontFace(): String {
        return Skin.webFontFace(this, ASSET_ORIGIN)
    }

    // ---------------------------------------------------------------- favorites

    private fun loadPins(): MutableList<HomePage.Fav> {
        val out = ArrayList<HomePage.Fav>()
        val array = try {
            JSONArray(prefs.getString("pins", "[]") ?: "[]")
        } catch (t: Throwable) {
            JSONArray()
        }
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val url = entry.optString("url")
            if (url.isBlank()) continue
            val label = entry.optString("label").ifBlank { AdBlocker.hostOfUrl(url) }
            out.add(HomePage.Fav(label, url, true))
        }
        return out
    }

    private fun savePins(items: List<HomePage.Fav>) {
        val array = JSONArray()
        for (item in items) {
            if (!item.pinned) continue
            array.put(JSONObject().apply {
                put("label", item.label)
                put("url", item.url)
            })
        }
        prefs.edit().putString("pins", array.toString()).apply()
    }

    private fun hiddenDefaults(): MutableSet<String> {
        return HashSet(prefs.getStringSet("hidden_favs", emptySet()) ?: emptySet())
    }

    /** 첫 화면 즐겨찾기 = 기본 5곳(숨기지 않은 것) + 사용자가 추가한 곳. */
    private fun favorites(): List<HomePage.Fav> {
        val out = ArrayList<HomePage.Fav>()
        val hidden = hiddenDefaults()
        for (fav in DEFAULT_FAVS) {
            if (!hidden.contains(fav.url)) out.add(fav)
        }
        out.addAll(loadPins())
        return out
    }

    private fun showHomeLongPress(kind: String, url: String, title: String) {
        if (isFinishing || isDestroyed) return
        if (url.isBlank()) return
        val host = AdBlocker.hostOfUrl(url)
        val label = title.ifBlank { host }
        if (kind == "fav") {
            val isPin = loadPins().any { it.url == url }
            Dialogs.show(
                this,
                label,
                null,
                listOf(
                    DlgButton("☆ 빼기", DlgButton.Role.DANGER) {
                        if (isPin) {
                            savePins(loadPins().filter { it.url != url })
                        } else {
                            val hidden = hiddenDefaults()
                            hidden.add(url)
                            prefs.edit().putStringSet("hidden_favs", hidden).apply()
                        }
                        toast("즐겨찾기에서 뺐어요")
                        refreshHomeIfShown()
                    },
                    DlgButton("열기", DlgButton.Role.PRIMARY) { webView.loadUrl(url) },
                    DlgButton("✕")
                ),
                host + "\n\n즐겨찾기에서 뺄까요?"
            )
            return
        }
        Dialogs.show(
            this,
            label,
            null,
            listOf(
                DlgButton("⭐ 추가", DlgButton.Role.PRIMARY) {
                    addPin(label, url)
                },
                DlgButton("🗑️ 삭제", DlgButton.Role.DANGER) {
                    removeVisit(url)
                },
                DlgButton("✕")
            ),
            host + "\n\n이 사이트를 어떻게 할까요?"
        )
    }

    private fun addPin(label: String, url: String) {
        val pins = loadPins()
        if (pins.any { it.url == url }) {
            toast("이미 즐겨찾기에 있어요")
            return
        }
        val host = AdBlocker.hostOfUrl(url)
        val root = AdBlocker.rootDomain(host)
        if (root.isNotBlank()) {
            // 기본 바로가기와 같은 사이트라면 기본 쪽을 숨겨 중복을 막습니다.
            val hidden = hiddenDefaults()
            var changed = false
            for (fav in DEFAULT_FAVS) {
                if (AdBlocker.rootDomain(AdBlocker.hostOfUrl(fav.url)) == root) {
                    hidden.add(fav.url)
                    changed = true
                }
            }
            if (changed) prefs.edit().putStringSet("hidden_favs", hidden).apply()
        }
        pins.add(HomePage.Fav(label.take(12), url, true))
        savePins(pins)
        toast("즐겨찾기에 추가했어요")
        refreshHomeIfShown()
    }

    private fun removeVisit(url: String) {
        val removed = try {
            visitStats.remove(url)
        } catch (t: Throwable) {
            false
        }
        toast(if (removed) "자주 가는 사이트에서 지웠어요" else "목록에 없는 사이트예요")
        refreshHomeIfShown()
    }

    // ---------------------------------------------------------------- visit stats

    /** 실제 웹페이지가 다 열렸을 때 사이트 방문 횟수를 한 번 셉니다. */
    private fun rememberVisit(title: String?) {
        val url = pageUrl
        if (url.isBlank()) return
        if (url.startsWith(START_ORIGIN) || url.startsWith("data:") || url.startsWith("about:")) return
        try {
            visitStats.record(url, title)
        } catch (t: Throwable) {
        }
    }

    /** 제목이 늦게 도착했을 때 횟수는 그대로 두고 제목만 채웁니다. */
    private fun retitleVisit(title: String?) {
        val url = pageUrl
        if (url.isBlank() || title.isNullOrBlank()) return
        if (url.startsWith(START_ORIGIN) || url.startsWith("data:") || url.startsWith("about:")) return
        try {
            visitStats.retitle(url, title)
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- trending

    /** 실시간 인기 검색어를 받아 옵니다. 이미 받아 둔 게 있으면 그대로 씁니다. */
    private fun loadTrendingIfNeeded() {
        val cached = Trending.cached()
        if (cached != null && cached.items.isNotEmpty()) {
            trending = cached.items
            trendingSource = cached.source
            return
        }
        if (trendingLoading) return
        trendingLoading = true
        Thread {
            val feed = try {
                Trending.fetch()
            } catch (t: Throwable) {
                null
            }
            handler.post {
                trendingLoading = false
                if (feed != null && feed.items.isNotEmpty()) {
                    trending = feed.items
                    trendingSource = feed.source
                    refreshHomeIfShown()
                }
            }
        }.start()
    }

    // ---------------------------------------------------------------- blocking counters

    private var badgePending = false

    private fun countBlocked(kind: String) {
        blockedTotal.incrementAndGet()
        if (!badgePending) {
            badgePending = true
            handler.postDelayed({
                badgePending = false
                renderAdBadge(blockedTotal.get())
            }, 200)
        }
    }

    private fun renderAdBadge(total: Int) {
        adBadge.text = if (total > 99) "99+" else total.toString()
        adBadge.visibility = View.VISIBLE
    }

    private fun updateShieldIcon() {
        shieldBtn.setTextColor(if (adBlockOn) accent else muted)
    }

    // ---------------------------------------------------------------- settings

    private fun showShieldSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), 0, dp(2), dp(2))
        }

        /**
         * 스위치 한 줄. 누르는 즉시 저장하고 그 자리에서 바로 적용합니다.
         * 예전에는 아래 "저장"을 눌러야만 반영돼서, 끄고 창을 닫으면 다시 켜진 것처럼 보였습니다.
         */
        fun addSwitch(title: String, checked: Boolean, subtitle: String?, onChange: (Boolean) -> Unit) {
            val sw = Switch(this).apply {
                text = title
                textSize = 15f
                isChecked = checked
                setTextColor(ink)
                setPadding(0, dp(13), 0, dp(13))
                minHeight = dp(54)
                gravity = Gravity.CENTER_VERTICAL
            }
            sw.setOnCheckedChangeListener { _, value -> onChange(value) }
            box.addView(sw)
            if (subtitle != null) {
                box.addView(TextView(this).apply {
                    text = subtitle
                    textSize = 11.5f
                    setTextColor(inkSoft)
                    setPadding(dp(2), 0, dp(2), dp(10))
                })
            }
        }

        fun save(key: String, value: Boolean) {
            prefs.edit().putBoolean(key, value).apply()
        }

        // --- v2.3.0 (공통 요구사항 1): 🌐 외부 인터넷 연결 허용 — 모든 설정의 맨 위
        addSwitch(
            "🌐 외부 인터넷 연결 허용",
            internetOn,
            "끄면 웹페이지·검색·AI·번역·새 버전 확인·내려받기·VPN 이 모두 멈춥니다. " +
                "이미 받아 둔 파일은 다운로드 탐색기와 내장 플레이어에서 그대로 볼 수 있어요."
        ) { on ->
            internetOn = on
            NetGate.setAllowed(this, on)
            if (!on) {
                // 밖으로 나가던 일을 지금 즉시 멈춥니다.
                try {
                    DownloadService.stopAll(this)
                } catch (t: Throwable) {
                }
                try {
                    UpdateDownloadService.cancel(this)
                } catch (t: Throwable) {
                }
                try {
                    VpnTunnel.disconnect(this)
                } catch (t: Throwable) {
                }
                stopVpnWatch()
                // 보고 있던 웹페이지는 앱 안의 안내 화면으로 바꿔, 왜 안 열리는지 분명히 보여 줍니다.
                if (!isHomePage()) showInternetOffPage()
                toast("외부 인터넷 연결을 껐어요. 받아 둔 파일은 그대로 볼 수 있어요")
            } else {
                toast("외부 인터넷 연결을 켰어요")
                reloadIfWebPage()
            }
        }

        addSwitch("광고 · 팝업 차단", adBlockOn, null) { on ->
            adBlockOn = on
            save("adblock", on)
            updateShieldIcon()
            toast(if (on) "광고 차단을 켰어요" else "광고 차단을 껐어요")
        }
        addSwitch("외부 이동 차단 (리다이렉트 방어)", redirectGuardOn, null) { on ->
            redirectGuardOn = on
            save("guard", on)
        }
        // v2.3.1 (요구사항 1): 스크롤할 때 바를 숨길지 스스로 고릅니다(기본 꺼짐).
        addSwitch(
            "스크롤할 때 툴바 숨기기",
            barsAutoHideOn,
            "켜면 아래로 스크롤할 때 주소창·하단 툴바가 숨습니다. 숨은 뒤 화면 맨 위·아래 가장자리를 " +
                "터치하면 바로 돌아옵니다. 기본은 꺼짐(늘 보임)이라, 유튜브처럼 안쪽만 스크롤되는 화면에서도 " +
                "바가 사라진 채 잠기지 않아요."
        ) { on ->
            barsAutoHideOn = on
            save("hide_bars_on_scroll", on)
            if (!on) resetBars()
            toast(if (on) "스크롤할 때 툴바를 숨겨요" else "툴바를 늘 보이게 했어요")
        }

        addSwitch("유튜브 광고 차단 · 자동 건너뛰기", ytAdBlockOn, null) { on ->
            ytAdBlockOn = on
            save("ytadblock", on)
            // v2.3.4 (사용자 지시): 스위치를 켜고 끄면 문서 시작 스크립트를 곧바로 겁니다/걷어 냅니다.
            // 끄면 광고 JSON·광고 서버를 하나도 건드리지 않습니다(탭 안에서 갈아탄 영상 포함).
            for (tab in tabs) installYouTubeDocumentScripts(tab)
            if (isYouTubePage()) webView.reload()
        }
        addSwitch("유튜브 백그라운드 재생", backgroundPlayOn, "화면을 꺼도 소리가 이어집니다") { on ->
            backgroundPlayOn = on
            save("bgplay", on)
            // v2.3.5: 문서 시작 visibility 잠금도 스위치에 맞춰 다시 겁니다.
            for (tab in tabs) installVisibilityLock(tab)
            try {
                webView.evaluateJavascript(Scripts.bgToggle(on), null)
            } catch (t: Throwable) {
            }
            if (on) {
                if (isYouTubePage()) webView.onResume()
                toast("화면을 꺼도 유튜브 소리가 계속 나요")
            } else {
                if (sleepRemainingMs() <= 0) stopBackgroundPlayService()
                toast("백그라운드 재생을 껐어요")
            }
        }
        addSwitch(
            "동영상 작은 창(PiP)",
            pipOn,
            "영상을 보다가 홈으로 나가면 작은 창으로 계속 봅니다"
        ) { on ->
            pipOn = on
            save("pip", on)
            // v2.3.5: 문서 시작 visibility 잠금을 스위치에 맞춰 다시 걸거나 걷어 냅니다.
            for (tab in tabs) installVisibilityLock(tab)
            if (!on) unfillPageForPip()
            toast(if (on) "홈으로 나가면 영상을 작은 창으로 계속 보여 드려요" else "작은 창을 끄면 홈으로 나갈 때 영상이 멈춥니다")
        }
        addSwitch("HTTPS 보안연결", httpsFirstOn, "http 주소를 https 로 바꿔 엽니다") { on ->
            httpsFirstOn = on
            save("httpsfirst", on)
        }
        addSwitch("HTTPS 우회연결", sniBypassOn, "통신사에서 막은 사이트를 우회 연결로 엽니다") { on ->
            sniBypassOn = on
            save("snibypass", on)
            applySniBypass(on, true)
            handler.postDelayed({ reloadIfWebPage() }, 500)
        }

        // --- v1.6.0: 테마 · 취침 타이머 · 글꼴 · 글자 크기 --------------------------

        val themeSwitch = Switch(this).apply {
            text = "🌙 다크모드"
            textSize = 15f
            isChecked = Skin.dark(this@MainActivity)
            setTextColor(ink)
            setPadding(0, dp(13), 0, dp(13))
            minHeight = dp(54)
            gravity = Gravity.CENTER_VERTICAL
        }
        themeSwitch.setOnCheckedChangeListener { _, on ->
            Skin.setDark(this, on)
            reopenSettingsOnCreate = true
            // 첫 화면을 보고 있었다면, 예전 HTML 이 되살아나지 않게 새로 그리게 합니다 (v1.7.0).
            if (isHomePage()) reloadHomeOnCreate = true
            recreate()
        }
        box.addView(themeSwitch)
        box.addView(TextView(this).apply {
            text = "켜면 상단바·주소창·첫 화면·모든 팝업이 어두운 색으로 바뀌고, 웹페이지도 어둡게 보여 줍니다."
            textSize = 11.5f
            setTextColor(inkSoft)
            setPadding(dp(2), 0, dp(2), dp(10))
        })

        val sleepRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        sleepRow.addView(TextView(this).apply {
            text = "⏱ 취침 타이머"
            textSize = 15f
            setTextColor(ink)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        // 남은 시간은 선택 상자 옆에서 1초마다 줄어드는 글자로 보여 줍니다 (v1.7.0).
        val sleepCountdown = TextView(this).apply {
            text = sleepRowLabel()
            textSize = 12f
            setTextColor(accent)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(4), 0, dp(8), 0)
        }
        sleepRow.addView(sleepCountdown)
        sleepLabel = sleepCountdown

        val sleepMinutes = listOf(0, 1, 2, 5, 10, 15, 20, 30, 60)
        val sleepNames = listOf("끄기", "1분", "2분", "5분", "10분", "15분", "20분", "30분", "1시간")
        val sleepAdapter = SkinSpinnerAdapter(this, sleepNames)
        val sleepSpinner = Spinner(this).apply {
            adapter = sleepAdapter
            background = Skin.rounded(pillBg, 12, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(dp(94), dp(38)).apply { }
        }
        // 지금 걸린 타이머와 가장 가까운 항목을 골라 둡니다.
        var selectedIndex = 0
        val leftMinutes = if (sleepUntil() <= 0) 0 else Math.round(sleepRemainingMs() / 60_000.0).toInt()
        if (leftMinutes > 0) {
            var bestGap = Int.MAX_VALUE
            for (i in sleepMinutes.indices) {
                val gap = Math.abs(sleepMinutes[i] - leftMinutes)
                if (gap < bestGap) {
                    bestGap = gap
                    selectedIndex = i
                }
            }
        }
        sleepSpinner.setSelection(selectedIndex)
        // v2.0.0 (요청 5): 처음 값을 고를 때 오는 콜백이 "취침 타이머를 껐어요" 를 띄우지 않도록,
        // 창이 뜬 뒤에야 비로소 사용자의 선택으로 받아들입니다.
        sleepSpinnerReady = false
        sleepSpinnerIndex = selectedIndex
        sleepSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!sleepSpinnerReady) return
                if (position == sleepSpinnerIndex) return
                val minutes = sleepMinutes.getOrNull(position) ?: return
                sleepSpinnerIndex = position
                setSleepTimer(minutes)
                sleepCountdown.text = sleepRowLabel()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        sleepRow.addView(sleepSpinner)
        box.addView(sleepRow)
        box.addView(TextView(this).apply {
            text = "정한 시간이 지나면 영상·소리를 멈추고 백그라운드 재생도 끝냅니다."
            textSize = 11.5f
            setTextColor(inkSoft)
            setPadding(dp(2), 0, dp(2), dp(10))
        })

        box.addView(settingRow("🔤 글꼴", Skin.fontLabel(this)) { showFontPicker() })
        box.addView(settingRow("🔠 글자 크기", Skin.scaleLabel(this)) { showScalePicker() })

        // --- v1.7.0: 좌우 스와이프로 뒤로·앞으로
        addSwitch(
            "↔ 좌우 스와이프 뒤로·앞으로",
            swipeBackOn,
            "화면 왼쪽 끝에서 밀면 뒤로, 오른쪽 끝에서 밀면 앞으로 갑니다"
        ) { on ->
            swipeBackOn = on
            save("swipeback", on)
        }

        // --- v2.0.0 (요청 1): 읽어 주기 요약
        addSwitch(
            "🔊 TTS 요약해서 읽기",
            ttsSummaryOn,
            "300자가 넘는 글은 4~5문장으로 줄여 읽습니다. 끄면 본문을 통째로 읽어요"
        ) { on ->
            ttsSummaryOn = on
            save("tts_summary", on)
            toast(
                if (on) "이제 300자가 넘는 글은 4~5문장으로 요약해 읽어요"
                else "이제 본문을 통째로 읽어요"
            )
        }

        // --- v2.1.7 (요구사항 1): ⚡ 멀티스레드 고속 다운로드
        addSwitch(
            "⚡ 멀티스레드 고속 다운로드",
            multiThreadDownloadOn,
            "서버가 나눠 받기를 허용하면 4~8갈래로 동시에 받아 더 빨리 받습니다. " +
                "안 되는 서버는 그대로 한 줄기로 받습니다."
        ) { on ->
            multiThreadDownloadOn = on
            save(DownloadService.PREF_MULTI_THREAD, on)
            toast(if (on) "이제 영상을 여러 갈래로 나눠 받아요" else "다시 한 줄기로 받아요")
        }

        // --- v2.3.0 (요구사항 1): ✨ AI 모델 — [1. 기본 / 2. 제미나이 API]
        // v2.2.5 까지의 온디바이스 모델(Qwen2.5-1.5B, 1.6GB)은 무겁고 느려 통째로 걷어 냈습니다.
        // 제미나이 API 를 고르면 사용자 키를 쓰고, 비워 두면 앱에 심어 둔 개발자 키로 답합니다.
        val aiRow = settingRow("✨ AI 모델", aiModelLabel()) { showAiModelSheet() }
        box.addView(aiRow)
        box.addView(TextView(this).apply {
            text = "기본은 열쇠 없이 바로 쓰는 무료 AI 이고, 제미나이 API 는 키를 넣으면 더 똑똑하게 답해요. " +
                "키를 비워 두면 앱에 들어 있는 키로 답합니다."
            textSize = 11.5f
            setTextColor(inkSoft)
            setPadding(dp(2), 0, dp(2), dp(10))
            isClickable = true
            setOnClickListener { showAiModelSheet() }
        })

        // --- v2.3.1 (요구사항 24): 🌐 무료 VPN(VPNGate) — 앱 안 엔진이 직접 터널을 엽니다.
        val vpnRow = settingRow("🌐 무료 VPN (IP 변경)", VpnTunnel.statusLabel(this)) { showVpnSheet() }
        box.addView(vpnRow)
        // v2.3.2 (VPN 수정 2): 창을 열어 둔 채 VPN 을 켜고 꺼도 이 줄의 글이 그대로 남지 않도록,
        // 설정 창이 열려 있는 동안 엔진 상태를 따라 바로 고칩니다(창을 닫을 때 해제).
        val vpnValue = vpnRow.tag as? TextView
        val vpnRowWatcher: (VpnPhase) -> Unit = { phase ->
            handler.post {
                vpnValue?.text = if (phase == VpnPhase.OFF) {
                    "꺼짐"
                } else {
                    VpnStatusText.label(
                        phase,
                        VpnTunnel.serverCountry(this),
                        VpnTunnel.serverIp(this)
                    )
                }
            }
        }
        VpnTunnel.addListener(vpnRowWatcher)
        settingsDismissHooks.add { VpnTunnel.removeListener(vpnRowWatcher) }
        box.addView(TextView(this).apply {
            text = "VPNGate 의 공개 서버 중 가장 빠른 곳에, 앱을 벗어나지 않고 바로 연결해요. " +
                "오픈소스 OpenVPN 엔진이 폰의 VPN 기능을 써서 터널을 열고, 실제 연결 상태와 바뀐 주소를 보여 줍니다. " +
                "외부 인터넷 연결을 끄면 VPN 도 바로 끊겨요."
            textSize = 11.5f
            setTextColor(inkSoft)
            setPadding(dp(2), 0, dp(2), dp(10))
            isClickable = true
            setOnClickListener { showVpnSheet() }
        })

        // --- v2.1.8 (요구사항 5): 설정의 `🔴 화면 녹화` 메뉴는 없앴습니다.
        // 이제는 영상 전체화면과 앱 안 재생 창 안에서 바로 🔴 를 누릅니다.

        // --- v1.7.0: 새 버전 확인 · 설치
        val updateStatus = TextView(this).apply {
            text = "지금 버전 v" + BuildConfig.VERSION_NAME + " · 눌러서 GitHub 의 최신 릴리스를 확인합니다"
            textSize = 11.5f
            setTextColor(inkSoft)
            setPadding(dp(2), 0, dp(2), dp(6))
        }
        val updateBtn = TextView(this).apply {
            text = "🔄 새 버전 확인"
            textSize = 14f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(accent)
            setPadding(0, dp(14), 0, dp(2))
            isClickable = true
            setOnClickListener { checkForUpdate(updateStatus) }
        }
        box.addView(updateBtn)
        box.addView(updateStatus)

        val stats = TextView(this).apply {
            text = "이번 실행에서 막은 광고·팝업·이동: " + blockedTotal.get() + "건"
            textSize = 12.5f
            setTextColor(inkSoft)
            setPadding(0, dp(14), 0, 0)
        }
        val note = TextView(this).apply {
            text = "외부 이동 차단을 켜면 다른 사이트로 이동할 때마다 어느 주소로 가는지 먼저 보여 줍니다. " +
                "1fichier·mediafire·mega 같은 파일 저장 사이트는 바로 열리고, 광고 경유 링크(clk.sh 등)는 건너뜁니다. " +
                "구글·네이버 같은 검색 결과에서 링크를 누르는 것은 묻지 않고 그대로 이동합니다.\n\n" +
                "유튜브 광고 차단은 영상 재생은 건드리지 않고 광고 요청과 광고 화면만 막습니다. " +
                "백그라운드 재생을 켜면 다른 앱으로 넘어가거나 화면을 꺼도 영상 소리가 이어집니다.\n\n" +
                "다운로드 목록의 파일을 길게 누르면 4자리 비밀번호로 잠글 수 있어요. 잠근 파일은 " +
                "공개 Download 폴더에서 빼서 '내 파일'·갤러리에는 보이지 않습니다.\n\n" +
                "v2.1.8 부터는 받은 파일과 화면 녹화도 처음부터 앱 보관함에 넣어 갤러리·내 파일에 보이지 않습니다. " +
                "다운로드 탐색기에서 파일을 길게 눌러 📤 폰으로 내보내면 그때만 공개 폴더에 사본이 생깁니다. " +
                "화면 녹화는 영상 전체화면이나 앱 안 재생 창의 🔴 로 시작하고, 보관함의 🔴 Recording 폴더에 저장됩니다.\n\n" +
                "HTTPS 우회연결은 통신사가 사이트 이름(SNI)을 보고 막는 연결을 기기 안에서 한 번 갈라 보내 " +
                "뚫는 기능입니다. 유튜브나 은행처럼 정상적으로 열리는 사이트에서 문제가 생기면 꺼 주세요.\n\n" +
                "v2.2.3 부터 영상 전체화면에서는 화면 왼쪽 30% 가 밝기, 오른쪽 30% 가 볼륨이고, " +
                "가운데 40% 는 손짓을 잡지 않아 유튜브 설정 팝업·목록을 그대로 스크롤할 수 있습니다. " +
                "유튜브 광고는 재생 정보에서 광고 자리를 미리 지워 0초에 바로 영상이 시작됩니다.\n\n" +
                "v2.2.4 부터는 새 버전을 앱을 켜 둔 사이 조용히 받아 두고, 다 받으면 [업데이트] 한 번으로 " +
                "설치 화면이 열립니다(설정·즐겨찾기는 그대로). 유튜브는 광고가 잠깐 떴다 지워지는 " +
                "깜발임 없이 처음부터 광고 없이 그려집니다."
            textSize = 12f
            setTextColor(inkSoft)
            setPadding(0, dp(10), 0, 0)
        }
        val folderBtn = TextView(this).apply {
            text = "📁 다운로드 목록 열기"
            textSize = 14f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(accent)
            setPadding(0, dp(14), 0, dp(4))
            // v2.1.8 (요구사항 1): 목록을 열면서 이 설정 창은 반드시 닫습니다(뒤에 남지 않게).
            // v2.2.1: 이 블록 안의 `handler` 는 View.getHandler() 입니다. closeAllModals() 로 창이
            // 닫히며 이 뷰가 떨어져 나가면 null 이 되어, 누를 때마다 앱이 꺼졌습니다.
            setOnClickListener {
                closeAllModals()
                this@MainActivity.handler.post { showDownloadsList() }
            }
        }
        val allowedInfo = TextView(this).apply {
            text = if (allowedHosts.isEmpty()) {
                "항상 허용한 사이트: 없음"
            } else {
                "항상 허용한 사이트 " + allowedHosts.size + "곳 · 눌러서 모두 지우기"
            }
            textSize = 12f
            setTextColor(if (allowedHosts.isEmpty()) inkSoft else accent)
            setPadding(0, dp(10), 0, 0)
            isClickable = allowedHosts.isNotEmpty()
            setOnClickListener {
                if (allowedHosts.isEmpty()) return@setOnClickListener
                allowedHosts.clear()
                prefs.edit().remove("allowed_hosts").apply()
                toast("항상 허용 목록을 비웠어요")
                text = "항상 허용한 사이트: 없음"
                setTextColor(inkSoft)
                isClickable = false
            }
        }
        val version = TextView(this).apply {
            text = "지니브라우저 v" + BuildConfig.VERSION_NAME + " (v" + BuildConfig.VERSION_CODE + ")" +
                (if (proxyActive) " · 우회 연결 켜짐" else "")
            textSize = 11.5f
            setTextColor(inkSoft)
            setPadding(0, dp(14), 0, 0)
        }
        box.addView(stats)
        box.addView(note)
        box.addView(folderBtn)
        box.addView(allowedInfo)
        box.addView(version)

        sleepLabel = sleepCountdown
        settingsDialog = trackModal(
            "settings",
            Dialogs.show(
                this,
                "🛡 지니브라우저 설정",
                box,
                listOf(DlgButton("닫기", DlgButton.Role.PRIMARY)),
                maxHeightFraction = 0.72f
            )
        )
        settingsDialog?.setOnDismissListener {
            modals.forget("settings")
            if (settingsDialog != null) settingsDialog = null
            // v2.3.2: 설정 창이 열려 있는 동안 붙여 둔 상태 알림을 해제합니다.
            val hooks = ArrayList(settingsDismissHooks)
            settingsDismissHooks.clear()
            for (hook in hooks) runCatching { hook() }
        }
        // 콤보 박스의 첫 선택 콜백(창이 뜨면서 한 번 오는 것)이 끝난 뒤에 사용자의 선택으로 봅니다.
        handler.postDelayed({ sleepSpinnerReady = true }, 450)
    }

    /** 설정에서 "이름 · 값" 한 줄. 누르면 고를 수 있는 창이 뜹니다. */
    private fun settingRow(title: String, value: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setPadding(0, dp(13), 0, dp(13))
            setOnClickListener { onClick() }
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(ink)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val valueView = TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(accent)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(8), 0, 0, 0)
        }
        row.addView(valueView)
        row.tag = valueView
        return row
    }

    // ---------------------------------------------------------------- AI 모델 (v2.3.0)

    /** 🛡 설정의 AI 모델 줄에 보여 줄 값. */
    private fun aiModelLabel(): String {
        val mode = AiSettings.mode(this)
        if (mode == AiSettings.MODE_GEMINI) {
            return if (AiSettings.geminiReady(this)) "제미나이 API" else "제미나이 API · 키 없음"
        }
        return "기본"
    }

    /**
     * ✨ AI 모델 고르기 (v2.3.0, 요구사항 1).
     *
     * v2.2.5 까지의 `🧠 온디바이스 모델`(Qwen2.5-1.5B, 1.6GB)은 통째로 걷어 냈습니다.
     * 이제 두 가지뿐입니다.
     *  1. 기본 — 열쇠 없이 바로 쓰는 무료 AI
     *  2. 제미나이 API — 내 키(없으면 앱에 들어 있는 키)
     */
    private fun showAiModelSheet() {
        val mode = AiSettings.mode(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(2))
        }

        fun option(number: Int, title: String, subtitle: String, selected: Boolean, pick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setPadding(dp(2), dp(10), dp(2), dp(10))
                setOnClickListener { pick() }
            }
            row.addView(TextView(this).apply {
                text = if (selected) "●" else "○"
                textSize = 15f
                setTextColor(if (selected) accent else muted)
                setPadding(0, 0, dp(10), 0)
            })
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = number.toString() + ". " + title
                    textSize = 15f
                    setTextColor(ink)
                    setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                })
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    textSize = 11.5f
                    setTextColor(inkSoft)
                    setPadding(0, dp(2), 0, 0)
                })
            })
            body.addView(row)
        }

        option(1, "기본", "열쇠 없이 바로 쓰는 무료 AI", mode == AiSettings.MODE_BASIC) {
            chooseAiMode(AiSettings.MODE_BASIC)
        }
        option(2, "제미나이 API", "내 Gemini 키로 더 똑똑하게 (키를 비우면 앱 키로 답해요)", mode == AiSettings.MODE_GEMINI) {
            chooseAiMode(AiSettings.MODE_GEMINI)
        }

        if (mode == AiSettings.MODE_GEMINI) {
            val mine = AiSettings.userKey(this)
            val value = when {
                mine.isNotBlank() -> AiSettings.maskedKey(mine)
                AiSettings.builtInKey().isNotBlank() -> "앱 키 사용 중"
                else -> "없음"
            }
            body.addView(View(this).apply {
                setBackgroundColor(Skin.divider(this@MainActivity))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    topMargin = dp(4)
                    bottomMargin = dp(4)
                }
            })
            body.addView(settingRow("🔑 내 Gemini API 키", value) { showGeminiKeyDialog() })
            body.addView(TextView(this).apply {
                text = "비워 두면 앱에 심어 둔 키로 답합니다. 키는 이 폰 안에만 저장되고 밖으로 나가지 않아요."
                textSize = 11.5f
                setTextColor(inkSoft)
                setPadding(dp(2), 0, dp(2), dp(6))
            })
        }

        Dialogs.show(
            this,
            "✨ AI 모델",
            body,
            listOf(DlgButton("닫기", DlgButton.Role.PRIMARY)),
            maxHeightFraction = 0.5f
        )
    }

    /** 갈래를 바꾸고 설정 창을 새로 그려 값이 바로 보이게 합니다. */
    private fun chooseAiMode(mode: String) {
        AiSettings.setMode(this, mode)
        toast(
            if (mode == AiSettings.MODE_GEMINI) {
                if (AiSettings.geminiReady(this)) "이제 제미나이 API 로 답해요"
                else "제미나이 API 를 골랐어요. 열쇠를 넣어 주세요"
            } else {
                "이제 기본 AI 로 답해요"
            }
        )
        closeAllModals()
        this@MainActivity.handler.post { showShieldSettings() }
        if (mode == AiSettings.MODE_GEMINI && !AiSettings.geminiReady(this)) {
            handler.postDelayed({ showGeminiKeyDialog() }, 320)
        }
    }

    /** 🔑 Gemini API 키 넣기·지우기 (v2.3.0). */
    private fun showGeminiKeyDialog() {
        val field = EditText(this).apply {
            hint = "AIza… 로 시작하는 키"
            setSingleLine(true)
            textSize = 14f
            setTextColor(ink)
            setHintTextColor(inkSoft)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(field)
            addView(TextView(this@MainActivity).apply {
                text = "Google AI Studio(aistudio.google.com)에서 발급한 키를 붙여 넣으세요. " +
                    "비워 두면 앱에 들어 있는 키로 답합니다."
                textSize = 11.5f
                setTextColor(inkSoft)
                setPadding(dp(2), dp(8), dp(2), 0)
            })
        }
        Dialogs.show(
            this,
            "🔑 제미나이 API 키",
            body,
            listOf(
                DlgButton("지우기", DlgButton.Role.DANGER) {
                    AiSettings.setUserKey(this, "")
                    toast("내 키를 지웠어요. 앱 키로 답합니다")
                    refreshSettingsLater()
                },
                DlgButton("저장", DlgButton.Role.PRIMARY) {
                    val key = field.text?.toString()?.trim().orEmpty()
                    if (key.isEmpty()) {
                        toast("키를 넣거나, 지우기를 눌러 주세요")
                    } else {
                        AiSettings.setUserKey(this, key)
                        toast("키를 저장했어요. 이제 제미나이 API 로 답해요")
                        refreshSettingsLater()
                    }
                },
                DlgButton("닫기")
            ),
            maxHeightFraction = 0.4f
        )
    }

    private fun refreshSettingsLater() {
        closeAllModals()
        this@MainActivity.handler.post { showShieldSettings() }
    }

    // ---------------------------------------------------------------- 무료 VPN (v2.3.1 → v2.3.3)

    /** VPN 창이 열려 있는 동안 그 창의 상태 줄. 창을 닫으면 null 로 지웁니다. */
    private var vpnSheetStatus: TextView? = null

    /** 같은 창의 [연결/끊기] 줄. 상태에 따라 글자와 색이 바뀝니다. */
    private var vpnSheetAction: TextView? = null

    /** v2.3.2: 실패 사유를 보여 주는 줄. */
    private var vpnSheetProblem: TextView? = null

    /** v2.3.3: 실측 속도·접속자 수·밖에서 보이는 주소를 보여 주는 줄. */
    private var vpnSheetDetail: TextView? = null

    /** v2.3.3: 기기 VPN 설정으로 가는 보조 단추(터널이 안 닫혔을 때만 보입니다). */
    private var vpnSheetSettings: TextView? = null

    /** v2.3.3: 마지막으로 잰 실제 속도·지연. 창을 닫았다 열어도 남겨 둡니다. */
    @Volatile
    private var vpnProbe: VpnSpeedProbe.Result? = null

    /** 마지막으로 잰 시각(ms). 0 이면 아직 안 쟀습니다. */
    @Volatile
    private var vpnProbeAt = 0L

    /** 지금 서버의 접속자 수(-1 이면 모름). 목록에서 찾아 채웁니다. */
    @Volatile
    private var vpnSessions = -1

    /** 엔진 상태가 바뀌면 창의 글자를 그 자리에서 고칩니다. */
    private val vpnPhaseWatcher: (VpnPhase) -> Unit = { phase ->
        handler.post {
            paintVpnSheet(phase)
            if (phase == VpnPhase.CONNECTED) {
                refreshVpnFacts()
            } else if (phase == VpnPhase.ERROR || phase == VpnPhase.DISCONNECTED) {
                val problem = vpnSheetProblem ?: return@post
                if (VpnTunnel.lastProblem(this) != null) return@post
                problem.text = if (phase == VpnPhase.ERROR) {
                    "연결이 끊겼어요. [▶ 연결] 을 누르면 더 빠른 서버를 다시 골라 붙습니다"
                } else {
                    "끊는 중이에요…"
                }
                problem.visibility = View.VISIBLE
            }
        }
    }

    /** 권한 팝업에서 돌아왔을 때 붙을 서버. */
    private var pendingVpnServer: VpnGate.Server? = null

    /** 30초마다 실측 속도·서버 목록을 다시 보고 더 빠른 곳으로 갈아타는 감시 루프. */
    private var vpnWatch: Runnable? = null

    /**
     * 🌐 무료 VPN 창 (v2.3.1 → v2.3.3).
     *
     * v2.3.3 부터는 **서버 목록을 보여 주지 않습니다**. 앱이 가장 빠른 해외 서버를 스스로 고르고,
     * 연결된 뒤에는 실제로 받아 본 속도·지연과 접속자 수를 보여 줍니다. 사용자가 할 일은
     * 켜고 끄기, 그리고 필요하면 [🔄 지금 더 빠른 서버로 교체] 한 번뿐입니다.
     */
    private fun showVpnSheet() {
        if (!NetGate.allowed(this)) {
            toast(NetGate.offMessage())
            return
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val status = TextView(this).apply {
            text = VpnTunnel.statusLabel(this@MainActivity)
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ink)
            setPadding(dp(2), dp(2), dp(2), dp(6))
        }
        body.addView(status)
        vpnSheetStatus = status

        // v2.3.2 (VPN 수정 1): 실패 사유를 그대로 보여 줍니다(가짜 "연결 중" 없음).
        val problemView = TextView(this).apply {
            text = VpnTunnel.lastProblem(this@MainActivity) ?: ""
            textSize = 12f
            setTextColor(Skin.DANGER)
            setPadding(dp(2), 0, dp(2), dp(6))
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        body.addView(problemView)
        vpnSheetProblem = problemView

        val detail = TextView(this).apply {
            text = ""
            textSize = 11.5f
            setTextColor(inkSoft)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(2), 0, dp(2), dp(10))
        }
        body.addView(detail)
        vpnSheetDetail = detail

        val action = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(10), dp(11), dp(10), dp(11))
            isClickable = true
            setOnClickListener {
                val now = VpnTunnel.phase(this@MainActivity)
                val busy = now == VpnPhase.CONNECTING || now == VpnPhase.RECONNECTING ||
                    VpnTunnel.isTearingDown()
                if (now == VpnPhase.CONNECTED || (VpnTunnel.isOn(this@MainActivity) && busy)) {
                    VpnTunnel.disconnect(this@MainActivity)
                    stopVpnWatch()
                    toast("VPN 을 끊었어요")
                } else {
                    connectVpnAskingPermission(null)
                }
            }
        }
        body.addView(action)
        vpnSheetAction = action

        // v2.3.3: 목록 대신, 지금 더 빠른 곳으로 한 번에 옮겨 줍니다.
        val swap = TextView(this).apply {
            text = "🔄 지금 더 빠른 서버로 교체"
            textSize = 13f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(accent)
            setPadding(dp(10), dp(11), dp(10), dp(11))
            isClickable = true
            background = Skin.rounded(
                if (Skin.dark(this@MainActivity)) 0xFF1B2A33.toInt() else 0xFFEFF7F9.toInt(), 14, this@MainActivity
            )
            setOnClickListener { swapToFasterServer() }
        }
        body.addView(swap)

        // v2.3.3: 터널이 안 닫혀 폰 인터넷이 막힐 때 바로 기기 VPN 설정으로 갈 수 있게 합니다.
        val settingsBtn = TextView(this).apply {
            text = "⚙ 기기 VPN 설정 열기"
            textSize = 13f
            gravity = Gravity.CENTER
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.DANGER)
            setPadding(dp(10), dp(11), dp(10), dp(11))
            isClickable = true
            visibility = View.GONE
            setOnClickListener {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS))
                } catch (t: Throwable) {
                    toast("이 폰에서 VPN 설정을 열지 못했어요")
                }
            }
        }
        body.addView(settingsBtn)
        vpnSheetSettings = settingsBtn

        val note = TextView(this).apply {
            text = "· 오픈소스 OpenVPN 엔진(libovpn3)이 앱 안에서 직접 터널을 엽니다. 다른 앱으로 넘기지 않아요.\n" +
                "· 서버는 앱이 스스로 고릅니다(한국 서버는 빼고 가장 빠른 해외 서버). 35초마다 실제 속도를 " +
                "재 보고 느려지면 더 빠른 곳으로 갈아탑니다.\n" +
                "· 연결은 폰 전체에 걸립니다. 설정에서 [외부 인터넷 연결] 을 끄면 VPN 도 바로 끊깁니다."
            textSize = 11.5f
            setTextColor(inkSoft)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(2), dp(12), dp(2), dp(2))
        }
        body.addView(note)

        VpnTunnel.addListener(vpnPhaseWatcher)
        paintVpnSheet(VpnTunnel.phase(this))
        refreshVpnFacts()

        trackModal(
            "vpn",
            Dialogs.show(
                this,
                "🌐 무료 VPN (VPNGate)",
                body,
                listOf(DlgButton("닫기", DlgButton.Role.PRIMARY)),
                maxHeightFraction = 0.78f,
                onDismiss = {
                    VpnTunnel.removeListener(vpnPhaseWatcher)
                    vpnSheetStatus = null
                    vpnSheetAction = null
                    vpnSheetProblem = null
                    vpnSheetDetail = null
                    vpnSheetSettings = null
                }
            )
        )
    }

    /**
     * v2.3.3: 실측 속도·접속자 수·밖에서 보이는 주소를 채웁니다.
     *
     * 속도는 목록 숫자가 아니라 [VpnSpeedProbe] 로 실제 받아 본 값입니다. 잰 적이 없으면
     * "아직 재는 중" 이라고 적고, 값을 지어내지 않습니다.
     */
    private fun refreshVpnFacts() {
        val detail = vpnSheetDetail ?: return
        val connected = VpnTunnel.phase(this) == VpnPhase.CONNECTED
        if (!connected) {
            detail.text = "가장 빠른 해외 서버를 골라 드려요. 연결은 한 번의 [허용] 만 누르면 됩니다."
            paintVpnSheet(VpnTunnel.phase(this))
            return
        }
        val country = VpnTunnel.serverCountry(this)?.takeIf { it.isNotBlank() } ?: "?"
        val ip = VpnTunnel.serverIp(this) ?: "?"
        val probe = vpnProbe
        val lines = ArrayList<String>()
        lines.add("VPN 서버: " + country + " · " + ip)
        lines.add(
            if (probe == null) "실측 속도: 재는 중… (35초마다 다시 잼)"
            else "실측 속도: " + probe.summary + (if (VpnSpeedProbe.isSlow(probe)) " (느림)" else " (좋음)")
        )
        if (vpnSessions >= 0) lines.add("접속자 수: " + vpnSessions + "명")
        detail.text = lines.joinToString("\n") + "\n밖에서 보이는 주소를 확인하고 있어요…"
        paintVpnSheet(VpnTunnel.phase(this))
        VpnGate.fetchEgressIp(this) { egress ->
            if (isFinishing || isDestroyed) return@fetchEgressIp
            if (VpnTunnel.phase(this) != VpnPhase.CONNECTED) return@fetchEgressIp
            val text = vpnSheetDetail ?: return@fetchEgressIp
            text.text = lines.joinToString("\n") +
                if (egress != null) "\n밖에서 보이는 주소: " + egress + " (바뀐 것을 확인했어요)"
                else "\n밖에서 보이는 주소는 확인하지 못했어요"
        }
    }

    /** VPN 창의 상태 줄·단추를 지금 상태에 맞춥니다. */
    private fun paintVpnSheet(phase: VpnPhase) {
        val status = vpnSheetStatus ?: return
        status.text = VpnStatusText.label(phase, VpnTunnel.serverCountry(this), VpnTunnel.serverIp(this))
        status.setTextColor(
            when (phase) {
                VpnPhase.CONNECTED -> accent
                VpnPhase.ERROR -> Skin.DANGER
                VpnPhase.OFF, VpnPhase.DISCONNECTED -> inkSoft
                else -> ink
            }
        )
        // v2.3.2 (VPN 수정 1): 실패 사유를 그대로 보여 줍니다.
        vpnSheetProblem?.let { problem ->
            val text = VpnTunnel.lastProblem(this).orEmpty()
            problem.text = text
            problem.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        // v2.3.3: 터널이 기기에 남아 있으면 기기 VPN 설정으로 가는 길을 열어 둡니다.
        vpnSheetSettings?.visibility =
            if (phase == VpnPhase.ERROR && VpnTunnel.hostVpnUp(this) == true) View.VISIBLE else View.GONE
        val action = vpnSheetAction ?: return
        val busy = phase == VpnPhase.CONNECTING || phase == VpnPhase.RECONNECTING ||
            VpnTunnel.isTearingDown()
        if (phase == VpnPhase.CONNECTED || (busy && VpnTunnel.isOn(this))) {
            action.text = if (phase == VpnPhase.DISCONNECTED) "■ 끊는 중…" else "■ 연결 끊기"
            action.setTextColor(Skin.DANGER)
            action.background = Skin.rounded(
                if (Skin.dark(this)) 0xFF3A2226.toInt() else 0xFFFFECEC.toInt(), 14, this
            )
        } else {
            action.text = "▶ 가장 빠른 해외 서버로 연결"
            action.setTextColor(Color.WHITE)
            action.background = Skin.rounded(Skin.ACCENT, 14, this)
        }
    }

    /**
     * VPN 을 켭니다. 서버를 고르지 않았으면 VPNGate 목록에서 가장 빠른 곳을 먼저 찾습니다.
     * 그 뒤 안드로이드 VPN 권한([android.net.VpnService.prepare])을 묻고, 허용되면 앱 안에서 붙습니다.
     */
    private fun connectVpnAskingPermission(server: VpnGate.Server?) {
        if (!NetGate.allowed(this)) {
            toast(NetGate.offMessage())
            return
        }
        if (server != null) {
            askVpnPermission(server)
            return
        }
        toast("가장 빠른 해외 서버를 찾고 있어요…")
        VpnGate.fetch(this) { servers, problem ->
            if (isFinishing || isDestroyed) return@fetch
            // v2.3.3: 한국 IP 로 막힌 사이트를 우회하려는 것이므로 **해외 서버 중 가장 빠른 곳**으로
            // 잡습니다(해외가 없으면 어쩔 수 없이 전체). 방금 느려서 갈아탄 서버는 피합니다.
            val blocked = VpnBlacklist.blocked(this)
            val pool = VpnAutoSwitch.candidates(servers.orEmpty())
            val best = pool.filter { it.ip !in blocked }.sortedWith(
                compareByDescending<VpnGate.Server> { VpnGate.rankScore(it) }
                    .thenBy { if (it.pingMs <= 0) Int.MAX_VALUE else it.pingMs }
            ).firstOrNull() ?: pool.firstOrNull()
            if (best == null) {
                toast(problem ?: "지금 쓸 수 있는 서버가 없어요")
                return@fetch
            }
            askVpnPermission(best)
        }
    }

    /** 안드로이드 VPN 권한이 없으면 시스템 팝업을 띄우고, 이미 있으면 바로 붙습니다. */
    private fun askVpnPermission(server: VpnGate.Server) {
        pendingVpnServer = server
        val intent = VpnTunnel.prepare(this)
        if (intent != null) {
            try {
                startActivityForResult(intent, REQ_VPN_PERMISSION)
            } catch (t: Throwable) {
                pendingVpnServer = null
                toast("VPN 권한 창을 열지 못했어요")
            }
            return
        }
        startVpn(server)
    }

    /** 실제로 엔진을 깨워 터널을 엽니다. */
    private fun startVpn(server: VpnGate.Server) {
        val previousIp = VpnTunnel.serverIp(this)
        val problem = VpnTunnel.connect(this, server)
        if (problem != null) {
            toast(problem)
            paintVpnSheet(VpnTunnel.phase(this))
            return
        }
        if (previousIp != null && previousIp != server.ip) {
            // v2.3.3: 방금 떠난 서버는 10분 동안 후보에서 뺍니다(같은 느린 서버로 되돌아가지 않게).
            VpnBlacklist.remember(this, previousIp)
        }
        vpnProbe = null
        vpnProbeAt = 0L
        vpnSessions = server.sessions
        toast(server.label + " 로 연결을 시작했어요")
        paintVpnSheet(VpnTunnel.phase(this))
        startVpnWatch()
    }

    /**
     * v2.3.3: 사용자가 [🔄 지금 더 빠른 서버로 교체] 를 눌렀을 때.
     * 지금 서버와 (방금 느려서 갈아탄) 서버를 빼고 가장 좋은 해외 서버로 옮깁니다.
     */
    private fun swapToFasterServer() {
        if (!VpnTunnel.isOn(this)) {
            toast("먼저 VPN 을 연결해 주세요")
            return
        }
        val currentIp = VpnTunnel.serverIp(this)
        toast("더 빠른 서버를 찾고 있어요…")
        val blocked = VpnBlacklist.blocked(this) + listOfNotNull(currentIp)
        VpnGate.fetch(this) { servers, problem ->
            if (isFinishing || isDestroyed) return@fetch
            val pool = VpnAutoSwitch.candidates(servers.orEmpty()).filter { it.ip !in blocked }
            val best = pool.sortedWith(
                compareByDescending<VpnGate.Server> { VpnGate.rankScore(it) }
                    .thenBy { if (it.pingMs <= 0) Int.MAX_VALUE else it.pingMs }
            ).firstOrNull()
            if (best == null) {
                toast(problem ?: "지금 바꿀 만한 다른 서버가 없어요")
                return@fetch
            }
            startVpn(best)
        }
    }

    /** 30초마다 VPNGate 목록·실측 속도를 다시 보고, 자동 전환 규칙대로 실제 재연결까지 이어 줍니다. */
    private fun startVpnWatch() {
        if (vpnWatch != null) return
        val runnable = object : Runnable {
            override fun run() {
                vpnWatch = null
                watchVpnOnce()
            }
        }
        vpnWatch = runnable
        handler.postDelayed(runnable, VPN_WATCH_MS)
    }

    private fun stopVpnWatch() {
        vpnWatch?.let { handler.removeCallbacks(it) }
        vpnWatch = null
    }

    private fun watchVpnOnce() {
        if (!VpnTunnel.isOn(this) || !NetGate.allowed(this)) {
            stopVpnWatch()
            return
        }
        val phase = VpnTunnel.phase(this)
        // v2.3.3: 연결됐을 때만, 35초에 한 번 실제 속도를 잽니다(목록 숫자를 믿지 않습니다).
        val probeDue = phase == VpnPhase.CONNECTED &&
            System.currentTimeMillis() - vpnProbeAt >= VpnSpeedProbe.INTERVAL_MS
        if (probeDue) {
            VpnSpeedProbe.measure(this) { result ->
                if (isFinishing || isDestroyed) return@measure
                if (result != null) {
                    vpnProbe = result
                    vpnProbeAt = System.currentTimeMillis()
                }
                if (VpnSpeedProbe.isSlow(result)) {
                    // 느려진 서버는 10분 동안 후보에서 뺍니다.
                    VpnTunnel.serverIp(this)?.let { ip -> VpnBlacklist.remember(this, ip) }
                }
                if (VpnTunnel.phase(this) == VpnPhase.CONNECTED) refreshVpnFacts()
                decideVpnSwitch()
            }
            return
        }
        decideVpnSwitch()
    }

    /** 서버 목록을 받아 [VpnAutoSwitch] 에 물어보고, 갈아탈 곳이 있으면 실제로 옮깁니다. */
    private fun decideVpnSwitch() {
        VpnGate.fetch(this) { servers, _ ->
            if (isFinishing || isDestroyed) return@fetch
            val phase = VpnTunnel.phase(this)
            val current = VpnTunnel.serverIp(this)?.let { ip -> servers?.firstOrNull { it.ip == ip } }
            if (current != null && current.sessions >= 0) vpnSessions = current.sessions
            val now = System.currentTimeMillis()
            val target = if (servers.isNullOrEmpty()) null else VpnAutoSwitch.decide(
                VpnAutoSwitch.Input(
                    phase = phase,
                    current = current,
                    servers = servers,
                    sinceChangeMs = now - VpnTunnel.lastChangeAt(),
                    sinceAttemptMs = now - VpnTunnel.lastAttemptAt(),
                    measured = vpnProbe,
                    blocked = VpnBlacklist.blocked(this, now)
                )
            )
            if (target != null) {
                val problem = VpnTunnel.connect(this, target)
                if (problem != null) {
                    toast(problem)
                } else {
                    // v2.3.3: 방금까지 쓰던 서버는 10분 동안 다시 고르지 않습니다.
                    current?.ip?.let { ip -> VpnBlacklist.remember(this, ip, now) }
                    vpnProbe = null
                    vpnProbeAt = 0L
                    vpnSessions = target.sessions
                    toast("더 빠른 서버로 바꿨어요 · " + target.label)
                }
            }
            startVpnWatch()
        }
    }

    /**
     * 🔄 새 버전 확인 (v1.7.0 → v2.2.4).
     *
     * GitHub 의 최신 릴리스 태그와 지금 버전을 견주어, 새 버전이 있으면 앱이 직접 받아 둡니다
     * ([UpdateDownloadService]). 다 받으면 앱 안 알림창이 스스로 떠 [업데이트] 한 번으로 설치
     * 화면이 열립니다. 이제 안드로이드 기본 내려받기(`DownloadManager`)를 쓰지 않습니다.
     */
    private fun checkForUpdate(status: TextView) {
        status.setTextColor(inkSoft)
        status.text = "GitHub 에서 최신 버전을 확인하고 있어요…"
        Updater.fetchLatest { info, error ->
            if (isFinishing || isDestroyed) return@fetchLatest
            if (info == null) {
                status.setTextColor(Skin.DANGER)
                status.text = error ?: "최신 버전을 확인하지 못했어요"
                return@fetchLatest
            }
            val current = BuildConfig.VERSION_NAME
            if (!Updater.isNewer(info.version, current)) {
                status.setTextColor(inkSoft)
                status.text = "지금이 최신 버전이에요 (v" + current + ")"
                toast("이미 최신 버전이에요 (v" + current + ")")
                return@fetchLatest
            }
            // 이미 받아 둔 파일이 있으면 바로 설치 창을 엽니다.
            if (Updater.readyApk(this, info.version) != null) {
                status.setTextColor(accent)
                status.text = "새 버전 v" + info.version + " 이 준비돼 있어요"
                showUpdateReadyDialog(info.version, info.notes)
                return@fetchLatest
            }
            if (Updater.isDownloading(info.version)) {
                status.setTextColor(accent)
                status.text = "새 버전 v" + info.version + " 을 받는 중이에요. 끝나면 알려 드릴게요."
                return@fetchLatest
            }
            status.setTextColor(accent)
            status.text = "새 버전 v" + info.version + " 이 있어요"
            val notes = info.notes.trim()
            val tip = "받아 둔 뒤 알림창이 뜨면 [업데이트] 한 번으로 설치할 수 있어요. " +
                "설치해도 설정·즐겨찾기·다운로드 목록은 그대로 남습니다."
            val message = if (notes.isBlank()) {
                "지금 버전 v" + current + " → 새 버전 v" + info.version + "\n\n" + tip
            } else {
                "지금 버전 v" + current + " → 새 버전 v" + info.version + "\n\n" +
                    notes.take(480) + "\n\n" + tip
            }
            Dialogs.show(
                this,
                "🔄 새 버전 v" + info.version,
                null,
                listOf(
                    DlgButton("나중에"),
                    DlgButton(
                        if (info.apkUrl.isNullOrBlank()) "릴리스 열기" else "받아 두기",
                        DlgButton.Role.PRIMARY
                    ) {
                        if (info.apkUrl.isNullOrBlank()) {
                            try {
                                webView.loadUrl(info.pageUrl)
                            } catch (t: Throwable) {
                            }
                        } else {
                            val started = Updater.startDownload(this, info)
                            status.setTextColor(inkSoft)
                            status.text = if (started) {
                                "새 버전 v" + info.version + " 을 조용히 받아 두는 중이에요. 끝나면 알림창으로 알려 드릴게요."
                            } else {
                                "내려받기를 시작하지 못했어요. 잠시 뒤 다시 눌러 주세요."
                            }
                        }
                    }
                ),
                message
            )
        }
    }

    /**
     * 새 버전이 다 받아졌을 때 띄우는 앱 안 알림창 (v2.2.4, 요구사항 1).
     * "나중에"를 누르면 그 버전은 다시 묻지 않고, "업데이트"를 누르면 바로 설치 화면이 열립니다.
     */
    private fun showUpdateReadyDialog(version: String, notes: String? = null) {
        val current = BuildConfig.VERSION_NAME
        if (!Updater.isNewer(version, current)) return
        if (!Updater.canInstall(this)) pendingUpdateVersion = version
        val size = try {
            Updater.readyApk(this, version)?.length() ?: 0L
        } catch (t: Throwable) {
            0L
        }
        val message = buildString {
            append("지금 버전 v").append(current).append(" → 새 버전 v").append(version)
            if (size > 0L) append("\n미리 받아 둔 파일 ").append(sizeLabel(size)).append(" (앱 전용 폴더에 있어요)")
            val body = notes?.trim().orEmpty()
            if (body.isNotEmpty()) append("\n\n").append(body.take(320))
            append("\n\n설치해도 설정·즐겨찾기·다운로드 목록은 그대로 남습니다.")
        }
        Dialogs.show(
            this,
            "새 버전(v" + version + ")이 준비됐어요. 지금 바로 업데이트할까요?",
            null,
            listOf(
                DlgButton("나중에") {
                    // 이 버전은 다시 묻지 않습니다. 더 새 버전이 나오면 그때는 다시 묻습니다.
                    Updater.skipVersion(this, version)
                    toast("이 버전은 다시 묻지 않겠습니다")
                },
                DlgButton("업데이트", DlgButton.Role.PRIMARY) {
                    installUpdate(version)
                }
            ),
            message,
            onDismiss = { updateDialog = null }
        ).also { updateDialog = it }
    }

    /** 다 받아 둔 APK 로 안드로이드 패키지 설치 화면을 엽니다 (v2.2.4, 요구사항 1). */
    private fun installUpdate(version: String) {
        val file = Updater.readyApk(this, version)
        if (file == null) {
            pendingUpdateVersion = version
            toast("받아 둔 파일이 없어요. 새 버전을 다시 확인할게요")
            Updater.fetchLatest { info, _ ->
                if (info != null && Updater.isNewer(info.version, BuildConfig.VERSION_NAME)) {
                    Updater.startDownload(this, info)
                }
            }
            return
        }
        if (!Updater.canInstall(this)) {
            pendingUpdateVersion = version
            Dialogs.show(
                this,
                "설치를 한 번만 허락해 주세요",
                null,
                listOf(
                    DlgButton("나중에"),
                    DlgButton("설정 열기", DlgButton.Role.PRIMARY) {
                        try {
                            startActivity(Updater.unknownSourcesIntent(this))
                        } catch (t: Throwable) {
                            toast("설정 화면을 열지 못했어요")
                        }
                    }
                ),
                "안드로이드 8.0 부터는 앱이 직접 새 버전을 설치하려면 사용자가 한 번 '이 출처의 앱 설치 허용'을 켜야 합니다. " +
                    "설정에서 지니브라우저를 찾아 허용을 켜고 돌아오면 바로 이어서 안내해 드릴게요."
            )
            return
        }
        val intent = Updater.installIntent(this, file)
        if (intent == null) {
            toast("설치 화면을 열지 못했어요. 잠시 뒤 다시 시도해 주세요")
            return
        }
        try {
            startActivity(intent)
            toast("설치 화면에서 [설치]를 눌러 주세요")
        } catch (t: Throwable) {
            CrashLog.record(this, t, "업데이트 설치 화면 열기")
            toast("설치 화면을 열지 못했어요")
        }
    }

    /** 파일 크기를 "12.3MB" 처럼. */
    private fun sizeLabel(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 0.1) String.format(Locale.KOREA, "%.1fMB", mb) else (bytes / 1024) .toString() + "KB"
    }

    /** [UpdateDownloadService] 가 다 받았을 때 (v2.2.4). 앱이 떠 있으면 바로 알림창을 띄웁니다. */
    private fun onUpdateReady(info: Updater.Info) {
        if (isFinishing || isDestroyed) return
        if (!Updater.isNewer(info.version, BuildConfig.VERSION_NAME)) return
        // 이미 설치를 기다리는 창이 떠 있으면 같은 창을 두 번 띄우지 않습니다.
        if (updateDialog?.isShowing == true) return
        showUpdateReadyDialog(info.version, info.notes)
    }

    /** 띄워 둔 업데이트 알림창 (중복으로 띄우지 않게). */
    private var updateDialog: AlertDialog? = null

    // ---------------------------------------------------------------- sleep timer
    private var sleepLabel: TextView? = null

    private fun sleepUntil(): Long = prefs.getLong("sleep_until", 0L)

    private fun sleepRemainingMs(): Long = maxOf(0L, sleepUntil() - System.currentTimeMillis())

    private fun sleepRowLabel(): String {
        val left = sleepRemainingMs()
        return if (left <= 0) "끄기" else "남은 시간 " + clock(left)
    }

    private fun clock(millis: Long): String {
        val total = (millis.coerceAtLeast(0L) + 999) / 1000
        val minutes = total / 60
        val seconds = total % 60
        return String.format(Locale.KOREA, "%02d:%02d", minutes, seconds)
    }

    private val sleepTicker = object : Runnable {
        override fun run() {
            try {
                if (sleepUntil() > 0) {
                    val left = sleepRemainingMs()
                    sleepLabel?.let { label ->
                        try {
                            label.text = if (left <= 0) "끄기" else "남은 시간 " + clock(left)
                        } catch (t: Throwable) {
                        }
                    }
                    if (left <= 0) expireSleep()
                }
            } catch (t: Throwable) {
            } finally {
                handler.postDelayed(this, 1000)
            }
        }
    }

    private fun showSleepPicker() {
        val options = listOf(0 to "끄기", 5 to "5분", 10 to "10분", 30 to "30분", 60 to "1시간")
        // 지금 걸려 있는 타이머와 같은 항목에 체크 표시를 하기 위해 남은 분을 반올림해 둡니다.
        val currentMinutes = if (sleepUntil() <= 0) 0 else Math.round(sleepRemainingMs() / 60_000.0).toInt()
        var picker: AlertDialog? = null
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for ((minutes, label) in options) {
            val selected = if (minutes == 0) currentMinutes <= 0 else currentMinutes == minutes
            box.addView(TextView(this).apply {
                text = (if (selected) "✓ " else "   ") + label
                textSize = 15f
                setTextColor(if (selected) accent else ink)
                setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(4), dp(13), dp(4), dp(13))
                isClickable = true
                setOnClickListener {
                    try {
                        picker?.dismiss()
                    } catch (t: Throwable) {
                    }
                    setSleepTimer(minutes)
                }
            })
        }
        picker = Dialogs.show(
            this,
            "⏱ 취침 타이머",
            box,
            listOf(DlgButton("닫기")),
            "시간이 지나면 영상과 소리를 멈춥니다.",
            maxHeightFraction = 0.5f
        )
    }

    private fun setSleepTimer(minutes: Int) {
        if (minutes <= 0) {
            // v2.0.0 (요청 5): 걸려 있던 타이머가 없을 때는 "껐어요" 안내를 띄우지 않습니다.
            val wasActive = sleepUntil() > 0
            prefs.edit().remove("sleep_until").apply()
            sleepLabel?.text = "끄기"
            if (!wasActive) return
            if (sleepRemainingMs() <= 0 && !isYouTubePage()) stopBackgroundPlayService()
            toast("취침 타이머를 껐어요")
            return
        }
        val until = System.currentTimeMillis() + minutes * 60_000L
        prefs.edit().putLong("sleep_until", until).apply()
        sleepLabel?.text = sleepRowLabel()
        // 남은 시간이 알림에도 보이도록 전경 서비스를 띄웁니다(백그라운드 재생과 같은 서비스).
        try {
            MediaPlayService.start(this)
        } catch (t: Throwable) {
        }
        toast(minutes.toString() + "분 뒤 영상과 소리를 멈춰요")
    }

    private fun expireSleep() {
        prefs.edit().remove("sleep_until").apply()
        try {
            webView.evaluateJavascript(Scripts.PAUSE_MEDIA, null)
        } catch (t: Throwable) {
        }
        stopBackgroundPlayService()
        sleepLabel?.text = "끄기"
        toast("취침 타이머가 끝나 재생을 멈췄어요")
    }

    // ---------------------------------------------------------------- font · scale

    private fun showFontPicker() {
        var picker: AlertDialog? = null
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (item in Skin.FONTS) {
            val key = item.key
            val selected = Skin.fontKey(this) == key
            val got = item.downloadable && Skin.downloadedFontFile(this, item) != null
            val mark = when {
                got -> "  ✓ 받음"
                item.downloadable -> "  ⬇ 받기"
                else -> ""
            }
            box.addView(TextView(this).apply {
                text = (if (selected) "✓ " else "   ") + item.label + mark
                textSize = 15f
                setTextColor(if (selected) accent else ink)
                setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(4), dp(13), dp(4), dp(13))
                isClickable = true
                setOnClickListener {
                    try {
                        picker?.dismiss()
                    } catch (t: Throwable) {
                    }
                    chooseFont(item)
                }
            })
        }
        picker = Dialogs.show(
            this,
            "🔤 글꼴",
            box,
            listOf(DlgButton("닫기")),
            "앱 화면과 웹페이지 글씨에 함께 적용됩니다. ⬇ 표시된 글꼴은 처음 고를 때만 내려받고, " +
                "그 뒤로는 인터넷 없이 씁니다. 아이콘 글꼴은 그대로 둡니다.",
            maxHeightFraction = 0.62f
        )
    }

    /**
     * 고른 글꼴을 적용합니다 (v1.7.0).
     * 앱에 들어 있지 않은 글꼴이면 한 번 내려받아 저장한 뒤 적용하고, 실패하면 원래 글꼴을 둡니다.
     */
    private fun chooseFont(def: Skin.FontDef) {
        if (!def.downloadable || Skin.downloadedFontFile(this, def) != null) {
            applyFontKey(def.key)
            return
        }
        toast(def.label + " 글꼴을 내려받는 중이에요…")
        FontStore.download(this, def) { ok, error ->
            if (ok) {
                toast(def.label + " 글꼴을 받았어요")
                applyFontKey(def.key)
            } else {
                toast(error ?: "글꼴을 받지 못했어요")
            }
        }
    }

    /** 글꼴을 저장하고 화면을 다시 만듭니다. 첫 화면을 보고 있었다면 새 글꼴로 다시 그립니다. */
    private fun applyFontKey(key: String) {
        Skin.setFontKey(this, key)
        reopenSettingsOnCreate = true
        if (isHomePage()) reloadHomeOnCreate = true
        recreate()
    }

    private fun showScalePicker() {
        var picker: AlertDialog? = null
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (item in Skin.SCALES) {
            val percent = item.first
            val label = item.second
            val selected = Skin.scalePercent(this) == percent
            box.addView(TextView(this).apply {
                text = (if (selected) "✓ " else "   ") + label
                textSize = 15f
                setTextColor(if (selected) accent else ink)
                setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(4), dp(13), dp(4), dp(13))
                isClickable = true
                setOnClickListener {
                    try {
                        picker?.dismiss()
                    } catch (t: Throwable) {
                    }
                    Skin.setScalePercent(this@MainActivity, percent)
                    reopenSettingsOnCreate = true
                    if (isHomePage()) reloadHomeOnCreate = true
                    recreate()
                }
            })
        }
        picker = Dialogs.show(
            this,
            "🔠 글자 크기",
            box,
            listOf(DlgButton("닫기")),
            "앱 화면과 웹페이지 글씨 크기를 함께 바꿉니다.",
            maxHeightFraction = 0.5f
        )
    }

    /**
     * SNI 우회: 127.0.0.1 의 로컬 프록시를 띄우고 WebView 의 모든 연결을 그곳으로 보냅니다.
     * 끌 때는 WebView 프록시 설정을 지우고 소켓을 닫습니다(원래의 직접 연결로 복귀).
     */
    private fun applySniBypass(enable: Boolean, announce: Boolean) {
        val executor = Executor { task -> handler.post(task) }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            proxyActive = false
            if (announce && enable) toast("이 기기의 WebView 는 우회 연결을 지원하지 않아요")
            return
        }
        if (enable) {
            val proxy = sniProxy ?: SniBypassProxy().also { sniProxy = it }
            val listenPort = proxy.start()
            if (listenPort <= 0) {
                proxyActive = false
                if (announce) toast("우회 연결을 시작하지 못했어요")
                return
            }
            val config = ProxyConfig.Builder()
                .addProxyRule("127.0.0.1:" + listenPort)
                .addBypassRule("<local>")
                .addBypassRule("127.0.0.1")
                .build()
            try {
                ProxyController.getInstance().setProxyOverride(config, executor) {
                    proxyActive = true
                    if (announce && !isFinishing && !isDestroyed) toast("우회 연결을 켰어요")
                }
            } catch (t: Throwable) {
                proxyActive = false
                if (announce) toast("우회 연결을 켜지 못했어요")
            }
        } else {
            try {
                ProxyController.getInstance().clearProxyOverride(executor) {
                    proxyActive = false
                }
            } catch (t: Throwable) {
            }
            proxyActive = false
            try {
                sniProxy?.stop()
            } catch (t: Throwable) {
            }
            if (announce && !isFinishing && !isDestroyed) toast("우회 연결을 껐어요")
        }
    }

    /** 우회 연결을 켜고 끈 뒤, 실제 웹 페이지를 보고 있을 때만 새 연결로 다시 읽습니다. */
    private fun reloadIfWebPage() {
        val url = pageUrl
        if (isFinishing || isDestroyed) return
        if (url.isBlank() || url.startsWith("data:") || url.startsWith(START_ORIGIN)) return
        webView.reload()
    }

    /** 화면이 꺼져도 재생이 이어지도록 전경 서비스를 띄웁니다. */
    private fun startBackgroundPlayService() {
        if (sleepRemainingMs() <= 0 && (!backgroundPlayOn || !isYouTubePage())) return
        try {
            MediaPlayService.start(this)
        } catch (t: Throwable) {
        }
    }

    private fun stopBackgroundPlayService() {
        try {
            MediaPlayService.stop(this)
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- video detection / download

    /** 새 페이지로 넘어갈 때 감지해 둔 영상 목록과 ⬇ 배지를 즉시 되돌립니다 (요청 15). */
    private fun clearDetectedMedia() {
        VideoRegistry.clear()
        StreamProbe.reset()
        updateDownloadButton()
    }

    private fun updateDownloadButton() {
        if (!::downloadIcon.isInitialized) return
        val count = VideoRegistry.size()
        when {
            count > 0 -> {
                downloadIcon.setTextColor(accent)
                downloadBadge.background = rounded(accent, dp(8))
                downloadBadge.text = if (count > 99) "99+" else count.toString()
                downloadBadge.visibility = View.VISIBLE
            }
            VideoRegistry.unsupported() != null -> {
                downloadIcon.setTextColor(0xFFE0A030.toInt())
                downloadBadge.background = rounded(0xFFE0A030.toInt(), dp(8))
                downloadBadge.text = "!"
                downloadBadge.visibility = View.VISIBLE
            }
            else -> {
                downloadIcon.setTextColor(muted)
                downloadBadge.visibility = View.GONE
            }
        }
    }

    // ---------------------------------------------------------------- youtube queue (v2.3.0)

    /** 저장해 둔 유튜브 대기열을 읽어 옵니다 (앱을 꺼다 켜도 남아 있게). */
    private fun loadYtQueue() {
        try {
            for (entry in YouTubeQueue.decode(prefs.getString(PREF_YT_QUEUE, null))) {
                ytQueue.addLast(entry)
            }
        } catch (t: Throwable) {
        }
    }

    private fun saveYtQueue() {
        try {
            prefs.edit().putString(PREF_YT_QUEUE, ytQueue.encode()).apply()
        } catch (t: Throwable) {
        }
    }

    /** 지금 탭이 유튜브 영상 페이지면 그 영상 ID. (첫 화면·일반 사이트면 null) */
    private fun currentYtVideoId(): String? =
        YouTubeQueue.videoIdOf(activeTabOrNull()?.url ?: pageUrl)

    /**
     * ☰ 대기열 단추를 지금 상황에 맞춥니다 (v2.3.0, 요구사항 1-2).
     * 유튜브를 보는 중이거나 담아 둔 영상이 있을 때만 보이고, 담긴 개수를 배지로 보여 줍니다.
     */
    private fun updateYtQueueButton() {
        if (!::ytQueueBtn.isInitialized) return
        val count = ytQueue.size()
        val onYoutube = AdBlocker.isYouTubeHost(
            AdBlocker.hostOfUrl(activeTabOrNull()?.url ?: pageUrl)
        )
        ytQueueBtn.visibility = if (count > 0 || onYoutube) View.VISIBLE else View.GONE
        if (count > 0) {
            ytQueueIcon.setTextColor(accent)
            ytQueueBadge.background = rounded(accent, dp(8))
            ytQueueBadge.text = if (count > 99) "99+" else count.toString()
            ytQueueBadge.visibility = View.VISIBLE
        } else {
            ytQueueIcon.setTextColor(if (onYoutube) barText else muted)
            ytQueueBadge.visibility = View.GONE
        }
    }

    /** 대기열 창의 가는 구분선. */
    private fun ytQueueDivider(): View = View(this).apply {
        setBackgroundColor(Skin.divider(this@MainActivity))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    /** 길게 누르기 창에서 고를 항목 한 줄 (제목 + 설명). */
    private fun ytQueuePickRow(
        title: String,
        subtitle: String,
        strong: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            // 제목은 크게, 설명은 작고 흐리게 한 줄에 답습니다.
            val ssb = android.text.SpannableStringBuilder()
            ssb.append(title)
            val subStart = ssb.length
            ssb.append("\n").append(subtitle)
            ssb.setSpan(
                android.text.style.RelativeSizeSpan(0.82f),
                subStart + 1, ssb.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            ssb.setSpan(
                android.text.style.ForegroundColorSpan(inkSoft),
                subStart + 1, ssb.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            text = ssb
            textSize = 14f
            setTextColor(if (strong) accent else ink)
            setTypeface(Typeface.DEFAULT, if (strong) Typeface.BOLD else Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(6), dp(11), dp(6), dp(11))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }
    }

    /**
     * 유튜브 영상 링크를 길게 눌렀을 때 (v2.3.0, 요구사항 1-1).
     * 페이지 쪽 [Scripts.YOUTUBE_QUEUE] 가 [Bridge.ytQueueMenu] 로 알려 옵니다.
     * 미리보기(Peek) 대신 이 창이 뜨므로 두 메뉴가 겹치지 않습니다.
     */
    private fun showYtQueueMenu(url: String, title: String) {
        if (isFinishing || isDestroyed) return
        val entry = YouTubeQueue.entryFor(url, title) ?: return
        hidePeek()
        var dialog: AlertDialog? = null
        fun close() {
            try {
                dialog?.dismiss()
            } catch (t: Throwable) {
            }
        }

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(this).apply {
            text = entry.title
            textSize = 12.5f
            setTextColor(inkSoft)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(6), dp(4))
        })
        body.addView(ytQueueDivider())
        body.addView(ytQueuePickRow("다음 순서로 재생", "지금 영상이 끝나면 바로 이어서 재생해요", true) {
            close()
            addToYtQueue(entry, next = true)
        })
        body.addView(ytQueueDivider())
        body.addView(ytQueuePickRow("마지막으로 재생", "대기열 맨 뒤에 담아 둬요", false) {
            close()
            addToYtQueue(entry, next = false)
        })
        body.addView(ytQueueDivider())
        body.addView(ytQueuePickRow("지금 열기", "대기열에 담지 않고 바로 재생해요", false) {
            close()
            allowedOnce.add(entry.url)
            try {
                webView.loadUrl(entry.url)
            } catch (t: Throwable) {
            }
        })
        dialog = trackModal(
            "yt_queue_menu",
            Dialogs.show(
                this,
                "▶ 재생 순서에 담기",
                body,
                listOf(DlgButton("취소", DlgButton.Role.PRIMARY)),
                maxHeightFraction = 0.55f
            )
        )
        updateYtQueueButton()
    }

    /** 대기열에 담고 결과를 알려 줍니다. */
    private fun addToYtQueue(entry: YouTubeQueue.Entry, next: Boolean) {
        val result = if (next) ytQueue.addNext(entry) else ytQueue.addLast(entry)
        when (result) {
            YouTubeQueue.AddResult.FULL -> {
                toast("대기열은 " + YouTubeQueue.MAX + "개까지 담을 수 있어요")
                return
            }
            YouTubeQueue.AddResult.ADDED -> {
                val where = if (next) "다음 순서로 담았어요" else "마지막에 담았어요"
                // 처음 담을 때는 ☰ 단추가 어디 있는지 함께 알려 줍니다.
                val hint = if (ytQueue.size() == 1) " · 위 ☰ 에서 순서를 바꿀 수 있어요" else ""
                toast(where + " · 대기 " + ytQueue.size() + "개" + hint)
            }
            YouTubeQueue.AddResult.MOVED ->
                toast((if (next) "다음 순서로 옮겼어요" else "맨 뒤로 옮겼어요") + " · 대기 " + ytQueue.size() + "개")
        }
        saveYtQueue()
        updateYtQueueButton()
    }

    /** 대기열 창의 작은 단추 (▲ ▼ ✕). */
    private fun ytQueueMini(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(inkSoft)
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(34))
            setOnClickListener { onClick() }
        }
    }

    /** 대기열 목록의 한 줄: 차례 · 제목(눌러서 바로 재생) · ▲ ▼ ✕. */
    private fun ytQueueRow(index: Int, entry: YouTubeQueue.Entry): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(3), dp(2), dp(3))
        }
        val tap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { playFromYtQueue(index) }
        }
        tap.addView(TextView(this).apply {
            text = (index + 1).toString()
            textSize = 11.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(accent)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        tap.addView(TextView(this).apply {
            text = entry.title
            textSize = 13f
            setTextColor(ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(tap)
        row.addView(ytQueueMini("▲") {
            if (ytQueue.moveUp(index)) {
                saveYtQueue()
                refreshYtQueueSheet()
            }
        })
        row.addView(ytQueueMini("▼") {
            if (ytQueue.moveDown(index)) {
                saveYtQueue()
                refreshYtQueueSheet()
            }
        })
        row.addView(ytQueueMini("✕") {
            val removed = ytQueue.removeAt(index)
            if (removed != null) {
                saveYtQueue()
                updateYtQueueButton()
                toast("대기열에서 지웠어요")
                refreshYtQueueSheet()
            }
        })
        return row
    }

    /**
     * ☰ 유튜브 대기열 창 (v2.3.0, 요구사항 1-2).
     * 담긴 순서 보기 · 항목을 눌러 바로 재생 · ▲▼ 로 순서 바꾸기 · ✕ 로 지우기 · 전체 비우기 ·
     * 지금 보는 영상 담기.
     */
    private fun showYtQueueSheet() {
        if (isFinishing || isDestroyed) return
        val items = ytQueue.snapshot()
        val currentId = currentYtVideoId()
        val currentTitle = activeTabOrNull()?.title

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        if (currentId != null) {
            val already = items.any { it.videoId == currentId }
            val add = TextView(this).apply {
                text = if (already) "✓ 지금 보는 영상은 이미 담겨 있어요" else "＋ 지금 보는 영상 담기"
                textSize = 13.5f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(if (already) inkSoft else Color.WHITE)
                gravity = Gravity.CENTER
                background = if (already) rounded(pillBg, dp(12)) else rounded(accent, dp(12))
                setPadding(dp(10), dp(10), dp(10), dp(10))
                isClickable = !already
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                if (!already) setOnClickListener {
                    val entry = YouTubeQueue.entryFor(
                        YouTubeQueue.watchUrl(currentId), currentTitle
                    )
                    if (entry != null) {
                        ytQueue.addLast(entry)
                        saveYtQueue()
                        updateYtQueueButton()
                        toast("지금 보는 영상을 마지막에 담았어요")
                        refreshYtQueueSheet()
                    }
                }
            }
            body.addView(add)
        }

        if (items.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "대기열이 비어 있어요.\n유튜브에서 영상을 길게 누르면 [다음 순서로 재생]·[마지막으로 재생]을 고를 수 있어요."
                textSize = 13f
                setTextColor(inkSoft)
                setLineSpacing(dp(3).toFloat(), 1f)
                setPadding(dp(4), dp(6), dp(4), dp(8))
            })
        } else {
            body.addView(TextView(this).apply {
                text = "대기열 " + items.size + "개 · 영상을 누르면 바로 재생해요"
                textSize = 12f
                setTextColor(inkSoft)
                setPadding(dp(4), dp(2), dp(4), dp(6))
            })
            for ((index, entry) in items.withIndex()) {
                if (index > 0) body.addView(ytQueueDivider())
                body.addView(ytQueueRow(index, entry))
            }
        }

        val buttons = ArrayList<DlgButton>()
        if (items.isNotEmpty()) {
            buttons.add(DlgButton("전체 비우기", DlgButton.Role.DANGER) { clearYtQueueConfirm() })
        }
        buttons.add(DlgButton("닫기", DlgButton.Role.PRIMARY))
        ytQueueDialog = trackModal(
            "yt_queue",
            Dialogs.show(
                this,
                "▶ 유튜브 대기열",
                body,
                buttons,
                maxHeightFraction = 0.7f
            )
        )
    }

    /** 대기열 창을 바뀐 내용으로 다시 그립니다(순서 바꾸기·지우기·담기 뒤). */
    private fun refreshYtQueueSheet() {
        try {
            ytQueueDialog?.dismiss()
        } catch (t: Throwable) {
        }
        ytQueueDialog = null
        handler.post { if (!isFinishing && !isDestroyed) showYtQueueSheet() }
    }

    private fun closeYtQueueSheet() {
        try {
            ytQueueDialog?.dismiss()
        } catch (t: Throwable) {
        }
        ytQueueDialog = null
    }

    /** 전체 비우기는 되돌릴 수 없으니 한 번 더 묻습니다. */
    private fun clearYtQueueConfirm() {
        Dialogs.show(
            this,
            "대기열 비우기",
            null,
            listOf(
                DlgButton("비우기", DlgButton.Role.DANGER) {
                    ytQueue.clear()
                    saveYtQueue()
                    updateYtQueueButton()
                    toast("대기열을 비웠어요")
                    refreshYtQueueSheet()
                },
                DlgButton("취소", DlgButton.Role.PRIMARY)
            ),
            message = "담아 둔 영상 " + ytQueue.size() + "개를 모두 지웁니다."
        )
    }

    /** 대기열에서 영상 하나를 꺼내 바로 재생합니다. */
    private fun playFromYtQueue(index: Int) {
        val entry = ytQueue.removeAt(index) ?: return
        saveYtQueue()
        updateYtQueueButton()
        closeYtQueueSheet()
        pendingYtAutoplay = entry.videoId
        allowedOnce.add(entry.url)
        // 전체 화면으로 보던 중이면 먼저 전체 화면을 닫고 넘어갑니다(검은 화면이 남지 않게).
        if (fullscreenHolder != null) exitFullscreen()
        try {
            webView.loadUrl(entry.url)
        } catch (t: Throwable) {
        }
        toast("대기열에서 재생: " + entry.title)
    }

    /**
     * 유튜브 영상이 끝났다는 알림 (v2.3.0, 요구사항 2).
     * 대기열 맨 앞 영상을 꺼내 그 탭으로 이동하고, 페이지가 열리면 [Scripts.YT_AUTOPLAY] 로
     * 재생을 이어 줍니다. 대기열이 비어 있으면 아무것도 하지 않습니다(유튜브 화면 그대로).
     */
    private fun onYtVideoEnded(videoId: String, href: String, tab: ShieldWebView) {
        if (isFinishing || isDestroyed) return
        if (!AdBlocker.isYouTubeHost(AdBlocker.hostOfUrl(href))) return
        val now = System.currentTimeMillis()
        if (videoId.isNotEmpty() && videoId == lastYtEndedId && now - lastYtEndedAt < 5000) return
        lastYtEndedId = videoId
        lastYtEndedAt = now
        // 사용자가 지금 보는 영상을 담아 두었다면, 끝난 뒤 같은 영상을 또 트는 일이 없게 걸러 냅니다.
        val dropped = ytQueue.skipEnded(videoId)
        if (dropped > 0) {
            saveYtQueue()
            updateYtQueueButton()
        }
        val next = ytQueue.poll() ?: return
        saveYtQueue()
        updateYtQueueButton()
        pendingYtAutoplay = next.videoId
        allowedOnce.add(next.url)
        // 전체 화면으로 보던 중이면 먼저 전체 화면을 닫고 넘어갑니다.
        if (fullscreenHolder != null) exitFullscreen()
        try {
            tab.loadUrl(next.url)
        } catch (t: Throwable) {
        }
        if (isActiveView(tab)) toast("다음 영상: " + next.title)
    }

    // ---------------------------------------------------------------- downloads sheet

    private fun showVideoSheet() {
        val items = VideoRegistry.snapshot()
        val unsupported = VideoRegistry.unsupported()

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // One tap from the sheet to the folder the downloads actually land in.
        val folderBtn = TextView(this).apply {
            text = "📁 다운로드 목록 열기"
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rounded(accent, dp(12))
            setPadding(dp(10), dp(11), dp(10), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            // v2.1.8 (요구사항 1): 목록을 열기 전에 이 창을 **반드시** 닫습니다.
            // v2.2.1: 여기도 View.getHandler() 를 잡고 있었습니다. 창을 닫아 뷰가 떨어지면 null → 앱 종료.
            setOnClickListener {
                closeAllModals()
                this@MainActivity.handler.post { showDownloadsList() }
            }
        }
        body.addView(folderBtn)

        if (items.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "영상을 찾지 못했어요. 영상을 한 번 재생한 뒤 ⬇ 를 다시 눌러 주세요."
                textSize = 13f
                setTextColor(inkSoft)
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
            if (unsupported != null) {
                body.addView(TextView(this).apply {
                    text = "· " + unsupported.label + ": " + unsupported.reason
                    textSize = 11.5f
                    setTextColor(inkSoft)
                    setPadding(dp(4), dp(6), dp(4), dp(2))
                })
            }
            val buttons = ArrayList<DlgButton>()
            if (unsupported != null && unsupported.url.isNotBlank()) {
                buttons.add(DlgButton("영상 페이지 열기") { webView.loadUrl(unsupported.url) })
            }
            buttons.add(DlgButton("닫기", DlgButton.Role.PRIMARY))
            videoSheetDialog = trackModal(
                "video_sheet",
                Dialogs.show(this, "⬇ 다운로드", body, buttons, maxHeightFraction = 0.5f)
            )
            return
        }

        body.addView(TextView(this).apply {
            text = "이 페이지에서 재생할 수 있는 영상 " + items.size + "개"
            textSize = 12.5f
            setTextColor(inkSoft)
            setPadding(dp(4), dp(2), dp(4), dp(8))
        })

        if (unsupported != null) {
            body.addView(TextView(this).apply {
                text = "· " + unsupported.label + "은(는) 저장할 수 없어 목록에 넣지 않았어요."
                textSize = 11.5f
                setTextColor(inkSoft)
                setPadding(dp(4), 0, dp(4), dp(8))
            })
        }

        var dialog: AlertDialog? = null
        // v2.3.0 (요구사항 21): 목록에는 긴 네트워크 주소를 쓰지 않고, 스트림 종류와 페이지 제목만 보여 줍니다.
        val pageTitle = (tabTitles[webView] ?: webView.title)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: if (isHomePage()) "" else compactUrl(pageUrl)

        for ((index, item) in items.withIndex()) {
            if (index > 0) {
                body.addView(View(this).apply {
                    setBackgroundColor(Skin.divider(this@MainActivity))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                })
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(12), dp(4), dp(12))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this).apply {
                // 첫 줄: 스트림 종류 (+ 해상도·길이 같은 짧은 설명이 있으면 함께)
                text = if (item.note.isBlank()) kindLabel(item.kind) else kindLabel(item.kind) + " · " + item.note
                textSize = 14f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(ink)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            texts.addView(TextView(this).apply {
                // 둘째 줄: 이 영상이 있던 페이지 제목 (주소는 길어서 보여 주지 않습니다)
                text = if (pageTitle.isBlank()) "지금 연 페이지" else pageTitle
                textSize = 11.5f
                setTextColor(inkSoft)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val action = TextView(this).apply {
                text = if (item.kind == VideoRegistry.Kind.HLS) "HLS 저장" else "저장"
                textSize = 12f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = rounded(accent, dp(12))
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isClickable = true
                setOnClickListener {
                    try {
                        dialog?.dismiss()
                    } catch (t: Throwable) {
                    }
                    downloadItem(item)
                }
            }
            row.addView(texts)
            row.addView(action)
            body.addView(row)
        }

        dialog = Dialogs.show(
            this,
            "영상 다운로드",
            body,
            listOf(DlgButton("닫기", DlgButton.Role.PRIMARY)),
            maxHeightFraction = 0.7f
        )
        videoSheetDialog = trackModal("video_sheet", dialog)
    }

    private fun kindLabel(kind: VideoRegistry.Kind): String {
        return when (kind) {
            VideoRegistry.Kind.HLS -> "HLS 스트림"
            VideoRegistry.Kind.MP4 -> "MP4"
            VideoRegistry.Kind.WEBM -> "WEBM"
            VideoRegistry.Kind.DASH -> "DASH"
        }
    }

    /** host/파일명 수준으로 줄인 주소. 다운로드 목록에서 어느 영상인지 알아보기 위한 표시입니다. */
    private fun shortHost(url: String): String {
        val host = AdBlocker.hostOfUrl(url)
        if (host.isBlank()) return url.take(40)
        val path = url.substringAfter(host, "")
        val name = path.substringBefore('?').substringAfterLast('/')
        return if (name.isBlank()) host else host + "/" + name.take(28)
    }

    private fun downloadItem(item: VideoRegistry.Item) {
        // v2.3.0 (공통 요구사항 1): 인터넷이 꺼져 있으면 내려받지 않습니다.
        if (!NetGate.allowed(this)) {
            toast(NetGate.offMessage())
            return
        }
        val ua = webView.settings.userAgentString ?: ""
        val cookie = CookieManager.getInstance().getCookie(item.url)
            ?: CookieManager.getInstance().getCookie(pageUrl)
        when (item.kind) {
            VideoRegistry.Kind.HLS -> {
                DownloadService.start(
                    this,
                    item.url,
                    pageUrl,
                    ua,
                    cookie,
                    DownloadHelper.fileNameFor(item.url)
                )
                toast("HLS 영상을 저장하기 시작했어요. 알림에서 진행 상황을 확인하세요.")
            }
            else -> {
                val ok = DownloadHelper.startDirect(this, item.url, pageUrl, ua, cookie)
                if (ok) toast("다운로드를 시작했어요. 다운로드 탐색기에서 볼 수 있어요")
                else toast("다운로드를 시작하지 못했어요")
            }
        }
    }

    // ---------------------------------------------------------------- 세로 영상 플로팅 바 (v2.3.4)

    /**
     * v2.3.4 (사용자 지시): 세로 모드에서 영상이 재생 중이면 화면 오른쪽 가운데에 반투명한 바를
     * 띄웁니다. 단추는 다섯 개 — 전체 화면·꽉 찬 화면·내장 플레이어·다운로드·닫기.
     *
     * 2초마다([portraitBarWatch]) "지금 영상이 재생 중인가" 만 살짝 묻고, 조건이 맞을 때만 바를
     * 보입니다. 페이지에 물어볼 수 없는 cross-origin iframe(tvmon 등)은 StreamProbe·영상 감지가
     * 잡아 둔 스트림이 있는지로 대신 가립니다.
     */
    private fun checkPortraitVideoBar() {
        if (!this::contentHolder.isInitialized || isFinishing || !appResumed) {
            hidePortraitVideoBar()
            return
        }
        val portrait = try {
            resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        } catch (t: Throwable) {
            false
        }
        if (!PortraitVideoBar.eligible(
                portrait = portrait,
                onHomePage = isHomePage(),
                fullscreen = fullscreenHolder != null || customView != null,
                cinema = cinemaMode,
                playerOpen = VideoPlayerDialog.active != null
            )
        ) {
            hidePortraitVideoBar()
            return
        }
        if (PortraitVideoBar.isDismissed(portraitBarDismissedKey, pageUrl, primaryStream()?.url)) {
            hidePortraitVideoBar()
            return
        }
        // 이미 영상 스트림이 잡혀 있으면(티비몬처럼 cross-origin 재생기) 페이지에 물어볼 필요 없이 뜨립니다.
        if (primaryStream() != null) {
            showPortraitVideoBar()
            return
        }
        val tab = activeTabOrNull() ?: return
        val askedKey = PortraitVideoBar.key(pageUrl, primaryStream()?.url)
        try {
            tab.evaluateJavascript(Scripts.PORTRAIT_VIDEO_PLAYING) { raw ->
                // 대답이 늦게 와도 그사이 화면이 바뀌었으면 버립니다.
                if (isFinishing || PortraitVideoBar.key(pageUrl, primaryStream()?.url) != askedKey) {
                    return@evaluateJavascript
                }
                val reply = decodeJsString(raw)
                val playing = reply.startsWith("P")
                // v2.3.5 (사용자 지시 1-4): 영상의 가로:세로 비율도 적어 둡니다. PiP 창 모양을
                // 이 비율로 맞춰야 세로 영상이 가장자리 검은 띠 없이 꽉 찹니다.
                PipVideo.parsePortrait(reply)?.let { pageVideoAspect = it.ratio }
                if (PortraitVideoBar.shouldShow(playing, primaryStream() != null)) {
                    showPortraitVideoBar()
                } else {
                    hidePortraitVideoBar()
                }
            }
        } catch (t: Throwable) {
            if (primaryStream() != null) showPortraitVideoBar() else hidePortraitVideoBar()
        }
    }

    /** 지금 페이지에서 잡힌 첫 영상 (다운로드·재생에 쓸 대상). */
    private fun primaryStream(): VideoRegistry.Item? = VideoRegistry.snapshot().firstOrNull()

    /** 내장 플레이어로 바로 틀 수 있는 한 파일짜리 영상(MP4·WEBM) 인지. */
    private fun playableStream(item: VideoRegistry.Item?): Boolean {
        if (item == null) return false
        return item.kind == VideoRegistry.Kind.MP4 || item.kind == VideoRegistry.Kind.WEBM
    }

    /** 영상 플로팅 바를 만들어 보입니다 (없으면 이때 한 번 만듭니다). */
    private fun showPortraitVideoBar() {
        val bar = ensurePortraitBar() ?: return
        val item = primaryStream()
        val canPlay = playableStream(item)
        val canDownload = item != null
        portraitPlayerButton?.let {
            setBarActionDim(it, PortraitVideoBar.Action.PLAYER, canPlay, canDownload)
        }
        portraitDownloadButton?.let {
            setBarActionDim(it, PortraitVideoBar.Action.DOWNLOAD, canPlay, canDownload)
        }
        try {
            if (bar.visibility != View.VISIBLE) bar.visibility = View.VISIBLE
            // v2.3.5 (사용자 제보): 새 탭을 열면 새 WebView 가 나중에 붙어 바를 덮었습니다.
            // 그래서 바가 안 눌렸습니다. 보일 때마다 맨 위로 올립니다.
            bar.bringToFront()
        } catch (t: Throwable) {
        }
    }

    /** 바를 화면에서 감춥니다(기억은 하지 않음). */
    private fun hidePortraitVideoBar() {
        try {
            portraitBar?.visibility = View.GONE
        } catch (t: Throwable) {
        }
    }

    /** 바를 만들고 contentHolder 오른쪽 가운데에 답니다. 처음 한 번만 만듭니다. */
    private fun ensurePortraitBar(): LinearLayout? {
        if (!this::contentHolder.isInitialized) return null
        portraitBar?.let { return it }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // 반투명(검정 60%) 바탕. 영상 위에 올라가도 뒤가 비칩니다.
            background = Skin.rounded(0x99101010.toInt(), 22, this@MainActivity)
            setPadding(dp(3), dp(4), dp(3), dp(4))
            elevation = dp(6).toFloat()
            // v2.3.5 (사용자 요구사항 2): 터치가 엉뚱한 뷰(웹뷰)로 새지 않게 스스로도 누름을 받습니다.
            isClickable = true
            isFocusable = true
            clipChildren = false
            clipToPadding = false
        }
        for (action in PortraitVideoBar.ACTIONS) {
            val button = barButton(action)
            bar.addView(button)
            when (action) {
                PortraitVideoBar.Action.PLAYER -> portraitPlayerButton = button
                PortraitVideoBar.Action.DOWNLOAD -> portraitDownloadButton = button
                else -> {
                }
            }
        }
        try {
            contentHolder.addView(
                bar,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.END or Gravity.CENTER_VERTICAL
                ).apply { rightMargin = dp(8) }
            )
        } catch (t: Throwable) {
            return null
        }
        portraitBar = bar
        return bar
    }

    private fun barButton(action: PortraitVideoBar.Action): TextView {
        return TextView(this).apply {
            text = action.glyph
            contentDescription = action.label
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            // v2.3.5: 단추가 자기 터치를 확실히 받도록 배경을 둡니다(투명해도 탭을 받습니다).
            setPadding(dp(4), dp(6), dp(4), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { topMargin = dp(1) }
            setOnClickListener { onPortraitBarTap(action) }
        }
    }

    /**
     * v2.3.5 (사용자 요구사항 2): 지금 할 일이 없는 단추는 흐리게 두되 **누를 수는 있게** 합니다.
     *
     * v2.3.4 까지는 흐리게만 두고 누를 수도 없었습니다(안내도 없음). 그래서 사용자는 "플로팅
     * 바 단추가 다 안 눌립니다"라고 보았습니다. 이제는 누르면 [PortraitVideoBar.unavailableMessage]
     * 의 이유를 토스트로 보여 줍니다.
     */
    private fun setBarActionDim(
        button: TextView,
        action: PortraitVideoBar.Action,
        canPlay: Boolean,
        canDownload: Boolean
    ) {
        try {
            val available = PortraitVideoBar.enabled(action, canPlay, canDownload)
            button.alpha = if (available) 1f else 0.35f
            button.isEnabled = true
            button.isClickable = true
            button.contentDescription = if (available) action.label
                else (PortraitVideoBar.unavailableMessage(action, canPlay, canDownload) ?: action.label)
        } catch (t: Throwable) {
        }
    }

    /**
     * 바의 단추를 눌렀을 때. **어느 단추든 실행한 뒤에는 바가 바로 사라지고**, 그 영상에서는
     * 다시 뜨지 않습니다(✕ 도 같음). 새 페이지·다른 영상으로 가면 열쇠가 달라져 다시 뜨니다.
     *
     * v2.3.5 (사용자 요구사항 2): 지금 할 일이 없는 단추(잡힌 스트림이 없는 ▶·⬇)는 바를 닫지 않고
     * 이유만 알려 줍니다. v2.3.4 는 아무 안내도 없이 닫아 버려 "고장 난 단추"로 보였습니다.
     */
    private fun onPortraitBarTap(action: PortraitVideoBar.Action) {
        val item = primaryStream()
        val canPlay = playableStream(item)
        val canDownload = item != null
        val blocked = PortraitVideoBar.unavailableMessage(action, canPlay, canDownload)
        if (blocked != null) {
            toast(blocked)
            // 영상 주소를 아직 못 잡았을 수 있으니 한 번 더 찾아보게 합니다.
            if (item == null) {
                try {
                    activeTabOrNull()?.evaluateJavascript(Scripts.VIDEO, null)
                } catch (t: Throwable) {
                }
            }
            return
        }
        portraitBarDismissedKey = PortraitVideoBar.key(pageUrl, item?.url)
        hidePortraitVideoBar()
        when (action) {
            PortraitVideoBar.Action.FULLSCREEN -> requestFullscreenFromBar()
            PortraitVideoBar.Action.CINEMA -> enterCinemaMode()
            PortraitVideoBar.Action.PLAYER -> if (item != null) openStreamInPlayer(item)
            PortraitVideoBar.Action.DOWNLOAD -> if (item != null) downloadItem(item)
            PortraitVideoBar.Action.CLOSE -> Unit
        }
    }

    /**
     * v2.3.5 (사용자 요구사항 2-⛶): 전체화면은 **진짜 손가락 터치**로 엽니다.
     *
     * 페이지에 `requestFullscreen()` 을 JavaScript 로 부르면 WebView 가 손짓이 없다고 거절해
     * 아무 일도 일어나지 않았습니다(v2.3.4 가 그랬습니다). 그래서 영상의 전체화면 단추 자리를
     * 찾아 그곳을 실제로 톡 칩니다. 단추가 숨어 있으면 영상을 한 번 톡 쳐 컨트롤을 띄운 뒤
     * 다시 찾습니다.
     */
    private fun requestFullscreenFromBar() {
        if (fullscreenHolder != null || customView != null || cinemaMode) return
        val tab = activeTabOrNull() ?: return
        aimAtFullscreenButton(tab, 0)
    }

    /** 전체화면 단추 자리를 찾아 톡 칩니다. [attempt] 는 컨트롤을 띄우고 다시 시도한 횟수입니다. */
    private fun aimAtFullscreenButton(tab: ShieldWebView, attempt: Int) {
        try {
            tab.evaluateJavascript(Scripts.FULLSCREEN_BUTTON) { raw ->
                if (isFinishing || isDestroyed) return@evaluateJavascript
                val aim = BarTouch.parse(decodeJsString(raw))
                when (aim.kind) {
                    BarTouch.Kind.BUTTON, BarTouch.Kind.CORNER -> {
                        tapWebView(tab, aim.fx, aim.fy)
                        // 바뀌지 않았으면 영상만 꽉 채우는 꽉 찬 화면으로 대신 보여 줍니다.
                        handler.postDelayed({
                            try {
                                if (!isFinishing && !isDestroyed &&
                                    fullscreenHolder == null && customView == null
                                ) {
                                    fallbackToCinemaForFullscreen()
                                }
                            } catch (t: Throwable) {
                            }
                        }, BarTouch.FULLSCREEN_WAIT_MS)
                    }
                    BarTouch.Kind.REVEAL -> when {
                        attempt == 0 -> {
                            // ① 컨트롤을 JavaScript 로 띄워 보고 다시 찾습니다(재생은 멈추지 않습니다).
                            try {
                                tab.evaluateJavascript(Scripts.PIP_SHOW_CONTROLS, null)
                            } catch (t: Throwable) {
                            }
                            handler.postDelayed({ aimAtFullscreenButton(tab, attempt + 1) }, BarTouch.REVEAL_WAIT_MS)
                        }
                        attempt == 1 -> {
                            // ② 영상 가운데를 진짜로 톡 치고, ③ 멈췄으면 재생을 되살린 뒤 다시 찾습니다.
                            tapWebView(tab, aim.fx, aim.fy)
                            handler.postDelayed({
                                try {
                                    tab.evaluateJavascript(Scripts.PIP_RESUME, null)
                                } catch (t: Throwable) {
                                }
                            }, 250L)
                            handler.postDelayed({ aimAtFullscreenButton(tab, attempt + 1) }, 560L)
                        }
                        else -> fallbackToCinemaForFullscreen()
                    }
                    BarTouch.Kind.NONE -> fallbackToCinemaForFullscreen()
                    BarTouch.Kind.AD -> {
                        toast("광고가 재생 중이에요. 본 영상이 시작된 뒤 다시 눌러 주세요")
                        restorePortraitBarAfterFailure()
                    }
                }
            }
        } catch (t: Throwable) {
            fallbackToCinemaForFullscreen()
        }
    }

    /** 전체화면 단추를 찾지 못했을 때, 영상만 화면에 꽉 채우는 꽉 찬 화면으로 대신합니다 (v2.3.5). */
    private fun fallbackToCinemaForFullscreen() {
        toast("전체 화면 단추를 찾지 못해 꽉 찬 화면으로 보여 드려요")
        enterCinemaMode()
        restorePortraitBarAfterFailure()
    }

    /**
     * v2.3.5: WebView 안의 한 점(화면 비율 0~1)에 진짜 손가락 터치(DOWN→UP)를 보냅니다.
     * 비율로 받으므로 화면 배율·확대와 상관없이 같은 자리를 칩니다.
     */
    private fun tapWebView(tab: WebView, fx: Float, fy: Float) {
        try {
            val width = tab.width
            val height = tab.height
            if (width <= 0 || height <= 0) return
            val point = BarTouch.point(fx, fy, width, height)
            dispatchTap(tab, point[0], point[1])
        } catch (t: Throwable) {
        }
    }

    /** 한 번 톡: 누름을 보내고 [BarTouch.TAP_HOLD_MS] 뒤에 띄웁니다. */
    private fun dispatchTap(target: View, x: Float, y: Float) {
        val downAt = SystemClock.uptimeMillis()
        try {
            val down = MotionEvent.obtain(downAt, downAt, MotionEvent.ACTION_DOWN, x, y, 0)
            target.dispatchTouchEvent(down)
            down.recycle()
        } catch (t: Throwable) {
            return
        }
        handler.postDelayed({
            try {
                val up = MotionEvent.obtain(downAt, downAt + BarTouch.TAP_HOLD_MS, MotionEvent.ACTION_UP, x, y, 0)
                target.dispatchTouchEvent(up)
                up.recycle()
            } catch (t: Throwable) {
            }
        }, BarTouch.TAP_HOLD_MS)
    }

    /** 단추가 실패했을 때, 닫아 두었던 바를 곧 다시 보여 줍니다 (v2.3.5). */
    private fun restorePortraitBarAfterFailure() {
        portraitBarDismissedKey = null
        handler.postDelayed({
            try {
                if (appResumed) checkPortraitVideoBar()
            } catch (t: Throwable) {
            }
        }, 500L)
    }

    /** 바의 ▶ — 페이지에서 잡힌 스트림을 앱 안 재생 창으로 열니다(Referer·Cookie 동봉). */
    private fun openStreamInPlayer(item: VideoRegistry.Item) {
        val headers = HashMap<String, String>()
        if (pageUrl.isNotBlank()) headers["Referer"] = pageUrl
        if (userAgentString.isNotBlank()) headers["User-Agent"] = userAgentString
        val cookie = try {
            CookieManager.getInstance().getCookie(item.url)
        } catch (t: Throwable) {
            null
        }
        if (!cookie.isNullOrBlank()) headers["Cookie"] = cookie
        try {
            val player = VideoPlayerDialog(
                this,
                shortHost(item.url),
                Uri.parse(item.url),
                // 네트워크 영상은 최근 본 영상 목록에 넣지 않습니다(재생할 때마다 주소가 달라집니다).
                recordRecent = false,
                headers = headers
            )
            player.onRecord = { rect -> startFocusRecording(rect) }
            player.show()
        } catch (t: Throwable) {
            toast("영상을 열지 못했어요")
        }
    }

    // ---------------------------------------------------------------- translation

    private fun onTranslateTap() {
        if (translated) {
            webView.evaluateJavascript("window.__csTranslate()") { }
            translated = false
            updateTranslateButton()
            toast("원문으로 되돌렸어요")
            return
        }
        if (translating) {
            toast("지금 번역하고 있어요. 잠시만 기다려 주세요.")
            return
        }
        webView.evaluateJavascript("window.__csTranslate()") { raw ->
            val value = (raw ?: "").trim().trim('"')
            when (value) {
                "EMPTY" -> toast("번역할 영어·일본어 문장을 찾지 못했어요.")
                "PENDING" -> toast("한국어로 번역하는 중… 처음 한 번은 번역 모델을 내려받아 조금 걸려요.")
                "RESTORED" -> {
                    translated = false
                    updateTranslateButton()
                }
                else -> toast("이 페이지에서는 번역을 시작할 수 없어요.")
            }
        }
    }

    private fun startTranslation(json: String) {
        if (translating) return
        translating = true
        PageTranslator.translatePage(json) { result, error ->
            translating = false
            if (error != null) {
                toast(error)
                return@translatePage
            }
            if (result == null) {
                toast("번역할 내용이 없어요.")
                return@translatePage
            }
            val payload = JSONObject.quote(result.toString())
            webView.evaluateJavascript("window.__csApplyTranslations(" + payload + ")", null)
            translated = true
            updateTranslateButton()
            toast("한국어로 번역했어요 (" + result.length() + "곳)")
        }
    }

    private fun updateTranslateButton() {
        translateBtn.text = if (translated) "↺ 원문" else "🌐한"
        translateBtn.setTextColor(if (translated) accent else barText)
    }

    // ---------------------------------------------------------------- 읽어 주기 (TTS)

    private fun updateTtsButton() {
        if (!::ttsBtn.isInitialized) return
        ttsBtn.text = when {
            ttsReader.speaking -> "⏹"
            ttsBusy -> "…"
            else -> "🔊"
        }
        ttsBtn.setTextColor(if (ttsReader.speaking) 0xFFFF6B6B.toInt() else accent)
    }

    private fun stopReadingQuietly() {
        if (!ttsBusy && !ttsReader.speaking) return
        ttsToken++
        ttsBusy = false
        ttsReader.stop()
        updateTtsButton()
    }

    /**
     * 🔊 버튼 (v1.3.0 → v1.6.0): 본문만 뽑아 읽습니다.
     * 짧은 글(판·커뮤니티 글)은 요약하지 않고 그대로, 긴 기사만 4~6문장으로 요약합니다.
     * 영어·일본어 본문은 ML Kit 으로 한국어로 바꿔서 읽고, 읽는 중에 다시 누르면 멈춥니다.
     */
    private fun onTtsTap() {
        val wasSpeaking = ttsReader.speaking
        if (wasSpeaking || ttsBusy) {
            ttsToken++
            ttsBusy = false
            ttsReader.stop()
            updateTtsButton()
            toast(if (wasSpeaking) "읽기를 멈췄어요" else "읽기를 취소했어요")
            return
        }
        val url = pageUrl.ifBlank { webView.url ?: "" }
        if (url.isBlank() || url.startsWith("data:") || url.startsWith(START_ORIGIN)) {
            toast("읽을 본문이 없어요. 기사나 글 페이지에서 눌러 주세요.")
            return
        }
        ttsBusy = true
        val token = ++ttsToken
        updateTtsButton()
        webView.evaluateJavascript(
            "(function(){ try{ return window.__csTtsExtract ? window.__csTtsExtract() : ''; }catch(e){ return ''; } })()"
        ) { raw ->
            if (token != ttsToken) return@evaluateJavascript
            val body = decodeJsString(raw).replace(Regex("[ \\t]+"), " ").trim()
            if (body.length < 60) {
                ttsBusy = false
                updateTtsButton()
                toast("읽을 만한 본문을 찾지 못했어요.")
                return@evaluateJavascript
            }
            if (isMostlyKorean(body)) {
                speakBody(body, token)
            } else {
                toast("본문을 한국어로 번역하는 중…")
                PageTranslator.translateBlock(body) { translated, error ->
                    if (token != ttsToken) return@translateBlock
                    if (error != null || translated.isNullOrBlank()) {
                        ttsBusy = false
                        updateTtsButton()
                        toast(error ?: "번역에 실패했어요.")
                        return@translateBlock
                    }
                    speakBody(translated, token)
                }
            }
        }
    }

    /**
     * 읽어 주기 실행 (v1.3.0 → v2.1.3).
     *
     * 200자보다 긴 글을 요약해서 읽기로 해 두었으면 **지니 AI(구글 Gemini)** 가 귀로 듣기 좋은
     * 구어체 3~5문장으로 줄입니다. 열쇠가 없거나 오프라인이면 [Reader] 의 기기 안 요약으로
     * 조용히 넘어갑니다. 읽는 목소리는 그대로 Edge 신경망 여성 음성(SunHi)입니다.
     */
    private fun speakBody(body: String, token: Int) {
        if (token != ttsToken) return
        val short = Reader.isShort(body)
        val summarize = ttsSummaryOn && !short
        if (summarize && body.length >= AiSummary.MIN_CHARS && AiSummary.available(this)) {
            toast("지니 AI가 귀로 듣기 좋게 요약하는 중…")
            AiSummary.summarize(this, body) { summary ->
                if (token != ttsToken) return@summarize
                if (summary != null) {
                    startReading(
                        summary,
                        token,
                        "지니 AI가 " + Reader.sentenceCount(summary) + "문장으로 요약해 읽어 드려요"
                    )
                } else {
                    val offline = Reader.forReading(body)
                    startReading(
                        offline,
                        token,
                        "본문 " + Reader.sentenceCount(offline) + "문장으로 요약해 읽어 드려요"
                    )
                }
            }
            return
        }
        val text = if (summarize) Reader.forReading(body) else Reader.wholeReading(body)
        startReading(
            text,
            token,
            if (!summarize) "본문을 그대로 읽어 드려요"
            else "본문 " + Reader.sentenceCount(text) + "문장으로 요약해 읽어 드려요"
        )
    }

    /** 준비한 글을 실제로 읽기 시작합니다. */
    private fun startReading(text: String, token: Int, doneMessage: String) {
        if (token != ttsToken) return
        if (text.isBlank()) {
            ttsBusy = false
            updateTtsButton()
            toast("읽을 문장을 찾지 못했어요.")
            return
        }
        ttsBusy = false
        val started = ttsReader.speak(text)
        updateTtsButton()
        if (!started) {
            toast(ttsReader.lastError ?: "읽어 주기 엔진을 준비하는 중이에요. 잠시 뒤 다시 눌러 주세요.")
            return
        }
        toast(doneMessage)
    }

    private fun decodeJsString(raw: String?): String {
        val value = (raw ?: "").trim()
        if (value.isEmpty() || value == "null" || value == "undefined") return ""
        return try {
            (JSONTokener(value).nextValue() as? String) ?: ""
        } catch (t: Throwable) {
            value.trim('"')
        }
    }

    /** 한글 비율로 본문 언어를 가늠합니다. 낮으면 번역을 거쳤다가 읽습니다. */
    private fun isMostlyKorean(text: String): Boolean {
        var hangul = 0
        var latin = 0
        for (ch in text) {
            when {
                ch in '\uAC00'..'\uD7A3' -> hangul++
                ch in '\u3131'..'\u318F' -> hangul++
                ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
            }
        }
        if (hangul == 0) return false
        return hangul * 1.0 / (hangul + latin).coerceAtLeast(1) > 0.35
    }

    // ---------------------------------------------------------------- 한 → EN (검색어)

    private val hangul = Regex("[\\uAC00-\\uD7A3]")

    /** What the EN button should translate, plus how to put the English words back. */
    private class SearchTarget(val text: String, val rebuild: (String) -> String)

    /** 영어로 바꾼 결과를 어디에 넣을지. */
    private enum class EnDestination { WEB_FIELD, ADDRESS_BAR, CLIPBOARD }

    private fun plainTarget(text: String): SearchTarget = SearchTarget(text) { english -> english }

    private fun looksLikeUrl(text: String): Boolean {
        val lower = text.lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    /**
     * EN 버튼 (v1.5.0): 한글을 영어로 바꿉니다.
     *
     * 1) 주소·검색창에 방금 한글을 입력했으면 그것을 바꿔 같은 칸에 넣고 클립보드에도 복사합니다.
     *    검색 결과 주소(…?q=한글)라면 그 물음표 부분만 바꿔 주소는 그대로 둡니다.
     * 2) 아니면 웹페이지에서 지금(또는 마지막으로) 입력하던 칸을 봅니다. 툴바의 EN 을 누르면
     *    WebView 포커스가 풀리므로, 페이지 쪽에서 focusin 을 듣고 기억해 둔 칸을 씁니다. 그 칸에
     *    한글이 있으면 영어로 바꿔 **그 칸에 그대로** 넣습니다(구글·유튜브 같은 SPA 검색창도 인식).
     * 3) 둘 다 한글이 없으면 예전처럼 주소창 → 클립보드 순서로 찾습니다.
     */
    private fun onEnTap() {
        if (translatingSearch) {
            toast("지금 영어로 바꾸는 중이에요. 잠시만 기다려 주세요.")
            return
        }
        val barText = urlBar.text?.toString()?.trim() ?: ""
        val barFresh = urlBar.hasFocus() || System.currentTimeMillis() - urlBarFocusLostAt < 1500
        if (barFresh) {
            val fromBar = koreanTarget(barText)
            if (fromBar != null) {
                translateSearch(fromBar, EnDestination.ADDRESS_BAR)
                return
            }
        }
        webFieldText { webText ->
            val trimmed = webText.trim()
            if (trimmed.isNotEmpty() && hangul.containsMatchIn(trimmed)) {
                translateSearch(plainTarget(trimmed.take(300)), EnDestination.WEB_FIELD)
                return@webFieldText
            }
            val fromBar = koreanTarget(barText)
            if (fromBar != null) {
                translateSearch(fromBar, EnDestination.ADDRESS_BAR)
                return@webFieldText
            }
            val fromClip = koreanTarget(readClipboard() ?: "")
            if (fromClip != null) {
                translateSearch(fromClip, EnDestination.CLIPBOARD)
                return@webFieldText
            }
            toast("검색창이나 클립보드에 한글이 없어요")
        }
    }

    /** 웹페이지에서 지금(또는 마지막으로) 입력하던 칸의 글자를 읽어 옵니다. */
    private fun webFieldText(callback: (String) -> Unit) {
        try {
            webView.evaluateJavascript(Scripts.EN_GET) { raw ->
                val inner = decodeJsString(raw)
                val text = try {
                    if (inner.isBlank()) "" else JSONObject(inner).optString("text")
                } catch (t: Throwable) {
                    ""
                }
                callback(text)
            }
        } catch (t: Throwable) {
            callback("")
        }
    }

    /** 영어 결과를 웹페이지의 그 칸에 직접 넣습니다. SPA 검색창도 알아채도록 이벤트까지 던집니다. */
    private fun putIntoWebField(english: String) {
        val payload = JSONObject.quote(english)
        try {
            webView.evaluateJavascript(Scripts.enSet(payload)) { raw ->
                val ok = (raw ?: "").trim() == "true"
                if (ok) {
                    toast("웹페이지 검색창의 한글을 영어로 바꿨어요")
                } else {
                    copyToClipboard(english)
                    toast("검색창에 넣지 못했어요. 영어 결과는 클립보드에 복사했어요")
                }
            }
        } catch (t: Throwable) {
            copyToClipboard(english)
            toast("검색창에 넣지 못했어요. 영어 결과는 클립보드에 복사했어요")
        }
    }

    /**
     * 번역할 한글 부분. 검색 주소(…?q=고질라)처럼 주소 안에 한글이 있으면 그 값만,
     * 그밖의 주소(URL)에는 번역할 한글이 없는 것으로 봅니다.
     */
    private fun koreanTarget(raw: String): SearchTarget? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (!hangul.containsMatchIn(text)) return null
        if (!looksLikeUrl(text)) return plainTarget(text.take(300))

        val match = Regex("[?&](q|query|keyword|search_query)=([^&#]+)").find(text) ?: return null
        val key = match.groupValues[1]
        val decoded = try {
            Uri.decode(match.groupValues[2].replace("+", " "))
        } catch (t: Throwable) {
            match.groupValues[2]
        }
        if (!hangul.containsMatchIn(decoded)) return null
        val head = text.substring(0, match.range.first + 1)
        val tail = text.substring(match.range.last + 1)
        return SearchTarget(decoded.take(300)) { english -> head + key + "=" + Uri.encode(english) + tail }
    }

    private fun translateSearch(target: SearchTarget, destination: EnDestination) {
        translatingSearch = true
        enBtn.text = "…"
        SearchTranslator.koToEn(target.text) { result, error ->
            translatingSearch = false
            enBtn.text = "EN"
            enBtn.setTextColor(accent)
            if (error != null || result.isNullOrBlank()) {
                toast(error ?: "영어로 바꾸지 못했어요")
                return@koToEn
            }
            when (destination) {
                EnDestination.WEB_FIELD -> putIntoWebField(result)
                EnDestination.ADDRESS_BAR -> {
                    val value = target.rebuild(result)
                    urlBar.setText(value)
                    urlBar.setSelection(value.length)
                    copyToClipboard(result)
                    toast("영어로 바꿨어요. 클립보드에도 복사했어요")
                }
                EnDestination.CLIPBOARD -> {
                    val value = target.rebuild(result)
                    urlBar.setText(value)
                    urlBar.setSelection(value.length)
                    copyToClipboard(result)
                    toast("클립보드 변환: " + result)
                }
            }
        }
    }

    private fun readClipboard(): String? {
        return try {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = manager.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            val text = clip.getItemAt(0).coerceToText(this)?.toString()
            if (text.isNullOrBlank()) null else text.trim().take(2000)
        } catch (t: Throwable) {
            null
        }
    }

    private fun copyToClipboard(text: String) {
        try {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("영어 검색어", text))
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- bookmarks

    private fun loadBookmarks(): JSONArray {
        return try {
            JSONArray(prefs.getString("bookmarks", "[]") ?: "[]")
        } catch (t: Throwable) {
            JSONArray()
        }
    }

    private fun saveBookmarks(array: JSONArray) {
        prefs.edit().putString("bookmarks", array.toString()).apply()
    }

    private fun showBookmarks() {
        val bookmarks = loadBookmarks()
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var dialog: AlertDialog? = null

        val addRow = TextView(this).apply {
            text = "＋  현재 페이지를 즐겨찾기에 추가"
            textSize = 14f
            setTextColor(accent)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(4), dp(10), dp(4), dp(14))
            setOnClickListener {
                try {
                    dialog?.dismiss()
                } catch (t: Throwable) {
                }
                addCurrentBookmark()
            }
        }
        body.addView(addRow)

        if (bookmarks.length() == 0) {
            body.addView(TextView(this).apply {
                text = "저장한 즐겨찾기가 아직 없어요."
                textSize = 13f
                setTextColor(inkSoft)
                setPadding(dp(4), dp(2), dp(4), dp(10))
            })
        }

        for (i in 0 until bookmarks.length()) {
            val entry = bookmarks.optJSONObject(i) ?: continue
            val title = entry.optString("title")
            val url = entry.optString("url")
            body.addView(View(this).apply {
                setBackgroundColor(Skin.divider(this@MainActivity))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(11), dp(2), dp(11))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this).apply {
                text = if (title.isBlank()) url else title
                textSize = 14f
                setTextColor(ink)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            texts.addView(TextView(this).apply {
                text = url
                textSize = 11.5f
                setTextColor(inkSoft)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            val remove = TextView(this).apply {
                text = "✕"
                textSize = 15f
                setTextColor(muted)
                setPadding(dp(12), dp(4), dp(6), dp(4))
                isClickable = true
                setOnClickListener {
                    val next = JSONArray()
                    for (j in 0 until bookmarks.length()) {
                        if (j != i) bookmarks.optJSONObject(j)?.let { next.put(it) }
                    }
                    saveBookmarks(next)
                    try {
                        dialog?.dismiss()
                    } catch (t: Throwable) {
                    }
                    toast("즐겨찾기에서 지웠어요")
                }
            }
            row.addView(texts)
            row.addView(remove)
            row.setOnClickListener {
                try {
                    dialog?.dismiss()
                } catch (t: Throwable) {
                }
                webView.loadUrl(url)
            }
            body.addView(row)
        }

        dialog = Dialogs.show(
            this,
            "★ 즐겨찾기",
            body,
            listOf(DlgButton("닫기", DlgButton.Role.PRIMARY)),
            maxHeightFraction = 0.7f
        )
    }

    private fun addCurrentBookmark() {
        val url = webView.url ?: return
        if (url.startsWith("data:") || url.startsWith(START_ORIGIN)) {
            toast("지금 페이지는 저장할 수 없어요.")
            return
        }
        val bookmarks = loadBookmarks()
        for (i in 0 until bookmarks.length()) {
            if (bookmarks.optJSONObject(i)?.optString("url") == url) {
                toast("이미 즐겨찾기에 있어요.")
                return
            }
        }
        val title = webView.title ?: url
        val entry = JSONObject().apply {
            put("title", title.take(120))
            put("url", url)
        }
        bookmarks.put(entry)
        saveBookmarks(bookmarks)
        toast("즐겨찾기에 저장했어요")
    }

    // ---------------------------------------------------------------- js bridge

    private inner class Bridge(private val tab: ShieldWebView) {

        @JavascriptInterface
        fun onMedia(json: String) {
            if (json.length > 400000) return
            // v2.0.0 (요청 9): 이 페이지의 세대 번호를 기억해 두고, 처리할 때도 같은 페이지인지 봅니다.
            val gen = tab.pageGen
            handler.post {
                if (tab.pageGen != gen) return@post
                try {
                    VideoRegistry.addFromJson(json)
                } catch (t: Throwable) {
                }
                updateDownloadButton()
            }
        }

        @JavascriptInterface
        fun translate(json: String) {
            if (json.length > 900000) return
            handler.post { startTranslation(json) }
        }

        @JavascriptInterface
        fun popupBlocked() {
            countBlocked("popup")
        }

        /** The start page downloads card: open the in-app download list. */
        @JavascriptInterface
        fun openDownloads() {
            handler.post { showDownloadsList() }
        }

        /** 홈의 ✨ AI 를 누르면 앱 안 AI 채팅 창을 엽니다 (v1.7.0). */
        @JavascriptInterface
        fun openAiChat() {
            handler.post {
                try {
                    // v1.9.0: 제미나이·클로바X 알약을 없애서 이제 지니 AI 대화만 엽니다.
                    AiChatDialog(this@MainActivity).show()
                } catch (t: Throwable) {
                    toast("AI 창을 열지 못했어요")
                }
            }
        }

        /** A page anchor pointing at an ad gateway was blocked / unwrapped. */
        @JavascriptInterface
        fun overlayBlocked(count: Int) {
            if (count <= 0) return
            countBlocked("overlay")
        }

        /** 첫 화면에서 사이트를 길게 눌렀을 때 (v1.6.0). */
        @JavascriptInterface
        fun homeLongPress(kind: String, url: String, title: String) {
            if (kind.length > 16 || url.length > 2000 || title.length > 200) return
            handler.post { showHomeLongPress(kind, url, title) }
        }

        /** v2.1.0: 링크를 0.5초 꾹 누르면 플로팅 미리보기를 열어 달라고 알려 줍니다. */
        @JavascriptInterface
        fun peekStart(url: String, title: String) {
            if (url.length > 2000 || title.length > 200) return
            if (!url.startsWith("http")) return
            handler.post { showPeek(url, title, tab) }
        }

        /** v2.1.0: 3.0초까지 계속 누르고 있으면 미리보기를 닫고 그 주소로 바로 갑니다. */
        @JavascriptInterface
        fun peekCommit(url: String) {
            if (url.length > 2000) return
            if (!url.startsWith("http")) return
            handler.post { commitPeek(url) }
        }

        /** v2.1.0: 손을 떼거나 움직였을 때 미리보기를 곧바로 닫습니다. */
        @JavascriptInterface
        fun peekCancel() {
            handler.post { hidePeek() }
        }

        /** v2.1.0: 링크에 손가락을 올린 동안 WebView 의 기본 길게 누르기(글자 선택)를 막습니다. */
        @JavascriptInterface
        fun peekArmed() {
            peekHoldActive = true
            peekHoldAt = System.currentTimeMillis()
        }

        /**
         * v2.3.0 (요구사항 1-1): 유튜브 영상을 길게 누르면 [Scripts.YOUTUBE_QUEUE] 가 블러 옵니다.
         * 미리보기 자리에 "다음 순서로 재생 / 마지막으로 재생 / 지금 열기" 창을 띄웁니다.
         */
        @JavascriptInterface
        fun ytQueueMenu(url: String, title: String, page: String) {
            if (url.length > 2000 || title.length > 300 || page.length > 2000) return
            handler.post { showYtQueueMenu(url, title) }
        }

        /**
         * v2.3.0 (요구사항 2): 지금 재생 중인 유튜브 영상이 끝났다는 알림.
         * 대기열에 다음 영상이 있으면 그 탭으로 이어서 재생합니다.
         */
        @JavascriptInterface
        fun ytEnded(videoId: String, title: String, page: String) {
            if (videoId.length > 30 || title.length > 300 || page.length > 2000) return
            handler.post { onYtVideoEnded(videoId, page, tab) }
        }

        @JavascriptInterface
        fun peekDisarm() {
            peekHoldActive = false
            peekHoldAt = 0L
        }

        /** The page's video plays from a blob: address (MSE); nothing to download by URL. */
        @JavascriptInterface
        fun onMse() {
            val gen = tab.pageGen
            handler.post {
                if (tab.pageGen != gen) return@post
                VideoRegistry.noteMse(pageUrl)
                updateDownloadButton()
            }
        }

        /** The page's video is an embed (YouTube, Vimeo) that cannot be saved as one file. */
        @JavascriptInterface
        fun onUnsupported(json: String) {
            if (json.length > 20000) return
            val gen = tab.pageGen
            handler.post {
                if (tab.pageGen != gen) return@post
                applyUnsupported(json)
                updateDownloadButton()
            }
        }

        private fun applyUnsupported(json: String) {
            try {
                val arr = JSONArray(json)
                if (arr.length() == 0) return
                val src = arr.optJSONObject(0)?.optString("url") ?: ""
                val lower = src.lowercase()
                if (!lower.contains("youtu")) {
                    VideoRegistry.setUnsupported("임베드 영상", src)
                    return
                }
                val id = Regex("embed/([A-Za-z0-9_-]{6,20})").find(src)?.groupValues?.get(1)
                val watch = if (id != null && id.isNotEmpty()) {
                    "https://m.youtube.com/watch?v=" + id
                } else {
                    "https://m.youtube.com"
                }
                VideoRegistry.setUnsupported("YouTube 영상", watch)
            } catch (t: Throwable) {
            }
        }
    }

    // ---------------------------------------------------------------- misc

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                try {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
                } catch (t: Throwable) {
                }
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /**
     * AI 채팅의 🎤 (v1.8.0): 안드로이드 음성 인식 화면을 열어 한국어 문장을 받아 옵니다.
     * 결과는 onActivityResult 로 돌아와 채팅창 입력칸에 들어갑니다(보내지는 않습니다).
     */
    fun startVoiceInput(chat: AiChatDialog) {
        voiceChat = chat
        val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
            putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "말씀하세요")
        }
        try {
            startActivityForResult(intent, REQ_VOICE)
        } catch (t: Throwable) {
            voiceChat = null
            toast("이 기기에서 음성 인식을 열 수 없어요")
        }
    }

    companion object {
        /**
         * v2.2.1 (요구사항 3): 완료 알림에게 '앱 안 다운로드 목록을 열어라' 라고 알려 주는 표시.
         * 예전에는 `DownloadManager.ACTION_VIEW_DOWNLOADS` 를 보냈는데, 그 신호를 크롬이 받아
         * 크롬 다운로드 화면이 열렸습니다.
         */
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"

        /**
         * v2.2.4 (요구사항 1): 업데이트 완료 알림이 '이 버전을 설치 화면으로 열어라' 라고
         * 알려 주는 표시. "이 출처의 앱 설치 허용"이 꺼져 있으면 알림이 이 값을 들고 앱을 열어
         * 안내 창을 띄웁니다.
         */
        const val EXTRA_UPDATE_READY = "update_ready"

        private const val START_ORIGIN = "https://start.clean.shield/"

        /** 앱 안 assets 글꼴을 웹페이지에 내주는 주소 (WebViewAssetLoader). */
        private const val ASSET_ORIGIN = "https://appassets.androidplatform.net/assets/"

        /** 저장소를 읽는 권한 요청 번호 (Android 12 이하). */
        private const val REQ_STORAGE = 1010

        /** 잠근 파일의 공개 사본을 지우는 시스템 확인 요청 번호. */
        private const val REQ_LOCK_DELETE = 1020

        /** AI 채팅 🎤 음성 인식 요청 번호 (v1.8.0). */
        private const val REQ_VOICE = 1030

        /** 다운로드 탐색기 📱 폰 영상 고르기 요청 번호 (v2.1.5). */
        private const val REQ_PICK_VIDEO = 1040

        /** v2.1.7 (요구사항 2): 화면 녹화 권한(MediaProjection) 요청 번호. */
        private const val REQ_SCREEN_RECORD = 1050

        /** v2.3.1 (요구사항 3): 안드로이드 VPN 권한(VpnService.prepare) 요청 번호. */
        private const val REQ_VPN_PERMISSION = 1070

        /** v2.3.1 (요구사항 5): VPN 서버 자동 전환을 다시 판단하는 간격. */
        private const val VPN_WATCH_MS = 30_000L

        /** v2.3.2 (시네아 모드 수정 3): 유튜브 광고가 끝나기를 몇 번까지 기다렸다 다시 시도할지. */
        private const val CINEMA_AD_RETRIES = 8

        /** v2.3.2: 광고 뒤 다시 시도하는 간격(본 영상이 시작되면 바로 잡힐 만큼 짧게). */
        private const val CINEMA_AD_RETRY_MS = 1_000L

        /** v2.3.4: 세로 영상 플로팅 바가 "재생 중인가"를 살피는 간격. */
        private const val PORTRAIT_BAR_POLL_MS = 2_000L

        /**
         * v2.3.4: 화면 상태를 이 크기(바이트)보다 키우지 않습니다.
         * Activity 상태는 Binder 로 시스템에 넘어가고 그 한도가 1MB 남짓이라, 그 절반을 넘으면
         * WebView 의 거대한 상태를 걷어 냅니다.
         */
        private const val MAX_SAVED_STATE_BYTES = 500_000

        /** v2.3.4: 화면 상태에서 WebView 상태를 걷어 냈다는 표시(복원할 때 주소로 다시 엽니다). */
        private const val KEY_WEBVIEW_STATE_PRUNED = "webview_state_pruned"

        /** v2.1.7: 화면 녹화를 할 때 앱 소리까지 담으려고 묻는 마이크 권한 번호. */
        private const val REQ_RECORD_AUDIO = 1060

        /** 탭은 12개까지 (v1.8.0). */
        private const val MAX_TABS = 12

        /** v2.1.6: 열어 둔 탭을 SharedPreferences 에 적어 두는 열쇠. */
        private const val TAB_SESSION_KEY = "browser_tabs"

        /** v2.3.0: 유튜브 대기열을 적어 두는 열쇠. */
        private const val PREF_YT_QUEUE = "yt_queue_v1"

        /** 테마·글꼴·크기를 바꿔 화면을 다시 만들 때 설정 창을 이어서 열지. */
        private var reopenSettingsOnCreate = false

        /** 화면을 다시 만들 때 예전 웹뷰 상태(: 옛 첫 화면 HTML) 대신 새 첫 화면을 그릴지 (v1.7.0). */
        private var reloadHomeOnCreate = false

        /** 첫 화면 기본 즐겨찾기 (v1.6.0: 티비몬 추가). */
        private val DEFAULT_FAVS = listOf(
            HomePage.Fav("구글", "https://www.google.com", false),
            HomePage.Fav("유튜브", "https://m.youtube.com", false),
            HomePage.Fav("네이버", "https://m.naver.com", false),
            HomePage.Fav("네이버웹툰", "https://m.comic.naver.com", false),
            HomePage.Fav("티비몬", "https://tvmon1.com", false)
        )
    }
}
