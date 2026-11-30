package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.WeakHashMap

/**
 * 테마 · 글꼴 · 글자 크기 (v1.6.0).
 *
 * v1.5.0 까지는 화면 색이 코드 곳곳에 흩어져 있어서 다크모드를 넣을 수가 없었습니다. 이제
 * 색·서체·크기를 한 곳(Skin)에서 정하고, 화면을 만든 뒤 [skin] 한 번으로 전체 뷰에
 * 서체와 글자 크기를 입힙니다. 값이 바뀌면 MainActivity 가 화면을 새로 만들어 즉시 반영합니다.
 */
object Skin {

    const val KEY_DARK = "darkmode"
    const val KEY_FONT = "font_face"
    const val KEY_SCALE = "font_scale"

    const val FONT_SYSTEM = "system"
    const val FONT_NANUM = "nanum"
    const val FONT_CODING = "coding"
    const val FONT_MYEONGJO = "myeongjo"
    const val FONT_ROUND = "round"

    /**
     * 글꼴 하나 (v1.7.0).
     *
     * [asset] 은 앱에 들어 있는 글꼴 파일, [url] 은 처음 고를 때 한 번만 내려받는 글꼴 주소입니다.
     * 내려받은 글꼴은 filesDir/fonts/[fileName] 에 저장해 두고 그 뒤로는 인터넷 없이 씁니다.
     * (앱 용량을 늘리지 않으려고 4종만 앱에 넣고, 나머지 12종은 고를 때 받습니다.)
     */
    data class FontDef(
        val key: String,
        val label: String,
        val asset: String? = null,
        val url: String? = null,
        val fileName: String? = null
    ) {
        val downloadable: Boolean get() = url != null && fileName != null
    }

    /** 글꼴 선택 목록 (v1.7.0: 앱 내장 4종 + 내려받는 무료 한글 글꼴 12종). */
    val FONTS = listOf(
        FontDef(FONT_SYSTEM, "기본"),
        FontDef(FONT_NANUM, "나눔고딕", asset = "fonts/NanumGothic.ttf"),
        FontDef(FONT_CODING, "나눔고딕코딩", asset = "fonts/NanumGothicCoding.ttf"),
        FontDef(FONT_MYEONGJO, "나눔명조", asset = "fonts/NanumMyeongjo.ttf"),
        FontDef(FONT_ROUND, "둥근고딕", asset = "fonts/NanumSquareRound.ttf"),
        FontDef(
            "jua", "주아체 (배민)",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/jua/Jua-Regular.ttf",
            fileName = "jua.ttf"
        ),
        FontDef(
            "dohyeon", "도현체 (배민)",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/dohyeon/DoHyeon-Regular.ttf",
            fileName = "dohyeon.ttf"
        ),
        FontDef(
            "maruburi", "마루부리",
            url = "https://hangeul.pstatic.net/hangeul_static/webfont/MaruBuri/MaruBuri-Regular.ttf",
            fileName = "maruburi.ttf"
        ),
        FontDef(
            "gowunbatang", "고운바탕",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/gowunbatang/GowunBatang-Regular.ttf",
            fileName = "gowunbatang.ttf"
        ),
        FontDef(
            "gowundodum", "고운돋움",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/gowundodum/GowunDodum-Regular.ttf",
            fileName = "gowundodum.ttf"
        ),
        FontDef(
            "pretendard", "프리텐다드",
            url = "https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/packages/pretendard/dist/public/static/Pretendard-Regular.otf",
            fileName = "pretendard.otf"
        ),
        FontDef(
            "blackhan", "검은고딕",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/blackhansans/BlackHanSans-Regular.ttf",
            fileName = "blackhan.ttf"
        ),
        FontDef(
            "gaegu", "개구체",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/gaegu/Gaegu-Regular.ttf",
            fileName = "gaegu.ttf"
        ),
        FontDef(
            "songmyung", "송명",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/songmyung/SongMyung-Regular.ttf",
            fileName = "songmyung.ttf"
        ),
        FontDef(
            "dongle", "동글",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/dongle/Dongle-Regular.ttf",
            fileName = "dongle.ttf"
        ),
        FontDef(
            "gugi", "구기",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/gugi/Gugi-Regular.ttf",
            fileName = "gugi.ttf"
        ),
        FontDef(
            "nanumpen", "나눔손글씨 펜",
            url = "https://raw.githubusercontent.com/google/fonts/main/ofl/nanumpenscript/NanumPenScript-Regular.ttf",
            fileName = "nanumpen.ttf"
        )
    )

