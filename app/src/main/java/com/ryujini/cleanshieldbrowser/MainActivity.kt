package com.ryujini.cleanshieldbrowser

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {

    // ---------------------------------------------------------------- palette

    private val accent = 0xFF4F8EF7.toInt()
    private val barBg = 0xFF11151C.toInt()
    private val barBgSoft = 0xFF161C26.toInt()
    private val pillBg = 0xFF1E2634.toInt()
    private val barText = 0xFFE7EBF2.toInt()
    private val muted = 0xFF8B95A1.toInt()
    private val ink = 0xFF1B2130.toInt()
    private val inkSoft = 0xFF6C7684.toInt()

    // ---------------------------------------------------------------- views

    private lateinit var root: LinearLayout
    private lateinit var contentHolder: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var urlBar: EditText
    private lateinit var shieldBtn: TextView
    private lateinit var adBadge: TextView
    private lateinit var downloadBtn: TextView
    private lateinit var translateBtn: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var webView: WebView

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    // ---------------------------------------------------------------- state

    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("clean_shield", Context.MODE_PRIVATE) }
    private val blockedTotal = AtomicInteger(0)
    private val allowedOnce = HashSet<String>()

    private var adBlockOn = true
    private var redirectGuardOn = true
    private var translated = false
    private var translating = false
    private var pageUrl: String = ""

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adBlockOn = prefs.getBoolean("adblock", true)
        redirectGuardOn = prefs.getBoolean("guard", true)

        window.statusBarColor = barBg
        window.navigationBarColor = barBgSoft

        buildUi()
        configureWebView()
        askNotificationPermission()

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadDataWithBaseURL(START_ORIGIN, HOME_HTML, "text/html", "UTF-8", null)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        try {
            webView.destroy()
        } catch (t: Throwable) {
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (customView != null) {
            exitFullscreen()
            return
        }
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------- ui construction

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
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
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = rounded(pillBg, dp(18))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
        }
        urlBar.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enter) {
                goFromAddressBar()
                true
            } else {
                false
            }
        }

        adBadge = TextView(this).apply {
            text = "0"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rounded(0xFF2A3346.toInt(), dp(9))
            setPadding(dp(6), dp(2), dp(6), dp(2))
            setOnClickListener { showShieldSettings() }
        }
        val badgeWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), 0, dp(2), 0)
            addView(adBadge)
        }

        downloadBtn = barButton("⬇", 20f, 44)
        downloadBtn.setOnClickListener { showVideoSheet() }

        topBar.addView(shieldBtn)
        topBar.addView(urlBar)
        topBar.addView(badgeWrap)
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
        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.WHITE)
        }
        contentHolder.addView(webView)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barBgSoft)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54))
        }

        bottomBar.addView(bottomButton("◀", 17f) {
            if (webView.canGoBack()) webView.goBack() else toast("뒤로 갈 페이지가 없어요")
        })
        bottomBar.addView(bottomButton("▶", 17f) {
            if (webView.canGoForward()) webView.goForward() else toast("앞으로 갈 페이지가 없어요")
        })
        bottomBar.addView(bottomButton("↻", 18f) { webView.reload() })
        bottomBar.addView(bottomButton("★", 18f) { showBookmarks() })

        translateBtn = bottomButton("🌐 한", 13f) { onTranslateTap() }
        translateBtn.setTextColor(accent)
        bottomBar.addView(translateBtn)

        root.addView(topBar)
        root.addView(progressBar)
        root.addView(contentHolder)
        root.addView(bottomBar)

        setContentView(root)
        updateShieldIcon()
        updateDownloadButton()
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

    private fun bottomButton(label: String, sizeSp: Float, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = sizeSp
            gravity = Gravity.CENTER
            setTextColor(barText)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            isClickable = true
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

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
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
        cookies.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(Bridge(), "CS")
        webView.webViewClient = BrowserClient()
        webView.webChromeClient = ChromeClient()

        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            if (url.isNullOrBlank()) return@setDownloadListener
            val kind = VideoRegistry.kindOf(url)
            if (kind != null) {
                VideoRegistry.add(VideoRegistry.Item(url, kind, "페이지 링크"))
                updateDownloadButton()
                toast("영상을 찾았어요. 위 ⬇ 아이콘을 눌러 주세요.")
            } else {
                val ua = webView.settings.userAgentString ?: ""
                val cookie = CookieManager.getInstance().getCookie(url) ?: ""
                val ok = DownloadHelper.startDirect(this, url, pageUrl, ua, cookie)
                if (ok) toast("파일을 내려받기 시작했어요") else toast("다운로드를 시작하지 못했어요")
            }
        }
    }

    private inner class BrowserClient : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            if (request == null) return null
            val url = request.url?.toString() ?: return null
            if (AdBlocker.isBlocked(url, adBlockOn)) {
                countBlocked("ad")
                return blockedResponse()
            }
            if (adBlockOn && VideoRegistry.detectNetwork(url)) {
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
            pageUrl = url ?: ""
            VideoRegistry.clear()
            translated = false
            translating = false
            updateTranslateButton()
            updateDownloadButton()
            if (!urlBar.hasFocus() && !pageUrl.startsWith("data:")) {
                urlBar.setText(compactUrl(pageUrl))
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (!url.isNullOrBlank()) pageUrl = url
            injectScripts()
        }
    }

    private inner class ChromeClient : WebChromeClient() {

        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
            countBlocked("popup")
            return false
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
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
            contentHolder.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            topBar.visibility = View.GONE
            bottomBar.visibility = View.GONE
            progressBar.visibility = View.GONE
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            enterImmersive()
        }

        override fun onHideCustomView() {
            exitFullscreen()
        }
    }

    @Suppress("DEPRECATION")
    private fun enterImmersive() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    @Suppress("DEPRECATION")
    private fun exitImmersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun exitFullscreen() {
        val view = customView ?: return
        try {
            contentHolder.removeView(view)
        } catch (t: Throwable) {
        }
        customView = null
        try {
            customViewCallback?.onCustomViewHidden()
        } catch (t: Throwable) {
        }
        customViewCallback = null
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        exitImmersive()
    }

    private fun blockedResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    private fun injectScripts() {
        try {
            webView.evaluateJavascript(Scripts.POPUP, null)
            webView.evaluateJavascript(Scripts.VIDEO, null)
            webView.evaluateJavascript(Scripts.TRANSLATE, null)
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- navigation guard

    private fun handleNavigation(request: WebResourceRequest): Boolean {
        val uri = request.url ?: return false
        val target = uri.toString()
        val scheme = uri.scheme?.lowercase() ?: ""

        if (scheme != "http" && scheme != "https") {
            countBlocked("app")
            toast("외부 앱으로 넘어가는 링크를 막았어요")
            return true
        }

        if (!redirectGuardOn) return false

        val current = pageUrl.ifBlank { webView.url ?: "" }
        if (current.isBlank()) return false
        val currentHost = AdBlocker.hostOfUrl(current)
        val targetHost = uri.host ?: ""
        if (currentHost.isBlank() || targetHost.isBlank()) return false
        if (AdBlocker.rootDomain(currentHost) == AdBlocker.rootDomain(targetHost)) return false
        if (allowedOnce.contains(target)) {
            allowedOnce.remove(target)
            return false
        }

        // A redirect the page started by itself (no tap) into another site is the ad pattern.
        val suspicious = request.isRedirect || !request.hasGesture()
        if (!suspicious) return false

        countBlocked("redirect")
        handler.post { showRedirectBlocked(target, targetHost) }
        return true
    }

    private fun showRedirectBlocked(target: String, host: String) {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle("광고 · 외부 이동 차단됨")
            .setMessage("누르지 않았는데 " + host + " 사이트로 넘어가려 했어요.\n광고로 튕기는 페이지라서 막았습니다.")
            .setPositiveButton("한 번만 허용") { _, _ ->
                allowedOnce.add(target)
                webView.loadUrl(target)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ---------------------------------------------------------------- address bar

    private fun goFromAddressBar() {
        val text = urlBar.text?.toString()?.trim() ?: ""
        if (text.isEmpty()) return
        urlBar.clearFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(urlBar.windowToken, 0)
        webView.loadUrl(normalizeAddress(text))
    }

    private fun normalizeAddress(input: String): String {
        val text = input.trim()
        if (text.startsWith("http://") || text.startsWith("https://")) return text
        if (text.startsWith("about:") || text.startsWith("file:")) return text
        val looksLikeHost = text.contains('.') && !text.contains(' ')
        if (looksLikeHost) return "https://" + text
        return "https://www.google.com/search?q=" + Uri.encode(text)
    }

    private fun compactUrl(url: String): String {
        return url.removePrefix("https://").removePrefix("http://").removeSuffix("/")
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

    private fun showShieldSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(4))
        }
        val adSwitch = Switch(this).apply {
            text = "광고 · 팝업 차단"
            textSize = 15f
            isChecked = adBlockOn
            setTextColor(ink)
        }
        val guardSwitch = Switch(this).apply {
            text = "외부 이동 차단 (리다이렉트 방어)"
            textSize = 15f
            isChecked = redirectGuardOn
            setTextColor(ink)
        }
        val stats = TextView(this).apply {
            text = "이번 실행에서 막은 광고·팝업·이동: " + blockedTotal.get() + "건"
            textSize = 12.5f
            setTextColor(inkSoft)
            setPadding(0, dp(12), 0, 0)
        }
        val note = TextView(this).apply {
            text = "외부 이동 차단을 켜면 페이지가 저절로 다른 사이트로 튕기는 것을 막습니다. 정말 이동하려는 링크는 ‘한 번만 허용’으로 열 수 있어요."
            textSize = 12f
            setTextColor(inkSoft)
            setPadding(0, dp(10), 0, 0)
        }
        box.addView(adSwitch)
        box.addView(guardSwitch)
        box.addView(stats)
        box.addView(note)

        val scroll = ScrollView(this).apply { addView(box) }

        AlertDialog.Builder(this)
            .setTitle("🛡 클린 실드")
            .setView(scroll)
            .setPositiveButton("저장") { _, _ ->
                adBlockOn = adSwitch.isChecked
                redirectGuardOn = guardSwitch.isChecked
                prefs.edit().putBoolean("adblock", adBlockOn).putBoolean("guard", redirectGuardOn).apply()
                updateShieldIcon()
                toast(if (adBlockOn) "광고 차단을 켰어요" else "광고 차단을 껐어요")
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    // ---------------------------------------------------------------- video detection / download

    private fun updateDownloadButton() {
        val count = VideoRegistry.size()
        if (count > 0) {
            downloadBtn.text = "⬇ " + count
            downloadBtn.setTextColor(accent)
        } else {
            downloadBtn.text = "⬇"
            downloadBtn.setTextColor(muted)
        }
    }

    private fun showVideoSheet() {
        val items = VideoRegistry.snapshot()
        if (items.isEmpty()) {
            toast("영상을 찾지 못했어요. 영상을 한 번 재생한 뒤 ⬇ 를 다시 눌러 주세요.")
            return
        }

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val header = TextView(this).apply {
            text = "이 페이지에서 재생할 수 있는 영상 " + items.size + "개"
            textSize = 12.5f
            setTextColor(inkSoft)
            setPadding(dp(20), dp(14), dp(20), dp(6))
        }
        body.addView(header)

        lateinit var dialog: AlertDialog

        for ((index, item) in items.withIndex()) {
            if (index > 0) {
                body.addView(View(this).apply {
                    setBackgroundColor(0xFFEDF0F4.toInt())
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                })
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(12), dp(14), dp(12))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val title = TextView(this).apply {
                text = kindLabel(item.kind) + " · " + shortHost(item.url)
                textSize = 14f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(ink)
            }
            val sub = TextView(this).apply {
                text = if (item.note.isBlank()) item.url else item.note + " · " + item.url
                textSize = 11.5f
                setTextColor(inkSoft)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.MIDDLE
            }
            texts.addView(title)
            texts.addView(sub)

            val action = Button(this).apply {
                text = if (item.kind == VideoRegistry.Kind.HLS) "HLS 저장" else "저장"
                textSize = 12f
                isAllCaps = false
                setOnClickListener {
                    dialog.dismiss()
                    downloadItem(item)
                }
            }
            row.addView(texts)
            row.addView(action)
            body.addView(row)
        }

        val scroll = ScrollView(this).apply { addView(body) }

        dialog = AlertDialog.Builder(this)
            .setTitle("영상 다운로드")
            .setView(scroll)
            .setNegativeButton("닫기", null)
            .create()
        dialog.show()
    }

    private fun kindLabel(kind: VideoRegistry.Kind): String {
        return when (kind) {
            VideoRegistry.Kind.HLS -> "HLS 스트림"
            VideoRegistry.Kind.MP4 -> "MP4"
            VideoRegistry.Kind.WEBM -> "WEBM"
            VideoRegistry.Kind.DASH -> "DASH"
        }
    }

    private fun shortHost(url: String): String {
        val host = AdBlocker.hostOfUrl(url)
        if (host.isBlank()) return url.take(40)
        val path = url.substringAfter(host, "")
        val name = path.substringBefore('?').substringAfterLast('/')
        return if (name.isBlank()) host else host + "/" + name.take(28)
    }

    private fun downloadItem(item: VideoRegistry.Item) {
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
                    DownloadHelper.fileNameFor(item.url).substringBeforeLast('.') + ".mp4"
                )
                toast("HLS 영상을 저장하기 시작했어요. 알림에서 진행 상황을 확인하세요.")
            }
            else -> {
                val ok = DownloadHelper.startDirect(this, item.url, pageUrl, ua, cookie)
                if (ok) toast("다운로드를 시작했어요. 내 파일 > Download 폴더에 저장됩니다.")
                else toast("다운로드를 시작하지 못했어요")
            }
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
        translateBtn.text = if (translated) "↺ 원문" else "🌐 한"
        translateBtn.setTextColor(if (translated) accent else barText)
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
        lateinit var dialog: AlertDialog

        val addRow = TextView(this).apply {
            text = "＋  현재 페이지를 즐겨찾기에 추가"
            textSize = 14f
            setTextColor(accent)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(20), dp(16), dp(20), dp(16))
            setOnClickListener {
                dialog.dismiss()
                addCurrentBookmark()
            }
        }
        body.addView(addRow)

        if (bookmarks.length() == 0) {
            body.addView(TextView(this).apply {
                text = "저장한 즐겨찾기가 아직 없어요."
                textSize = 13f
                setTextColor(inkSoft)
                setPadding(dp(20), dp(6), dp(20), dp(18))
            })
        }

        for (i in 0 until bookmarks.length()) {
            val entry = bookmarks.optJSONObject(i) ?: continue
            val title = entry.optString("title")
            val url = entry.optString("url")
            body.addView(View(this).apply {
                setBackgroundColor(0xFFEDF0F4.toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(12), dp(14), dp(12))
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
                setPadding(dp(12), dp(4), dp(4), dp(4))
                setOnClickListener {
                    val next = JSONArray()
                    for (j in 0 until bookmarks.length()) {
                        if (j != i) bookmarks.optJSONObject(j)?.let { next.put(it) }
                    }
                    saveBookmarks(next)
                    dialog.dismiss()
                    toast("즐겨찾기에서 지웠어요")
                }
            }
            row.addView(texts)
            row.addView(remove)
            row.setOnClickListener {
                dialog.dismiss()
                webView.loadUrl(url)
            }
            body.addView(row)
        }

        dialog = AlertDialog.Builder(this)
            .setTitle("★ 즐겨찾기")
            .setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("닫기", null)
            .create()
        dialog.show()
    }

    private fun addCurrentBookmark() {
        val url = webView.url ?: return
        if (url.startsWith("data:") || url.startsWith("https://start.clean.shield")) {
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

    private inner class Bridge {

        @JavascriptInterface
        fun onMedia(json: String) {
            if (json.length > 400000) return
            try {
                VideoRegistry.addFromJson(json)
            } catch (t: Throwable) {
            }
            handler.post { updateDownloadButton() }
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

    companion object {
        private const val START_ORIGIN = "https://start.clean.shield/"

        private val HOME_HTML = """
<!DOCTYPE html>
<html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
body{margin:0;font-family:-apple-system,Roboto,sans-serif;background:#0f1218;color:#e9edf3}
.wrap{padding:26px 18px 30px}
h1{font-size:21px;margin:0 0 6px;letter-spacing:-0.3px}
p.sub{color:#8b95a1;font-size:13px;margin:0 0 20px;line-height:1.5}
a.card{display:flex;justify-content:space-between;align-items:center;background:#1a2029;border-radius:14px;padding:15px 16px;margin-bottom:9px;color:#e9edf3;text-decoration:none;font-size:15px}
a.card span.t{color:#8b95a1;font-size:12px}
.tip{background:#141a22;border:1px solid #232c38;border-radius:14px;padding:14px;font-size:12.5px;color:#9aa4b2;line-height:1.7;margin-top:16px}
.tip b{color:#cfd8e3}
</style></head><body><div class="wrap">
<h1>🛡 클린 브라우저</h1>
<p class="sub">광고·팝업·강제 이동을 막고, 영상은 저장하고, 페이지는 한 번에 한국어로 바꿉니다.</p>
<a class="card" href="https://www.google.com"><b>Google</b><span class="t">검색</span></a>
<a class="card" href="https://search.naver.com"><b>네이버</b><span class="t">검색</span></a>
<a class="card" href="https://m.youtube.com"><b>YouTube</b><span class="t">영상</span></a>
<a class="card" href="https://www.daum.net"><b>다음</b><span class="t">뉴스</span></a>
<a class="card" href="https://www.netflix.com"><b>Netflix</b><span class="t">OTT</span></a>
<a class="card" href="https://m.twitch.tv"><b>Twitch</b><span class="t">라이브</span></a>
<div class="tip">위 주소창에 주소나 검색어를 입력하세요.<br>
영상이 있는 페이지에서 상단 <b>⬇</b> 아이콘이 켜지면 눌러서 저장하고, 아래 <b>🌐 한</b> 을 누르면 영어·일본어 페이지가 한국어로 바뀝니다. 다시 누르면 원문으로 돌아갑니다.</div>
</div></body></html>
""".trimIndent()
    }
}
