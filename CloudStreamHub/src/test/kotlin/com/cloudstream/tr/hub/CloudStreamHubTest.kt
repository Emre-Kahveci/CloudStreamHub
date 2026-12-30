package com.cloudstream.tr.hub

import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudStreamHubTest {
    private val hub = CloudStreamHub()

    @Test
    fun testTurkishSeriesDiscoveryAndTmdbParsing() {
        val row = hub.mainPage.single { it.name == "Türk Dizileri" }
        val request = java.net.URI(row.data)
        val params = request.rawQuery.split("&").associate {
            val parts = it.split("=", limit = 2)
            parts[0] to parts.getOrElse(1) { "" }
        }
        assertEquals("/3/discover/tv", request.path)
        assertEquals("TR", params["with_origin_country"])
        assertEquals("tr-TR", params["language"])

        val discovered = hub.parseTmdbItem(TmdbItem(id = 123, name = "Türk Dizisi"))
        assertTrue(discovered is TvSeriesSearchResponse && discovered.type == TvType.TvSeries)
        assertEquals("/3/tv/123", discovered?.url?.let { java.net.URI(it).path })

        val json = javaClass.classLoader!!.getResourceAsStream("tmdb_trending.json")!!.bufferedReader().use { it.readText() }
        val response = AppUtils.parseJson<TmdbPageResponse>(json)
        assertEquals(2, response.results?.size)
        val movie = hub.parseTmdbItem(response.results!![0]) as? MovieSearchResponse
        val series = hub.parseTmdbItem(response.results!![1]) as? TvSeriesSearchResponse
        assertEquals("Geleceğe Dönüş", movie?.name)
        assertEquals(1985, movie?.year)
        assertEquals("Game of Thrones", series?.name)
        assertEquals(2011, series?.year)
    }

    @Test
    fun testTorrentioKeepsAtMostThreeLinksPerQuality() {
        val qualities = listOf(Qualities.P2160.value, Qualities.P1080.value, Qualities.P720.value)
        val links = qualities.flatMap { quality ->
            (1..4).map { idx ->
                ExtractorLink(
                    source = "Torrentio", name = "Option $idx", url = "https://example.invalid/$quality/$idx",
                    referer = "", quality = quality, type = ExtractorLinkType.VIDEO
                )
            }
        }
        val retained = com.cloudstream.tr.core.resolvers.TorrentioResolver.keepTopThreePerQuality(links)
        assertEquals(9, retained.size)
        qualities.forEach { q -> assertEquals(3, retained.count { it.quality == q }) }
    }

    @Test
    fun testBundledProvidersExcludeUnsupportedAndSpinnerSelectionPreservesLowSeeds() {
        val providerNames = CloudStreamProviderRegistryAdapter
            .getRegisteredProviders(excludeName = hub.name)
            .map { it.name }
            .toSet()

        val activeBundled = setOf(
            "SinemaCX", "SezonlukDizi", "StarTV", "DiziIzle",
            "KultFilmler", "DiziKorea", "FullHDFilmizlesene", "Animeler"
        )
        assertTrue(providerNames.containsAll(activeBundled))
        assertFalse(providerNames.contains("JetFilmIzle"))
        assertFalse(providerNames.contains("AnimeciX"))
        assertFalse(providerNames.contains("HDFilmCehennemi"))
        assertFalse(providerNames.contains("Dizilla"))
        assertFalse(providerNames.contains("FilmMakinesi"))

        // Regression guard: minSeedsSpinner must preserve 1 Seeder (0) and 3 Seeder (1), only falling back on unknown values.
        val seedValues = listOf(1, 3, 5, 10, 20)
        assertEquals(0, selectSpinnerIndex(1, seedValues, fallbackIndex = 2))
        assertEquals(1, selectSpinnerIndex(3, seedValues, fallbackIndex = 2))
        assertEquals(2, selectSpinnerIndex(99, seedValues, fallbackIndex = 2))
    }

    @Test
    fun testFederatedProviderSearchFallbackContract() = kotlinx.coroutines.test.runTest {
        val expected = hub.newMovieSearchResponse("Saplantı", "https://site.com/saplanti", TvType.Movie)

        // 1. Prefers quickSearch when implemented
        val quickProvider = object : MainAPI() {
            override var name = "Quick"
            override suspend fun quickSearch(query: String) = listOf(expected)
            override suspend fun search(query: String, page: Int): SearchResponseList = throw AssertionError("Should not call paged search")
        }
        assertEquals(listOf(expected), HubMatchingEngine.searchProvider(quickProvider, "Saplantı"))

        // 2. Falls back to page 1 when quickSearch throws NotImplementedError or returns null
        val pagedProvider = object : MainAPI() {
            override var name = "Paged"
            override suspend fun quickSearch(query: String): List<SearchResponse>? = null
            override suspend fun search(query: String, page: Int): SearchResponseList {
                assertEquals(1, page)
                return newSearchResponseList(listOf(expected), hasNext = false)
            }
        }
        assertEquals(listOf(expected), HubMatchingEngine.searchProvider(pagedProvider, "Saplantı"))

        // 3. Returns empty when neither search method is implemented
        val unsupported = object : MainAPI() { override var name = "Unsupported" }
        assertTrue(HubMatchingEngine.searchProvider(unsupported, "Saplantı").isNullOrEmpty())
    }

    @Test
    fun testConfidentSearchQueryFallbackAndCancellation() = kotlinx.coroutines.test.runTest {
        val localized = hub.newMovieSearchResponse("Localized Title", "https://site.com/loc", TvType.Movie) { year = 2020 }
        val original = hub.newMovieSearchResponse("Original Title", "https://site.com/orig", TvType.Movie) { year = 2020 }

        // Stops after confident localized match
        val shortCircuitQueries = mutableListOf<String>()
        val match1 = HubMatchingEngine.findConfidentMatchFromSearches(
            listOf("Localized Title", "Original Title"), listOf("Localized Title", "Original Title"), 2020, true
        ) { q -> shortCircuitQueries.add(q); listOf(localized) }
        assertEquals(listOf("Localized Title"), shortCircuitQueries)
        assertEquals("Localized Title", match1?.name)

        // Falls back to original title after error on localized query
        val fallbackQueries = mutableListOf<String>()
        val match2 = HubMatchingEngine.findConfidentMatchFromSearches(
            listOf("Localized Title", "Original Title"), listOf("Localized Title", "Original Title"), 2020, true
        ) { q ->
            fallbackQueries.add(q)
            if (q == "Localized Title") throw IllegalStateException("unavailable")
            listOf(original)
        }
        assertEquals(listOf("Localized Title", "Original Title"), fallbackQueries)
        assertEquals("Original Title", match2?.name)

        // Propagates coroutine cancellation immediately
        val cancellation = CancellationException("search cancelled")
        try {
            HubMatchingEngine.findConfidentMatchFromSearches(listOf("Localized Title", "Original Title"), listOf("Localized Title"), isMovie = true) {
                throw cancellation
            }
            throw AssertionError("Cancellation must propagate")
        } catch (caught: CancellationException) {
            assertSame(cancellation, caught)
        }
    }

    @Test
    fun testHubMatchingEngineConfidenceYearMediaTypeAndSequelGuards() {
        val inception = hub.newMovieSearchResponse("Inception", "https://site.com/1", TvType.Movie) { year = 2010 }
        val dune = hub.newMovieSearchResponse("Dune Part Two", "https://site.com/dune", TvType.Movie) { year = 2024 }
        val bbMovie = hub.newMovieSearchResponse("Breaking Bad", "https://site.com/bb-m", TvType.Movie) { year = 2008 }
        val bbSeries = hub.newTvSeriesSearchResponse("Breaking Bad", "https://site.com/bb-s", TvType.TvSeries) { year = 2008 }

        assertEquals("Inception", HubMatchingEngine.findConfidentMatch(listOf(inception, dune), listOf("Inception"), 2010, true)?.name)
        assertNull(HubMatchingEngine.findConfidentMatch(listOf(inception, dune), listOf("Matrix"), 1999, true))

        // +/-1 year tolerance vs decade mismatch
        assertNotNull(HubMatchingEngine.findConfidentMatch(listOf(dune), listOf("Dune: Part Two"), 2023, true))
        assertNull(HubMatchingEngine.findConfidentMatch(listOf(dune), listOf("Dune: Part Two"), 1984, true))

        // Media type separation
        assertTrue(HubMatchingEngine.findConfidentMatch(listOf(bbMovie, bbSeries), listOf("Breaking Bad"), 2008, isMovie = false) is TvSeriesSearchResponse)
        assertTrue(HubMatchingEngine.findConfidentMatch(listOf(bbSeries, bbMovie), listOf("Breaking Bad"), 2008, isMovie = true) is MovieSearchResponse)

        // Whole-phrase match & sequel/short-title rejection
        val saplanti2026 = hub.newMovieSearchResponse("Saplantı - Obsession izle", "https://site.com/o1", TvType.Movie) { year = 2026 }
        val saplanti2024 = hub.newMovieSearchResponse("Saplantı - Obsession izle", "https://site.com/o2", TvType.Movie) { year = 2024 }
        assertNotNull(HubMatchingEngine.findConfidentMatch(listOf(saplanti2026), listOf("Saplantı"), 2026, true))
        assertNull(HubMatchingEngine.findConfidentMatch(listOf(saplanti2024), listOf("Saplantı"), 2026, true))

        val matrixReloaded = hub.newMovieSearchResponse("The Matrix Reloaded", "https://site.com/mr", TvType.Movie)
        val matrixOriginal = hub.newMovieSearchResponse("The Matrix", "https://site.com/m", TvType.Movie)
        val itChapterTwo = hub.newMovieSearchResponse("It Chapter Two", "https://site.com/it2", TvType.Movie)
        assertNull(HubMatchingEngine.findConfidentMatch(listOf(matrixReloaded), listOf("Matrix"), isMovie = true))
        assertNull(HubMatchingEngine.findConfidentMatch(listOf(matrixOriginal), listOf("The Matrix Reloaded"), isMovie = true))
        assertNull(HubMatchingEngine.findConfidentMatch(listOf(itChapterTwo), listOf("It"), isMovie = true))

        // Turkish I/İ folding & season suffix stripping
        val recepAscii = hub.newMovieSearchResponse("Recep Ivedik 8", "https://site.com/r8", TvType.Movie)
        assertNotNull(HubMatchingEngine.findConfidentMatch(listOf(recepAscii), listOf("Recep İvedik 8"), isMovie = true))
        val esrefSeason = hub.newTvSeriesSearchResponse("Eşref Tek 1 Sezon", "https://site.com/et", TvType.TvSeries)
        assertNotNull(HubMatchingEngine.findConfidentMatch(listOf(esrefSeason), listOf("Eşref Tek"), isMovie = false))
    }
}
