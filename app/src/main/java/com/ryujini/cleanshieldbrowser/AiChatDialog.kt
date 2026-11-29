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
import android.widget.EditText
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 앱 안에서 바로 쓰는 AI 채팅 창 (v1.7.0).
 *
 * v1.6.0 까지 홈의 ✨ AI 는 duck.ai 를 웹뷰로 열었습니다. 이제는 앱 모양(둥근 카드·다크모드·
 * 고른 글꼴) 그대로의 채팅 화면을 띄우고, 무료로 쓸 수 있는 Pollinations 텍스트 API
 * (https://text.pollinations.ai) 를 부릅니다. API 키가 필요 없습니다.
 *
 * 모델 목록은 앱이 열릴 때마다 https://text.pollinations.ai/models 에서 새로 받아 옵니다.
 * (2026-11 기준 무료 익명 사용자에게 열려 있는 모델은 openai-fast 하나뿐이라 목록이 짧게
 * 보일 수 있습니다. 서비스가 모델을 늘리면 목록도 같이 늘어납니다.)
 *
 * 무료 한도는 IP 당 45초에 한 번입니다. 한도에 걸리면 그 사실을 채팅창에 한국어로 알려 줍니다.
 */
class AiChatDialog(private val activity: Activity) {

    private val handler = Handler(Looper.getMainLooper())
    private var messages = JSONArray()
    private var modelName = "openai"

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

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    // ---------------------------------------------------------------- ui

    fun show() {
        val screenW = activity.resources.displayMetrics.widthPixels
        val screenH = activity.resources.displayMetrics.heightPixels

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = Skin.rounded(Skin.dialogBg(activity), 22, activity)
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }

        // --- 위쪽 줄: 제목 · 모델 선택 · 지우기 · 닫기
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

        modelAdapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, ArrayList(listOf(modelLabel("openai"))))
        modelAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        modelSpinner = Spinner(activity).apply {
            adapter = modelAdapter
            layoutParams = LinearLayout.LayoutParams(dp(132), dp(36))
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
        header.addView(modelSpinner)

        val clearBtn = TextView(activity).apply {
            text = "지우기"
            textSize = 12.5f
            setTextColor(Skin.muted(activity))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
            setOnClickListener { clearChat() }
        }
        header.addView(clearBtn)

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

        // --- 아래쪽 줄: 입력칸 · 전송
        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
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
        d.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, minOf(screenH * 92 / 100, screenH - dp(30)))
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.setOnDismissListener { }
        d.show()
        dialog = d

        Skin.skin(outer)
        addBubble(
            "안녕하세요, 지니 AI예요. 무엇이든 물어보세요.\n" +
                "무료 모델이라 한 번 답한 뒤 45초쯤 기다려야 다음 답을 받을 수 있어요. " +
                "모델은 위의 선택 상자에서 바꿀 수 있습니다.",
            fromUser = false
        )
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
        try {
            dialog?.dismiss()
        } catch (t: Throwable) {
        }
        dialog = null
    }

    private fun modelLabel(name: String): String {
        return when (name) {
            "openai" -> "GPT (openai)"
            "openai-fast" -> "GPT-fast (openai-fast)"
            else -> name
        }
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
        messages = JSONArray()
        bubbleBox?.removeAllViews()
        addBubble("새 대화를 시작했어요. 무엇이든 물어보세요.", fromUser = false)
        input.setText("")
        toast("대화를 지웠어요")
    }

    // ---------------------------------------------------------------- models

    private fun loadModels() {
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
        val preferred = if (list.contains("openai")) "openai" else list[0]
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
        messages.put(JSONObject().apply {
            put("role", "user")
            put("content", text)
        })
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
            handler.post {
                try {
                    bubbleBox?.removeView(typing)
                } catch (t: Throwable) {
                }
                val answer = reply
                val failure = problem
                if (answer != null) {
                    addBubble(answer, fromUser = false)
                    messages.put(JSONObject().apply {
                        put("role", "assistant")
                        put("content", answer)
                    })
                    trimHistory()
                } else {
                    addBubble(failure ?: "답을 받지 못했어요. 잠시 뒤 다시 보내 주세요.", fromUser = false, typing = true)
                }
                busy = false
                sendBtn.alpha = 1f
            }
        }.start()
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
        val kept = JSONArray()
        val from = messages.length() - 20
        for (i in from until messages.length()) kept.put(messages.opt(i))
        messages = kept
    }

    private fun toast(message: String) {
        try {
            android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
        }
    }
}