    /** 저장 값으로 글꼴 하나를 찾습니다. 없으면 기본. */
    fun fontDef(key: String): FontDef {
        for (item in FONTS) {
            if (item.key == key) return item
        }
        return FONTS[0]
    }

    /** 내려받은 글꼴이 놓이는 폴더 (앱 전용, 지우면 다시 받습니다). */
    fun fontDir(context: Context): java.io.File =
        java.io.File(context.filesDir, "fonts").apply { if (!exists()) mkdirs() }

    /** 내려받은 글꼴 파일. 아직 받지 않았으면 null. */
    fun downloadedFontFile(context: Context, def: FontDef = fontDef(fontKey(context))): java.io.File? {
        val name = def.fileName ?: return null
        val file = java.io.File(fontDir(context), name)
        return if (file.isFile && file.length() > 0L) file else null
    }

    /** 글자 크기 선택 목록: (저장 값 %, 이름) */
    val SCALES = listOf(
        85 to "작게 85%",
        100 to "보통 100%",
        115 to "크게 115%",
        130 to "아주 크게 130%"
    )

    val ACCENT = 0xFF4F8EF7.toInt()
    val DANGER = 0xFFFF5A5A.toInt()
    val GOOD = 0xFF35C878.toInt()

    private fun prefs(context: Context) =
        context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE)

    // ------------------------------------------------------------- theme

    fun dark(context: Context): Boolean = prefs(context).getBoolean(KEY_DARK, false)

    fun setDark(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_DARK, on).apply()
    }

    fun bg(context: Context): Int =
        if (dark(context)) 0xFF0F1218.toInt() else 0xFFF4F6FA.toInt()

    fun bar(context: Context): Int =
        if (dark(context)) 0xFF11151C.toInt() else 0xFFFFFFFF.toInt()

    fun barSoft(context: Context): Int =
        if (dark(context)) 0xFF161C26.toInt() else 0xFFECF0F6.toInt()

    fun pill(context: Context): Int =
        if (dark(context)) 0xFF1E2634.toInt() else 0xFFE8EDF5.toInt()

    fun text(context: Context): Int =
        if (dark(context)) 0xFFE7EBF2.toInt() else 0xFF1B2130.toInt()

    fun muted(context: Context): Int =
        if (dark(context)) 0xFF8B95A1.toInt() else 0xFF6C7684.toInt()

    fun card(context: Context): Int =
        if (dark(context)) 0xFF1A2029.toInt() else 0xFFFFFFFF.toInt()

    fun divider(context: Context): Int =
        if (dark(context)) 0xFF232C38.toInt() else 0xFFE3E8F0.toInt()

    fun dialogBg(context: Context): Int =
        if (dark(context)) 0xFF1B212B.toInt() else 0xFFFFFFFF.toInt()

    /** 다크모드일 때 웹페이지에 심는 어두운 배경/밝은 글자 (사이트가 자체 색을 안 쓸 때). */
    fun webDarkCss(): String = """
html{background:#0f1218 !important}
body{background:#0f1218 !important}
""".trimIndent()

    // ------------------------------------------------------------- fonts · scale

    fun fontKey(context: Context): String = prefs(context).getString(KEY_FONT, FONT_SYSTEM) ?: FONT_SYSTEM

    fun setFontKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_FONT, key).apply()
    }

    /**
     * 웹페이지에 내줄 글꼴 경로 (v1.7.0).
     * 앱 내장 글꼴은 "fonts/...", 내려받은 글꼴은 "downloaded/..." 로 돌려주고, 둘 다
     * ASSET_ORIGIN 뒤에 붙여 https 주소로 웹페이지에 내보냅니다(shouldInterceptRequest).
     */
    fun fontAsset(context: Context): String? {
        val def = fontDef(fontKey(context))
        if (def.asset != null) return def.asset
        val file = downloadedFontFile(context, def) ?: return null
        return "downloaded/" + file.name
    }

    fun fontLabel(context: Context): String = fontDef(fontKey(context)).label

    fun hasCustomFont(context: Context): Boolean = fontAsset(context) != null

    /** 지금 고른 글꼴이 아직 내려받지 않은 내려받기 글꼴이면 그 정의를 돌려줍니다. */
    fun fontToDownload(context: Context): FontDef? {
        val def = fontDef(fontKey(context))
        if (!def.downloadable) return null
        return if (downloadedFontFile(context, def) == null) def else null
    }

    fun scalePercent(context: Context): Int {
        val value = prefs(context).getInt(KEY_SCALE, 100)
        // 저장된 값이 이상해도 화면이 깨지지 않게 85~130 사이로만 씁니다.
        return when {
            value < 85 -> 85
            value > 130 -> 130
            else -> value
        }
    }

    fun setScalePercent(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_SCALE, percent).apply()
    }

    fun scaleLabel(context: Context): String {
        val percent = scalePercent(context)
        for (item in SCALES) {
            if (item.first == percent) return item.second
        }
        return "보통 " + percent + "%"
    }

    fun scale(context: Context): Float = scalePercent(context) / 100f

    private val typefaceCache = HashMap<String, Typeface>()

    fun typeface(context: Context): Typeface {
        val def = fontDef(fontKey(context))
        val asset = fontAsset(context) ?: return Typeface.DEFAULT
        typefaceCache[asset]?.let { return it }
        val loaded = try {
            if (def.asset != null) {
                Typeface.createFromAsset(context.assets, def.asset)
            } else {
                // 내려받은 글꼴은 앱 저장소의 파일에서 읽습니다.
                val file = downloadedFontFile(context, def)
                if (file == null) Typeface.DEFAULT else Typeface.createFromFile(file)
            }
        } catch (t: Throwable) {
            Typeface.DEFAULT
        }
        typefaceCache[asset] = loaded
        return loaded
    }

    /** 글꼴을 새로 받았거나 지웠을 때 기억해 둔 서체를 비웁니다. */
    fun clearTypefaceCache() {
        typefaceCache.clear()
    }

    /**
     * 화면 트리 전체에 서체·글자 크기를 입힙니다. 여러 번 불러도 두 번 커지지 않도록
     * 이미 손본 뷰는 기억해 둡니다.
     */
    private val skinned = WeakHashMap<View, Boolean>()

    fun skin(root: View) {
        val context = root.context
        val custom = hasCustomFont(context)
        val tf = if (custom) typeface(context) else null
        val factor = scale(context)
        applyTo(root, tf, factor)
    }

    private fun applyTo(view: View, tf: Typeface?, factor: Float) {
        if (view is TextView) {
            if (!skinned.containsKey(view)) {
                skinned[view] = true
                if (factor != 1f) {
                    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.textSize * factor)
                }
                if (tf != null && hasLetters(view.text?.toString() ?: "")) {
                    view.typeface = Typeface.create(tf, view.typeface?.style ?: Typeface.NORMAL)
                }
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyTo(view.getChildAt(i), tf, factor)
        }
    }

    /** 이모지·기호만 있는 버튼은 서체를 바꾸지 않습니다(까만 네모로 보이지 않게). */
    private fun hasLetters(text: String): Boolean {
        for (ch in text) {
            if (ch.isLetterOrDigit()) return true
        }
        return false
    }

    // ------------------------------------------------------------- drawing helpers

    fun dp(context: Context, value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics
    ).toInt()

    fun rounded(color: Int, radiusDp: Int, context: Context): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(context, radiusDp).toFloat()
        }
    }

    fun stroked(fill: Int, stroke: Int, radiusDp: Int, context: Context): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            cornerRadius = dp(context, radiusDp).toFloat()
            setStroke(dp(context, 1), stroke)
        }
    }

    /** 웹페이지 첫 화면(HTML)에 넣을 글꼴·크기·테마 값 (v1.6.0). */
    fun webFontStack(context: Context): String {
        val family = if (hasCustomFont(context)) "'JiniFont'," else ""
        return family + "-apple-system,'Malgun Gothic',Roboto,sans-serif"
    }

    fun webFontFace(context: Context, baseUrl: String): String {
        val asset = fontAsset(context) ?: return ""
        val format = if (asset.endsWith(".otf", true)) "opentype" else "truetype"
        return "@font-face{font-family:'JiniFont';src:url('" + baseUrl + asset +
            "') format('" + format + "');font-display:swap}"
    }
}

