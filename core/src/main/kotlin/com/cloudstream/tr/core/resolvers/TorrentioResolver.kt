package com.cloudstream.tr.core.resolvers

import com.cloudstream.tr.core.diagnostics.DiagnosticCategory
import com.cloudstream.tr.core.diagnostics.DiagnosticLogger
import com.cloudstream.tr.core.diagnostics.DiagnosticStage
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException

data class TorrentioResponse(
    @param:JsonProperty("streams") val streams: List<TorrentioStream>? = null
)

data class TorrentioBehaviorHints(
    @param:JsonProperty("filename") val filename: String? = null,
    @param:JsonProperty("bingeGroup") val bingeGroup: String? = null
)

data class TorrentioStream(
    @param:JsonProperty("name") val name: String? = null,
    @param:JsonProperty("title") val title: String? = null,
    @param:JsonProperty("infoHash") val infoHash: String? = null,
    @param:JsonProperty("fileIdx") val fileIdx: Int? = null,
    @param:JsonProperty("behaviorHints") val behaviorHints: TorrentioBehaviorHints? = null,
    @param:JsonProperty("url") val url: String? = null,
    @param:JsonProperty("sources") val sources: List<String>? = null
)

data class TorrentioLookupEvidence(
    val links: List<ExtractorLink>,
    /** True only when Torrentio successfully returned an explicitly empty streams array. */
    val authoritativeEmpty: Boolean = false
)

object TorrentioResolver {
    internal fun keepTopThreePerQuality(links: List<ExtractorLink>): List<ExtractorLink> {
        val qualityCounts = mutableMapOf<Int, Int>()
        return links.filter { link ->
            val count = qualityCounts.getOrDefault(link.quality, 0)
            if (count >= 3) {
                false
            } else {
                qualityCounts[link.quality] = count + 1
                true
            }
        }
    }

    internal fun qualityOf(vararg descriptions: String?): Int {
        for (description in descriptions) {
            val match = Regex("""\b(4K|[0-9]{3,4}p)\b""", RegexOption.IGNORE_CASE)
                .find(description.orEmpty()) ?: continue
            return if (match.value.equals("4K", ignoreCase = true)) 2160
            else match.value.dropLast(1).toIntOrNull() ?: Qualities.Unknown.value
        }
        return Qualities.Unknown.value
    }

    /** Unknown seed count is not zero peers. */
    internal fun reportedSeeds(title: String): Int? {
        val value = Regex("""(?:\uD83D\uDC64|\uD83D\uDC65|\bseeds?\s*[:=]?)\s*([0-9][0-9,]*)""", RegexOption.IGNORE_CASE)
            .find(title)?.groupValues?.get(1)
            ?: Regex("""([0-9][0-9,]*)\s+seeds?\b""", RegexOption.IGNORE_CASE)
                .find(title)?.groupValues?.get(1)
        return value?.replace(",", "")?.toIntOrNull()
    }

    internal fun seedCount(title: String): Int = reportedSeeds(title) ?: 0

    suspend fun resolve(imdbId: String, isMovie: Boolean, season: Int? = null, episode: Int? = null): List<ExtractorLink> =
        resolveWithEvidence(imdbId, isMovie, season, episode).links

    internal fun parseSizeGb(text: String): Double? {
        val sizeMatch = Regex("""\b(\d+(?:\.\d+)?)\s*([GgMm][Bb])\b""").find(text) ?: return null
        val number = sizeMatch.groupValues[1].toDoubleOrNull() ?: return null
        return if (sizeMatch.groupValues[2].equals("MB", ignoreCase = true)) number / 1024.0 else number
    }

    internal fun buildTorrentioUrl(imdbId: String, isMovie: Boolean, season: Int?, episode: Int?, debridPrefix: String?): String {
        val type = if (isMovie) "movie" else "series"
        val idPath = if (isMovie) imdbId else "$imdbId:$season:$episode"
        // In P2P mode (no debrid), sort by seeders so fast-starting streams appear instead of dead 60GB REMUXes.
        val sortMode = if (debridPrefix != null) "quality" else "seeders"
        val options = "qualityfilter=scr,cam|sort=$sortMode|limit=30"
        val prefix = debridPrefix?.let { "$it|" } ?: ""
        return "https://torrentio.strem.fun/$prefix$options/stream/$type/$idPath.json"
    }

