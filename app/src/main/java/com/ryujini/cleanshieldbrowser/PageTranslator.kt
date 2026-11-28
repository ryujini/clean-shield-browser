package com.ryujini.cleanshieldbrowser

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Key-free page translation with Google ML Kit on-device models.
 *
 * The page script sends unique text chunks; this translates them (auto-detecting the page
 * language with ML Kit language-id) and hands back a JSON map of original -> Korean.
 */
object PageTranslator {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val cache = HashMap<String, String>()

    private var translator: Translator? = null
    private var translatorSource: String = ""

    private val supportedSources = setOf(
        TranslateLanguage.ENGLISH,
        TranslateLanguage.JAPANESE,
        TranslateLanguage.CHINESE,
        TranslateLanguage.SPANISH,
        TranslateLanguage.FRENCH,
        TranslateLanguage.GERMAN,
        TranslateLanguage.RUSSIAN,
        TranslateLanguage.PORTUGUESE,
        TranslateLanguage.ITALIAN,
        TranslateLanguage.VIETNAMESE,
        TranslateLanguage.THAI,
        TranslateLanguage.INDONESIAN,
        TranslateLanguage.HINDI,
        TranslateLanguage.TURKISH,
        TranslateLanguage.ARABIC,
        TranslateLanguage.KOREAN
    )

    fun translatePage(itemsJson: String, onResult: (JSONObject?, String?) -> Unit) {
        executor.execute {
            try {
                val arr = JSONArray(itemsJson)
                if (arr.length() == 0) {
                    post { onResult(JSONObject(), null) }
                    return@execute
                }

                var sample = ""
                val sampleCount = Math.min(arr.length(), 12)
                for (i in 0 until sampleCount) {
                    val t = arr.optJSONObject(i)?.optString("text") ?: ""
                    if (t.length > sample.length && t.length < 400) sample = t
                }
                if (sample.isBlank()) sample = arr.optJSONObject(0)?.optString("text") ?: ""

                var detected = "en"
                try {
                    val identifier = LanguageIdentification.getClient()
                    val code = Tasks.await(identifier.identifyLanguage(sample))
                    identifier.close()
                    if (code.isNotBlank() && code != "und") detected = code
                } catch (t: Throwable) {
                    // keep the English default
                }

                if (detected == "ko") {
                    post { onResult(null, "이미 한국어 페이지예요.") }
                    return@execute
                }

                val source = if (supportedSources.contains(detected)) detected else TranslateLanguage.ENGLISH
                val client = ensureTranslator(source)
                try {
                    Tasks.await(client.downloadModelIfNeeded(DownloadConditions.Builder().build()))
                } catch (t: Throwable) {
                    // translation below will report the failure if the model is really unusable
                }

                val out = JSONObject()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val text = o.optString("text")
                    if (id.isEmpty() || text.isBlank()) continue
                    val key = source + "|" + id
                    val hit = cache[key]
                    if (hit != null) {
                        out.put(id, hit)
                        continue
                    }
                    try {
                        val translated = Tasks.await(client.translate(text))
                        if (translated.isNotBlank()) {
                            out.put(id, translated)
                            if (cache.size < 4000) cache[key] = translated
                        }
                    } catch (t: Throwable) {
                        // leave this chunk as-is
                    }
                }

                if (out.length() == 0) {
                    post { onResult(null, "번역에 실패했어요. 인터넷 연결과 번역 모델 다운로드를 확인해 주세요.") }
                } else {
                    post { onResult(out, null) }
                }
            } catch (t: Throwable) {
                post { onResult(null, "번역 중 문제가 생겼어요: " + (t.message ?: "알 수 없는 오류")) }
            }
        }
    }

    /**
     * 🔊 읽어 주기용: 본문 한 덩어리를 한국어로 바꿉니다. 이미 한국어면 그대로 돌려줍니다.
     * 번역 모델은 기기에 내려받아 쓰므로 키가 필요 없습니다.
     */
    fun translateBlock(text: String, onResult: (String?, String?) -> Unit) {
        executor.execute {
            val trimmed = text.trim().take(3000)
            if (trimmed.isBlank()) {
                post { onResult(null, "번역할 본문이 없어요.") }
                return@execute
            }
            try {
                var detected = "en"
                try {
                    val identifier = LanguageIdentification.getClient()
                    val code = Tasks.await(identifier.identifyLanguage(trimmed.take(400)))
                    identifier.close()
                    if (code.isNotBlank() && code != "und") detected = code
                } catch (t: Throwable) {
                    // keep the English default
                }
                if (detected == TranslateLanguage.KOREAN) {
                    post { onResult(trimmed, null) }
                    return@execute
                }
                val source = if (supportedSources.contains(detected)) detected else TranslateLanguage.ENGLISH
                val client = ensureTranslator(source)
                try {
                    Tasks.await(client.downloadModelIfNeeded(DownloadConditions.Builder().build()))
                } catch (t: Throwable) {
                    // translate() below reports the failure if the model is unusable
                }
                try {
                    val translated = Tasks.await(client.translate(trimmed))
                    if (translated.isBlank()) {
                        post { onResult(null, "번역 결과가 비어 있어요.") }
                    } else {
                        post { onResult(translated, null) }
                    }
                } catch (t: Throwable) {
                    post { onResult(null, "영어·일본어 본문을 한국어로 바꾸지 못했어요. 인터넷 연결을 확인해 주세요.") }
                }
            } catch (t: Throwable) {
                post { onResult(null, "번역 중 문제가 생겼어요.") }
            }
        }
    }

    private fun ensureTranslator(source: String): Translator {
        val current = translator
        if (current != null && translatorSource == source) return current
        current?.close()
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(source)
            .setTargetLanguage(TranslateLanguage.KOREAN)
            .build()
        val created = Translation.getClient(options)
        translator = created
        translatorSource = source
        return created
    }

    private fun post(block: () -> Unit) {
        main.post { block() }
    }
}
