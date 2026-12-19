package com.example.engine

/**
 * Lista leve de domínios e caminhos conhecidos de publicidade e rastreadores
 * bloqueados diretamente na camada de rede da WebView (shouldInterceptRequest)
 * antes mesmo de consumirem banda ou renderizarem propagandas.
 */
object AdBlockHosts {

    private val BLOCKED_HOST_SUFFIXES = setOf(
        "doubleclick.net",
        "ad.doubleclick.net",
        "cm.g.doubleclick.net",
        "stats.g.doubleclick.net",
        "googleads.g.doubleclick.net",
        "securepubads.g.doubleclick.net",
        "googlesyndication.com",
        "tpc.googlesyndication.com",
        "pagead2.googlesyndication.com",
        "googleadservices.com",
        "partner.googleadservices.com",
        "adservice.google.com",
        "adservice.google.com.br",
        "adsensecustomsearchads.com",
        "fundingchoicesmessages.google.com",
        "imasdk.googleapis.com",
        "ads.youtube.com",
        "ads.tiktok.com",
        "ads-api.tiktok.com",
        "analytics.tiktok.com",
        "business-api.tiktok.com",
        "an.facebook.com",
        "pixel.facebook.com",
        "ads-api.twitter.com",
        "ads-twitter.com",
        "static.ads-twitter.com",
        "advertising.x.com",
        "ads.uol.com.br",
        "tm.jsuol.com.br",
        "taboola.com",
        "outbrain.com",
        "revcontent.com",
        "zemanta.com",
        "teads.tv",
        "smartadserver.com",
        "adroll.com",
        "adsrvr.org",
        "mediavine.com",
        "ezoic.net",
        "adthrive.com",
        "raptive.com",
        "propellerads.com",
        "adnxs.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "moatads.com",
        "scorecardresearch.com",
        "amazon-adsystem.com",
        "adsafeprotected.com",
        "unityads.unity3d.com",
        "applovin.com",
        "admob.com",
        "media.net",
        "openx.net",
        "casalemedia.com",
        "mgid.com",
        "popads.net",
        "exoclick.com",
    )

    private val BLOCKED_URL_FRAGMENTS = listOf(
        "/adsbygoogle.js",
        "/show_ads.js",
        "/gpt.js",
        "/pubads_impl",
        "/pagead/",
        "/ads/measurement",
        "/api/stats/ads",
        "/ptracking?",
        "/youtubei/v1/player/ad_break",
        "/get_midroll_info",
        "/ads/impression",
        "/promoted_content",
        "/paid_partnership",
        "utm_medium=paid",
        "sponsored=1",
        "ad_type=",
    )

    fun isAdRequest(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false

        val hostStart = lower.indexOf("://") + 3
        val hostEnd = lower.indexOfAny(charArrayOf('/', '?', '#'), hostStart).let {
            if (it == -1) lower.length else it
        }
        val host = lower.substring(hostStart, hostEnd).substringBefore(':')

        for (blocked in BLOCKED_HOST_SUFFIXES) {
            if (host == blocked || host.endsWith(".$blocked")) return true
        }
        for (fragment in BLOCKED_URL_FRAGMENTS) {
            if (lower.contains(fragment)) return true
        }
        return false
    }
}
