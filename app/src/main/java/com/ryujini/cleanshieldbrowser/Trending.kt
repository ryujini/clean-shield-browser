package com.ryujini.cleanshieldbrowser

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 첫 화면의 🔥 실시간 인기 검색어 1~10위 (v1.6.0).
 *
 * 네이버 실시간 검색어는 서비스가 끝났지만, 시그널(signal.bz)이 같은 순위를 공개 JSON 으로
 * 제공합니다. 그 주소가 막히거나 모양이 바뀌면 구글 트렌드 한국 RSS 로 자동 대체합니다.
 * 둘 다 실패하면 빈 목록을 돌려주고, 첫 화면은 그 구역만 조용히 숨깁니다.
 */
object Trending {

    data class Feed(val items: List<String>, val source: String, val at: Long)

    private const val SIGNAL_URL = "https://api.signal.bz/news/realtime"
    private const val TRENDS_URL = "https://trends.google.com/trending/rss?geo=KR"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    @Volatile
    private var cached: Feed? = null

    /** 마지막으로 성공한 결과(10분이 지나면 다시 받습니다). */
    fun cached(): Feed? {
        val feed = cached ?: return null
        if (System.currentTimeMillis() - feed.at > 10 * 60 * 1000L) return null
        return feed
    }

    /** 네트워크를 쓰므로 메인 스레드가 아닌 곳에서 부르세요. */
    fun fetch(): Feed {
        val fromSignal = fetchSignal()
        if (fromSignal.isNotEmpty()) {
            val feed = Feed(fromSignal, "signal.bz", System.currentTimeMillis())
            cached = feed
            return feed
        }
        val fromTrends = fetchTrends()
        if (fromTrends.isNotEmpty()) {
            val feed = Feed(fromTrends, "Google 트렌드", System.currentTimeMillis())
            cached = feed
            return feed
        }
        return Feed(emptyList(), "", System.currentTimeMillis())
    }

    private fun fetchSignal(): List<String> {
        val body = get(SIGNAL_URL) ?: return emptyList()
        return try {
            val root = JSONObject(body)
            val array = root.optJSONArray("top10") ?: return emptyList()
            val pairs = ArrayList<Pair<Int, String>>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val keyword = item.optString("keyword").trim()
                if (keyword.isBlank()) continue
                pairs.add(item.optInt("rank", i + 1) to keyword)
            }
            pairs.sortedBy { it.first }.map { it.second }.take(10)
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun fetchTrends(): List<String> {
        val body = get(TRENDS_URL) ?: return emptyList()
        return try {
            val out = ArrayList<String>()
            val itemPattern = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
            val titlePattern = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
            for (item in itemPattern.findAll(body)) {
                val title = titlePattern.find(item.groupValues[1])?.groupValues?.get(1) ?: continue
                val clean = unescape(title).trim()
                if (clean.isBlank()) continue
                if (!out.contains(clean)) out.add(clean)
                if (out.size >= 10) break
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun get(address: String): String? {
        val connection = try {
            (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json,text/xml,*/*")
                instanceFollowRedirects = true
            }
        } catch (t: Throwable) {
            return null
        }
        return try {
            if (connection.responseCode !in 200..299) {
                null
            } else {
                connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            }
        } catch (t: Throwable) {
            null
        } finally {
            try {
                connection.disconnect()
            } catch (t: Throwable) {
            }
        }
    }

    private fun unescape(text: String): String {
        return text
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
    }
}
