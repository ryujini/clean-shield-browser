package com.ryujini.cleanshieldbrowser

import java.net.URI

/**
 * Curated ad / tracker / popunder blocklist plus light URL path heuristics.
 *
 * The point is to keep ordinary news, blog and OTT pages working while cutting the
 * malvertising redirect chain the user complained about ("링크를 누르면 광고 페이지로
 * 너무 많이 넘어가거든").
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
        "clickaine.com",
        "adcash.com",
        "bidvertiser.com",
        "adspyglass.com",
        "clickberry.tv",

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

    fun isBlocked(rawUrl: String, enabled: Boolean): Boolean {
        if (!enabled) return false
        return isAdUrl(rawUrl)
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

    private fun hostMatch(host: String): Boolean {
        if (BLOCKED_HOSTS.contains(host)) return true
        for (bad in BLOCKED_HOSTS) {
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
