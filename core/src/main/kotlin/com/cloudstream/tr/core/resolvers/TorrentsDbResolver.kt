package com.cloudstream.tr.core.resolvers

import com.cloudstream.tr.core.diagnostics.DiagnosticCategory
import com.cloudstream.tr.core.diagnostics.DiagnosticLogger
import com.cloudstream.tr.core.diagnostics.DiagnosticStage
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.CancellationException

/**
 * Backup and parallel Stremio-protocol torrent indexer (TorrentsDB).
 * Reuses TorrentioResolver's stream parsing, seed/size filtering, and magnet construction.
 */
object TorrentsDbResolver {
    private const val BASE_URL = "https://torrentsdb.com"

    suspend fun resolve(
        imdbId: String,
        isMovie: Boolean,
        season: Int? = null,
        episode: Int? = null
    ): List<ExtractorLink> = resolveWithEvidence(imdbId, isMovie, season, episode).links

    suspend fun resolveWithEvidence(
        imdbId: String,
        isMovie: Boolean,
        season: Int? = null,
        episode: Int? = null
    ): TorrentioLookupEvidence {
        if (!Regex("tt[0-9]+").matches(imdbId)) return TorrentioLookupEvidence(emptyList())
        if (!isMovie && (season == null || episode == null)) return TorrentioLookupEvidence(emptyList())
        val type = if (isMovie) "movie" else "series"
        val idPath = if (isMovie) imdbId else "$imdbId:$season:$episode"
        val url = "$BASE_URL/stream/$type/$idPath.json"

        return try {
            val response = app.get(url, timeout = 9).parsedSafe<TorrentioResponse>()
            TorrentioResolver.parseStreamEvidence(
                response = response,
                hasDebrid = false,
                sourceName = "TorrentsDB",
                displayPrefix = "TorrentsDB • "
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLogger.log(
                provider = "TorrentsDB",
                stage = DiagnosticStage.LOAD,
                category = DiagnosticCategory.NETWORK,
                message = "TorrentsDB request failed (${e.javaClass.simpleName})"
            )
            TorrentioLookupEvidence(emptyList())
        }
    }
}