/** 한 번에 보여 줄 수 있는 높이를 넘으면 스크롤되는 영역. 긴 설정·목록 창에 씁니다. */
class MaxHeightScroll(context: Context, private val maxHeightPx: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val capped = View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, capped)
    }
}

/**
 * 설정 창의 콤보 박스(Spinner) 글자를 앱 테마 색·글자 크기로 그립니다 (v1.7.0).
 * 안드로이드 기본 Spinner 는 글자가 검정 고정이라 다크모드에서 보이지 않았습니다.
 */
class SkinSpinnerAdapter(context: Context, items: List<String>) :
    ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, ArrayList(items)) {

    private val ctx: Context = context

    init {
        setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = super.getView(position, convertView, parent) as TextView
        view.setTextColor(Skin.text(ctx))
        view.textSize = 13f
        view.maxLines = 1
        view.ellipsize = TextUtils.TruncateAt.END
        view.setPadding(Skin.dp(ctx, 8), 0, Skin.dp(ctx, 4), 0)
        return view
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = super.getDropDownView(position, convertView, parent) as TextView
        view.setTextColor(Skin.text(ctx))
        view.textSize = 14f
        view.setBackgroundColor(Skin.card(ctx))
        view.setPadding(Skin.dp(ctx, 14), Skin.dp(ctx, 11), Skin.dp(ctx, 14), Skin.dp(ctx, 11))
        return view
    }
}

