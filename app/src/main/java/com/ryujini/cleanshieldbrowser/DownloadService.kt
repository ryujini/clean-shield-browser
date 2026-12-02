package com.ryujini.cleanshieldbrowser

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 영상·파일 내려받기 서비스 (v1.4.0 → v2.1.7).
 *
 * 두 가지를 한 서비스가 맡습니다.
 *  - **HLS (.m3u8) 스트림**: 가장 좋은 화질을 고르고, AES-128 로 잠긴 조각은 풀어서 이어 붙인 뒤
 *    앱 비공개 보관함([PrivateStore])에 MP4/TS 로 저장합니다.
 *  - **일반 파일 (mp4/webm/mkv/음원 등)**: 새로 생긴 [RangeDownloader] 로 내려받습니다.
 *
 * v2.1.7 의 세 가지 변화 (요구사항 1·3):
 *  - ⚡ **멀티스레드**: 서버가 `Accept-Ranges: bytes` 를 알려 주면 4~8조각으로 나눠 동시에 받습니다.
 *    안 되는 서버는 자동으로 한 줄기로 내려갑니다. 🛡 설정의 스위치로 끌 수 있습니다.
 *  - 🧵 **여러 파일 동시에**: 파일마다 스레드를 따로 두지 않고 **최대 4개 파일을 동시에** 받는
 *    고정 스레드 풀을 씁니다. 앞 파일이 끝나기를 기다리지 않습니다.
 *  - 📊 **진행률 알림·목록**: 알림 하나에 받는 중인 파일들을 줄줄이 보여 주고, 앱 안 다운로드
 *    탐색기가 [DownloadCenter] 를 읽어 파일마다 진행률 막대를 그립니다.
 *
 * 모두 전경 서비스에서 돌기 때문에 앱을 나가도 이어집니다.
 */
class DownloadService : Service() {

