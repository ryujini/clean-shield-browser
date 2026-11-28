package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * 🔊 읽어 주기 (v1.3.0): 요약을 한국어 여성 음성으로 읽습니다.
 *
 * 기기 안의 TTS 엔진만 씁니다(서버·API 키 불필요). 엔진이 준비되면 ko-KR 음성 중
 * 여성 음성으로 보이는 것을 골라 쓰고(없으면 기본 한국어 음성), 긴 글은 문장 단위로 잘라
 * QUEUE_FLUSH + QUEUE_ADD 로 이어 읽습니다.
 */
class TtsReader(
    private val context: Context,
    private val onStateChanged: () -> Unit
) {

    private var engine: TextToSpeech? = null
    private var ready = false
    private var queuedText: String? = null
    private var totalChunks = 0
    private var doneChunks = 0

    var speaking = false
        private set

    /** 사람이 읽을 수 있는 실패 이유. 없으면 null. */
    var lastError: String? = null
        private set

    /** 고른 음성 이름 (설정 화면·디버그용). */
    var voiceLabel: String = ""
        private set

    fun init() {
        if (engine != null) return
        engine = TextToSpeech(context) { status ->
            val tts = engine
            if (status != TextToSpeech.SUCCESS || tts == null) {
                lastError = "이 기기에서 읽어 주기(TTS)를 시작하지 못했어요."
                onStateChanged()
                return@TextToSpeech
            }
            val result = try {
                tts.setLanguage(Locale.KOREAN)
            } catch (t: Throwable) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                lastError = "한국어 음성이 설치되어 있지 않아요. 설정 > 언어 및 입력 > 텍스트 음성 변환에서 한국어를 내려받아 주세요."
                onStateChanged()
                return@TextToSpeech
            }
            applyVoice(tts)
            try {
                tts.setSpeechRate(0.95f)
            } catch (t: Throwable) {
            }
            try {
                tts.setPitch(1.04f)
            } catch (t: Throwable) {
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    speaking = true
                    onStateChanged()
                }

                override fun onDone(utteranceId: String?) {
                    doneChunks++
                    if (doneChunks >= totalChunks) {
                        speaking = false
                        onStateChanged()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    speaking = false
                    onStateChanged()
                }
            })
            ready = true
            lastError = null
            onStateChanged()
            val queued = queuedText
            queuedText = null
            if (queued != null) speak(queued)
        }
    }

    /** false 를 돌려주면 아직 준비 중이거나 실패한 것이고, 이유는 [lastError] 에 있습니다. */
    fun speak(text: String): Boolean {
        val tts = engine
        if (!ready || tts == null) {
            if (lastError == null) queuedText = text
            onStateChanged()
            return false
        }
        val parts = chunk(text)
        if (parts.isEmpty()) return false
        try {
            tts.stop()
        } catch (t: Throwable) {
        }
        totalChunks = parts.size
        doneChunks = 0
        speaking = true
        onStateChanged()
        for ((index, part) in parts.withIndex()) {
            val params = Bundle()
            val id = "cs_tts_" + index
            params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            try {
                tts.speak(part, mode, params, id)
            } catch (t: Throwable) {
            }
        }
        return true
    }

    fun stop() {
        try {
            engine?.stop()
        } catch (t: Throwable) {
        }
        queuedText = null
        totalChunks = 0
        doneChunks = 0
        speaking = false
        onStateChanged()
    }

    fun shutdown() {
        try {
            engine?.stop()
        } catch (t: Throwable) {
        }
        try {
            engine?.shutdown()
        } catch (t: Throwable) {
        }
        engine = null
        ready = false
        speaking = false
        queuedText = null
    }

    /**
     * ko-KR 음성 중 여성 음성을 고릅니다. 엔진마다 이름 규칙이 달라서 Google 의
     * ko-kr-x-ism / -kod, 삼성의 yuna·sora 같은 이름과 'female' 표기를 먼저 보고,
     * 남성으로 알려진 koc·koe 는 피합니다. 못 찾으면 기본 한국어 음성을 그대로 씁니다.
     */
    private fun applyVoice(tts: TextToSpeech) {
        val voices: Set<Voice> = try {
            tts.voices ?: emptySet()
        } catch (t: Throwable) {
            emptySet()
        }
        val korean = voices.filter { it.locale != null && it.locale.language == "ko" }
        if (korean.isEmpty()) return

        fun isFemale(name: String): Boolean {
            if (name.contains("female")) return true
            if (name.contains("koc") || name.contains("koe")) return false
            val hints = arrayOf("ism", "kod", "yuna", "sora", "sua", "jiwoo", "heami", "sunhi", "nari", "f1", "f2", "f3")
            for (hint in hints) {
                if (name.contains(hint)) return true
            }
            return false
        }

        fun isNeutral(name: String): Boolean {
            if (name.contains("koc") || name.contains("koe")) return false
            if (name.contains("male") && !name.contains("female")) return false
            return true
        }

        val preferred = korean.firstOrNull { isFemale(it.name.lowercase()) }
        val neutral = korean.firstOrNull { isNeutral(it.name.lowercase()) }
        val chosen = preferred ?: neutral ?: return
        try {
            tts.voice = chosen
            voiceLabel = chosen.name
        } catch (t: Throwable) {
        }
    }

    /** TTS 엔진이 한 번에 읽기 좋은 길이(약 300자)로 문장 경계에서 자릅니다. */
    private fun chunk(text: String, size: Int = 300): List<String> {
        val out = ArrayList<String>()
        var rest = text.trim()
        while (rest.isNotEmpty() && out.size < 60) {
            if (rest.length <= size) {
                out.add(rest)
                break
            }
            var cut = rest.lastIndexOfAny(charArrayOf('.', '!', '?', '。', '！', '？', ',', '，', '·'), size)
            if (cut < size / 3) cut = rest.lastIndexOf(' ', size)
            if (cut < size / 3) cut = size - 1
            out.add(rest.substring(0, cut + 1).trim())
            rest = rest.substring(cut + 1).trim()
        }
        return out.filter { it.isNotBlank() }
    }
}
