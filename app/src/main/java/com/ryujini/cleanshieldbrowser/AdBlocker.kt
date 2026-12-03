package com.ryujini.cleanshieldbrowser

import android.util.Base64
import java.net.URI
import java.net.URLDecoder

/**
 * Curated ad / tracker / popunder blocklist plus light URL path heuristics.
 *
 * The point is to keep ordinary news, blog and OTT pages working while cutting the
 * malvertising redirect chain the user complained about ("해당주소 들어가서 1File 누르니 광고나와").
 * File sites (dlpsgame.com and friends) wrap every download link in an "adlinkfly" style
 * gateway (clk.sh ...) that shows a full-page ad before forwarding. Those gateways are
 * blocked here and [unwrapGateway] digs the real address back out of the wrapper.
 */
object AdBlocker {

    /** Exact hosts or any sub-domain of them. */
    private val BLOCKED_HOSTS = hashSetOf(
        // Google ad delivery (not google.com itself)
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "googletagservices.com",
        "adservice.google.com",
        "adservice.google.co.kr",
        "2mdn.net",
        "admob.com",
        "app-measurement.com",

        // Big SSP / DSP / exchanges
        "adnxs.com",
        "adsrvr.org",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "casalemedia.com",
        "criteo.com",
        "criteo.net",
        "smartadserver.com",
        "adform.net",
        "33across.com",
        "sharethrough.com",
        "triplelift.com",
        "teads.tv",
        "spotxchange.com",
        "freewheel.tv",
        "yieldmo.com",
        "amazon-adsystem.com",
        "moatads.com",
        "adsafeprotected.com",
        "scorecardresearch.com",
        "quantserve.com",
        "adsymptotic.com",
        "mathtag.com",
        "bluekai.com",
        "demdex.net",
        "everesttech.net",
        "krxd.net",
        "rlcdn.com",
        "turn.com",
        "tapad.com",

        // Native ads / content recommendation
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "zergnet.com",
        "contentexchange.me",
        "dable.io",
        "adnami.io",

        // Popunder / malvertising networks
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellersads.com",
        "clickadu.com",
        "exoclick.com",
        "exosrv.com",
        "exdynsrv.com",
        "juicyads.com",
        "trafficjunky.net",
        "trafficfactory.biz",
        "adsterra.com",
        "hilltopads.net",
        "ad-maven.com",
        "onclckds.com",
        "onclickads.net",
        "onclickalgo.com",
        "clickaine.com",
        "adcash.com",
        "bidvertiser.com",
        "adspyglass.com",
        "clickberry.tv",
        "a-ads.com",
        "monetag.com",
        "tsyndicate.com",
        "revenuehits.com",
        "popmyads.com",
        "clickadilla.com",
        "trafficstars.com",

        // Link shortener ad gateways (full-page ad before the real link)
        "clk.sh",
        "ouo.io",
        "ouo.press",
        "oii.io",
        "exe.io",
        "exey.io",
        "cuty.io",
        "shrinkme.io",
        "shrinke.me",
        "shrinkearn.com",
        "fc.lc",
        "fc.lv",
        "gplinks.co",
        "gplinks.in",
        "adf.ly",
        "ay.gy",
        "adfoc.us",
        "sh.st",
        "bc.vc",
        "za.gl",
        "linkvertise.com",
        "linkvertise.net",
        "up-to-down.net",
        "megaurl.in",
        "cpmlink.net",
        "srt.am",
        "clicksfly.com",
        "adlinkfly.com",
        "adpaylink.com",

        // Mobile app-install / video ad SDK networks
        "mopub.com",
        "applovin.com",
        "unityads.unity3d.com",
        "inmobi.com",
        "startappservice.com",
        "adcolony.com",
        "vungle.com",
        "chartboost.com",
        "tapjoy.com",
        "supersonicads.com",
        "ironsrc.com",
        "fyber.com",
        "smaato.net",

        // Analytics / fingerprinting that mostly feeds ad targeting
        "google-analytics.com",
        "clicky.com",
        "hotjar.com",
        "mouseflow.com",
        "fullstory.com",
        "crazyegg.com"
    )

