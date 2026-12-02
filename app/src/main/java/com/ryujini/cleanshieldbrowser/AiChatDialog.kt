package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 앱 안에서 바로 쓰는 AI 채팅 창 (v1.7.0 → v1.8.0).
 *
 * 무료로 쓸 수 있는 Pollinations 텍스트 API(https://text.pollinations.ai)를 부르고,
 * 대화는 `filesDir/ai_chats.json` 에 여러 개로 나누어 저장합니다.
 *
 * v1.8.0 에서 달라진 점
 *  - 🎤 음성 입력: 코리안 음성 인식(RecognizerIntent)으로 말한 글을 입력칸에 넣습니다.
 *  - ☰ 목록 · + 새 대화: 지난 대화를 골라 이어 쓰고, 지우고, 새로 시작합니다.
 *  - 키보드가 올라와도 입력칸·전송 단추가 가려지지 않습니다(ime 인셋만큼 아래를 띄움).
 *  - 첫 인사말은 짧게. 무료 한도 안내는 실제로 한도에 걸렸을 때만 보여 줍니다.
 *
 * v1.9.0: 위쪽의 지니 AI · 제미나이 · 클로바X 알약 단추를 없애고, 안에 든 지니 AI 대화만 남겼습니다.
 */
class AiChatDialog(
    private val activity: Activity
) {

    private val handler = Handler(Looper.getMainLooper())
    private var messages = JSONArray()
    /** 지금 대화의 전체 메시지(저장되는 것). `messages` 는 여기서 최근 20개만 골라 서버로 보냅니다. */
    private var threadMessages = JSONArray()
    private var modelName = AiSettings.BASIC_MODEL

    private var dialog: Dialog? = null
    private var bubbleBox: LinearLayout? = null
    private var scroller: ScrollView? = null
    private lateinit var input: EditText
    private lateinit var sendBtn: TextView
    private lateinit var modelSpinner: Spinner
    private lateinit var modelAdapter: ArrayAdapter<String>
    private var modelValues: MutableList<String> = ArrayList()

    private var busy = false
    private var spinnerReady = false

    // ------------------------------------------------------------ 대화 저장소

    /** 저장된 대화 한 줄. messages 는 [{role, content}] 배열입니다. */
    private var threads: MutableList<JSONObject> = ArrayList()
    private var activeId: String = ""

    private val storeFile: File
        get() = File(activity.filesDir, "ai_chats.json")

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    /** v2.1.0: 구글 Gemini 는 45초 안에 답이 없으면 다른 모델로 넘어갑니다 (3.8 Flash 가 늦을 때). */
    private val geminiClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    /**
     * 지금 쓸 Gemini 키 (v2.3.0, 요구사항 1).
     * 설정에서 넣은 사용자 키가 먼저이고, 비어 있으면 앱에 심어 둔 개발자 키입니다.
     * 설정에서 키를 바꾸면 이 창을 다시 열지 않아도 다음 질문부터 바로 새 키를 씁니다.
     */
    private fun geminiKey(): String = AiSettings.geminiKey(activity)

    /** 앱의 AI 갈래가 제미나이 API 인지. (기본이면 무료 AI 로 답합니다.) */
    private fun geminiMode(): Boolean = AiSettings.mode(activity) == AiSettings.MODE_GEMINI

    /** 다른 모델이 막히거나 늦을 때 대신 답하는 모델. */
    private var geminiNotice: String? = null

    // ---------------------------------------------------------------- ui

    fun show() {
        // v2.3.0 (공통 요구사항 1): 외부 인터넷 연결이 꺼져 있으면 AI 는 답하지 못합니다.
        if (!NetGate.allowed(activity)) {
            toast(NetGate.offMessage())
            return
        }
        val screenW = activity.resources.displayMetrics.widthPixels

        loadStore()

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = Skin.rounded(Skin.dialogBg(activity), 22, activity)
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }

        // --- 1줄: 제목 · ☰ 목록 · + 새 대화 · 닫기
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(activity).apply {
            text = "✨ 지니 AI"
            textSize = 16f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.text(activity))
        })
        header.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        header.addView(headerButton("☰ 목록") { showThreadList() })
        header.addView(headerButton("+ 새 대화") { startNewThread() })
        val closeBtn = TextView(activity).apply {
            text = "✕"
            textSize = 15f
            setTextColor(Skin.muted(activity))
            setPadding(dp(8), dp(6), dp(4), dp(6))
            isClickable = true
            setOnClickListener { dismiss() }
        }
        header.addView(closeBtn)
        card.addView(header)

        // --- 2줄: 모델 선택 · 지우기
        // (v1.9.0: 제미나이 · 클로바X 알약 단추는 없앴습니다. 안에 든 지니 AI 대화만 남깁니다.)
        val modelRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        modelAdapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, ArrayList(listOf(modelLabel(AiSettings.modelFor(activity)))))
        modelAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        modelSpinner = Spinner(activity).apply {
            adapter = modelAdapter
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(36))
            background = Skin.rounded(Skin.pill(activity), 12, activity)
            setPadding(dp(6), 0, dp(4), 0)
        }
        modelSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!spinnerReady) return
                modelValues.getOrNull(position)?.let { modelName = it }
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        modelRow.addView(modelSpinner)
        modelRow.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        modelRow.addView(headerButton("지우기") { clearChat() })
        card.addView(modelRow)

        card.addView(View(activity).apply {
            setBackgroundColor(Skin.divider(activity))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(8)
                bottomMargin = dp(6)
            }
        })

        // --- 대화 말풍선 목록
        bubbleBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(6))
        }
        scroller = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
            addView(bubbleBox)
        }
        card.addView(scroller)

        // --- 아래쪽 줄: 🎤 · 입력칸 · 전송
        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        val micBtn = TextView(activity).apply {
            text = "🎤"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Skin.muted(activity))
            background = Skin.rounded(Skin.pill(activity), 16, activity)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6) }
            setOnClickListener { startVoiceInput() }
        }
        bottom.addView(micBtn)
        input = EditText(activity).apply {
            hint = "무엇이든 물어보세요"
            textSize = 14f
            setTextColor(Skin.text(activity))
            setHintTextColor(Skin.muted(activity))
            setSingleLine(false)
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = Skin.rounded(Skin.pill(activity), 18, activity)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, event ->
                val enter = event != null && event.keyCode == android.view.KeyEvent.KEYCODE_ENTER &&
                    event.action == android.view.KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEND || enter) {
                    send()
                    true
                } else {
                    false
                }
            }
        }
        bottom.addView(input)
        sendBtn = TextView(activity).apply {
            text = "전송"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = Skin.rounded(Skin.ACCENT, 16, activity)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(6)
            }
            setOnClickListener { send() }
        }
        bottom.addView(sendBtn)
        card.addView(bottom)

        val outer = FrameLayout(activity).apply {
            setPadding(dp(10), dp(24), dp(10), dp(10))
            addView(
                card,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }

        val d = Dialog(activity)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(outer)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        // v1.8.0: 태블릿에서 창이 화면 끝까지 늘어나지 않게 폭을 560dp 까지로 제한합니다.
        val chatWidth = minOf((screenW * 0.94f).toInt(), dp(560)).coerceAtLeast(dp(280))
        // v2.0.0 (요청 3): 높이는 화면을 꽉 채우고(MATCH_PARENT), 키보드가 올라오면 그 높이만큼
        // 카드 아래를 띄워 입력줄·전송 단추가 반드시 키보드 위에 놓이게 합니다.
        d.window?.setLayout(chatWidth, ViewGroup.LayoutParams.MATCH_PARENT)
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
        dialog = d
        // v2.1.8 (요구사항 4): 채팅 창도 부드럽게 떠오릅니다.
        Pop.appear(outer, 0.96f, 240L)

        // 키보드 높이를 두 경로로 재서 더 큰 값을 씁니다.
        //  (1) ime 인셋: 최신 WebView/코어가 알려 주는 키보드 높이
        //  (2) decorView 의 보이는 영역: 창이 줄어들지 않는 기기에서도 키보드 높이를 정확히 잽니다
        val basePadBottom = dp(10)
        val basePadTop = dp(12)
        var keyboardHeight = 0
        fun applyKeyboard(px: Int) {
            val want = basePadBottom + px
            if (card.paddingBottom != want) {
                card.setPadding(dp(14), basePadTop, dp(14), want)
                if (px > 0) scrollToBottom()
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(outer) { _, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (ime != keyboardHeight) {
                keyboardHeight = ime
                applyKeyboard(ime)
            }
            insets
        }
        ViewCompat.requestApplyInsets(outer)

        val decor = d.window?.decorView
        val keyboardWatcher = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            try {
                val target = decor
                if (target != null) {
                    val rect = android.graphics.Rect()
                    target.getWindowVisibleDisplayFrame(rect)
                    val hidden = target.height - rect.bottom
                    val ime = if (hidden > dp(60)) hidden else 0
                    if (ime != keyboardHeight) {
                        keyboardHeight = ime
                        applyKeyboard(ime)
                    }
                }
            } catch (t: Throwable) {
            }
        }
        try {
            decor?.viewTreeObserver?.addOnGlobalLayoutListener(keyboardWatcher)
        } catch (t: Throwable) {
        }
        d.setOnDismissListener {
            try {
                decor?.viewTreeObserver?.removeOnGlobalLayoutListener(keyboardWatcher)
            } catch (t: Throwable) {
            }
            saveStore()
        }

        Skin.skin(outer)
        renderThread()
        loadModels()
        handler.postDelayed({
            try {
                input.requestFocus()
            } catch (t: Throwable) {
            }
        }, 200)
        // 화면 폭이 아주 좁은 기기에서 스피너가 넘치지 않게 한 번 더 확인합니다.
        if (screenW < dp(320)) modelSpinner.layoutParams.width = dp(104)
    }

    private fun dp(value: Int): Int = Skin.dp(activity, value)

    private fun dismiss() {
        saveStore()
        val d = dialog
        dialog = null
        if (d != null) {
            // v2.1.8 (요구사항 4): 닫힐 때도 흐려지며 사라집니다.
            val decor = try {
                d.window?.decorView
            } catch (t: Throwable) {
                null
            }
            if (decor != null) {
                Pop.disappear(decor, 160L) {
                    try {
                        d.dismiss()
                    } catch (t: Throwable) {
                    }
                }
            } else {
                try {
                    d.dismiss()
                } catch (t: Throwable) {
                }
            }
        }
    }

    /** 창 위쪽의 작은 글자 단추 (목록·새 대화·지우기). */
    private fun headerButton(label: String, onClick: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 12.5f
            setTextColor(Skin.muted(activity))
            setPadding(dp(8), dp(6), dp(6), dp(6))
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    private fun modelLabel(name: String): String {
        return when (name) {
            "gemini-3.5-flash-lite" -> "Gemini 3.5 Lite"
            "gemini-3.8-flash" -> "Gemini 3.8 Flash"
            "gemini-flash-latest" -> "Gemini Flash"
            "gemma-4-31b-it" -> "Gemma 4 31B"
            "openai" -> "GPT (openai)"
            "openai-fast" -> "GPT-fast 무료"
            else -> name
        }
    }

    // ---------------------------------------------------------------- 저장소

    private fun newThread(): JSONObject {
        return JSONObject().apply {
            put("id", "t" + System.currentTimeMillis().toString(36) + (Math.random() * 9999).toInt())
            put("title", "")
            put("updatedAt", System.currentTimeMillis())
            put("messages", JSONArray())
        }
    }

    private fun loadStore() {
        threads = ArrayList()
        activeId = ""
        val raw = try {
            if (storeFile.isFile) storeFile.readText(Charsets.UTF_8) else ""
        } catch (t: Throwable) {
            ""
        }
        if (raw.isNotBlank()) {
            try {
                val root = JSONObject(raw)
                val array = root.optJSONArray("threads") ?: JSONArray()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    if (item.optString("id").isBlank()) continue
                    if (item.optJSONArray("messages") == null) item.put("messages", JSONArray())
                    threads.add(item)
                }
                activeId = root.optString("active")
            } catch (t: Throwable) {
            }
        }
        threads.sortByDescending { it.optLong("updatedAt") }
        if (threads.isEmpty()) {
            val first = newThread()
            threads.add(first)
            activeId = first.optString("id")
        }
        if (threads.none { it.optString("id") == activeId }) {
            activeId = threads[0].optString("id")
        }
    }

    private fun saveStore() {
        try {
            val array = JSONArray()
            for (thread in threads) array.put(thread)
            val root = JSONObject().apply {
                put("active", activeId)
                put("threads", array)
            }
            storeFile.writeText(root.toString(), Charsets.UTF_8)
        } catch (t: Throwable) {
        }
    }

    private fun currentThread(): JSONObject? {
        return threads.firstOrNull { it.optString("id") == activeId }
    }

    /** 지금 대화를 말풍선으로 다시 그립니다. */
    private fun renderThread() {
        bubbleBox?.removeAllViews()
        messages = JSONArray()
        threadMessages = JSONArray()
        val thread = currentThread()
        val array = thread?.optJSONArray("messages") ?: JSONArray()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val content = item.optString("content")
            if (content.isBlank()) continue
            val role = item.optString("role")
            addBubble(content, fromUser = role == "user")
            threadMessages.put(JSONObject().apply {
                put("role", role)
                put("content", content)
            })
        }
        messages = lastMessages(threadMessages, 20)
        if (threadMessages.length() == 0) addBubble(greeting(), fromUser = false)
        scrollToBottom()
    }

    /** 배열에서 마지막 limit 개만 담은 새 배열. */
    private fun lastMessages(source: JSONArray, limit: Int): JSONArray {
        val kept = JSONArray()
        val from = maxOf(0, source.length() - limit)
        for (i in from until source.length()) kept.put(source.opt(i))
        return kept
    }

    private fun startNewThread() {
        // 답을 기다리는 중에 대화를 바꾸면 그 답이 엉뚱한 대화에 들어가므로 잠시 막습니다.
        if (busy) {
            toast("답을 기다리는 중이에요. 답이 온 뒤에 바꿔 주세요")
            return
        }
        // 지금 대화는 이미 저장돼 있습니다. 빈 대화를 하나 더 만들어 그쪽으로 옮깁니다.
        val thread = newThread()
        threads.add(0, thread)
        activeId = thread.optString("id")
        saveStore()
        renderThread()
        try {
            input.setText("")
        } catch (t: Throwable) {
        }
    }

    private fun showThreadList() {
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var listDialog: android.app.AlertDialog? = null

        val newBtn = TextView(activity).apply {
            text = "＋ 새 대화"
            textSize = 14f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.ACCENT)
            setPadding(dp(4), dp(8), dp(4), dp(12))
            isClickable = true
            setOnClickListener {
                try {
                    listDialog?.dismiss()
                } catch (t: Throwable) {
                }
                startNewThread()
            }
        }
        body.addView(newBtn)

        val ordered = ArrayList(threads)
        ordered.sortByDescending { it.optLong("updatedAt") }
        if (ordered.isEmpty()) {
            body.addView(TextView(activity).apply {
                text = "저장된 대화가 아직 없어요."
                textSize = 13f
                setTextColor(Skin.muted(activity))
                setPadding(dp(4), dp(2), dp(4), dp(10))
            })
        }

        for (thread in ordered) {
            val id = thread.optString("id")
            val title = thread.optString("title").ifBlank { "새 대화" }
            val count = thread.optJSONArray("messages")?.length() ?: 0
            val whenLabel = try {
                SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA).format(Date(thread.optLong("updatedAt")))
            } catch (t: Throwable) {
                ""
            }
            body.addView(View(activity).apply {
                setBackgroundColor(Skin.divider(activity))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            })
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(11), dp(2), dp(11))
            }
            val texts = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(activity).apply {
                text = (if (id == activeId) "● " else "") + title.take(40)
                textSize = 14f
                setTypeface(Typeface.DEFAULT, if (id == activeId) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (id == activeId) Skin.ACCENT else Skin.text(activity))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            texts.addView(TextView(activity).apply {
                text = whenLabel + " · " + (count / 2) + "번 대화"
                textSize = 11.5f
                setTextColor(Skin.muted(activity))
                maxLines = 1
            })
            row.addView(texts)
            val remove = TextView(activity).apply {
                text = "✕"
                textSize = 15f
                setTextColor(Skin.muted(activity))
                setPadding(dp(12), dp(4), dp(6), dp(4))
                isClickable = true
                setOnClickListener {
                    try {
                        listDialog?.dismiss()
                    } catch (t: Throwable) {
                    }
                    deleteThread(id)
                }
            }
            row.addView(remove)
            row.setOnClickListener {
                try {
                    listDialog?.dismiss()
                } catch (t: Throwable) {
                }
                switchThread(id)
            }
            body.addView(row)
        }

        listDialog = Dialogs.show(
            activity,
            "☰ 대화 목록",
            body,
            listOf(DlgButton("닫기", DlgButton.Role.PRIMARY)),
            maxHeightFraction = 0.7f
        )
    }

    private fun switchThread(id: String) {
        if (threads.none { it.optString("id") == id }) return
        if (busy) {
            toast("답을 기다리는 중이에요. 답이 온 뒤에 바꿔 주세요")
            return
        }
        activeId = id
        saveStore()
        renderThread()
    }

    private fun deleteThread(id: String) {
        threads.removeAll { it.optString("id") == id }
        if (threads.isEmpty()) {
            val fresh = newThread()
            threads.add(fresh)
            activeId = fresh.optString("id")
        } else if (activeId == id) {
            activeId = threads[0].optString("id")
        }
        saveStore()
        renderThread()
        toast("대화를 지웠어요")
    }

    // ---------------------------------------------------------------- bubbles

    private fun addBubble(text: String, fromUser: Boolean, typing: Boolean = false): TextView {
        val box = bubbleBox ?: return TextView(activity)
        val bubbleMax = (activity.resources.displayMetrics.widthPixels * 0.78f).toInt()

        val bubble = TextView(activity).apply {
            this.text = text
            textSize = 14f
            setTextColor(if (fromUser) Color.WHITE else Skin.text(activity))
            setLineSpacing(dp(2).toFloat(), 1f)
            background = Skin.rounded(if (fromUser) Skin.ACCENT else Skin.pill(activity), 16, activity)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setMaxWidth(bubbleMax)
            if (typing) setTextColor(Skin.muted(activity))
            setTextIsSelectable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(5)
                bottomMargin = dp(5)
                gravity = if (fromUser) Gravity.END else Gravity.START
            }
        }
        box.addView(bubble)
        // 대화창을 연 뒤에 생기는 말풍선도 고른 글꼴·글자 크기를 그대로 따르게 합니다 (v1.7.0).
        try {
            Skin.skin(bubble)
        } catch (t: Throwable) {
        }
        scrollToBottom()
        return bubble
    }

    private fun scrollToBottom() {
        handler.postDelayed({
            try {
                scroller?.fullScroll(View.FOCUS_DOWN)
            } catch (t: Throwable) {
            }
        }, 60)
    }

    private fun clearChat() {
        if (busy) {
            toast("답을 기다리는 중이에요. 답이 온 뒤에 지워 주세요")
            return
        }
        messages = JSONArray()
        threadMessages = JSONArray()
        val thread = currentThread()
        if (thread != null) {
            thread.put("messages", JSONArray())
            thread.put("title", "")
            thread.put("updatedAt", System.currentTimeMillis())
        }
        saveStore()
        bubbleBox?.removeAllViews()
        addBubble(greeting(), fromUser = false)
        input.setText("")
        toast("대화를 지웠어요")
    }

    // ---------------------------------------------------------------- 음성 입력 (v1.8.0)

    /** 🎤: MainActivity 가 열어 준 음성 인식 화면에서 돌아온 글을 입력칸에 넣습니다. */
    private fun startVoiceInput() {
        val host = activity as? MainActivity
        if (host == null) {
            toast("이 화면에서는 음성 입력을 쓸 수 없어요")
            return
        }
        host.startVoiceInput(this)
    }

    fun isOpen(): Boolean = dialog?.isShowing == true

    /** 음성 인식 결과(한국어)를 입력칸 끝에 붙입니다. */
    fun setVoiceText(text: String) {
        if (text.isBlank()) return
        try {
            val existing = input.text?.toString()?.trim() ?: ""
            val merged = if (existing.isEmpty()) text.trim() else existing + " " + text.trim()
            input.setText(merged)
            input.setSelection(merged.length)
            input.requestFocus()
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- models

    private fun loadModels() {
        // v2.3.0 (요구사항 1): 설정에서 고른 갈래가 제미나이 API 이고 키가 있으면,
        // 모델 이름은 정해져 있습니다(인터넷 조회 없이 바로).
        if (geminiMode() && geminiKey().isNotBlank()) {
            applyModels(GEMINI_MODELS)
            return
        }
        Thread {
            val found = ArrayList<String>()
            try {
                val request = Request.Builder()
                    .url("https://text.pollinations.ai/models")
                    .header("Accept", "application/json")
                    .build()
                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string() ?: ""
                    if (response.isSuccessful) {
                        val array = JSONArray(raw)
                        for (i in 0 until array.length()) {
                            val item = array.optJSONObject(i) ?: continue
                            val name = item.optString("name")
                            if (name.isBlank()) continue
                            val outputs = item.optJSONArray("output_modalities")
                            val textOut = outputs == null || outputs.toString().contains("text")
                            if (textOut) found.add(name)
                        }
                    }
                }
            } catch (t: Throwable) {
            }
            handler.post { applyModels(found) }
        }.start()
    }

    private fun applyModels(names: List<String>) {
        val list = ArrayList<String>()
        for (name in names) {
            if (!list.contains(name)) list.add(name)
        }
        if (list.isEmpty()) list.add("openai")
        // 지금은 무료 공개 모델이 하나뿐일 때가 많아, 한 개면 선택 상자를 숨깁니다.
        modelValues = list
        modelAdapter.clear()
        for (name in list) modelAdapter.add(modelLabel(name))
        modelAdapter.notifyDataSetChanged()
        spinnerReady = true
        val preferred = when {
            geminiMode() -> AiSettings.GEMINI_MODEL
            list.contains(AiSettings.BASIC_MODEL) -> AiSettings.BASIC_MODEL
            list.contains("openai") -> "openai"
            else -> list[0]
        }
        modelName = preferred
        val index = list.indexOf(preferred)
        if (index >= 0) modelSpinner.setSelection(index)
    }

    // ---------------------------------------------------------------- send

    private fun send() {
        if (busy) {
            toast("앞의 답을 기다리는 중이에요")
            return
        }
        val text = input.text?.toString()?.trim() ?: ""
        if (text.isEmpty()) return
        if (text.length > 2000) {
            toast("한 번에 2,000자까지 보낼 수 있어요")
            return
        }
        addBubble(text, fromUser = true)
        val userMessage = JSONObject().apply {
            put("role", "user")
            put("content", text)
        }
        messages.put(userMessage)
        threadMessages.put(userMessage)
        val thread = currentThread()
        if (thread != null) {
            try {
                if (thread.optString("title").isBlank()) {
                    thread.put("title", text.replace('\n', ' ').take(24))
                }
                thread.put("updatedAt", System.currentTimeMillis())
            } catch (t: Throwable) {
            }
        }
        trimHistory()
        input.setText("")
        busy = true
        sendBtn.alpha = 0.5f
        val typing = addBubble("답을 쓰고 있어요…", fromUser = false, typing = true)
        val payload = JSONObject().apply {
            put("model", modelName)
            put("messages", JSONArray(messages.toString()))
            put("referrer", "jini-browser")
        }.toString()

        Thread {
            var reply: String? = null
            var problem: String? = null
            geminiNotice = null
            if (isGeminiModel(modelName)) {
                // v2.1.0: 구글 Gemini. 열쇠는 앱에 심어 두었고(빌드 secret), 없으면 무료 API 로 답합니다.
                val result = askGemini(modelName, messages)
                reply = result.first
                problem = result.second
            } else {
                try {
                    val request = Request.Builder()
                        .url("https://text.pollinations.ai/")
                        .header("Accept", "text/plain")
                        .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                    client.newCall(request).execute().use { response ->
                        val raw = (response.body?.string() ?: "").trim()
                        if (response.isSuccessful && raw.isNotEmpty()) {
                            reply = raw
                        } else {
                            problem = explain(response.code, raw)
                        }
                    }
                } catch (t: Throwable) {
                    problem = "인터넷 연결을 확인해 주세요. (" + (t.javaClass.simpleName) + ")"
                }
            }
            val notice = geminiNotice
            handler.post {
                try {
                    bubbleBox?.removeView(typing)
                } catch (t: Throwable) {
                }
                val answer = reply
                val failure = problem
                if (answer != null) {
                    addBubble(answer, fromUser = false)
                    val replyMessage = JSONObject().apply {
                        put("role", "assistant")
                        put("content", answer)
                    }
                    messages.put(replyMessage)
                    threadMessages.put(replyMessage)
                    trimHistory()
                    rememberInThread()
                } else {
                    addBubble(failure ?: "답을 받지 못했어요. 잠시 뒤 다시 보내 주세요.", fromUser = false, typing = true)
                    rememberInThread()
                }
                if (notice != null) toast(notice)
                busy = false
                sendBtn.alpha = 1f
            }
        }.start()
    }

    /** 방금 주고받은 대화를 지금 대화(스레드)에 넣고 파일에 저장합니다. */
    private fun rememberInThread() {
        val thread = currentThread() ?: return
        val array = JSONArray()
        for (i in 0 until threadMessages.length()) {
            threadMessages.optJSONObject(i)?.let { array.put(it) }
        }
        try {
            thread.put("messages", array)
            thread.put("updatedAt", System.currentTimeMillis())
            saveStore()
        } catch (t: Throwable) {
        }
    }

    // ------------------------------------------------------------ 구글 Gemini (v2.1.0)

    private fun isGeminiModel(name: String): Boolean =
        geminiMode() && (name.startsWith("gemini-") || name.startsWith("gemma-"))

    private fun greeting(): String = AiSettings.greeting(activity)

    /**
     * 구글 Gemini 에 물어봅니다 (v2.1.0).
     *
     * 고른 모델이 이 열쇠로 막혀 있거나(403·404) 잠시 몰려서(429·5xx) 답을 못 하면,
     * `gemini-3.5-flash-lite` 로 한 번 더 물어봅니다 (3.8 Flash 가 503·지연일 때 대비).
     */
    private fun askGemini(model: String, history: JSONArray): Pair<String?, String?> {
        val key = geminiKey()
        if (key.isBlank()) {
            // v2.3.0 (요구사항 1): "키가 없습니다" 로 막히지 않게, 넣는 곳을 알려 줍니다.
            return null to "제미나이 API 키가 없어요. 🛡 설정 → ✨ AI 모델 에서 키를 넣거나, 기본 AI 로 바꿔 주세요."
        }
        var attempt = model
        var lastProblem: String? = null
        while (true) {
            val (text, problem, retryable) = geminiOnce(attempt, history, key)
            if (text != null) return text to null
            lastProblem = problem
            if (!retryable || attempt == FALLBACK_MODEL) return null to lastProblem
            attempt = FALLBACK_MODEL
            geminiNotice = modelLabel(model) + "가 답하지 못해 " +
                modelLabel(FALLBACK_MODEL) + "로 답했어요"
        }
    }

    /** Gemini 한 번 호출. (답, 문제 설명, 다른 모델로 다시 해 볼 만한지) */
    private fun geminiOnce(
        model: String,
        history: JSONArray,
        key: String
    ): Triple<String?, String?, Boolean> {
        val contents = JSONArray()
        for (i in 0 until history.length()) {
            val item = history.optJSONObject(i) ?: continue
            val text = item.optString("content")
            if (text.isBlank()) continue
            val role = if (item.optString("role") == "user") "user" else "model"
            contents.put(JSONObject().apply {
                put("role", role)
                put("parts", JSONArray().put(JSONObject().put("text", text)))
            })
        }
        if (contents.length() == 0) return Triple(null, "물어볼 내용이 없어요.", false)

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)))
            })
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.7)
                put("maxOutputTokens", 2048)
            })
        }.toString()

        val url = "https://generativelanguage.googleapis.com/v1beta/models/" + model +
            ":generateContent?key=" + android.net.Uri.encode(key)
        try {
            val request = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            geminiClient.newCall(request).execute().use { response ->
                val raw = (response.body?.string() ?: "").trim()
                if (!response.isSuccessful) {
                    return Triple(
                        null,
                        explainGemini(response.code, raw),
                        RETRY_CODES.contains(response.code)
                    )
                }
                val text = readGeminiText(raw)
                if (text.isBlank()) {
                    return Triple(null, "답을 받지 못했어요. 다시 물어봐 주세요.", false)
                }
                return Triple(text, null, false)
            }
        } catch (t: Throwable) {
            return Triple(
                null,
                "인터넷 연결을 확인해 주세요. (" + t.javaClass.simpleName + ")",
                true
            )
        }
    }

    /**
     * 응답 JSON 에서 답 글자만 뽑습니다.
     * gemma 같은 모델은 `thought: true` 인 생각 조각을 함께 보내므로 그것은 건너뜁니다.
     */
    private fun readGeminiText(raw: String): String {
        try {
            val root = JSONObject(raw)
            val parts = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return ""
            val out = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought")) continue
                val piece = part.optString("text")
                if (piece.isBlank()) continue
                if (out.isNotEmpty()) out.append('\n')
                out.append(piece.trim())
            }
            return out.toString().trim()
        } catch (t: Throwable) {
            return ""
        }
    }

    /** Gemini 가 돌려준 오류를 한국어로. */
    private fun explainGemini(code: Int, raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.contains("api key not valid") || lower.contains("api_key_invalid") ->
                "지니 AI 열쇠가 인정되지 않았어요. 새 버전을 설치해 주세요."
            code == 403 || code == 404 ->
                "지금 고른 모델은 이 열쇠로 쓸 수 없어요. 모델 상자에서 다른 모델을 골라 주세요."
            code == 429 ->
                "지금 사용량이 많아요. 조금 뒤 다시 보내 주세요."
            code >= 500 ->
                "구글 AI 서버가 잠시 답을 못 하고 있어요. 조금 뒤 다시 보내 주세요."
            raw.isNotBlank() && raw.length < 200 ->
                "답을 받지 못했어요: " + raw
            else ->
                "답을 받지 못했어요. (오류 " + code + ")"
        }
    }

    /** 서버가 돌려준 오류를 사용자가 바로 알아들을 수 있는 한국어로 바꿉니다. */
    private fun explain(code: Int, raw: String): String {
        val lower = raw.lowercase()
        return when {
            code == 402 || code == 429 || lower.contains("free limit") ->
                "무료 사용 한도에 걸렸어요. 45초쯤 뒤에 다시 보내 주세요."
            code == 404 || lower.contains("isn't on the classic api") ->
                "지금 고른 모델은 무료로 쓸 수 없어요. 위의 모델 상자에서 다른 모델을 골라 주세요."
            code == 401 || code == 403 ->
                "이 서비스가 이 기기의 요청을 잠시 막았어요. 잠시 뒤 다시 시도해 주세요."
            code >= 500 ->
                "AI 서버가 잠시 답을 못 하고 있어요. 조금 뒤 다시 보내 주세요."
            raw.isNotBlank() && raw.length < 200 ->
                "답을 받지 못했어요: " + raw
            else ->
                "답을 받지 못했어요. (오류 " + code + ")"
        }
    }

    /** 대화가 너무 길어지면 비용·지연이 커지므로 최근 20개만 서버로 보냅니다. */
    private fun trimHistory() {
        if (messages.length() <= 20) return
        messages = lastMessages(messages, 20)
    }

    private fun toast(message: String) {
        try {
            android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
        }
    }

    companion object {
        /** 첫 인사는 짧게. 무료 한도 안내는 실제로 한도에 걸렸을 때만 보여 줍니다 (v1.8.0). */
        private const val GREETING = "안녕하세요, 지니 AI예요. 무엇이든 물어보세요."

        /** v2.1.0: 기본 모델. 이 열쇠로 200 OK 가 확인된 빠른 Gemini. */
        private const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

        /** 막히거나 늦는 모델 대신 답하는 모델. */
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"

        /** 구글 Gemini 에 늘 붙이는 말. */
        private const val SYSTEM_PROMPT = "한국어로 친절하고 간결하게 답해 주세요."

        /** 이 열쇠로 확인한 모델들 + 무료 대안(Pollinations). */
        private val GEMINI_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-flash-latest",
            "gemma-4-31b-it",
            "openai-fast"
        )

        /** 이 코드들은 다른 모델로 한 번 더 해 볼 만합니다. */
        private val RETRY_CODES = setOf(403, 404, 408, 429, 500, 502, 503, 504)
    }
}
