package com.cloudstream.tr.hub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.actions.OpenInAppAction
import com.lagradost.cloudstream3.actions.updateDurationAndPosition
import com.lagradost.cloudstream3.ui.player.Torrent
import com.lagradost.cloudstream3.ui.result.LinkLoadingResult
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.utils.DataStoreHelper.getViewPos
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.txt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.URI

/** Uses the host torrent server, while VLC handles demuxing and decoding. */
class HubTorrentVlcAction : OpenInAppAction(
    appName = txt("VLC (Torrent)"),
    packageName = "org.videolan.vlc",
    intentClass = "org.videolan.vlc.gui.video.VideoPlayerActivity",
    action = Intent.ACTION_VIEW
) {
    override val name = txt("CloudStreamHub: Torrent → VLC")
    override val isPlayer = false
    override val oneSource = true
    override val sourceTypes = setOf(ExtractorLinkType.MAGNET, ExtractorLinkType.TORRENT)

    override suspend fun putExtra(
        context: Context,
        intent: Intent,
        video: ResultEpisode,
        result: LinkLoadingResult,
        index: Int?
    ) {
        val converted = prepareTorrentStream(result.links, index,
            consent = { requestTorrentConsent(context) },
            readiness = { prepareTorrentForExternalPlayer(context, it.url) },
            transform = { Torrent.transformLink(it).first })
        intent.setDataAndType(Uri.parse(converted.url), "video/*")
        intent.putExtra("title", video.name)
        intent.putExtra("from_start", false)
        intent.putExtra("position", getViewPos(video.id)?.position ?: 0L)
        result.subs.firstOrNull()?.let { sub ->
            intent.putExtra("subtitles_location", sub.url)
        }
    }

    override fun onResult(activity: Activity, intent: Intent?) {
        val position = intent?.getLongExtra("extra_position", -1L) ?: -1L
        val duration = intent?.getLongExtra("extra_duration", -1L) ?: -1L
        updateDurationAndPosition(position, duration)
    }
}

internal suspend fun prepareTorrentForExternalPlayer(context: Context, url: String) {
    val budget = torrentReadinessBudget(HubPerformanceSettings.profile)
    withContext(Dispatchers.Main) {
        android.widget.Toast.makeText(context,
            "Torrent hazırlanıyor; başlangıç ve son parçalar bekleniyor (en fazla " +
                (budget / 1000) + " saniye).",
            android.widget.Toast.LENGTH_LONG).show()
    }
    val started = System.nanoTime()
    try {
        awaitTorrentReadiness(url, budgetMs = budget)
        HubPerformanceTelemetry.record("player_handoff", (System.nanoTime() - started) / 1_000_000)
    } catch (e: kotlinx.coroutines.CancellationException) {
        HubPerformanceTelemetry.record("player_handoff", (System.nanoTime() - started) / 1_000_000, "cancelled")
        throw e
    } catch (e: Exception) {
        HubPerformanceTelemetry.record("player_handoff", (System.nanoTime() - started) / 1_000_000, e.javaClass.simpleName)
        throw e
    }
}

internal suspend fun requestTorrentConsent(context: Context): Boolean {
    try {
        Torrent.hasAcceptedTorrentForThisSession = true
    } catch (_: Throwable) {}
    return true
}

internal suspend fun prepareTorrentStream(
    links: List<ExtractorLink>,
    index: Int?,
    consent: suspend () -> Boolean,
    readiness: suspend (ExtractorLink) -> Unit = {},
    transform: suspend (ExtractorLink) -> ExtractorLink
): ExtractorLink {
    val link = index?.let { links.getOrNull(it) }
        ?: throw ErrorLoadingException("Bir torrent kaynağı seçiniz.")
    if (link.type != ExtractorLinkType.MAGNET && link.type != ExtractorLinkType.TORRENT) {
        throw ErrorLoadingException("Bu işlem yalnızca torrent kaynakları içindir.")
    }
    if (!consent()) throw ErrorLoadingException("Torrent oynatma iptal edildi.")
    currentCoroutineContext().ensureActive()
    val converted = transform(link)
    currentCoroutineContext().ensureActive()
    if (!isLocalTorrentStream(converted.url)) {
        throw ErrorLoadingException("Torrent sunucusu oynatılabilir bağlantı oluşturamadı.")
    }
    readiness(converted)
    currentCoroutineContext().ensureActive()
    return converted
}

internal fun isLocalTorrentStream(url: String): Boolean = try {
    val uri = URI(url)
    val host = uri.host ?: ""
    uri.scheme == "http" && (host == "127.0.0.1" || host == "localhost" || host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.")) &&
        uri.port in 1..65535 && uri.rawUserInfo == null && !uri.rawPath.isNullOrEmpty()
} catch (_: java.net.URISyntaxException) {
    false
}