    /**
     * Link shorteners / "adlinkfly" gateways. Their pages are pure ads: the real address
     * is inside the query string, so instead of loading them we decode it and offer it.
     */
    private val AD_GATEWAY_HOSTS = arrayListOf(
        "clk.sh",
        "ouo.io",
        "ouo.press",
        "oii.io",
        "exe.io",
        "exey.io",
        "cuty.io",
        "shrinkme.io",
        "shrinke.me",
        "shrinkearn.com",
        "shrinkforearn.in",
        "fc.lc",
        "fc.lv",
        "gplinks.co",
        "gplinks.in",
        "adf.ly",
        "ay.gy",
        "adfoc.us",
        "sh.st",
        "bc.vc",
        "za.gl",
        "za.uy",
        "linkvertise.com",
        "linkvertise.net",
        "up-to-down.net",
        "megaurl.in",
        "cpmlink.net",
        "srt.am",
        "clicksfly.com",
        "adlinkfly.com",
        "adpaylink.com",
        "adshort.co",
        "shrinkurl.in",
        "tiny-url.io"
    )

    /**
     * Real file hosts. When the redirect guard would prompt, these pass straight through:
     * the user tapped a download link and this is where the file actually lives.
     */
    private val CLEAN_FILE_HOSTS = hashSetOf(
        "1fichier.com",
        "mediafire.com",
        "mega.nz",
        "mega.co.nz",
        "drive.google.com",
        "docs.google.com",
        "gofile.io",
        "pixeldrain.com",
        "akirabox.com",
        "akirabox.to",
        "rootz.so",
        "vikingfile.com",
        "1cloudfile.com",
        "ranoz.gg",
        "filecrypt.cc",
        "filecrypt.co",
        "buzzheavier.com",
        "krakenfiles.com",
        "mixdrop.co",
        "mixdrop.to",
        "doodrive.com",
        "filesfly.io"
    )

    /**
     * YouTube (v1.3.0). The player asks for its ads on the same youtube.com host it serves
     * the page from, so host blocking alone does nothing there. Only the ad *paths* are
     * listed: /youtubei/v1/player (the video's own metadata) and googlevideo.com (the video
     * bytes) are never touched, which is what keeps playback working.
     */
    /** v2.3.3: 유튜브가 광고를 불러오는 Google 광고 서버들. */
    private val YOUTUBE_AD_HOSTS = listOf(
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "googletagservices.com",
        "2mdn.net",
        "adservice.google.com",
        "adservice.google.co.kr"
    )

