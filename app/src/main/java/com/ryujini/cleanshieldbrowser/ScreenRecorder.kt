package com.ryujini.cleanshieldbrowser

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface
import android.view.WindowManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 화면 녹화기 (v2.1.7, 요구사항 2).
 *
 * `MediaProjection` 으로 화면을 받아 H.264 로, Android 10+ 의 `AudioPlaybackCapture` 로 **앱이
 * 내는 소리**를 AAC 로 함께 담아 MP4 하나로 만듭니다. 파일은 [MediaStore] 를 통해 Download
 * 폴더에 바로 저장하고(녹화 중에는 숨김 상태), 끝나면 보이게 합니다.
 *
 * 왜 MediaRecorder 가 아니라 MediaCodec + MediaMuxer 인가:
 *  - MediaRecorder 는 앱 소리(재생 캡처)를 입력으로 받을 수 없습니다. 재생 캡처는 AudioRecord 에만
 *    붙일 수 있어서, 화면(H.264)과 소리(AAC)를 각각 부호화한 뒤 MediaMuxer 로 한 파일에 담습니다.
 *  - 소리를 담지 못하는 기기·상황에서는 조용히 **화면만** 녹화합니다(녹화가 아예 실패하지 않게).
 *
 * 이 클래스는 서비스([ScreenRecordService]) 안에서만 씁니다. 모든 무거운 일은 녹화 전용
 * 스레드에서 하고, 부르는 쪽 화면은 멈추지 않습니다.
 */
