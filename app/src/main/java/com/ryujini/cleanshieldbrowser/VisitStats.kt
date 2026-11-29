package com.ryujini.cleanshieldbrowser

import android.content.Context
import org.json.JSONObject

/**
 * 자주 가는 사이트 기록 (v1.6.0).
 *
 * 첫 화면의 "자주 가는 사이트 TOP 5" 를 만들기 위해, 실제 웹페이지가 열릴 때마다 그 사이트의
 * 방문 횟수와 페이지 제목을 SharedPreferences("visit_stats" JSON)에 쌓습니다.
 *
 * - 사이트는 루트 도메인 단위로 셉니다: news.example.co.kr 과 m.example.co.kr 은 example.co.kr 하나.
 * - 첫 화면 즐겨찾기(구글·유튜브·네이버·네이버웹툰·티비몬)와 겹치는 사이트는 넣지 않습니다.
 *   사용자가 즐겨찾기에 넣은 사이트도 [top] 에서 빼서 같은 사이트가 두 번 보이지 않게 합니다.
 * - about:blank·data:·앱의 첫 화면·오류 페이지는 넣지 않습니다.
 */
class VisitStats(context: Context) {

    private val prefs = context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE)

    data class Entry(val host: String, val title: String, val url: String, val count: Int, val at: Long)

    /** 실제 페이지가 열렸을 때 한 번 부릅니다. */
    fun record(url: String, title: String?) {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return
        if (lower.contains("start.clean.shield")) return
        val host = AdBlocker.hostOfUrl(url)
        if (host.isBlank() || host == "localhost") return
        val root = AdBlocker.rootDomain(host)
        if (root.isBlank() || FIXED.contains(root)) return
        if (AdBlocker.isTvmonHost(url)) return

        val cleanTitle = (title ?: "").replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex(" {2,}"), " ")
            .trim()
            .take(60)
            .ifBlank { root }

        val store = load()
        val entry = store.optJSONObject(root) ?: JSONObject()
        entry.put("count", entry.optInt("count", 0) + 1)
        entry.put("title", cleanTitle)
        entry.put("url", url.take(400))
        entry.put("at", System.currentTimeMillis())
        store.put(root, entry)

        // 오래 쓰면 끝없이 늘어나므로, 많이 간 곳 위주로 120곳만 남깁니다.
        if (store.length() > MAX_SITES) {
            val trimmed = JSONObject()
            list(store).take(MAX_SITES).forEach { item ->
                trimmed.put(item.host, store.optJSONObject(item.host))
            }
            prefs.edit().putString(KEY, trimmed.toString()).apply()
            return
        }
        prefs.edit().putString(KEY, store.toString()).apply()
    }

    /**
     * 방문 횟수 많은 순서로 상위 limit 곳.
     * [exclude] 에 든 루트 도메인(즐겨찾기에 넣은 곳)은 빼고 셉니다.
     */
    fun top(limit: Int, exclude: Set<String> = emptySet()): List<Entry> {
        val ready = exclude.map { it.lowercase().removePrefix("www.") }.toHashSet()
        return list(load()).filter { !ready.contains(it.host) && !ready.contains(AdBlocker.rootDomain(it.host)) }
            .take(limit)
    }

    /**
     * 페이지 제목이 늦게 도착했을 때, 횟수는 그대로 두고 제목만 채웁니다.
     * (onPageFinished 시점에는 title 이 비어 있을 때가 있습니다.)
     */
    fun retitle(url: String, title: String?) {
        val cleanTitle = (title ?: "").replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex(" {2,}"), " ")
            .trim()
            .take(60)
        if (cleanTitle.isBlank()) return
        val root = siteKey(url) ?: return
        val store = load()
        val entry = store.optJSONObject(root) ?: return
        if (entry.optString("title") == cleanTitle) return
        entry.put("title", cleanTitle)
        store.put(root, entry)
        prefs.edit().putString(KEY, store.toString()).apply()
    }

    /** 자주 가는 사이트에서 한 곳을 지웁니다. 지웠으면 true. */
    fun remove(url: String): Boolean {
        val root = siteKey(url) ?: return false
        val store = load()
        if (!store.has(root)) return false
        store.remove(root)
        prefs.edit().putString(KEY, store.toString()).apply()
        return true
    }

    private fun siteKey(url: String): String? {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        if (lower.contains("start.clean.shield")) return null
        val host = AdBlocker.hostOfUrl(url)
        if (host.isBlank() || host == "localhost") return null
        val root = AdBlocker.rootDomain(host)
        if (root.isBlank() || FIXED.contains(root)) return null
        return root
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun load(): JSONObject {
        return try {
            JSONObject(prefs.getString(KEY, "{}") ?: "{}")
        } catch (t: Throwable) {
            JSONObject()
        }
    }

    private fun list(store: JSONObject): List<Entry> {
        val out = ArrayList<Entry>()
        val keys = store.keys()
        while (keys.hasNext()) {
            val host = keys.next()
            val obj = store.optJSONObject(host) ?: continue
            val url = obj.optString("url")
            if (url.isBlank()) continue
            out.add(
                Entry(
                    host = host,
                    title = obj.optString("title").ifBlank { host },
                    url = url,
                    count = obj.optInt("count", 0),
                    at = obj.optLong("at", 0L)
                )
            )
        }
        out.sortWith(compareByDescending<Entry> { it.count }.thenByDescending { it.at })
        return out
    }

    companion object {
        private const val KEY = "visit_stats"
        private const val MAX_SITES = 120

        /** 첫 화면 고정 바로가기와 겹치는 사이트. (네이버웹툰은 naver.com 아래라 함께 빠집니다) */
        private val FIXED = hashSetOf(
            "google.com",
            "google.co.kr",
            "naver.com",
            "comic.naver.com",
            "youtube.com",
            "youtu.be",
            "tvmon1.com",
            "tvmon.com"
        )
    }
}
