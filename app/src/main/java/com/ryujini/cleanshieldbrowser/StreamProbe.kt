package com.ryujini.cleanshieldbrowser

import android.webkit.WebResourceRequest
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.util.Collections
import java.util.concurrent.TimeUnit

/**
 * Finds the playlists that hide their name in the address (v1.2.0).
 *
 * Many players never request anything called "*.m3u8": the manifest is served from a name
 * like `/v/e/1234/c.html?token=…&expires=…` and the player (hls.js) hands the pieces to a
 * `blob:` video element, so neither the address nor the page HTML contains a media name.
 * A URL can be read only as far as its shape goes, so for a handful of suspicious
 * sub-resource requests we read the first bytes and look for the playlist header `#EXTM3U`.
 *
 * Only the head of the response is read (2 KB, one request per address, at most
 * [MAX_PROBES_PER_PAGE] per page) and nothing is stored or decrypted here. Whether the
 * stream can then be saved is decided afterwards: a playlist marked with a key method the
 * app cannot read (SAMPLE-AES, a site-obfuscated key) is reported as unsavable instead of
 * being offered as a download.
 */
object StreamProbe {

    private const val MAX_PROBES_PER_PAGE = 6
    private const val SNIFF_BYTES = 2048

    private val suspectExtensions = HashSet(
        listOf("html", "htm", "txt", "php", "json", "")
    )

    private val streamHints = listOf(
        "hls", "stream", "playlist", "manifest", "master", "chunklist",
        "/media/", "video", "live", "/v/"
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val probed: MutableSet<String> = Collections.synchronizedSet(HashSet<String>())
    private var probeCount = 0

    /** Called on every new page load. */
    fun reset() {
        probed.clear()
        probeCount = 0
    }

    /**
     * Called from shouldInterceptRequest (background thread). Returns immediately; when the
     * probe finds a playlist, [onFound] runs on that background thread.
     *
     * v2.0.0 (요청 9): [gen] 은 이 요청이 일어난 페이지의 세대 번호입니다. 검사를 마치고 결과를
     * 넣기 직전에 [isCurrent] 로 지금도 그 페이지인지 확인해, 페이지를 옮긴 뒤에 늦게 도착한
     * 결과가 새 페이지의 영상 목록에 섞이지 않게 합니다.
     */
    fun maybeProbe(
        request: WebResourceRequest?,
        pageUrl: String,
        userAgent: String,
        gen: Long,
        isCurrent: (Long) -> Boolean,
        cookieFor: (String) -> String?,
        onFound: () -> Unit
    ) {
        val url = request?.url?.toString() ?: return
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        if (AdBlocker.isAdUrl(url)) return
        if (!looksLikeHiddenManifest(request, url)) return

        synchronized(probed) {
            if (probeCount >= MAX_PROBES_PER_PAGE) return
            if (!probed.add(url)) return
            probeCount++
        }

        Thread {
            try {
                probe(url, pageUrl, userAgent, cookieFor(url), gen, isCurrent, onFound)
            } catch (t: Throwable) {
                // A probe that fails changes nothing: the request itself went through normally.
            }
        }.apply { isDaemon = true }.start()
    }

    private fun looksLikeHiddenManifest(request: WebResourceRequest, url: String): Boolean {
        // A document/frame load (Accept: text/html) is a page, not a playlist.
        val accept = try {
            request.requestHeaders?.entries
                ?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }
                ?.value ?: ""
        } catch (t: Throwable) {
            ""
        }
        if (accept.contains("text/html", ignoreCase = true)) return false
        if (request.isForMainFrame) return false

        val lower = url.lowercase()
        val path = lower.substringBefore('#').substringBefore('?')
        val file = path.substringAfterLast('/')
        val extension = if (file.contains('.')) file.substringAfterLast('.') else ""
        if (!suspectExtensions.contains(extension)) return false
        if (extension == "" && file.isEmpty()) return false

        val query = lower.substringAfter('?', "")
        if (query.contains("m3u8")) return true
        if (streamHints.any { path.contains(it) }) return true
        // Tokenised media gateways: ?token=…&expires=…&sid=…
        if (query.contains("token") && (query.contains("expire") || query.contains("sid"))) return true
        return false
    }

    private fun probe(
        url: String,
        pageUrl: String,
        userAgent: String,
        cookie: String?,
        gen: Long,
        isCurrent: (Long) -> Boolean,
        onFound: () -> Unit
    ) {
        val builder = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-" + (SNIFF_BYTES - 1))
            .header("Accept", "*/*")
        if (pageUrl.isNotBlank() && pageUrl.startsWith("http")) builder.header("Referer", pageUrl)
        if (userAgent.isNotBlank()) builder.header("User-Agent", userAgent)
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) return
            val body = response.body ?: return
            val buffer = Buffer()
            try {
                body.source().read(buffer, SNIFF_BYTES.toLong())
            } catch (t: Throwable) {
                // Shorter bodies simply end early; whatever was read is enough to check.
            }
            val head = buffer.readUtf8()
            if (!head.trimStart().startsWith("#EXTM3U")) return
            // 페이지를 옮겼으면 이 결과는 버립니다 (요청 9).
            if (!isCurrent(gen)) return

            val keyLine = head.lines()
                .map { it.trim() }
                .firstOrNull { it.startsWith("#EXT-X-KEY") }
            val sealed = keyLine != null &&
                (keyLine.contains("SAMPLE-AES", ignoreCase = true) ||
                    keyLine.contains("obfuscated", ignoreCase = true) ||
                    keyLine.contains("skd://", ignoreCase = true))

            if (sealed) {
                VideoRegistry.setUnsupported(
                    "암호화된 스트림",
                    pageUrl,
                    "이 사이트는 영상을 암호화해서 보내고, 푸는 열쇠도 사이트 전용 방식으로만 내줍니다. " +
                        "받은 조각을 그대로 이어 붙여도 재생되지 않아요."
                )
                onFound()
                return
            }

            val note = if (keyLine != null) "재생 목록 · 암호화" else "재생 목록 · 확장자 없음"
            if (VideoRegistry.add(VideoRegistry.Item(url, VideoRegistry.Kind.HLS, note))) {
                onFound()
            }
        }
    }
}
