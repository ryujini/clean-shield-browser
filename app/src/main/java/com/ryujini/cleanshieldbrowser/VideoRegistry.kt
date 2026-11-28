package com.ryujini.cleanshieldbrowser

import org.json.JSONArray

/**
 * Videos found on the page currently open: sniffed from WebView network requests and
 * reported by the injected JS scanner. Cleared on every new page load.
 *
 * Streams that simply cannot be saved as one file (a YouTube/Vimeo embed, a blob: / MSE
 * player, or a site-encrypted playlist) are not listed as downloads; they are remembered in
 * [unsupported] so the sheet can say why instead of showing nothing.
 */
object VideoRegistry {

    enum class Kind { MP4, WEBM, HLS, DASH }

    data class Item(
        val url: String,
        val kind: Kind,
        val note: String
    )

    /** label: short title for the sheet, url: where "영상 페이지 열기" goes, reason: one line why. */
    data class Unsupported(
        val label: String,
        val url: String,
        val reason: String
    )

    private const val MAX_ITEMS = 40
    private val items = LinkedHashMap<String, Item>()

    private var unsupported: Unsupported? = null

    @Synchronized
    fun clear() {
        items.clear()
        unsupported = null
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
    fun setUnsupported(label: String, url: String, reason: String = reasonFor(label)) {
        if (unsupported != null) return
        unsupported = Unsupported(label, url, reason)
    }

    @Synchronized
    fun unsupported(): Unsupported? = unsupported

    internal fun reasonFor(label: String): String {
        return when {
            label.contains("암호화") ->
                "이 사이트는 영상을 암호화해서 보내고, 푸는 열쇠도 사이트 전용 방식으로만 내줍니다. " +
                    "받은 조각을 그대로 이어 붙여도 재생되지 않아요."
            label.contains("blob") ->
                "영상이 브라우저 내부 주소(blob:)로 재생되고 있어서 내려받을 파일 주소가 없어요. " +
                "플레이어가 조각을 받아 화면에 직접 그리는 방식입니다."
            else ->
                "조각으로 나뉘고 암호화되어 전송되는 스트림이라 휴대폰에 파일 하나로 저장할 수 없어요."
        }
    }

    /** Called from shouldInterceptRequest (background thread). */
    fun detectNetwork(rawUrl: String): Boolean {
        val host = AdBlocker.hostOfUrl(rawUrl)
        if (isProtectedStream(host)) {
            // YouTube & friends ship encrypted, segmented streams; nothing to save.
            setUnsupported("YouTube 영상", watchUrlFor(rawUrl, host))
            return false
        }
        if (isFragment(rawUrl)) return false
        val kind = kindOf(rawUrl) ?: return false
        if (AdBlocker.isAdUrl(rawUrl)) return false
        return add(Item(rawUrl, kind, "네트워크"))
    }

    /** A player reported a blob: address, i.e. MSE feeding pieces to the video element. */
    fun noteMse(pageUrl: String) {
        setUnsupported("blob(MSE) 스트림", pageUrl)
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

    /** The pieces of an HLS/DASH stream, not a whole video: never worth listing on its own. */
    private fun isFragment(rawUrl: String): Boolean {
        val path = rawUrl.substringBefore('#').substringBefore('?').lowercase()
        return path.endsWith(".ts") || path.endsWith(".m4s") ||
            path.endsWith(".aac") || path.endsWith(".vtt")
    }

    /**
     * MP4/WEBM/HLS/DASH by extension, and the same formats when the address hides the
     * file name in a query string (master.m3u8?..., mime=video%2Fmp4&..., playlist in ?url=).
     * Playlists that carry no extension at all are found by [StreamProbe] instead.
     */
    fun kindOf(rawUrl: String): Kind? {
        val lower = rawUrl.lowercase()
        val path = lower.substringBefore('#').substringBefore('?')
        when {
            path.endsWith(".m3u8") -> return Kind.HLS
            path.endsWith(".m3u") -> return Kind.HLS
            path.endsWith(".mp4") || path.endsWith(".m4v") -> return Kind.MP4
            path.endsWith(".webm") -> return Kind.WEBM
            path.endsWith(".mpd") -> return Kind.DASH
        }
        when {
            lower.contains("m3u8") -> return Kind.HLS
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
            if (isFragment(url)) continue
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
