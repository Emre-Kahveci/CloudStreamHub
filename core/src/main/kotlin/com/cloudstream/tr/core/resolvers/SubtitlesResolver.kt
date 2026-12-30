package com.cloudstream.tr.core.resolvers

import com.cloudstream.tr.core.diagnostics.DiagnosticCategory
import com.cloudstream.tr.core.diagnostics.DiagnosticLogger
import com.cloudstream.tr.core.diagnostics.DiagnosticStage
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newSubtitleFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URLEncoder

@JsonIgnoreProperties(ignoreUnknown = true)
data class OpenSubtitlesResponse(
    @JsonProperty("subtitles") val subtitles: List<OpenSubtitleItem>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class OpenSubtitleItem(
    @JsonProperty("id") val id: String? = null,
    @JsonProperty("url") val url: String? = null,
    @JsonProperty("lang") val lang: String? = null,
    @JsonProperty("format") val format: String? = null,
    @JsonProperty("label") val label: String? = null,
    @JsonProperty("subtitleFileName") val subtitleFileName: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class OpenSubtitlesRestItem(
    @JsonProperty("IDSubtitleFile") val idSubtitleFile: String? = null,
    @JsonProperty("SubFileName") val subFileName: String? = null,
    @JsonProperty("SubDownloadLink") val subDownloadLink: String? = null,
    @JsonProperty("SubDownloadsCnt") val subDownloadsCnt: String? = null,
    @JsonProperty("SubFormat") val subFormat: String? = null,
    @JsonProperty("ISO639") val iso639: String? = null,
    @JsonProperty("SubRating") val subRating: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class CinemetaResponse(
    @JsonProperty("metas") val metas: List<CinemetaMeta>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class CinemetaMeta(
    @JsonProperty("id") val id: String? = null,
    @JsonProperty("imdb_id") val imdbId: String? = null,
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("year") val year: String? = null,
    @JsonProperty("releaseInfo") val releaseInfo: String? = null
) {
    val effectiveId: String? get() = imdbId ?: id
    val effectiveYear: String? get() = year ?: releaseInfo
}

internal data class SubtitleCandidate(
    val url: String,
    val source: String,
    val fileName: String,
    val downloads: Int = 0,
    val isUtf8: Boolean = false
)

object SubtitlesResolver {
    private const val OPENSUBTITLES_V3_BASE = "https://opensubtitles-v3.strem.io/subtitles"
    // Base64URL({"languages":["tr"]}) -> keyless multi-source aggregator (YIFY, OpenSubtitles, SubDL, SubSource)
    private const val SUBSENSE_TR_BASE = "https://subsense.nepiraw.com/eyJsYW5ndWFnZXMiOlsidHIiXX0/subtitles"
    private const val OPENSUBTITLES_REST_BASE = "https://rest.opensubtitles.org/search"
    private const val MAX_SUBTITLES_EMITTED = 12

    private val mapper by lazy {
        jacksonObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
    }

    internal fun isTurkishLanguage(lang: String?): Boolean {
        val normalized = lang?.trim()?.lowercase() ?: return false
        return normalized == "tur" || normalized == "tr" || normalized == "turkish" || normalized == "tr-tr"
    }

    internal fun normalizeSubtitleUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return null
        }
        // Reject known error placeholder URLs returned by misconfigured addons
        if (trimmed.contains("invalid-addon-config", ignoreCase = true) ||
            trimmed.contains("error-subtitle", ignoreCase = true)
        ) {
            return null
        }
        // OpenSubtitles REST returns .gz download links; stripping .gz serves raw .srt directly
        val unzipped = if (trimmed.endsWith(".gz", ignoreCase = true)) {
            trimmed.dropLast(3)
        } else {
            trimmed
        }
        // ExoPlayer detects subtitle parser reliably when URL ends with .srt or .vtt
        return when {
            unzipped.endsWith(".srt", ignoreCase = true) || unzipped.endsWith(".vtt", ignoreCase = true) -> unzipped
            unzipped.contains("?") -> "$unzipped&format=.srt"
            unzipped.contains("subsense.nepiraw.com") -> "$unzipped?format=.srt"
            else -> "$unzipped.srt"
        }
    }

    internal fun parseOpenSubtitlesRestJson(body: String): List<SubtitleCandidate> {
        if (!body.trimStart().startsWith("[")) return emptyList()
        val items = try {
            mapper.readValue<List<OpenSubtitlesRestItem>>(body)
        } catch (e: Exception) {
            DiagnosticLogger.log(
                provider = "SubtitlesResolver",
                stage = DiagnosticStage.LOAD,
                category = DiagnosticCategory.SUBTITLE,
                message = "Failed to parse OpenSubtitles REST response (${e.javaClass.simpleName})"
            )
            return emptyList()
        }
        return items
            .filter { item ->
                val fmt = item.subFormat?.lowercase()
                (fmt == null || fmt == "srt" || fmt == "vtt") &&
                    (item.iso639 == null || isTurkishLanguage(item.iso639))
            }
            .mapNotNull { item ->
                val rawUrl = item.subDownloadLink?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val finalUrl = normalizeSubtitleUrl(rawUrl) ?: return@mapNotNull null
                val downloads = item.subDownloadsCnt?.toIntOrNull() ?: 0
                SubtitleCandidate(
                    url = finalUrl,
                    source = "OpenSubtitles",
                    fileName = item.subFileName.orEmpty(),
                    downloads = downloads,
                    isUtf8 = false
                )
            }
            .sortedByDescending { it.downloads }
            .take(6)
    }

    internal fun parseStremioSubtitles(
        response: OpenSubtitlesResponse?,
        sourceName: String,
        preferUtf8: Boolean
    ): List<SubtitleCandidate> {
        val items = response?.subtitles ?: return emptyList()
        return items
            .filter { isTurkishLanguage(it.lang) }
            .mapNotNull { sub ->
                val rawUrl = sub.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val finalUrl = normalizeSubtitleUrl(rawUrl) ?: return@mapNotNull null
                val metaName = listOfNotNull(sub.subtitleFileName, sub.label, sub.id)
                    .joinToString(" ")
                    .trim()
                SubtitleCandidate(
                    url = finalUrl,
                    source = sourceName,
                    fileName = metaName,
                    downloads = 0,
                    isUtf8 = preferUtf8 || rawUrl.contains("utf8", ignoreCase = true)
                )
            }
            .take(6)
    }

    internal fun formatLabel(candidate: SubtitleCandidate, index: Int, title: String?): String {
        if (index == 1) return "Turkish"
        val haystack = "${title.orEmpty()} ${candidate.fileName}"
        val releaseTag = when {
            haystack.contains("bluray", ignoreCase = true) || haystack.contains("bdrip", ignoreCase = true) -> "BluRay"
            haystack.contains("web-dl", ignoreCase = true) || haystack.contains("webdl", ignoreCase = true) || haystack.contains("webrip", ignoreCase = true) -> "WEB-DL"
            haystack.contains("yts", ignoreCase = true) || haystack.contains("yify", ignoreCase = true) -> "YTS"
            haystack.contains("remux", ignoreCase = true) -> "REMUX"
            else -> null
        }
        return when {
            releaseTag != null -> "Turkish (${candidate.source} • $releaseTag)"
            else -> "Turkish (${candidate.source} #$index)"
        }
    }

    internal fun rankAndDeduplicate(candidates: List<SubtitleCandidate>): List<SubtitleCandidate> {
        val seenUrls = mutableSetOf<String>()
        return candidates
            .sortedWith(
                compareByDescending<SubtitleCandidate> { it.isUtf8 }
                    .thenByDescending { it.downloads }
                    .thenBy { it.source }
            )
            .filter { seenUrls.add(it.url) }
            .take(MAX_SUBTITLES_EMITTED)
    }

    suspend fun resolveImdbId(title: String, year: Int? = null, isMovie: Boolean = true): String? {
        // Strip parenthetical text like (İrlandalı) or (1989) to prevent search failure in Cinemeta
        val baseTitle = title.replace(Regex("""\([^)]*\)"""), "").trim()
        val cleanTitle = (if (baseTitle.isNotBlank()) baseTitle else title)
            .replace(Regex("""[^\w\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleanTitle.isBlank()) return null

        val type = if (isMovie) "movie" else "series"
        return try {
            val encoded = URLEncoder.encode(cleanTitle, "UTF-8")
            val url = "https://v3-cinemeta.strem.io/catalog/$type/top/search=$encoded.json"
            val resp = app.get(url, timeout = 5).parsedSafe<CinemetaResponse>()
            val metas = resp?.metas.orEmpty()
            if (year != null) {
                metas.firstOrNull { it.effectiveYear?.contains(year.toString()) == true }?.effectiveId
                    ?: metas.firstOrNull()?.effectiveId
            } else {
                metas.firstOrNull()?.effectiveId
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchStremioProvider(
        baseUrl: String,
        sourceName: String,
        type: String,
        idPath: String,
        preferUtf8: Boolean
    ): List<SubtitleCandidate> {
        val targetUrl = "$baseUrl/$type/$idPath.json"
        return try {
            val response = app.get(targetUrl, timeout = 7).parsedSafe<OpenSubtitlesResponse>()
            parseStremioSubtitles(response, sourceName, preferUtf8)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLogger.log(
                provider = "SubtitlesResolver",
                stage = DiagnosticStage.LOAD,
                category = DiagnosticCategory.NETWORK,
                message = "Failed to fetch Turkish subtitles from $sourceName: ${e.message}"
            )
            emptyList()
        }
    }

    private suspend fun fetchOpenSubtitlesRest(
        imdbId: String,
        isMovie: Boolean,
        season: Int?,
        episode: Int?
    ): List<SubtitleCandidate> {
        val numericId = imdbId.removePrefix("tt").filter { it.isDigit() }
        if (numericId.isBlank()) return emptyList()
        // OpenSubtitles REST requires alphabetically ordered path segments
        val targetUrl = if (isMovie || season == null || episode == null) {
            "$OPENSUBTITLES_REST_BASE/imdbid-$numericId/sublanguageid-tur"
        } else {
            "$OPENSUBTITLES_REST_BASE/episode-$episode/imdbid-$numericId/season-$season/sublanguageid-tur"
        }
        return try {
            val body = app.get(
                targetUrl,
                headers = mapOf("X-User-Agent" to "VLSub 0.10.2"),
                timeout = 7
            ).text
            parseOpenSubtitlesRestJson(body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLogger.log(
                provider = "SubtitlesResolver",
                stage = DiagnosticStage.LOAD,
                category = DiagnosticCategory.NETWORK,
                message = "Failed to fetch Turkish subtitles from OpenSubtitles REST: ${e.message}"
            )
            emptyList()
        }
    }

    suspend fun resolveTurkishSubtitles(
        imdbId: String? = null,
        title: String? = null,
        year: Int? = null,
        isMovie: Boolean = true,
        season: Int? = null,
        episode: Int? = null,
        callback: (SubtitleFile) -> Unit
    ) {
        val resolvedId = if (!imdbId.isNullOrBlank()) {
            imdbId
        } else if (!title.isNullOrBlank()) {
            resolveImdbId(title, year, isMovie)
        } else {
            null
        } ?: return

        if (!isMovie && (season == null || episode == null)) return

        val type = if (isMovie) "movie" else "series"
        val idPath = if (isMovie) resolvedId else "$resolvedId:$season:$episode"

        val emittedUrls = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
        val emittedCount = java.util.concurrent.atomic.AtomicInteger(0)

        suspend fun emitBatch(candidates: List<SubtitleCandidate>) {
            val ranked = rankAndDeduplicate(candidates)
            for (candidate in ranked) {
                if (emittedCount.get() >= MAX_SUBTITLES_EMITTED) break
                if (!emittedUrls.add(candidate.url)) continue
                val idx = emittedCount.incrementAndGet()
                if (idx > MAX_SUBTITLES_EMITTED) break
                val label = formatLabel(candidate, idx, title)
                callback(newSubtitleFile(label, candidate.url))
            }
        }

        coroutineScope {
            val jobs = listOf(
                async {
                    emitBatch(
                        fetchStremioProvider(
                            baseUrl = OPENSUBTITLES_V3_BASE,
                            sourceName = "OpenSubtitles",
                            type = type,
                            idPath = idPath,
                            preferUtf8 = true
                        )
                    )
                },
                async {
                    emitBatch(
                        fetchStremioProvider(
                            baseUrl = SUBSENSE_TR_BASE,
                            sourceName = "SubSense",
                            type = type,
                            idPath = idPath,
                            preferUtf8 = true
                        )
                    )
                },
                async {
                    emitBatch(
                        fetchOpenSubtitlesRest(
                            imdbId = resolvedId,
                            isMovie = isMovie,
                            season = season,
                            episode = episode
                        )
                    )
                }
            )
            jobs.awaitAll()
        }
    }
}