/** 창 버튼 하나. PRIMARY 는 파란 알약, DANGER 는 빨간 글씨, 나머지는 회색 알약입니다. */
class DlgButton(
    val label: String,
    val role: Role = Role.SECONDARY,
    val action: (() -> Unit)? = null
) {
    enum class Role { PRIMARY, SECONDARY, DANGER }
}

/**
 * 화면·팝업이 나타나고 사라질 때의 부드러운 움직임 (v2.1.8, 요구사항 4).
 *
 * v2.1.7 까지는 창이 툭 하고 나타났습니다. 이제 모든 팝업·전체화면·재생 창이
 * 220ms 동안 살짝 작은 데서 커지며 흐리게 떠오릅니다(페이드 + 스케일).
 */
object Pop {

    /** 나타나는 시간(ms). */
    const val DURATION = 220L

    /** 처음에 얼마나 작게 시작할지. */
    const val FROM_SCALE = 0.94f

    /** 흐리게 떠오르기만 합니다(배율 변화 없이). */
    fun fadeIn(view: View, duration: Long = DURATION) {
        try {
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(duration)
                .setInterpolator(DecelerateInterpolator()).start()
        } catch (t: Throwable) {
            view.alpha = 1f
        }
    }

    /** 살짝 작은 데서 커지며 나타납니다. */
    fun appear(view: View, fromScale: Float = FROM_SCALE, duration: Long = DURATION) {
        try {
            view.alpha = 0f
            view.scaleX = fromScale
            view.scaleY = fromScale
            view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(duration)
                .setInterpolator(DecelerateInterpolator()).start()
        } catch (t: Throwable) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
        }
    }

    /** 흐려지며 조금 작아진 뒤 [then] 을 부릅니다(닫기). */
    fun disappear(view: View, duration: Long = DURATION, then: () -> Unit) {
        try {
            view.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setDuration(duration)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { then() }
                .start()
        } catch (t: Throwable) {
            then()
        }
    }
}

/**
 * 앱의 모든 팝업창을 같은 모양으로 그립니다 (v1.6.0).
 *
 * 안드로이드 기본 AlertDialog 는 각진 흰 네모라 다크모드·글꼴 설정과 따로 놀았습니다.
 * 24dp 둥근 카드 + 알약 버튼 + 다크/라이트 색을 한 곳에서 맞춰, 설정·다운로드 목록·
 * 길게 누르기 메뉴·비밀번호 입력창이 모두 같은 얼굴을 갖게 했습니다.
 */
object Dialogs {

    fun show(
        activity: Activity,
        title: String?,
        content: View?,
        buttons: List<DlgButton>,
        message: String? = null,
        maxHeightFraction: Float = 0.62f,
        onDismiss: (() -> Unit)? = null
    ): AlertDialog {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = Skin.rounded(Skin.dialogBg(activity), 24, activity)
            setPadding(
                Skin.dp(activity, 20), Skin.dp(activity, 18),
                Skin.dp(activity, 20), Skin.dp(activity, 14)
            )
        }

