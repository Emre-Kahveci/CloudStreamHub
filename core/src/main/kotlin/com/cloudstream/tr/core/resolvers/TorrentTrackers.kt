package com.cloudstream.tr.core.resolvers

import java.net.URLEncoder

object TorrentTrackers {
    val list = listOf(
        // Fast, high-availability UDP trackers (ngosang trackers_best)
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.tiny-vps.com:6969/announce",
        "udp://tracker.qu.ax:6969/announce",
        "udp://open.tracker.cl:1337/announce",

        // High-availability HTTP/HTTPS trackers (fallback when ISP throttles UDP)
        "https://tracker.tamersunion.org:443/announce",
        "http://tracker.dler.org:6969/announce",
        "http://tracker.renfei.net:8080/announce",

        // Active WebTorrent WebSocket tracker
        "wss://tracker.openwebtorrent.com"
    )

    internal fun isValidHash(hash: String): Boolean =
        Regex("[a-fA-F0-9]{40}|[a-zA-Z2-7]{32}").matches(hash)

    fun magnetParams(sources: List<String> = emptyList()): String {
        val trackers = (sources.map { it.removePrefix("tracker:").trim() } + list)
            .filter { tracker ->
                try {
                    val uri = java.net.URI(tracker)
                    uri.scheme?.lowercase() in setOf("udp", "http", "https", "ws", "wss") &&
                        !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawFragment == null
                } catch (_: Exception) {
                    false
                }
            }.distinct()
        return trackers.joinToString("") { "&tr=" + URLEncoder.encode(it, "UTF-8") }
    }

    val asMagnetParam: String by lazy { magnetParams() }
}