    private val YOUTUBE_AD_PATHS = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/api/stats/ad",
        "/get_midroll_info",
        "/api/stats/atr",
        "/ptracking",
        "/pagead/interactive"
    )

    private val YOUTUBE_HOSTS = hashSetOf(
        "youtube.com",
        "youtube-nocookie.com",
        "youtu.be"
    )

    /** URL path fragments that only ad frames / popunders use. */
    private val BLOCKED_PATH_HINTS = listOf(
        "/adserver/",
        "/pagead/",
        "/adframe",
        "popunder",
        "/popunder/",
        "ad_redirect",
        "adclick",
        "/ads/ads",
        "/ad-banner",
        "/banner_ad",
        "/prebid",
        "gampad/ads"
    )

    private val TWO_LEVEL_SUFFIXES = hashSetOf(
        "co.kr", "or.kr", "ne.kr", "ac.kr", "go.kr", "re.kr", "pe.kr",
        "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp",
        "co.uk", "org.uk", "ac.uk", "gov.uk",
        "com.au", "net.au", "org.au",
        "com.cn", "net.cn", "org.cn",
        "com.tw", "com.hk", "com.sg", "com.my", "com.ph", "com.vn",
        "co.in", "com.br", "com.mx", "com.ar", "com.tr", "co.id", "co.th"
    )

    /**
     * 일반 `광고 · 팝업 차단` 판단 (v2.3.3).
     *
     * [keepYouTubeAds] 가 true 면(유튜브 광고 차단 스위치가 꺼져 있고 지금이 유튜브일 때),
     * 유튜브가 광고를 불러오는 **Google 광고 서버**는 막지 않습니다. 팝업·낚시 창 같은 다른
     * 광고는 그대로 막습니다 — 두 스위치를 서로 독립적으로 쓰기 위해서입니다.
     */
    fun isBlocked(rawUrl: String, enabled: Boolean, keepYouTubeAds: Boolean = false): Boolean {
        if (!enabled) return false
        if (keepYouTubeAds && isYouTubeAdServer(rawUrl)) return false
        return isAdUrl(rawUrl)
    }

    /**
     * 유튜브가 광고를 불러오는 서버인지 (v2.3.3).
     *
     * 유튜브 광고 차단 스위치가 꺼져 있을 때, 일반 광고 차단 목록이 이 요청들을 막아
     * 광고가 나오지 못하던 문제를 가려내기 위한 함수입니다.
     *  - Google 광고 서버: doubleclick.net · googlesyndication.com · googleadservices.com 등
     *  - 유튜브 자체 광고 경로: `youtube.com/pagead`, `/api/stats/ads` 등
     */
    fun isYouTubeAdServer(rawUrl: String): Boolean {
        if (rawUrl.isEmpty()) return false
        val lower = rawUrl.lowercase()
        if (!lower.startsWith("http")) return false
        val host = hostOf(lower)
        if (host.isEmpty()) return false
        if (YOUTUBE_AD_HOSTS.any { host == it || host.endsWith("." + it) }) return true
        if (!isYouTubeHost(host)) return false
        val path = pathOf(lower)
        if (path.isEmpty()) return false
        return YOUTUBE_AD_PATHS.any { path.contains(it) } || path.contains("pagead")
    }

    fun isAdUrl(rawUrl: String): Boolean {
        if (rawUrl.isEmpty()) return false
        val lower = rawUrl.lowercase()
        if (!lower.startsWith("http")) return false
        val host = hostOf(lower)
        if (host.isEmpty()) return false
        if (hostMatch(host)) return true
        // Path heuristics only when there is a suspicious marker in the path itself.
        val path = pathOf(lower)
        if (path.isNotEmpty() && BLOCKED_PATH_HINTS.any { path.contains(it) }) return true
        return false
    }

    /** youtube.com and its regional / m. / music. sub-domains, or an embed host. */
    fun isYouTubeHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        if (h.isEmpty()) return false
        if (YOUTUBE_HOSTS.contains(h)) return true
        for (good in YOUTUBE_HOSTS) {
            if (h.endsWith("." + good)) return true
        }
        return false
    }

    /**
     * v2.3.4 (사용자 실기기 크래시 1): 백그라운드 스레드에서도 안전한 "지금 탭이 유튜브인지" 판별.
     *
     * `shouldInterceptRequest` 는 Chromium 이 만든 다른 스레드에서 불립니다. 그 안에서
     * `WebView.getUrl()` 을 부르면 Android 17 에서 앱이 즉시 죽습니다. 그래서 화면 쪽에서
     * 미리 적어 둔 주소 사본과, 요청에 붙은 Referer 만으로 가립니다. 둘 다 문자열이라
     * 어느 스레드에서 읽어도 안전합니다.
     */
    fun isYouTubeRequestPage(pageUrlSnapshot: String, referer: String?): Boolean {
        if (isYouTubeHost(hostOfUrl(pageUrlSnapshot))) return true
        if (referer.isNullOrBlank()) return false
        return isYouTubeHost(hostOfUrl(referer))
    }

    /**
     * A YouTube ad / ad-tracking request, kept apart from the normal blocklist so that the
     * video path can never be caught by it.
     */
    fun isYouTubeAd(rawUrl: String): Boolean {
        if (rawUrl.isEmpty()) return false
        val lower = rawUrl.lowercase()
        if (!lower.startsWith("http")) return false
        val host = hostOf(lower)
        if (host.isEmpty()) return false
        // The video itself: never blocked, whatever the path looks like.
        if (host.endsWith("googlevideo.com")) return false
        if (host.endsWith("ytimg.com")) return false
        if (!isYouTubeHost(host)) return false
        val path = pathOf(lower)
        if (path.contains("/youtubei/v1/player")) return false
        if (path.isNotEmpty() && YOUTUBE_AD_PATHS.any { path.contains(it) }) return true
        return false
    }

    /**
     * 유튜브 재생 정보 응답(`/youtubei/v1/player`) 인지 (v2.2.3, 요구사항 2).
     *
     * 이 응답은 막지 않습니다. 대신 본문에서 광고 자리만 지워([YouTubeAdJson]) 광고가 붙지
     * 않게 합니다. 요청 자체를 막으면 영상 정보도 함께 사라져 재생이 안 됩니다.
     */
    fun isYouTubePlayerApi(rawUrl: String): Boolean {
        if (rawUrl.isEmpty()) return false
        val lower = rawUrl.lowercase()
        if (!lower.startsWith("http")) return false
        if (!isYouTubeHost(hostOf(lower))) return false
        return pathOf(lower).contains("/youtubei/v1/player")
    }

    /** 광고를 지워도 되는 "재생 정보" 응답인지 — 유튜브 재생 API 이면서 영상 바이트가 아닌 것. */
    fun canStripYouTubeAds(rawUrl: String): Boolean = isYouTubePlayerApi(rawUrl)

    /**
     * 유튜브의 **페이지 문서**(HTML)인지 (v2.2.4 → v2.3.4 정리).
     *
     * v2.2.4 때는 이 응답을 앱이 대신 받아 HTML 을 고쳤지만, v2.3.4 에서 그 방식을 걷어 냈습니다.
     * 지금은 문서가 시작되는 0ms 에 거는 스크립트가 광고 정보를 지우며, 이 함수는 앱의 여기저기서
     * "유튜브 재생 페이지인가"를 가리는 규칙으로 남아 있습니다. 영상·목록·이미지 요청은 건드리지 않습니다.
     */
    fun isYouTubePageDocument(rawUrl: String): Boolean {
        if (rawUrl.isEmpty()) return false
        val lower = rawUrl.lowercase()
        if (!lower.startsWith("http")) return false
        val host = hostOf(lower)
        if (!isYouTubeHost(host)) return false
        // 임베드·플레이어 주소는 화면이 다르므로 재생 페이지와 쇼츠만 넘습니다.
        val path = pathOf(lower)
        if (path.startsWith("/watch")) return true
        if (path.startsWith("/shorts/")) return true
        return false
    }

    /**
     * yadongkorea21.com 계열 사이트의 자체 광고 (v1.5.0).
     *
     * 이 사이트는 같은 출처의 /live/ads.json 을 받아 배너·팝업을 그리고, 배너 그림은
     * /live-ads/ 아래에서 가져옵니다. 목록을 빈 배열로 돌려주면 페이지는 정상적으로 그려지면서
     * 광고만 사라집니다. 영상 재생(/embed/frame, api.ydydapi1.com)은 건드리지 않습니다.
     */
    fun isYadongHost(url: String): Boolean {
        return hostOf(url.lowercase()).contains("yadongkorea")
    }

    fun isYadongAdsJson(url: String): Boolean {
        if (!isYadongHost(url)) return false
        return pathOf(url.lowercase()).endsWith("/live/ads.json")
    }

    fun isYadongAdAsset(url: String): Boolean {
        if (!isYadongHost(url)) return false
        return pathOf(url.lowercase()).contains("/live-ads/")
    }

    /**
     * tvmon1.com 系 (티비몬) (v1.6.0).
     *
     * 이 사이트는 글 안에 여러 개의 광고 배너를 끼워 넣습니다. 요청 자체를 막으면 화면이
     * 비어 버리므로, 페이지는 그대로 두고 배너 칸만 CSS 로 숨깁니다(Scripts.tvmonCss).
     * 영상 재생 영역(video / embed / bunny-video)은 건드리지 않습니다.
     */
    fun isTvmonHost(url: String): Boolean {
        if (url.isEmpty()) return false
        val host = hostOf(url.lowercase())
        if (host.isEmpty()) return false
        return host.contains("tvmon")
    }

    /**
     * 검색엔진 페이지 (v1.6.0). 여기서 링크를 눌러 다른 사이트로 가는 것은 정상 동작이라
     * "이동하시겠습니까?" 확인창을 띄우지 않습니다.
     */
    private val SEARCH_ENGINE_HOSTS = arrayListOf(
        "google.com",
        "google.co.kr",
        "google.co.jp",
        "naver.com",
        "daum.net",
        "bing.com",
        "duckduckgo.com",
        "yahoo.com",
        "nate.com",
        "zum.com"
    )

    fun isSearchEngineHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        if (h.isEmpty()) return false
        for (engine in SEARCH_ENGINE_HOSTS) {
            if (h == engine || h.endsWith("." + engine)) return true
        }
        return false
    }

    /** True for a link-shortener / ad-gateway hop (clk.sh/full?api=...&url=...). */
    fun isAdGateway(rawUrl: String): Boolean {
        if (rawUrl.isEmpty()) return false
        val lower = rawUrl.lowercase()
        if (!lower.startsWith("http")) return false
        val host = hostOf(lower)
        if (host.isNotEmpty() && hostMatch(host, AD_GATEWAY_HOSTS)) return true
        // Any adlinkfly "full page" wrapper, whatever host it sits on.
        return lower.contains("/full?") && lower.contains("url=") && lower.contains("api=")
    }

    /** Raw gateway host names joined with '|' for the injected page script. */
    fun gatewayHostList(): String = AD_GATEWAY_HOSTS.joinToString("|")

    fun isCleanFileHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        if (h.isEmpty()) return false
        if (CLEAN_FILE_HOSTS.contains(h)) return true
        for (good in CLEAN_FILE_HOSTS) {
            if (h.endsWith("." + good)) return true
        }
        return false
    }

    /**
     * Digs the real address out of a gateway link. clk.sh stores it as
     * btoa(encodeURIComponent(url)) in a `url` parameter, so try plain, percent-decoded
     * and base64 (then percent-decoded) readings of it.
     */
    fun unwrapGateway(rawUrl: String): String? {
        val uri = try {
            URI(rawUrl)
        } catch (t: Throwable) {
            return null
        }
        val query = uri.rawQuery ?: return null
        val keys = arrayOf("url", "u", "target", "dest", "to", "link")
        for (pair in query.split('&')) {
            val split = pair.indexOf('=')
            if (split <= 0) continue
            val key = pair.substring(0, split).lowercase()
            if (!keys.contains(key)) continue
            val decoded = decodeTarget(pair.substring(split + 1)) ?: continue
            return decoded
        }
        return null
    }

    private fun decodeTarget(rawValue: String): String? {
        // A base64 '+' arrives as a space when the site did not percent-encode it.
        val value = rawValue.replace(' ', '+').trim()
        if (value.isEmpty()) return null
        // Gateways nest these differently (plain, %-encoded, base64 of either), so peel the
        // layers one at a time and stop as soon as a real address comes out.
        val queue = ArrayDeque<String>()
        val seen = HashSet<String>()
        queue.add(value)
        var hops = 0
        while (queue.isNotEmpty() && hops < 8) {
            val current = queue.removeFirst().trim()
            hops++
            if (current.isEmpty() || !seen.add(current)) continue
            if (current.startsWith("http://") || current.startsWith("https://")) return current
            val percent = percentDecode(current)
            if (percent != current) queue.add(percent)
            val base64 = decodeBase64(current)
            if (base64 != null && base64.isNotBlank()) queue.add(base64)
        }
        return null
    }

    private fun percentDecode(value: String): String {
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (t: Throwable) {
            value
        }
    }

    private fun decodeBase64(value: String): String? {
        val cleaned = value.trim()
        if (cleaned.length < 8) return null
        return try {
            val bytes = Base64.decode(cleaned, Base64.DEFAULT)
            if (bytes.isEmpty()) null else String(bytes, Charsets.UTF_8)
        } catch (t: Throwable) {
            null
        }
    }

    private fun hostMatch(host: String): Boolean = hostMatch(host, BLOCKED_HOSTS)

    private fun hostMatch(host: String, list: Collection<String>): Boolean {
        if (list.contains(host)) return true
        for (bad in list) {
            if (host.endsWith("." + bad)) return true
        }
        return false
    }

    private fun hostOf(url: String): String {
        return try {
            val h = URI(url).host ?: ""
            if (h.startsWith("www.")) h.substring(4) else h
        } catch (t: Throwable) {
            ""
        }
    }

    private fun pathOf(url: String): String {
        return try {
            URI(url).rawPath ?: ""
        } catch (t: Throwable) {
            ""
        }
    }

    /**
     * Rough registrable domain so example.co.kr and news.example.co.kr count as one site.
     * Good enough for a redirect guard; it is not a full public-suffix list.
     */
    fun rootDomain(host: String): String {
        val h = host.lowercase().removePrefix("www.")
        if (h.isEmpty()) return h
        if (h == "localhost" || !h.contains('.')) return h
        val parts = h.split('.')
        if (parts.size <= 2) return h
        val lastTwo = parts.takeLast(2).joinToString(".")
        if (TWO_LEVEL_SUFFIXES.contains(lastTwo)) {
            return parts.takeLast(3).joinToString(".")
        }
        return lastTwo
    }

    fun hostOfUrl(url: String): String = hostOf(url.lowercase())
}