        if (!title.isNullOrBlank()) {
            card.addView(TextView(activity).apply {
                text = title
                textSize = 17f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Skin.text(activity))
                setPadding(0, 0, 0, Skin.dp(activity, 8))
                letterSpacing = -0.02f
            })
        }

        if (!message.isNullOrBlank()) {
            card.addView(TextView(activity).apply {
                text = message
                textSize = 13.5f
                setTextColor(Skin.muted(activity))
                setLineSpacing(Skin.dp(activity, 3).toFloat(), 1f)
                setPadding(0, 0, 0, Skin.dp(activity, 10))
            })
        }

        if (content != null) {
            val maxHeight = (activity.resources.displayMetrics.heightPixels * maxHeightFraction).toInt()
            card.addView(MaxHeightScroll(activity, maxHeight).apply {
                isFillViewport = false
                addView(content)
            })
        }

        var dialog: AlertDialog? = null
        if (buttons.isNotEmpty()) {
            card.addView(buttonRow(activity, buttons) {
                try {
                    dialog?.dismiss()
                } catch (t: Throwable) {
                }
            })
        }

        val outer = FrameLayout(activity).apply {
            setPadding(
                Skin.dp(activity, 12), Skin.dp(activity, 8),
                Skin.dp(activity, 12), Skin.dp(activity, 8)
            )
            addView(card)
        }

        dialog = AlertDialog.Builder(activity).setView(outer).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setOnDismissListener { onDismiss?.invoke() }
        dialog.show()
        try {
            // v1.8.0: 태블릿(12.7" 등)에서 창이 화면 끝까지 늘어나지 않게 폭을 제한합니다.
            // 휴대폰에서는 화면의 92% 를 그대로 쓰고, 넓은 화면에서는 560dp 까지만 넓어집니다.
            val metrics = activity.resources.displayMetrics
            val byScreen = (metrics.widthPixels * 0.92f).toInt()
            val byDp = Skin.dp(activity, 560)
            val width = minOf(byScreen, byDp).coerceAtLeast(Skin.dp(activity, 260))
            dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        } catch (t: Throwable) {
        }
        Skin.skin(outer)
        // v2.1.8 (요구사항 4): 창이 툭 나타나지 않고 부드럽게 떠오릅니다.
        Pop.appear(outer)
        // v2.2.0: 닫힐 때도 흐려지며 조금 작아진 뒤 사라집니다(창 애니메이션).
        try {
            dialog.window?.setWindowAnimations(R.style.JiniPopupExit)
        } catch (t: Throwable) {
        }
        return dialog
    }

    /**
     * 버튼 줄. 누르면 창을 먼저 닫고 할 일을 합니다. 버튼이 세 개까지면 같은 너비로
     * 나눠 알약 모양으로 놓습니다.
     */
    private fun buttonRow(activity: Activity, buttons: List<DlgButton>, dismiss: () -> Unit): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, Skin.dp(activity, 14), 0, Skin.dp(activity, 2))
        }
        for (button in buttons) {
            val fill = when (button.role) {
                DlgButton.Role.PRIMARY -> Skin.ACCENT
                DlgButton.Role.DANGER ->
                    if (Skin.dark(activity)) 0xFF3A2226.toInt() else 0xFFFFECEC.toInt()
                DlgButton.Role.SECONDARY -> Skin.pill(activity)
            }
            val labelColor = when (button.role) {
                DlgButton.Role.PRIMARY -> Color.WHITE
                DlgButton.Role.DANGER -> Skin.DANGER
                DlgButton.Role.SECONDARY -> Skin.text(activity)
            }
            val text = TextView(activity).apply {
                text = button.label
                textSize = 13.5f
                gravity = Gravity.CENTER
                setTextColor(labelColor)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                background = Skin.rounded(fill, 14, activity)
                setPadding(
                    Skin.dp(activity, 6), Skin.dp(activity, 11),
                    Skin.dp(activity, 6), Skin.dp(activity, 11)
                )
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply {
                    leftMargin = Skin.dp(activity, 4)
                    rightMargin = Skin.dp(activity, 4)
                }
            }
            row.addView(text)
            text.setOnClickListener {
                dismiss()
                button.action?.invoke()
            }
        }
        return row
    }

    fun simple(
        activity: Activity,
        title: String,
        message: String,
        buttons: List<DlgButton>
    ): AlertDialog {
        return show(activity, title, null, buttons, message)
    }

    /** 확인만 있는 안내창. */
    fun note(activity: Activity, title: String, message: String): AlertDialog {
        return simple(activity, title, message, listOf(DlgButton("확인", DlgButton.Role.PRIMARY)))
    }
}
