package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment

/** Direct (progressive) media downloads through Android's DownloadManager. */
object DownloadHelper {

    fun mimeFor(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".mp4") || path.endsWith(".m4v") -> "video/mp4"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".mp3") -> "audio/mpeg"
            path.endsWith(".m4a") -> "audio/mp4"
            path.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            else -> "video/*"
        }
    }

    private fun extensionFor(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val ext = path.substringAfterLast('.', "")
        return if (ext.length in 2..5) "." + ext else ".mp4"
    }

    fun fileNameFor(url: String): String {
        var name = try {
            Uri.parse(url).lastPathSegment ?: ""
        } catch (t: Throwable) {
            ""
        }
        name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (name.length > 70) name = name.take(60)
        if (name.isBlank() || !name.contains('.')) {
            name = "video_" + System.currentTimeMillis() + extensionFor(url)
        }
        return name
    }

    fun startDirect(activity: Activity, url: String, referer: String, userAgent: String, cookie: String?): Boolean {
        return try {
            val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val name = fileNameFor(url)
            val request = DownloadManager.Request(Uri.parse(url))
            request.setTitle(name)
            request.setDescription("클린 브라우저에서 내려받는 중")
            request.setMimeType(mimeFor(url))
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            if (referer.isNotBlank()) request.addRequestHeader("Referer", referer)
            if (userAgent.isNotBlank()) request.addRequestHeader("User-Agent", userAgent)
            if (!cookie.isNullOrBlank()) request.addRequestHeader("Cookie", cookie)
            manager.enqueue(request)
            true
        } catch (t: Throwable) {
            false
        }
    }
}