class ScreenRecorder(
    private val context: Context,
    private val projection: MediaProjection,
    private val recordAudio: Boolean,
    /**
     * v2.1.8 (요구사항 5): 순수 영상 뷰만 잘라 담을 네모(화면 좌표, 픽셀).
     * null 이면 예전처럼 화면 전체를 담습니다.
     */
    private val crop: android.graphics.Rect? = null
) {

    companion object {
        private const val MIME_VIDEO = "video/avc"
        private const val MIME_AUDIO = "audio/mp4a-latm"
        private const val FRAME_RATE = 30
        private const val AUDIO_BIT_RATE = 128_000
        private const val AUDIO_SAMPLE_RATE = 44_100
        private const val LONG_SIDE_MAX = 1920
        private const val DEQUEUE_TIMEOUT_US = 10_000L
    }

    private var muxer: MediaMuxer? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var inputSurface: Surface? = null
    private var drainThread: HandlerThread? = null

    /** v2.1.8: 영상 영역만 잘라 그리는 도우미(화면 전체 표면 대신). */
    private var cropCapture: CropCapture? = null

    /** v2.1.8: 녹화 파일은 앱 비공개 보관함(filesDir/archive/Recording)에 만듭니다. */
    private var outputFile: File? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDpi = 0

    /**
     * v2.2.2 (요구사항 1): 부호화기에 넘길 영상 크기. 잘라 낸 영상 영역에 딱 맞춥니다.
     * (v2.2.1 까지는 화면 전체 크기라 영상 아래·위에 검은 여백이 남았습니다.)
     */
    private var encoderWidth = 0
    private var encoderHeight = 0

    private var videoTrack = -1
    private var audioTrack = -1

    /** 화면 트랙 형식이 준비된 시각. 소리 트랙을 잠깐 기다렸다가 합치기를 시작합니다. */
    private var videoFormatAt = 0L
    private var muxerStarted = false
    private var running = false
    private var videoEos = false
    private var audioEos = false

    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    /** 보관함 Recording 폴더에 저장한 파일 이름 (녹화가 시작되었을 때 정해집니다). */
    var fileName: String = ""
        private set

    /** 앱 소리까지 함께 담았는지. false 면 화면만 담긴 파일입니다. */
    var audioCaptured: Boolean = false
        private set

    val isRecording: Boolean
        get() = running

    /**
     * 녹화를 시작합니다. 준비에 실패하면 false 를 돌려주고 스스로 정리합니다.
     * (MediaProjection 권한은 부르는 쪽이 이미 받아 넘겨 줍니다.)
     */
    fun start(): Boolean {
        if (running) return true
        val size = screenSize()
        val width = size.first
        val height = size.second
        val density = size.third
        if (width < 16 || height < 16) return false
        screenWidth = width
        screenHeight = height
        screenDpi = density
        val encoder = RecordProfile.encoderSize(
            width,
            height,
            crop?.width() ?: 0,
            crop?.height() ?: 0
        )
        encoderWidth = encoder[0]
        encoderHeight = encoder[1]

        if (!openOutput()) return false
        if (!setupVideo(encoderWidth, encoderHeight)) {
            releaseQuietly()
            return false
        }
        // 소리는 없어도 녹화는 계속합니다.
        audioCaptured = setupAudio()
        if (!setupMuxer()) {
            releaseQuietly()
            return false
        }
        if (!createDisplay(width, height, density)) {
            releaseQuietly()
            return false
        }

        running = true
        videoEos = false
        audioEos = false

        videoThread = Thread({ drainVideo() }, "jini-record-video").apply { start() }
        if (audioCaptured) {
            audioThread = Thread({ pumpAudio() }, "jini-record-audio").apply { start() }
        }
        return true
    }

    /** 녹화를 끝냅니다. 부른 뒤 [isRecording] 은 곧 false 가 됩니다. */
    fun stop() {
        if (!running && muxer == null) return
        running = false
        // v2.1.8: 영상 영역만 그리던 표면을 먼저 놓아야 마지막 장면까지 들어갑니다.
        try {
            cropCapture?.stop()
        } catch (t: Throwable) {
        }
        cropCapture = null
        try {
            virtualDisplay?.release()
        } catch (t: Throwable) {
        }
        virtualDisplay = null
        // 화면 입력이 끝났다고 알려 주면 부호화기가 마지막 조각까지 내보냅니다.
        try {
            videoEncoder?.signalEndOfInputStream()
        } catch (t: Throwable) {
        }
        try {
            audioRecord?.stop()
        } catch (t: Throwable) {
        }
        try {
            videoThread?.join(2000)
        } catch (t: Throwable) {
        }
        try {
            audioThread?.join(1500)
        } catch (t: Throwable) {
        }
        // 남은 조각을 더 쓰지 않도록 확실히 닫습니다.
        videoEos = true
        audioEos = true
        finalizeOutput()
    }

    // ---------------------------------------------------------------- 준비

    /** @return (가로, 세로, dpi). 긴 쪽이 1920 을 넘지 않게 줄이고 짝수로 맞춥니다. */
    private fun screenSize(): Triple<Int, Int, Int> {
        var width = 1080
        var height = 1920
        var density = context.resources.displayMetrics.densityDpi
        try {
            val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = manager.currentWindowMetrics.bounds
                width = bounds.width()
                height = bounds.height()
            } else {
                val metrics = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                manager.defaultDisplay.getRealMetrics(metrics)
                width = metrics.widthPixels
                height = metrics.heightPixels
                density = metrics.densityDpi
            }
        } catch (t: Throwable) {
        }
        if (width <= 0 || height <= 0) {
            width = 1080
            height = 1920
        }
        val longSide = Math.max(width, height)
        if (longSide > LONG_SIDE_MAX) {
            val scale = LONG_SIDE_MAX.toFloat() / longSide
            width = Math.round(width * scale)
            height = Math.round(height * scale)
        }
        // 부호화기는 짝수 크기를 요구합니다.
        width = (width / 2) * 2
        height = (height / 2) * 2
        return Triple(width.coerceAtLeast(16), height.coerceAtLeast(16), density)
    }

    /**
     * 앱 비공개 보관함의 Recording 폴더에 빈 MP4 를 만들고 그리로 씁니다 (v2.1.8, 요구사항 2·5).
     * 갤러리·내 파일에는 보이지 않고, 다운로드 탐색기의 🔴 Recording 폴더에서 봅니다.
     */
    private fun openOutput(): Boolean {
        return try {
            val file = PrivateStore.newRecordingFile(context)
            outputFile = file
            fileName = file.name
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun setupVideo(width: Int, height: Int): Boolean {
        return try {
            val format = MediaFormat.createVideoFormat(MIME_VIDEO, width, height)
            format.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            // v2.2.2 (요구사항 1): 비트레이트는 3.5~4Mbps, 키프레임은 2초.
            // 잘라 낸 크기 그대로 부호화하므로 여백에 쓰이던 용량이 사라집니다.
            format.setInteger(MediaFormat.KEY_BIT_RATE, RecordProfile.bitRate(width, height))
            format.setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, RecordProfile.keyFrameSeconds())
            val encoder = MediaCodec.createEncoderByType(MIME_VIDEO)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = encoder.createInputSurface()
            encoder.start()
            videoEncoder = encoder
            inputSurface = surface
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** 앱이 내는 소리를 받아 AAC 로 부호화합니다. 안 되는 기기에서는 false(화면만 녹화). */
    // v2.3.0: 녹화 시작 전에 화면 녹화 권한 창에서 마이크 허용을 받고, 권한이 없거나 거절되면
    // AudioRecord 가 SecurityException 을 내는 것을 아래 try/catch 가 잡아 false(소리 없이 녹화)로
    // 넘깁니다. 그래서 lint 의 MissingPermission 경고는 이 자리에서는 해당하지 않습니다.
    @SuppressLint("MissingPermission")
    private fun setupAudio(): Boolean {
        if (!recordAudio) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val capture = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val minBuffer = AudioRecord.getMinBufferSize(
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferSize = if (minBuffer > 0) minBuffer * 2 else 16 * 1024
            val record = AudioRecord.Builder()
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AUDIO_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setAudioPlaybackCaptureConfig(capture)
                .build()
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                try {
                    record.release()
                } catch (t: Throwable) {
                }
                return false
            }
            val format = MediaFormat.createAudioFormat(MIME_AUDIO, AUDIO_SAMPLE_RATE, 2)
            format.setInteger(
                MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC
            )
            format.setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BIT_RATE)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            val encoder = MediaCodec.createEncoderByType(MIME_AUDIO)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            record.startRecording()
            audioRecord = record
            audioEncoder = encoder
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun setupMuxer(): Boolean {
        val file = outputFile ?: return false
        return try {
            file.parentFile?.mkdirs()
            muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 화면 받기를 시작합니다 (v2.1.8, 요구사항 5).
     *
     * 잘라 낼 네모가 있으면 [CropCapture] 가 화면 전체를 받아 **영상 영역만** 부호화기에 그립니다.
     * GL 을 못 쓰는 기기에서는 예전처럼 화면 전체를 그대로 담습니다(녹화가 실패하지 않게).
     */
    private fun createDisplay(width: Int, height: Int, density: Int): Boolean {
        val rect = crop
        if (rect != null && rect.width() >= 16 && rect.height() >= 16 &&
            (rect.width() < width - 8 || rect.height() < height - 8)
        ) {
            val surface = inputSurface
            if (surface != null) {
                // v2.2.2 (요구사항 1): 그리는 판 크기도 부호화기 크기(=잘라 낸 크기)와 같게 맞춥니다.
                // 그래야 영상이 구석에 붙거나 여백이 생기지 않습니다.
                val capture = CropCapture(
                    projection,
                    width,
                    height,
                    density,
                    rect,
                    surface,
                    encoderWidth,
                    encoderHeight
                )
                if (capture.start()) {
                    cropCapture = capture
                    return true
                }
                try {
                    capture.stop()
                } catch (t: Throwable) {
                }
            }
        }
        return createVirtualDisplay(width, height, density)
    }

    /**
     * 화면을 부호화기 입력 표면으로 보냅니다.
     * v2.1.7: Android 14 부터는 MediaProjection 콜백을 먼저 등록해야 하므로, 녹화를 만드는
     * 서비스가 등록해 둔 콜백 위에서 부릅니다.
     */
    private fun createVirtualDisplay(width: Int, height: Int, density: Int): Boolean {
        val surface = inputSurface ?: return false
        return try {
            val thread = HandlerThread("jini-record-display").apply { start() }
            drainThread = thread
            virtualDisplay = projection.createVirtualDisplay(
                "지니브라우저 녹화",
                width,
                height,
                if (density > 0) density else 320,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                Handler(thread.looper)
            )
            virtualDisplay != null
        } catch (t: Throwable) {
            false
        }
    }

    // ---------------------------------------------------------------- 부호화·합치기

    private fun drainVideo() {
        val encoder = videoEncoder ?: return
        val info = MediaCodec.BufferInfo()
        while (!videoEos) {
            val index = try {
                encoder.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
            } catch (t: Throwable) {
                return
            }
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val mux = muxer ?: return
                    videoTrack = try {
                        mux.addTrack(encoder.outputFormat)
                    } catch (t: Throwable) {
                        -1
                    }
                    videoFormatAt = System.currentTimeMillis()
                    maybeStartMuxer()
                }
                index >= 0 -> {
                    try {
                        val buffer = encoder.getOutputBuffer(index)
                        if (buffer != null && info.size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            muxerStarted && videoTrack >= 0
                        ) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer?.writeSampleData(videoTrack, buffer, info)
                        }
                    } catch (t: Throwable) {
                    }
                    try {
                        encoder.releaseOutputBuffer(index, false)
                    } catch (t: Throwable) {
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        videoEos = true
                    }
                }
            }
        }
    }

    /** 마이크가 아니라 **앱이 내는 소리**를 받아 AAC 로 바꿔 넣습니다. */
    private fun pumpAudio() {
        val record = audioRecord ?: return
        val encoder = audioEncoder ?: return
        val buffer = ByteArray(8 * 1024)
        while (running) {
            val read = try {
                record.read(buffer, 0, buffer.size)
            } catch (t: Throwable) {
                -1
            }
            if (read > 0) {
                try {
                    val inputIndex = encoder.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val input = encoder.getInputBuffer(inputIndex)
                        if (input != null) {
                            input.clear()
                            input.put(buffer, 0, read)
                            encoder.queueInputBuffer(
                                inputIndex,
                                0,
                                read,
                                System.nanoTime() / 1000L,
                                0
                            )
                        } else {
                            encoder.queueInputBuffer(inputIndex, 0, 0, 0, 0)
                        }
                    }
                } catch (t: Throwable) {
                }
            } else if (read < 0 && !running) {
                break
            }
            drainAudio(encoder)
        }
        // 마지막 신호를 넣어 남은 소리까지 꺼냅니다.
        try {
            val inputIndex = encoder.dequeueInputBuffer(DEQUEUE_TIMEOUT_US * 10)
            if (inputIndex >= 0) {
                encoder.queueInputBuffer(
                    inputIndex, 0, 0, System.nanoTime() / 1000L,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
        } catch (t: Throwable) {
        }
        var guard = 0
        while (!audioEos && guard < 200) {
            drainAudio(encoder)
            guard++
        }

        drainAudioTail(encoder)
    }

    private fun drainAudio(encoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val index = try {
                encoder.dequeueOutputBuffer(info, 0)
            } catch (t: Throwable) {
                return
            }
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    audioTrack = try {
                        muxer?.addTrack(encoder.outputFormat) ?: -1
                    } catch (t: Throwable) {
                        -1
                    }
                    maybeStartMuxer()
                }
                index >= 0 -> {
                    try {
                        val buffer = encoder.getOutputBuffer(index)
                        if (buffer != null && info.size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            muxerStarted && audioTrack >= 0
                        ) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer?.writeSampleData(audioTrack, buffer, info)
                        }
                    } catch (t: Throwable) {
                    }
                    try {
                        encoder.releaseOutputBuffer(index, false)
                    } catch (t: Throwable) {
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        audioEos = true
                        return
                    }
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
            }
        }
    }

    private fun drainAudioTail(encoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        var guard = 0
        while (guard < 100) {
            val index = try {
                encoder.dequeueOutputBuffer(info, 0)
            } catch (t: Throwable) {
                return
            }
            if (index >= 0) {
                try {
                    val buffer = encoder.getOutputBuffer(index)
                    if (buffer != null && info.size > 0 &&
                        (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        muxerStarted && audioTrack >= 0
                    ) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer?.writeSampleData(audioTrack, buffer, info)
                    }
                } catch (t: Throwable) {
                }
                try {
                    encoder.releaseOutputBuffer(index, false)
                } catch (t: Throwable) {
                }
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
            } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                return
            }
            guard++
        }
    }

    /**
     * 화면 트랙이 준비되면 합치기를 시작합니다 (v2.1.7).
     *
     * 소리를 담는 경우, 앱이 아직 소리를 내지 않아 소리 트랙 형식이 늦게 오면 화면만 있는
     * 빈 파일이 될 수 있습니다. 그래서 0.7초까지만 소리를 기다리고, 그 뒤에는 화면만이라도
     * 합치기를 시작합니다(늦게 온 소리는 버립니다).
     */
    private fun maybeStartMuxer() {
        if (muxerStarted) return
        if (videoTrack < 0) return
        if (audioEncoder != null && audioTrack < 0 &&
            System.currentTimeMillis() - videoFormatAt < 700L
        ) {
            return
        }
        try {
            muxer?.start()
            muxerStarted = true
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- 정리

    /** 녹화 파일을 닫고 모든 자원을 놓아 줍니다 (v2.1.8: 보관함 Recording 폴더에 바로 둡니다). */
    private fun finalizeOutput() {
        val started = muxerStarted
        try {
            if (muxerStarted) muxer?.stop()
        } catch (t: Throwable) {
        }
        try {
            muxer?.release()
        } catch (t: Throwable) {
        }
        muxer = null
        muxerStarted = false
        try {
            videoEncoder?.stop()
        } catch (t: Throwable) {
        }
        try {
            videoEncoder?.release()
        } catch (t: Throwable) {
        }
        videoEncoder = null
        try {
            audioEncoder?.stop()
        } catch (t: Throwable) {
        }
        try {
            audioEncoder?.release()
        } catch (t: Throwable) {
        }
        audioEncoder = null
        try {
            audioRecord?.release()
        } catch (t: Throwable) {
        }
        audioRecord = null
        try {
            inputSurface?.release()
        } catch (t: Throwable) {
        }
        inputSurface = null
        try {
            virtualDisplay?.release()
        } catch (t: Throwable) {
        }
        virtualDisplay = null
        try {
            cropCapture?.stop()
        } catch (t: Throwable) {
        }
        cropCapture = null
        try {
            projection.stop()
        } catch (t: Throwable) {
        }
        try {
            drainThread?.quitSafely()
        } catch (t: Throwable) {
        }
        drainThread = null
        // 아무 장면도 담지 못했으면(바로 멈춘 경우) 깨진 파일을 남기지 않고 지웁니다.
        if (!started) {
            try {
                outputFile?.delete()
            } catch (t: Throwable) {
            }
            fileName = ""
        }
        outputFile = null
        running = false
    }

    private fun releaseQuietly() {
        running = false
        try {
            projection.stop()
        } catch (t: Throwable) {
        }
        finalizeOutput()
    }
}
