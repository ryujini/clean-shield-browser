package com.ryujini.cleanshieldbrowser

import org.json.JSONArray

/**
 * Videos found on the page currently open: sniffed from WebView network requests and
 * reported by the injected JS scanner. Cleared on every new page load.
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

    @Synchronized
    fun clear() {
        items.clear()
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

    /** Called from shouldInterceptRequest (background thread). */
    fun detectNetwork(rawUrl: String): Boolean {
        val kind = kindOf(rawUrl) ?: return false
        if (AdBlocker.isAdUrl(rawUrl)) return false
        return add(Item(rawUrl, kind, "네트워크"))
    }

    fun kindOf(rawUrl: String): Kind? {
        val path = rawUrl.substringBefore('#').substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") -> Kind.HLS
            path.endsWith(".mp4") || path.endsWith(".m4v") -> Kind.MP4
            path.endsWith(".webm") -> Kind.WEBM
            path.endsWith(".mpd") -> Kind.DASH
            else -> null
        }
    }

    /** JSON array of {url, type, note} produced by the page scanner. */
    fun addFromJson(json: String) {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            if (url.isEmpty()) continue
            val declared = o.optString("type").lowercase()
            val kind = when {
                declared.contains("mpegurl") || declared.contains("m3u8") -> Kind.HLS
                declared.contains("webm") -> Kind.WEBM
                declared.contains("dash") -> Kind.DASH
                else -> kindOf(url) ?: continue
            }
            if (AdBlocker.isAdUrl(url)) continue
            add(Item(url, kind, o.optString("note")))
        }
    }
}
