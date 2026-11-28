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
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Downloads HLS (.m3u8) streams: picks the highest-bandwidth variant, decrypts AES-128
 * segments when the playlist asks for it, concatenates the segments and saves the result in
 * the public Download folder through MediaStore, with a progress notification.
 *
 * Everything runs in a foreground service so the download survives leaving the app.
 */
class DownloadService : Service() {

    companion object {
        private const val CHANNEL_ID = "clean_shield_downloads"
        private const val NOTIF_PROGRESS = 4201
        private const val NOTIF_DONE = 4202
        private const val EXTRA_URL = "url"
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_UA = "ua"
        private const val EXTRA_COOKIE = "cookie"
        private const val EXTRA_NAME = "name"

        fun start(ctx: Context, url: String, page: String, userAgent: String, cookie: String?, name: String) {
            val intent = Intent(ctx, DownloadService::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_PAGE, page)
                putExtra(EXTRA_UA, userAgent)
                putExtra(EXTRA_COOKIE, cookie ?: "")
                putExtra(EXTRA_NAME, name)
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

    private var referer: String = ""
    private var userAgent: String = ""
    private var cookie: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val url = intent.getStringExtra(EXTRA_URL) ?: ""
        referer = intent.getStringExtra(EXTRA_PAGE) ?: ""
        userAgent = intent.getStringExtra(EXTRA_UA) ?: ""
        cookie = intent.getStringExtra(EXTRA_COOKIE) ?: ""
        val name = intent.getStringExtra(EXTRA_NAME) ?: "video"

        createChannel()
        startForeground(NOTIF_PROGRESS, progressNotification("영상 준비 중…", 0))

        if (url.isEmpty()) {
            finishWithError("주소가 비어 있어요")
            return START_NOT_STICKY
        }

        Thread {
            try {
                val saved = runDownload(url, name)
                notifyDone(saved)
            } catch (t: Throwable) {
                finishWithError(t.message ?: "다운로드에 실패했어요")
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()

        return START_NOT_STICKY
    }

    // ---------------------------------------------------------------- network helpers

    private fun requestHeaders(): Headers {
        val builder = Headers.Builder()
        if (referer.isNotBlank()) builder.add("Referer", referer)
        if (userAgent.isNotBlank()) builder.add("User-Agent", userAgent)
        if (cookie.isNotBlank()) builder.add("Cookie", cookie)
        return builder.build()
    }

    private fun getBytes(url: String): ByteArray {
        val request = Request.Builder().url(url).headers(requestHeaders()).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException("HTTP " + response.code + " · " + shorten(url))
            }
            return response.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun getText(url: String): Pair<String, String> {
        val request = Request.Builder().url(url).headers(requestHeaders()).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException("HTTP " + response.code + " · " + shorten(url))
            }
            val text = response.body?.string() ?: ""
            return Pair(text, response.request.url.toString())
        }
    }

    // ---------------------------------------------------------------- download

    private fun runDownload(startUrl: String, baseName: String): String {
        var playlistUrl = startUrl
        var pair = getText(startUrl)
        var text = pair.first
        playlistUrl = pair.second

        var level = 0
        while (text.contains("#EXT-X-STREAM-INF") && level < 3) {
            val best = pickBestVariant(text, playlistUrl) ?: break
            pair = getText(best)
            text = pair.first
            playlistUrl = pair.second
            level++
        }

        if (!text.contains("#EXTINF") && !text.contains("#EXT-X-MAP")) {
            // Not really a playlist (some servers serve mp4 behind an .m3u8 name).
            val bytes = getBytes(startUrl)
            val tmp = File(cacheDir, "cs_raw_" + System.currentTimeMillis() + ".part")
            FileOutputStream(tmp).use { out -> out.write(bytes) }
            val mime = DownloadHelper.mimeFor(baseName)
            val saved = save(tmp, ensureExtension(baseName, ".mp4"), mime) ?: "video_" + System.currentTimeMillis() + ".mp4"
            tmp.delete()
            return saved
        }

        val parsed = parseMediaPlaylist(text, playlistUrl)
        if (parsed.segments.isEmpty()) throw RuntimeException("재생목록에 조각이 없어요")
        if (isSealed(text)) {
            throw RuntimeException("이 영상은 사이트에서 암호화해 보내는 스트림이라 저장할 수 없어요")
        }

        val tmp = File(cacheDir, "cs_hls_" + System.currentTimeMillis() + ".part")
        val keyCache = HashMap<String, ByteArray>()
        var written = 0

        FileOutputStream(tmp).use { out ->
            if (parsed.mapUri != null) {
                val initBytes = getBytes(parsed.mapUri)
                out.write(initBytes)
            }
            for ((index, segment) in parsed.segments.withIndex()) {
                var data = getBytes(segment.uri)
                if (segment.keyUri != null) {
                    val resolvedKey = resolve(playlistUrl, segment.keyUri)
                    val key = keyCache.getOrPut(resolvedKey) { getBytes(resolvedKey) }
                    if (key.size != 16) {
                        throw RuntimeException("이 영상은 암호화되어 저장할 수 없어요 (열쇠 형식이 달라요)")
                    }
                    data = decrypt(data, key, deriveIv(segment.iv, segment.sequence))
                }
                out.write(data)
                written = index + 1
                if (written % 2 == 0 || written == parsed.segments.size) {
                    val percent = (written * 100) / parsed.segments.size
                    updateProgress(percent, written, parsed.segments.size)
                }
            }
        }

        val isMp4 = parsed.mapUri != null
        val extension = if (isMp4) ".mp4" else ".ts"
        val mime = if (isMp4) "video/mp4" else "video/mp2t"
        val fileName = ensureExtension(baseName, extension)
        val saved = save(tmp, fileName, mime)
        tmp.delete()
        if (saved == null) throw RuntimeException("다운로드 폴더에 저장하지 못했어요")
        return saved
    }

    private fun ensureExtension(name: String, extension: String): String {
        val lower = name.lowercase()
        val known = listOf(".mp4", ".ts", ".mkv", ".webm")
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

    private fun save(tmp: File, displayName: String, mime: String): String? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = contentResolver
            val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { output ->
                tmp.inputStream().use { input -> input.copyTo(output) }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            displayName
        } catch (t: Throwable) {
            null
        }
    }

    // ---------------------------------------------------------------- notifications

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "영상 다운로드", NotificationManager.IMPORTANCE_LOW)
        channel.description = "클린 브라우저의 영상 다운로드 진행 상황"
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    private fun progressNotification(text: String, percent: Int): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("영상 다운로드")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .build()
    }

    private fun updateProgress(percent: Int, done: Int, total: Int) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIF_PROGRESS, progressNotification(done.toString() + " / " + total + " 조각 (" + percent + "%)", percent))
            if (done == total) refreshLastProgress(percent)
        } catch (t: Throwable) {
            // notification failures must never stop the download
        }
    }

    private fun refreshLastProgress(percent: Int) {
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_PROGRESS, progressNotification("마무리 중…", percent))
        } catch (t: Throwable) {
        }
    }

    private fun notifyDone(savedName: String) {
        try {
            val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
            val pending = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("다운로드 완료")
                .setContentText(savedName + " · 다운로드 폴더에 저장했어요")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIF_DONE, notification)
        } catch (t: Throwable) {
        }
    }

    private fun finishWithError(message: String) {
        try {
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("다운로드 실패")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIF_DONE, notification)
        } catch (t: Throwable) {
        }
    }

    private fun shorten(url: String): String {
        return if (url.length <= 90) url else url.take(90) + "…"
    }
}
