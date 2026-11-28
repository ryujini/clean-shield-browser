package com.ryujini.cleanshieldbrowser

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.Executors

/**
 * Korean -> English for the search box (the bottom "EN" button): the user types a Korean
 * word, taps EN, and the word is replaced with its English translation so the search can
 * run against English sites. Same key-free on-device ML Kit model as page translation.
 */
object SearchTranslator {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val cache = HashMap<String, String>()
    private var client: Translator? = null

    fun koToEn(text: String, onResult: (String?, String?) -> Unit) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            main.post { onResult(null, "주소창에 한글 검색어를 먼저 입력해 주세요") }
            return
        }
        val cached = synchronized(cache) { cache["ko>en|" + trimmed] }
        if (cached != null) {
            main.post { onResult(cached, null) }
            return
        }
        executor.execute {
            try {
                val translator = client ?: Translation.getClient(
                    TranslatorOptions.Builder()
                        .setSourceLanguage(TranslateLanguage.KOREAN)
                        .setTargetLanguage(TranslateLanguage.ENGLISH)
                        .build()
                ).also { client = it }
                Tasks.await(translator.downloadModelIfNeeded(DownloadConditions.Builder().build()))
                val out = Tasks.await(translator.translate(trimmed))
                if (out.isBlank()) {
                    main.post { onResult(null, "영어로 바꾼 결과가 비어 있어요") }
                } else {
                    synchronized(cache) {
                        if (cache.size < 2000) cache["ko>en|" + trimmed] = out
                    }
                    main.post { onResult(out, null) }
                }
            } catch (t: Throwable) {
                main.post { onResult(null, "영어로 바꾸지 못했어요. 인터넷 연결을 확인해 주세요.") }
            }
        }
    }
}