    /** Distinguish authoritative empty results from timeout, parse, and network failures. */
    suspend fun resolveWithEvidence(imdbId: String, isMovie: Boolean, season: Int? = null, episode: Int? = null): TorrentioLookupEvidence {
        if (!Regex("tt[0-9]+").matches(imdbId)) return TorrentioLookupEvidence(emptyList())
        if (!isMovie && (season == null || episode == null)) return TorrentioLookupEvidence(emptyList())
        val debridPrefix = DebridConfig.getActiveDebridPrefix()
        val url = buildTorrentioUrl(imdbId, isMovie, season, episode, debridPrefix)
        val hasDebrid = debridPrefix != null

        try {
            val response = app.get(url, timeout = 10).parsedSafe<TorrentioResponse>()
            return parseStreamEvidence(response, hasDebrid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLogger.log(
                provider = "Torrentio", stage = DiagnosticStage.LOAD,
                category = DiagnosticCategory.NETWORK,
                message = "Torrentio request failed (${e.javaClass.simpleName})"
            )
            return TorrentioLookupEvidence(emptyList())
        }
    }

    internal suspend fun parseStreamEvidence(
        response: TorrentioResponse?,
        hasDebrid: Boolean,
        sourceName: String = "Torrentio",
        displayPrefix: String = "Torrentio • "
    ): TorrentioLookupEvidence {
        val streams = response?.streams ?: return TorrentioLookupEvidence(emptyList())
        return TorrentioLookupEvidence(
            mapStreams(streams, hasDebrid, sourceName, displayPrefix),
            authoritativeEmpty = streams.isEmpty()
        )
    }

    internal suspend fun mapStreams(
        streams: List<TorrentioStream>,
        hasDebrid: Boolean,
        sourceName: String = "Torrentio",
        displayPrefix: String = "Torrentio • "
    ): List<ExtractorLink> {
        return streams.mapNotNull { stream ->
            val rawTitle = stream.title ?: stream.name ?: "Unknown"

            // Filter out CAM/TS/SCR if any slipped through
            if (Regex("""\b(CAM|HDCAM|TELESYNC|TS|SCR)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle)) {
                return@mapNotNull null
            }

            // Filter out Matroska releases known to use zlib-compressed subtitle tracks, crashing Android ExoPlayer (3001)
            if (Regex("""\b(QxR|UTR|Tigole|Joy|Vyndros)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle)) {
                return@mapNotNull null
            }

            val seedCount = reportedSeeds(rawTitle)
            val isDirectUrl = stream.url?.let { it.startsWith("https://", true) || it.startsWith("http://", true) } == true
            val isP2p = !hasDebrid && !isDirectUrl
            val effectiveMinSeeds = if (isP2p) DebridConfig.minSeeds else 0
            if (seedCount != null && seedCount < effectiveMinSeeds) return@mapNotNull null

            val sizeMatch = Regex("""\b(\d+(?:\.\d+)?\s*[GgMm]B)\b""").find(rawTitle)
            val size = sizeMatch?.groupValues?.get(1) ?: ""

            if (isP2p && DebridConfig.maxTorrentSizeGb > 0 && size.isNotBlank()) {
                val sizeGb = if (size.contains("MB", ignoreCase = true)) {
                    (size.replace(Regex("""[^\d\.]"""), "").toDoubleOrNull() ?: 0.0) / 1024.0
                } else {
                    size.replace(Regex("""[^\d\.]"""), "").toDoubleOrNull() ?: 0.0
                }
                if (sizeGb > DebridConfig.maxTorrentSizeGb) return@mapNotNull null
            }

            val mappedQuality = qualityOf(stream.title, stream.behaviorHints?.filename, stream.name)
            val resolution = if (mappedQuality == Qualities.Unknown.value) "Unknown" else "${mappedQuality}p"

            val isRemux = rawTitle.contains("REMUX", ignoreCase = true)
            val isDV = Regex("""(?i)(?:\bDV\b|\bDOVI\b|\bDolby[ ._-]?Vision\b)""").containsMatchIn(rawTitle)
            val isHDR10Plus = rawTitle.contains("HDR10+", ignoreCase = true)
            val isHDR = rawTitle.contains("HDR", ignoreCase = true) && !isHDR10Plus

            // Without Debrid, drop P2P REMUX (stalls/timeouts) and pure DV-only releases (ExoPlayer 4001).
            if (isP2p) {
                if (isRemux) return@mapNotNull null
                if (isDV && !isHDR && !isHDR10Plus) return@mapNotNull null
            }
            val isTrueHD = rawTitle.contains("TrueHD", ignoreCase = true)
            val isDtsHdMa = rawTitle.contains("DTS-HD MA", ignoreCase = true) || rawTitle.contains("DTS-HD", ignoreCase = true)
            val isAtmos = rawTitle.contains("Atmos", ignoreCase = true)
            val is71 = rawTitle.contains("7.1")
            val is51 = rawTitle.contains("5.1") || rawTitle.contains("DD")

            var tags = ""
            if (isRemux) tags += " [REMUX]"
            if (isDV && (isHDR || isHDR10Plus)) tags += " [DV/HDR]"
            else if (isDV) tags += " [DV] [Dolby Vision]" + (if (!hasDebrid) " ⚠️(Just Player)" else "")
            if (isHDR10Plus && !isDV) tags += " [HDR10+]"
            else if (isHDR && !isDV) tags += " [HDR]"

            if (isTrueHD && isAtmos && is71) tags += " [TrueHD Atmos 7.1]"
            else if (isDtsHdMa && is71) tags += " [DTS-HD MA 7.1]"
            else if (isAtmos && is71) tags += " [Dolby Atmos 7.1]"
            else if (isAtmos) tags += " [Dolby Atmos]"
            else if (is71) tags += " [7.1]"
            else if (is51) tags += " [5.1]"

            val seedStr = if (seedCount == null) " (seeds unknown)" else " ($seedCount seeds)"
            val prefixStr = if (hasDebrid) "🚀 Debrid " else displayPrefix
            val displayName = "$prefixStr$resolution$tags ${if (size.isNotBlank()) "[$size] " else ""}$seedStr".trim()

            if (isDirectUrl) {
                val directUrl = stream.url
                return@mapNotNull com.lagradost.cloudstream3.utils.newExtractorLink(
                    source = sourceName,
                    name = displayName,
                    url = directUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.quality = mappedQuality
                }
            }

            val hash = stream.infoHash?.takeIf { TorrentTrackers.isValidHash(it) } ?: return@mapNotNull null
            val rawFirstLine = rawTitle.lines().firstOrNull()?.trim() ?: "Torrent"
            val sanitizedTitle = rawFirstLine.replace(Regex("""[^\w\s\.\-\(\)\[\]]"""), "").trim().ifBlank { "Torrent" }
            val cleanTitle = stream.behaviorHints?.filename?.takeIf { it.isNotBlank() } ?: sanitizedTitle
            val encodedTitle = URLEncoder.encode(cleanTitle, "UTF-8")

            // Torrentio omits fileIdx (null) for single-file torrents/movies; default to 0.
            // Negative indices indicate invalid or unselectable files.
            val rawFileIndex = stream.fileIdx
            if (rawFileIndex != null && rawFileIndex < 0) {
                DiagnosticLogger.log(
                    provider = sourceName, stage = DiagnosticStage.EXTRACTOR,
                    category = DiagnosticCategory.SOURCE_DISCOVERY,
                    message = "Torrent candidate skipped: file index invalid ($rawFileIndex)"
                )
                return@mapNotNull null
            }
            val fileIndex = rawFileIndex ?: 0
            val magnetUrl = "magnet:?xt=urn:btih:$hash&dn=$encodedTitle&index=$fileIndex${TorrentTrackers.magnetParams(stream.sources.orEmpty())}"

            com.lagradost.cloudstream3.utils.newExtractorLink(
                source = sourceName,
                name = displayName,
                url = magnetUrl,
                type = ExtractorLinkType.MAGNET
            ) {
                this.quality = mappedQuality
            }
        }
    }
}
