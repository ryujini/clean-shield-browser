package com.ryujini.cleanshieldbrowser

import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 🔊 읽어 주기 본문 요약을 구글 Gemini 에 맡깁니다 (v2.1.3, 요청 4).
 *
 * 기사·블로그 글은 그대로 읽으면 문장이 길고 숫자·괄호·해시태그가 섞여 귀로 듣기 어렵습니다.
 * 그래서 200자보다 긴 본문은 앱에 들어 있는 Gemini(`BuildConfig.GEMINI_API_KEY`,
 * `gemini-3.5-flash-lite`)에 보내 **"특수문자·해시태그·괄호·ㅋㅋ 없이 말로 읽어 주기 자연스러운
 * 한국어 구어체 3~5문장"** 으로 줄인 뒤, 그 요약을 Edge 신경망 여성 음성(SunHi)으로 읽습니다.
 *
 * - 열쇠가 없거나(구버전 APK), 인터넷이 없거나, 8초를 넘기거나, 응답이 비면 **null** 을 돌려주고
 *   부르는 쪽(MainActivity)이 기존 [Reader] 의 기기 안 요약으로 조용히 넘어갑니다.
 * - 콜백은 항상 메인 스레드에서 부릅니다.
 */
object AiSummary {

    private const val TAG = "AiSummary"
    private const val MODEL = "gemini-3.5-flash-lite"

    /** 요약을 맡길 최소 글자 수. 이보다 짧으면 그냥 읽습니다. */
    const val MIN_CHARS = 200

    /** Gemini 에 보낼 본문 상한 (너무 길면 잘라 보냅니다). */
    private const val MAX_INPUT = 6000

    private const val INSTRUCTION =
        "너는 기사 본문을 귀로 듣기 좋게 줄여 주는 도우미다. " +
            "아래 글을 특수문자, 해시태그, 괄호, ㅋㅋ 같은 웃음소리, 이모지 없이 " +
            "말로 읽어 주기 자연스러운 한국어 구어체 3~5문장으로 요약해 줘. " +
            "숫자와 고유명사는 그대로 두고, '~입니다/해요' 체로 매끄럽게 이어 줘. " +
            "요약한 문장만 답하고, 인사말이나 설명, 목록 기호는 붙이지 마."

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** 앱에 지니 AI 열쇠가 들어 있는지. 없으면 요약을 시도하지 않습니다. */
    fun available(): Boolean = available(null)

    /**
     * v2.3.0: 설정에서 넣은 사용자 키까지 함께 봅니다.
     * (사용자 키가 비어 있으면 앱에 심은 개발자 키로 답합니다.)
     */
    fun available(context: android.content.Context?): Boolean {
        return try {
            AiSettings.geminiReady(context)
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * [body] 를 3~5문장 구어체로 요약합니다.
     * 실패하면(열쇠 없음·오프라인·시간 초과·빈 응답) [onDone] 에 null 을 넘깁니다.
     */
    fun summarize(body: String, onDone: (String?) -> Unit) = summarize(null, body, onDone)

    /** v2.3.0: 사용자 키 → 앱에 심은 키 순서로 고릅니다. */
    fun summarize(context: android.content.Context?, body: String, onDone: (String?) -> Unit) {
        val key = try {
            AiSettings.geminiKey(context)
        } catch (t: Throwable) {
            ""
        }
        if (key.isBlank() || body.isBlank()) {
            main.post { onDone(null) }
            return
        }
        val text = if (body.length > MAX_INPUT) body.substring(0, MAX_INPUT) else body
        worker.execute {
            val summary = try {
                ask(text, key)
            } catch (t: Throwable) {
                Log.d(TAG, "summarize failed: " + t.message)
                null
            }
            main.post { onDone(summary) }
        }
    }

    /** Gemini 한 번 호출. 쓸 만한 요약이 아니면 null. */
    private fun ask(text: String, key: String): String? {
        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", INSTRUCTION + "\n\n[글]\n" + text)))
            }))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.35)
                put("maxOutputTokens", 900)
            })
        }.toString()

        val url = "https://generativelanguage.googleapis.com/v1beta/models/" + MODEL +
            ":generateContent?key=" + android.net.Uri.encode(key)
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val raw = (response.body?.string() ?: "").trim()
            if (!response.isSuccessful) {
                Log.d(TAG, "gemini " + response.code)
                return null
            }
            val summary = tidy(readText(raw))
            if (summary.length < 20) return null
            return summary
        }
    }

    /** 응답 JSON 에서 답 글자만 뽑습니다(생각 조각은 건너뜁니다). */
    private fun readText(raw: String): String {
        return try {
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
                if (out.isNotEmpty()) out.append(' ')
                out.append(piece.trim())
            }
            out.toString().trim()
        } catch (t: Throwable) {
            ""
        }
    }

    /**
     * 읽어 줄 때 거슬리는 것들을 걷어 냅니다 (v2.1.3).
     * 마크다운 기호, 해시태그, 대괄호·괄호, ㅋㅋ·ㅎㅎ, 이모지, 따옴표, 머리말을 지웁니다.
     */
    fun tidy(text: String): String {
        var value = text.trim()
        // 모델이 붙이곤 하는 머리말
        value = value.replace(Regex("^(요약|다음은|아래는)[^\\n]{0,40}[:：]\\s*"), "")
        // 마크다운 강조·목록 기호
        value = value.replace(Regex("[*_`#>]+"), "")
        value = value.replace(Regex("(?m)^\\s*[-•·]\\s*"), "")
        // 해시태그
        value = value.replace(Regex("#[^\\s#]+"), "")
        // 대괄호·중괄호는 통째로, 소괄호는 알맹이만 남깁니다
        value = value.replace(Regex("\\[[^\\]]*\\]"), " ")
        value = value.replace(Regex("\\{[^}]*\\}"), " ")
        value = value.replace(Regex("[\\(（][^\\)）]*[\\)）]"), " ")
        // 웃음소리·이모지
        value = value.replace(Regex("[ㅋㅎㅠㅜ]{2,}"), " ")
        value = value.replace(Regex("[\\uD800-\\uDFFF\\u2600-\\u27BF\\uFE0F]"), " ")
        // 따옴표
        value = value.replace(Regex("[\"'“”‘’「」『』]"), "")
        // 남은 특수문자 중 말로 읽기 어색한 것
        value = value.replace(Regex("[<>|^~]"), " ")
        value = value.replace("\\", " ")
        // 공백 정리
        value = value.replace(Regex("[ \\t]+"), " ")
        value = value.replace(Regex("\\s*\\n\\s*"), " ")
        return value.trim()
    }
}