    companion object {
        private const val CHANNEL_ID = "clean_shield_downloads"
        private const val NOTIF_SUMMARY = 4201
        private const val NOTIF_DONE_BASE = 4300
        private const val EXTRA_URL = "url"
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_UA = "ua"
        private const val EXTRA_COOKIE = "cookie"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_KIND = "kind"

        const val KIND_HLS = "hls"
        const val KIND_DIRECT = "direct"

        /** 🛡 설정의 ⚡ 멀티스레드 스위치 (기본 켜짐, v2.1.7). */
        const val PREF_MULTI_THREAD = "multithread_download"

        /** HLS 조각을 한꺼번에 몇 개까지 미리 받을지. */
        private const val SEGMENT_THREADS = 4

        /** HLS 스트림을 원래 이름 그대로(확장자 유지) 저장합니다. */
        fun start(ctx: Context, url: String, page: String, userAgent: String, cookie: String?, name: String) {
            enqueue(ctx, url, page, userAgent, cookie, name, KIND_HLS)
        }

        /** 일반 파일(mp4·mkv·음원 등)을 나눠 받기 엔진으로 받습니다 (v2.1.7). */
        fun startDirect(ctx: Context, url: String, page: String, userAgent: String, cookie: String?, name: String) {
            enqueue(ctx, url, page, userAgent, cookie, name, KIND_DIRECT)
        }

        /**
         * v2.3.0 (공통 요구사항 1): 외부 인터넷 연결을 끌 때 하던 내려받기를 모두 멈춥니다.
         * 서비스를 종료하고, 장부의 진행 중 칸은 "멈춤"으로 굳혀 둡니다.
         */
        fun stopAll(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, DownloadService::class.java))
            } catch (t: Throwable) {
            }
            try {
                DownloadCenter.failActive(NetGate.offMessage())
            } catch (t: Throwable) {
            }
        }

        fun isMultiThreadOn(ctx: Context): Boolean {
            return try {
                ctx.getSharedPreferences("clean_shield", Context.MODE_PRIVATE)
                    .getBoolean(PREF_MULTI_THREAD, true)
            } catch (t: Throwable) {
                true
            }
        }

        private fun enqueue(
            ctx: Context,
            url: String,
            page: String,
            userAgent: String,
            cookie: String?,
            name: String,
            kind: String
        ) {
            val intent = Intent(ctx, DownloadService::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_PAGE, page)
                putExtra(EXTRA_UA, userAgent)
                putExtra(EXTRA_COOKIE, cookie ?: "")
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_KIND, kind)
            }
            ctx.startForegroundService(intent)
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 파일 최대 4개를 동시에 받는 스레드 풀 (요구사항 3). */
    private val filePool = Executors.newFixedThreadPool(DownloadCenter.MAX_PARALLEL_FILES)

    private val running = AtomicInteger(0)
    private var foregroundStarted = false
    private var lastSummaryAt = 0L
    private var doneCounter = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY

        // 첫 파일이면 곧바로 전경 서비스로 올립니다(안드로이드가 5초 안에 요구합니다).
        if (!foregroundStarted) {
            foregroundStarted = true
            try {
                startForeground(NOTIF_SUMMARY, summaryNotification())
            } catch (t: Throwable) {
            }
        }

        val url = intent.getStringExtra(EXTRA_URL) ?: ""
        val referer = intent.getStringExtra(EXTRA_PAGE) ?: ""
        val userAgent = intent.getStringExtra(EXTRA_UA) ?: ""
        val cookie = intent.getStringExtra(EXTRA_COOKIE) ?: ""
        val name = intent.getStringExtra(EXTRA_NAME) ?: "video"
        val kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_HLS

        val id = DownloadCenter.newJobId()
        val job = DownloadCenter.Job(id = id, url = url, name = name)
        DownloadCenter.add(job)

        if (url.isBlank()) {
            DownloadCenter.finish(id, false, "주소가 비어 있어요")
            afterJob()
            return START_NOT_STICKY
        }

        running.incrementAndGet()
        try {
            filePool.execute {
                try {
                    val saved = if (kind == KIND_DIRECT) {
                        runDirect(url, name, referer, userAgent, cookie, id)
                    } else {
                        runDownload(url, name, referer, userAgent, cookie, id)
                    }
                    DownloadCenter.finish(id, true, saved)
                    notifyDone(saved)
                } catch (t: Throwable) {
                    val message = t.message ?: "다운로드에 실패했어요"
                    DownloadCenter.finish(id, false, message)
                    finishWithError(name, message)
                } finally {
                    afterJob()
                }
            }
        } catch (t: Throwable) {
            running.decrementAndGet()
            DownloadCenter.finish(id, false, "다운로드를 시작하지 못했어요")
            afterJob()
        }
        notifySummary(force = true)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try {
            filePool.shutdownNow()
        } catch (t: Throwable) {
        }
        super.onDestroy()
    }

    /** 한 파일이 끝났을 때: 남은 파일이 없으면 서비스를 내리고, 있으면 알림만 고칩니다. */
    private fun afterJob() {
        val left = running.decrementAndGet()
        if (left <= 0) {
            running.set(0)
            notifySummary(force = true)
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (t: Throwable) {
            }
            stopSelf()
        } else {
            notifySummary(force = true)
        }
    }

    // ---------------------------------------------------------------- network helpers

    private fun requestHeaders(referer: String, userAgent: String, cookie: String): Headers {
        val builder = Headers.Builder()
        if (referer.isNotBlank()) builder.add("Referer", referer)
        if (userAgent.isNotBlank()) builder.add("User-Agent", userAgent)
        if (cookie.isNotBlank()) builder.add("Cookie", cookie)
        return builder.build()
    }

    private fun getBytes(url: String, headers: Headers): ByteArray {
        val request = Request.Builder().url(url).headers(headers).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException("HTTP " + response.code + " · " + shorten(url))
            }
            return response.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun getText(url: String, headers: Headers): Pair<String, String> {
        val request = Request.Builder().url(url).headers(headers).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException("HTTP " + response.code + " · " + shorten(url))
            }
            val text = response.body?.string() ?: ""
            return Pair(text, response.request.url.toString())
        }
    }

    // ---------------------------------------------------------------- 일반 파일 (멀티스레드)

    /**
     * mp4·mkv·음원 같은 **일반 파일**을 받습니다 (v2.1.7, 요구사항 1).
     * 서버가 나눠 받기를 허용하면 4~8스레드로, 아니면 한 줄기로 받아 앱 비공개 보관함에 저장합니다.
     */
    private fun runDirect(
        url: String,
        baseName: String,
        referer: String,
        userAgent: String,
        cookie: String,
        id: Long
    ): String {
        val headers = requestHeaders(referer, userAgent, cookie)
        val multiThread = isMultiThreadOn(this)
        val tmp = File(cacheDir, "cs_direct_" + id + ".part")
        try {
            val threads = if (multiThread) RangeDownloader.MAX_THREADS else 1
            val received = RangeDownloader.download(
                client, url, headers, tmp, multiThread, threads
            ) { bytes, total ->
                DownloadCenter.update(id, bytes = bytes, total = total)
                notifySummary()
            }
            if (received == 0L && (!tmp.exists() || tmp.length() == 0L)) {
                throw RuntimeException("내려받은 내용이 없어요")
            }
            val mime = DownloadHelper.mimeFor(url)
            val fileName = ensureExtension(baseName, extensionFor(mime, url))
            val saved = save(tmp, fileName, mime) ?: throw RuntimeException("앱 보관함에 저장하지 못했어요")
            DownloadCenter.update(id, note = "보관함에 저장됨")
            return saved
        } finally {
            try {
                tmp.delete()
            } catch (t: Throwable) {
            }
        }
    }

    private fun extensionFor(mime: String, url: String): String {
        val fromUrl = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "")
        if (fromUrl.length in 2..5) return "." + fromUrl.lowercase()
        return when {
            mime == "video/webm" -> ".webm"
            mime == "video/x-matroska" -> ".mkv"
            mime == "audio/mpeg" -> ".mp3"
            mime == "audio/mp4" -> ".m4a"
            else -> ".mp4"
        }
    }

    // ---------------------------------------------------------------- HLS

    private fun runDownload(
        startUrl: String,
        baseName: String,
        referer: String,
        userAgent: String,
        cookie: String,
        id: Long
    ): String {
        val headers = requestHeaders(referer, userAgent, cookie)
        var pair = getText(startUrl, headers)
        var text = pair.first
        var playlistUrl = pair.second

        var level = 0
        while (text.contains("#EXT-X-STREAM-INF") && level < 3) {
            val best = pickBestVariant(text, playlistUrl) ?: break
            pair = getText(best, headers)
            text = pair.first
            playlistUrl = pair.second
            level++
        }

        if (!text.contains("#EXTINF") && !text.contains("#EXT-X-MAP")) {
            // 재생목록이 아니라 .m3u8 이름을 단 파일(mp4 등)입니다: 나눠 받기 엔진으로 받습니다.
            val tmp = File(cacheDir, "cs_raw_" + id + ".part")
            try {
                val multiThread = isMultiThreadOn(this)
                RangeDownloader.download(
                    client, playlistUrl, headers, tmp, multiThread, RangeDownloader.MAX_THREADS
                ) { bytes, total ->
                    DownloadCenter.update(id, bytes = bytes, total = total)
                    notifySummary()
                }
                val mime = DownloadHelper.mimeFor(baseName)
                val saved = save(tmp, ensureExtension(baseName, ".mp4"), mime)
                    ?: throw RuntimeException("앱 보관함에 저장하지 못했어요")
                return saved
            } finally {
                try {
                    tmp.delete()
                } catch (t: Throwable) {
                }
            }
        }

        val parsed = parseMediaPlaylist(text, playlistUrl)
        if (parsed.segments.isEmpty()) throw RuntimeException("재생목록에 조각이 없어요")
        if (isSealed(text)) {
            throw RuntimeException("이 영상은 사이트에서 암호화해 보내는 스트림이라 저장할 수 없어요")
        }

        val tmp = File(cacheDir, "cs_hls_" + id + ".part")
        val keyCache = ConcurrentHashMap<String, ByteArray>()
        val total = parsed.segments.size
        var written = 0

        // v2.1.7: 조각을 4개씩 미리 받아 두고 차례대로 씁니다(요구사항 1의 멀티스레드).
        val segmentPool = Executors.newFixedThreadPool(SEGMENT_THREADS)
        try {
            FileOutputStream(tmp).use { out ->
                if (parsed.mapUri != null) {
                    out.write(getBytes(parsed.mapUri, headers))
                }
                var index = 0
                while (index < total) {
                    val end = minOf(index + SEGMENT_THREADS, total)
                    val tasks = ArrayList<Callable<ByteArray>>(end - index)
                    for (i in index until end) {
                        val segment = parsed.segments[i]
                        tasks.add(Callable {
                            var data = getBytes(segment.uri, headers)
                            if (segment.keyUri != null) {
                                val resolvedKey = resolve(playlistUrl, segment.keyUri)
                                val key = keyCache[resolvedKey] ?: getBytes(resolvedKey, headers).also {
                                    keyCache[resolvedKey] = it
                                }
                                if (key.size != 16) {
                                    throw RuntimeException("이 영상은 암호화되어 저장할 수 없어요 (열쇠 형식이 달라요)")
                                }
                                data = decrypt(data, key, deriveIv(segment.iv, segment.sequence))
                            }
                            data
                        })
                    }
                    val fetched = segmentPool.invokeAll(tasks)
                    for (future in fetched) {
                        out.write(future.get())
                        written++
                        DownloadCenter.update(id, bytes = written.toLong(), total = total.toLong())
                        updateProgress(id, written, total)
                    }
                    index = end
                }
            }
        } finally {
            try {
                segmentPool.shutdownNow()
            } catch (t: Throwable) {
            }
        }

        val isMp4 = parsed.mapUri != null
        val extension = if (isMp4) ".mp4" else ".ts"
        val mime = if (isMp4) "video/mp4" else "video/mp2t"
        val fileName = ensureExtension(baseName, extension)
        val saved = save(tmp, fileName, mime)
        try {
            tmp.delete()
        } catch (t: Throwable) {
        }
        if (saved == null) throw RuntimeException("앱 보관함에 저장하지 못했어요")
        return saved
    }

    private fun ensureExtension(name: String, extension: String): String {
        val lower = name.lowercase()
        val known = listOf(".mp4", ".ts", ".mkv", ".webm", ".mp3", ".m4a", ".aac", ".mov", ".avi", ".flv", ".wmv")
        if (known.any { lower.endsWith(it) }) return name
        if (lower.endsWith(".m3u8")) return name.dropLast(5) + extension
        return name + extension
    }

    /**
     * Playlists whose pieces the app cannot turn back into video: SAMPLE-AES (needs a DRM
     * session) or a key endpoint the site obfuscates for its own player only. Handing back
     * the still-encrypted pieces would just save a file nobody can watch.
     */
    private fun isSealed(playlist: String): Boolean {
        return playlist.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("#EXT-X-KEY") }
            .any {
                it.contains("SAMPLE-AES", ignoreCase = true) ||
                    it.contains("obfuscated", ignoreCase = true) ||
                    it.contains("skd://", ignoreCase = true)
            }
    }

    private data class Segment(val uri: String, val keyUri: String?, val iv: String?, val sequence: Long)
    private data class Playlist(val segments: List<Segment>, val mapUri: String?)

    private fun pickBestVariant(text: String, playlistUrl: String): String? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var bestBandwidth = -1L
        var best: String? = null
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                var j = i + 1
                while (j < lines.size && lines[j].startsWith("#")) j++
                if (j < lines.size) {
                    val candidate = resolve(playlistUrl, lines[j])
                    if (bw > bestBandwidth) {
                        bestBandwidth = bw
                        best = candidate
                    }
                    i = j
                }
            }
            i++
        }
        return best
    }

    private fun parseMediaPlaylist(text: String, playlistUrl: String): Playlist {
        val lines = text.lines().map { it.trim().removePrefix("\uFEFF").trim() }.filter { it.isNotEmpty() }
        var keyUri: String? = null
        var keyIv: String? = null
        var mapUri: String? = null
        var mediaSequence = 0L
        val segments = ArrayList<Segment>()

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = line.substringAfter(':')
                    val method = attr(attrs, "METHOD")
                    if (method == null || method.equals("NONE", true)) {
                        keyUri = null
                        keyIv = null
                    } else {
                        keyUri = attr(attrs, "URI")
                        keyIv = attr(attrs, "IV")
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = line.substringAfter(':')
                    val uri = attr(attrs, "URI")
                    if (!uri.isNullOrBlank()) mapUri = resolve(playlistUrl, uri)
                }
                line.startsWith("#") -> {
                    // other tags are irrelevant for a plain segment download
                }
                else -> {
                    segments.add(
                        Segment(
                            uri = resolve(playlistUrl, line),
                            keyUri = keyUri,
                            iv = keyIv,
                            sequence = mediaSequence + segments.size
                        )
                    )
                }
            }
        }
        return Playlist(segments, mapUri)
    }

    private fun attr(source: String, name: String): String? {
        val token = name + "="
        var from = 0
        while (from < source.length) {
            val index = source.indexOf(token, from)
            if (index < 0) return null
            val isStart = index == 0 || source[index - 1] == ',' || source[index - 1] == ':'
            if (isStart) {
                var cursor = index + token.length
                if (cursor < source.length && source[cursor] == '"') {
                    val end = source.indexOf('"', cursor + 1)
                    if (end > cursor) {
                        return source.substring(cursor + 1, end)
                    }
                    return null
                }
                val end = source.indexOf(',', cursor)
                return if (end > cursor) source.substring(cursor, end) else source.substring(cursor)
            }
            from = index + token.length
        }
        return null
    }

    private fun resolve(base: String, reference: String): String {
        if (reference.startsWith("http://") || reference.startsWith("https://")) return reference
        return try {
            URI(base).resolve(reference).toString()
        } catch (t: Throwable) {
            if (reference.startsWith("/")) {
                val schemeEnd = base.indexOf("://")
                if (schemeEnd > 0) {
                    val afterScheme = base.substring(schemeEnd + 3)
                    val host = afterScheme.substringBefore('/')
                    base.substring(0, schemeEnd + 3) + host + reference
                } else {
                    base + reference
                }
            } else {
                base.substringBeforeLast('/') + "/" + reference
            }
        }
    }

    private fun deriveIv(ivAttribute: String?, sequence: Long): ByteArray {
        val bytes = ByteArray(16)
        if (!ivAttribute.isNullOrBlank()) {
            var hex = ivAttribute.trim()
            if (hex.startsWith("0x") || hex.startsWith("0X")) hex = hex.substring(2)
            if (hex.length % 2 == 1) hex = "0" + hex
            val raw = ByteArray(hex.length / 2)
            var ok = true
            for (i in raw.indices) {
                val hi = Character.digit(hex[i * 2], 16)
                val lo = Character.digit(hex[i * 2 + 1], 16)
                if (hi < 0 || lo < 0) {
                    ok = false
                    break
                }
                raw[i] = ((hi shl 4) or lo).toByte()
            }
            if (ok) {
                val start = Math.max(0, 16 - raw.size)
                System.arraycopy(raw, 0, bytes, start, Math.min(raw.size, 16))
                return bytes
            }
        }
        var value = sequence
        for (i in 15 downTo 0) {
            bytes[i] = (value and 0xFF).toByte()
            value = value shr 8
        }
        return bytes
    }

    private fun decrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            cipher.doFinal(data)
        } catch (t: Throwable) {
            // If a stream is not really encrypted, keep the raw bytes rather than failing.
            data
        }
    }

    // ---------------------------------------------------------------- saving

    /**
     * 받은 파일을 **앱 비공개 보관함**에 넣습니다 (v2.1.8, 요구사항 2).
     * v2.1.7 까지는 공용 Download 폴더(MediaStore)에 넣어 삼성 갤러리·내 파일에 그대로 보였습니다.
     * 이제는 filesDir/archive 로 옮겨, 다른 앱에는 보이지 않습니다(앱 다운로드 탐색기에서만).
     */
    private fun save(tmp: File, displayName: String, mime: String): String? {
        return try {
            // v2.3.0 (요구사항 9): 영상이 아닌 파일(음악·압축·문서·이미지 등)은 폰의 **공용
            // Download 폴더**에 그대로 저장합니다. 그래야 폰의 파일 탐색기·음악 앱에서 바로 보입니다.
            // 영상은 지금처럼 앱 보관함(비공개)으로 가고, 필요할 때 📲 로 내보냅니다.
            if (isVideoName(displayName) || mime.startsWith("video/", ignoreCase = true)) {
                PrivateStore.importFile(this, tmp, displayName, recording = false)
            } else {
                PrivateStore.saveToPublicDownloads(this, tmp, displayName, mime)
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** 저장된 이름이 영상 파일인지 (영상이면 앱 보관함, 아니면 공용 Download). */
    private fun isVideoName(name: String): Boolean = VideoPlayerDialog.isVideoFile(name)

    // ---------------------------------------------------------------- notifications

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "영상 다운로드", NotificationManager.IMPORTANCE_LOW)
        channel.description = "지니브라우저의 영상 다운로드 진행 상황"
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    /**
     * 받는 중인 파일들을 한 알림에 모아 보여 줍니다 (v2.1.7, 요구사항 3).
     * 파일이 하나면 "이름 · 45%", 여럿이면 최대 5줄까지 줄줄이 적습니다.
     */
    private fun summaryNotification(): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("지니브라우저 다운로드")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)

        val jobs = DownloadCenter.active()
        if (jobs.isEmpty()) {
            builder.setContentText("마무리 중…")
            builder.setProgress(100, 0, true)
            return builder.build()
        }
        val totalBytes = jobs.sumOf { job -> if (job.total > 0L) job.total else 0L }
        val doneBytes = jobs.sumOf { job -> if (job.total > 0L) job.bytes else 0L }
        val many = jobs.size > 1
        builder.setContentText(
            if (many) jobs.size.toString() + "개 파일을 동시에 내려받는 중" else DownloadCenter.progressText(jobs[0])
        )
        if (totalBytes > 0L) {
            val percent = ((doneBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(100, 0, true)
        }
        val style = Notification.InboxStyle()
        for ((index, job) in jobs.withIndex()) {
            if (index >= 5) {
                style.addLine("… 외 " + (jobs.size - 5) + "개")
                break
            }
            style.addLine(job.name + " · " + DownloadCenter.progressText(job))
        }
        builder.setStyle(style)
        return builder.build()
    }

    /** 진행률 알림은 0.6초에 한 번만 고칩니다(여러 파일이 동시에 고치기 때문). */
    private fun notifySummary(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSummaryAt < 600L) return
        lastSummaryAt = now
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_SUMMARY, summaryNotification())
        } catch (t: Throwable) {
            // 알림 실패가 다운로드를 멈추면 안 됩니다.
        }
    }

    /** HLS 조각 진행률(몇 조각 중 몇 조각)을 알림에 적습니다. */
    private fun updateProgress(id: Long, done: Int, total: Int) {
        DownloadCenter.update(id, note = done.toString() + " / " + total + " 조각")
        notifySummary()
    }

    private fun notifyDone(savedName: String) {
        try {
            // v2.2.1 (요구사항 3): 예전에는 `DownloadManager.ACTION_VIEW_DOWNLOADS` 를 보냈습니다.
            // 그런데 그 신호를 크롬이 가로채 크롬 다운로드 화면이 열렸습니다. 이제는 지니브라우저를
            // 열면서 '앱 안 다운로드 목록을 펴라'고만 알려 줍니다 (`MainActivity.openDownloadsIfAsked`).
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
            }
            val pending = PendingIntent.getActivity(
                this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            // v2.3.0 (요구사항 9): 영상이 아닌 파일은 공용 Download 폴더에 저장했다고 알리고,
            // 알림을 누르면 앱 안 목록(거기서 🗂 폰 폴더로 이동)이 열립니다.
            val toPublic = !isVideoName(savedName)
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("다운로드 완료")
                .setContentText(
                    savedName + " · " + if (toPublic) "폰의 Download 폴더에 저장했어요"
                    else "앱 다운로드 목록에 저장했어요"
                )
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            val id = NOTIF_DONE_BASE + (doneCounter++ % 40)
            getSystemService(NotificationManager::class.java).notify(id, notification)
        } catch (t: Throwable) {
        }
    }

    private fun finishWithError(name: String, message: String) {
        try {
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("다운로드 실패")
                .setContentText(name + " · " + message)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setAutoCancel(true)
                .build()
            val id = NOTIF_DONE_BASE + (doneCounter++ % 40)
            getSystemService(NotificationManager::class.java).notify(id, notification)
        } catch (t: Throwable) {
        }
    }

    private fun shorten(url: String): String {
        return if (url.length <= 90) url else url.take(90) + "…"
    }
}
