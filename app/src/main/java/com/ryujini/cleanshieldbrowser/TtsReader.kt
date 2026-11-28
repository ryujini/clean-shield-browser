package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 🔊 읽어 주기 (v1.5.0).
 *
 * 1) 먼저 **Microsoft Edge 신경망 음성**(ko-KR-SunHiNeural)으로 읽습니다. [EdgeTts] 가 MP3 를
 *    받아 오면 MediaPlayer 로 재생합니다. 사람이 읽는 것에 가까운 목소리입니다.
 * 2) 네트워크가 없거나 8초 안에 오디오를 못 받으면 **기기 TTS** 로 조용히 넘어갑니다. 이때는
 *    ko-KR 음성 중 품질(QUALITY_HIGH 이상)과 여성 음성을 먼저 고르고, 말 속도는 1.03 배로 읽습니다.
 *
 * 멈춤([stop])은 재생 중인 MediaPlayer, 진행 중인 WebSocket, 기기 TTS 를 한꺼번에 끄고
 * 받아 둔 임시 MP3 를 지웁니다.
 */
class TtsReader(
    private val context: Context,
    private val onStateChanged: () -> Unit
) {

    companion object {
        private const val EDGE_TIMEOUT_MS = 8000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val edge by lazy { EdgeTts(context) }

    private var engine: TextToSpeech? = null
    private var ready = false
    private var queuedText: String? = null
    private var totalChunks = 0
    private var doneChunks = 0

    /** 지금 읽기 요청의 번호. 멈추거나 새로 읽으면 늘어나고, 늦게 도착한 결과는 버립니다. */
    private var session = 0

    private var player: MediaPlayer? = null
    private var audioFile: File? = null
    private var pendingParts: List<String> = emptyList()
    private var engineVoiceName: String = ""

    var speaking = false
        private set

    /** 사람이 읽을 수 있는 실패 이유. 없으면 null. */
    var lastError: String? = null
        private set

    /** 지금 쓰는 음성 이름 (화면·디버그용). */
    var voiceLabel: String = ""
        private set

    // ---------------------------------------------------------------- 기기 TTS 준비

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
                tts.setSpeechRate(1.03f)
            } catch (t: Throwable) {
            }
            try {
                tts.setPitch(1.02f)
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
            onStateChanged()
            val queued = queuedText
            queuedText = null
            if (queued != null) speak(queued)
        }
    }

    // ---------------------------------------------------------------- 읽기

    /** false 를 돌려주면 읽을 내용이 없거나 엔진이 아직 준비되지 않은 것입니다. */
    fun speak(text: String): Boolean {
        val parts = chunk(text)
        if (parts.isEmpty()) return false

        cancelCurrent()
        val token = ++session
        pendingParts = parts
        lastError = null
        speaking = true
        onStateChanged()

        worker.execute {
            val file = try {
                edge.synthesize(text, EDGE_TIMEOUT_MS)
            } catch (t: Throwable) {
                null
            }
            main.post {
                if (token != session) {
                    file?.delete()
                    return@post
                }
                if (file == null) {
                    fallbackToEngine(token)
                    return@post
                }
                if (!startPlayer(file, token)) {
                    file.delete()
                    fallbackToEngine(token)
                }
            }
        }
        return true
    }

    /** 재생 중인지와 상관없이 지금 하는 일을 모두 멈춥니다. */
    fun stop() {
        session++
        cancelCurrent()
        speaking = false
        onStateChanged()
    }

    fun shutdown() {
        try {
            stop()
        } catch (t: Throwable) {
        }
        try {
            worker.shutdownNow()
        } catch (t: Throwable) {
        }
        try {
            edge.cleanupTemp()
        } catch (t: Throwable) {
        }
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

    // ---------------------------------------------------------------- Edge 음성 재생

    private fun startPlayer(file: File, token: Int): Boolean {
        return try {
            val mp = MediaPlayer()
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            mp.setAudioAttributes(attributes)
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { prepared ->
                try {
                    prepared.start()
                } catch (t: Throwable) {
                    releasePlayer()
                    if (token == session) fallbackToEngine(token)
                }
            }
            mp.setOnCompletionListener {
                if (token == session) {
                    releasePlayer()
                    speaking = false
                    onStateChanged()
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayer()
                if (token == session) fallbackToEngine(token)
                true
            }
            player = mp
            audioFile = file
            mp.prepareAsync()
            voiceLabel = EdgeTts.VOICE_LABEL
            lastError = null
            onStateChanged()
            true
        } catch (t: Throwable) {
            releasePlayer()
            false
        }
    }

    private fun releasePlayer() {
        try {
            player?.stop()
        } catch (t: Throwable) {
        }
        try {
            player?.release()
        } catch (t: Throwable) {
        }
        player = null
        val file = audioFile
        audioFile = null
        try {
            if (file != null && file.exists()) file.delete()
        } catch (t: Throwable) {
        }
    }

    /** Edge 음성이 실패했을 때 기기 TTS 로 이어 읽습니다. */
    private fun fallbackToEngine(token: Int) {
        if (token != session) return
        val tts = engine
        if (tts == null || !ready) {
            speaking = false
            if (lastError == null) {
                lastError = "읽어 주기 엔진을 준비하는 중이에요. 잠시 뒤 다시 눌러 주세요."
            }
            onStateChanged()
            return
        }
        val parts = pendingParts
        if (parts.isEmpty()) {
            speaking = false
            onStateChanged()
            return
        }
        try {
            tts.stop()
        } catch (t: Throwable) {
        }
        totalChunks = parts.size
        doneChunks = 0
        speaking = true
        voiceLabel = "기기 음성 (" + (if (engineVoiceName.isBlank()) "기본 한국어" else engineVoiceName) + ")"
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
    }

    /** 진행 중인 Edge 요청·재생·기기 음성을 모두 끕니다(세션 번호는 그대로). */
    private fun cancelCurrent() {
        try {
            edge.cancel()
        } catch (t: Throwable) {
        }
        releasePlayer()
        try {
            engine?.stop()
        } catch (t: Throwable) {
        }
        queuedText = null
        totalChunks = 0
        doneChunks = 0
    }

    // ---------------------------------------------------------------- 음성 고르기

    /**
     * 기기 TTS 폴백용 음성. 품질이 높은(QUALITY_HIGH 이상) 음성, 네트워크 음성, 여성 음성을
     * 먼저 고르고 남성으로 알려진 koc·koe 는 뒤로 미룹니다. 못 찾으면 기본 한국어 음성입니다.
     */
    private fun applyVoice(tts: TextToSpeech) {
        val voices: Set<Voice> = try {
            tts.voices ?: emptySet()
        } catch (t: Throwable) {
            emptySet()
        }
        val korean = voices.filter { it.locale != null && it.locale.language == "ko" }
        if (korean.isEmpty()) return

        val femaleHints = arrayOf("ism", "kod", "yuna", "sora", "sua", "jiwoo", "heami", "sunhi", "nari", "f1", "f2", "f3")
        var best: Voice? = null
        var bestScore = Int.MIN_VALUE
        for (voice in korean) {
            val name = voice.name.lowercase()
            if (name.contains("koc") || name.contains("koe")) continue
            var score = when (voice.quality) {
                Voice.QUALITY_VERY_HIGH -> 60
                Voice.QUALITY_HIGH -> 45
                Voice.QUALITY_NORMAL -> 20
                else -> 5
            }
            val network = try {
                voice.isNetworkConnectionRequired
            } catch (t: Throwable) {
                false
            }
            if (network) score += 15
            if (name.contains("network")) score += 10
            if (name.contains("female")) score += 25
            if (name.contains("male")) score -= 40
            for (hint in femaleHints) {
                if (name.contains(hint)) {
                    score += 12
                    break
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = voice
            }
        }
        val chosen = best ?: return
        try {
            tts.voice = chosen
            engineVoiceName = chosen.name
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
