package com.ryujini.cleanshieldbrowser

import org.json.JSONArray

/**
 * Videos found on the page currently open: sniffed from WebView network requests and
 * reported by the injected JS scanner. Cleared on every new page load.
 *
 * Streams that simply cannot be saved as one file (a YouTube/Vimeo embed, googlevideo
 * segments) are not listed as downloads; they are remembered in [unsupported] so the
 * sheet can say why instead of showing nothing.
 */
object VideoRegistry {

    enum class Kind { MP4, WEBM, HLS, DASH }

    data class Item(
        val url: String,
        val kind: Kind,
        val note: String
    )

    private const val MAX_ITEMS = 40
    private val items = LinkedHashMap<String, Item>()

    private var unsupportedLabel: String? = null
    private var unsupportedUrl: String = ""

    @Synchronized
    fun clear() {
        items.clear()
        unsupportedLabel = null
        unsupportedUrl = ""
    }

    @Synchronized
    fun size(): Int = items.size

    @Synchronized
    fun snapshot(): List<Item> = items.values.toList()

    @Synchronized
    fun add(item: Item): Boolean {
        if (item.url.isEmpty()) return false
        if (items.containsKey(item.url)) return false
        if (items.size >= MAX_ITEMS) return false
        items[item.url] = item
        return true
    }

    @Synchronized
    fun setUnsupported(label: String, url: String) {
        if (unsupportedLabel != null) return
        unsupportedLabel = label
        unsupportedUrl = url
    }

    /** (label, page to open) when the page's video is an embed that cannot be saved. */
    @Synchronized
    fun unsupported(): Pair<String, String>? {
        val label = unsupportedLabel ?: return null
        return label to unsupportedUrl
    }

    /** Called from shouldInterceptRequest (background thread). */
    fun detectNetwork(rawUrl: String): Boolean {
        val host = AdBlocker.hostOfUrl(rawUrl)
        if (isProtectedStream(host)) {
            // YouTube & friends ship encrypted, segmented streams; nothing to save.
            setUnsupported("YouTube 영상", watchUrlFor(rawUrl, host))
            return false
        }
        val kind = kindOf(rawUrl) ?: return false
        if (AdBlocker.isAdUrl(rawUrl)) return false
        return add(Item(rawUrl, kind, "네트워크"))
    }

    private fun isProtectedStream(host: String): Boolean {
        return host.endsWith("googlevideo.com") ||
            host.endsWith("youtube.com") ||
            host.endsWith("ytimg.com") ||
            host.endsWith("vimeocdn.com")
    }

    private fun watchUrlFor(rawUrl: String, host: String): String {
        return if (host.endsWith("youtube.com") || host.endsWith("googlevideo.com")) {
            "https://m.youtube.com"
        } else {
            rawUrl
        }
    }

    /**
     * MP4/WEBM/HLS/DASH by extension, and the same formats when the address hides the
     * file name in a query string (master.m3u8?..., mime=video%2Fmp4&...).
     */
    fun kindOf(rawUrl: String): Kind? {
        val lower = rawUrl.lowercase()
        val path = lower.substringBefore('#').substringBefore('?')
        when {
            path.endsWith(".m3u8") -> return Kind.HLS
            path.endsWith(".mp4") || path.endsWith(".m4v") -> return Kind.MP4
            path.endsWith(".webm") -> return Kind.WEBM
            path.endsWith(".mpd") -> return Kind.DASH
        }
        when {
            lower.contains("master.m3u8") || lower.contains("playlist.m3u8") || lower.contains(".m3u8?") -> return Kind.HLS
            lower.contains("format=m3u8") || lower.contains("type=m3u8") -> return Kind.HLS
            lower.contains("mime=video") && lower.contains("webm") -> return Kind.WEBM
            lower.contains("mime=video") && lower.contains("mp4") -> return Kind.MP4
        }
        return null
    }

    /** JSON array of {url, type, note} produced by the page scanner. */
    fun addFromJson(json: String) {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            if (url.isEmpty()) continue
            if (AdBlocker.isAdUrl(url)) continue
            if (isProtectedStream(AdBlocker.hostOfUrl(url))) continue
            val declared = o.optString("type").lowercase()
            val kind = when {
                declared.contains("mpegurl") || declared.contains("m3u8") -> Kind.HLS
                declared.contains("webm") -> Kind.WEBM
                declared.contains("dash") -> Kind.DASH
                else -> kindOf(url) ?: continue
            }
            add(Item(url, kind, o.optString("note")))
        }
    }
}
