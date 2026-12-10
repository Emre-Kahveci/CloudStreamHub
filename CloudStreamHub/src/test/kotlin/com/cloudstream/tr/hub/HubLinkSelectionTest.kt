package com.cloudstream.tr.hub

import com.cloudstream.tr.core.concurrency.BoundedParallelResolver
import com.cloudstream.tr.core.streaming.SmartPlayEngine
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class HubLinkSelectionTest {
    private fun torrent(
        hash: Int,
        source: String = "Torrentio",
        quality: Int = 1080,
        seeds: Int = 10,
        index: Int = 0,
        tracker: String = "a"
    ) = ExtractorLink(
        source = source,
        name = "$source ($seeds seeds)",
        url = "magnet:?xt=urn:btih:${hash.toString(16).padStart(40, '0')}&index=$index&tr=$tracker",
        referer = "",
        quality = quality,
        type = ExtractorLinkType.MAGNET
    )

    @Test
    fun perQualityQuotaPreservesDiversityAndSeedOrder() {
        val links = (1..5).map { torrent(it, seeds = 100 - it) } + torrent(6, "YTS", seeds = 0) +
            (7..10).map { torrent(it, quality = 720) } + torrent(11, quality = -1)
        val selected = HubTorrentSelector.select(links)
        assertEquals(3, selected.count { it.quality == 1080 })
        assertEquals(3, selected.count { it.quality == 720 })
        assertEquals(1, selected.count { it.quality == -1 })
        assertTrue(selected.any { it.source == "YTS" } && selected.contains(links[0]) && selected.contains(links[1]))
        assertEquals(selected, HubTorrentSelector.select(links.reversed()))
    }

    @Test
    fun profileAndSizeAwareP2pRankingPrioritizesSmoothDecodingInAuto() {
        val regular = torrent(91, seeds = 30, quality = 2160)
        val remux = ExtractorLink(source = "Torrentio", name = "2160p BluRay REMUX (25 seeds)", url = torrent(92).url, referer = "", quality = 2160, type = ExtractorLinkType.MAGNET)
        val difficult = ExtractorLink(source = "Torrentio", name = "2160p DOVI TrueHD (30 seeds)", url = torrent(93).url, referer = "", quality = 2160, type = ExtractorLinkType.MAGNET)
        assertTrue(HubTorrentSelector.sourceScore(regular, HubPerformanceSettings.AUTO) > HubTorrentSelector.sourceScore(remux, HubPerformanceSettings.AUTO))
        assertTrue(HubTorrentSelector.sourceScore(remux, HubPerformanceSettings.FEATURE) > HubTorrentSelector.sourceScore(regular, HubPerformanceSettings.FEATURE))
        assertTrue(HubTorrentSelector.sourceScore(regular, HubPerformanceSettings.COMPATIBLE) > HubTorrentSelector.sourceScore(difficult, HubPerformanceSettings.COMPATIBLE))

        val smoothP2p = ExtractorLink(source = "Torrentio", name = "Torrentio • 1080p [2.5 GB] (30 seeds)", url = torrent(94).url, referer = "", quality = 1080, type = ExtractorLinkType.MAGNET)
        val bloatedP2p = ExtractorLink(source = "Torrentio", name = "Torrentio • 2160p [REMUX] [55.0 GB] (12 seeds)", url = torrent(95).url, referer = "", quality = 2160, type = ExtractorLinkType.MAGNET)
        assertTrue(HubTorrentSelector.sourceScore(smoothP2p, HubPerformanceSettings.AUTO) > HubTorrentSelector.sourceScore(bloatedP2p, HubPerformanceSettings.AUTO))
        assertTrue(SmartPlayEngine.calculateScore(smoothP2p, null) > SmartPlayEngine.calculateScore(bloatedP2p, null))
    }

    @Test
    fun swarmDeduplicationPreservesDistinctFileIndicesAndBase32Equivalence() {
        val torrentio = torrent(1, seeds = 100)
        val yts = torrent(1, "YTS", seeds = 0, tracker = "b")
        assertEquals(listOf(yts), HubTorrentSelector.select(listOf(torrentio, yts)))

        val s1e1 = torrent(7, index = 1)
        val s1e2 = torrent(7, index = 2)
        val s1e1Dup = torrent(7, index = 1, tracker = "other")
        val selected = HubTorrentSelector.select(listOf(s1e1, s1e2, s1e1Dup))
        assertEquals(2, selected.size)
        assertEquals(listOf(s1e2), HubTorrentSelector.select(listOf(s1e2), listOf(s1e1)))

        val base32 = ExtractorLink(source = "YTS", name = "YTS", url = "magnet:?xt=urn:btih:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", referer = "", quality = 1080, type = ExtractorLinkType.MAGNET)
        assertEquals(HubTorrentSelector.swarm(torrent(0)), HubTorrentSelector.swarm(base32))
    }

    @Test
    fun late4kOriginGetsReservedSlotWhile1080pStaysAtThree() {
        val yts = (1..6).map { torrent(100 + it, "YTS", quality = 2160, seeds = 40) }
        val early = HubTorrentSelector.select(yts)
        assertEquals(3, early.size)
        val lateRemux = torrent(150, "Torrentio", quality = 2160, seeds = 25)
        assertEquals(listOf(lateRemux), HubTorrentSelector.select(listOf(lateRemux), early))
        assertTrue(HubTorrentSelector.select(listOf(torrent(151, "Other", quality = 2160)), early + lateRemux).isEmpty())
        assertEquals(3, HubTorrentSelector.select((1..6).map { torrent(300 + it, "YTS", quality = 1080) }).size)
    }

    @Test
    fun collectorDirectPathTorrentQuotasAndCachedFallbackIncludingTorrentsDb() {
        val emitted = mutableListOf<ExtractorLink>()
        val collector = HubLinkCollector(true, true, emitted::add, expanded = false)
        val http = ExtractorLink(source = "FilmMakinesi", name = "HTTP", url = "https://cdn.test/1.mp4", referer = "https://site.test", quality = 1080, type = ExtractorLinkType.VIDEO, extractorData = "meta")
        collector.direct(http)
        assertEquals(listOf(http), emitted)
        assertEquals("meta", emitted.first().extractorData)

        // Direct path must never publish magnets; disabled torrents still allow Debrid HTTP
        val disabledEmitted = mutableListOf<ExtractorLink>()
        val disabledCollector = HubLinkCollector(false, true, disabledEmitted::add)
        disabledCollector.direct(torrent(10, "YTS"))
        disabledCollector.torrents(listOf(torrent(11)))
        disabledCollector.direct(ExtractorLink(source = "Torrentio", name = "Debrid", url = "https://cdn.test/f", referer = "", quality = 2160, type = ExtractorLinkType.VIDEO))
        assertEquals(1, disabledEmitted.size)

        // Cached fallback includes TorrentsDB & YTS as direct origins and excludes already-fresh origins
        val fresh = listOf(torrent(1), torrent(2), torrent(3))
        val cached = listOf(torrent(4, "Torrentio"), torrent(5, "TorrentsDB"), torrent(6, "YTS"), torrent(7, "Federated"))
        assertEquals(listOf(cached[1], cached[2]), HubTorrentSelector.cachedFallback(cached, fresh, directOrigins = true))
        assertEquals(listOf(cached[3]), HubTorrentSelector.cachedFallback(cached, fresh, directOrigins = false))
    }

    @Test
    fun candidateBudgetAndTimeoutsPreserveEmittedLinksAndPropagateCancellation() = kotlinx.coroutines.test.runTest {
        val standard = java.util.concurrent.atomic.AtomicInteger(0)
        val feature = java.util.concurrent.atomic.AtomicInteger(0)
        assertEquals(HubCandidateBudget.MAX_STANDARD, (1..140).count { HubCandidateBudget.admit(torrent(91, quality = 720), standard, feature) })
        assertEquals(HubCandidateBudget.RESERVED_FEATURE, (1..60).count { HubCandidateBudget.admit(torrent(92, quality = 2160), standard, feature) })
        assertTrue(HubCandidateBudget.allow(HubCandidateBudget.MAX_PER_PROVIDER) && !HubCandidateBudget.allow(HubCandidateBudget.MAX_PER_PROVIDER + 1))

        val emitted = mutableListOf<ExtractorLink>()
        val count = BoundedParallelResolver.resolveProgressive(
            candidates = (1..5).toList(),
            maxConcurrency = 4,
            resolver = { c, emit -> HubProviderTimeout.resolve(30) { emit(torrent(c)); delay(10_000) } },
            onLinkFound = emitted::add
        )
        assertEquals(5, count)
        assertEquals(60L, testScheduler.currentTime)

        val published = mutableListOf<String>()
        assertFalse(HubSourceBudget.run(20) { published.add("fast"); delay(100_000) })
        assertFalse(HubFederationBudget.run(25) { published.add("fed"); delay(60_000) })
        assertEquals(listOf("fast", "fed"), published)

        val cancelled = CancellationException("user exited")
        for (block in listOf<suspend () -> Unit>(
            { HubSourceBudget.run(50) { throw cancelled } },
            { HubFederationBudget.run { throw cancelled } },
            { HubProviderTimeout.resolve { throw cancelled } }
        )) {
            try {
                block()
                fail("Cancellation must propagate")
            } catch (e: CancellationException) {
                assertEquals("user exited", e.message)
                assertFalse(e is TimeoutCancellationException)
            }
        }
    }

    @Test
    fun contentRoutingPayloadAndBundledRuntimeClassesContract() = kotlinx.coroutines.test.runTest {
        val old = AggregatorLinkPayload.fromUrlData("hub://item?title=Test&isMovie=false&season=1&episode=2")!!
        assertNull(old.category)
        val modern = old.copy(category = "animation")
        assertEquals(modern, AggregatorLinkPayload.fromUrlData(modern.toUrlData()))
        assertEquals("documentary", HubContentRouting.category(listOf(99, 16)))
        assertEquals(TvType.AnimeMovie, HubContentRouting.type(true, listOf(16)))

        val movie = object : MainAPI() { override val supportedTypes = setOf(TvType.Movie) }
        val doc = object : MainAPI() { override val supportedTypes = setOf(TvType.Documentary) }
        val anime = object : MainAPI() { override val supportedTypes = setOf(TvType.Anime) }
        val docPayload = AggregatorLinkPayload("Test", 2020, true, category = "documentary")
        assertTrue(HubContentRouting.eligible(movie, docPayload) && HubContentRouting.eligible(doc, docPayload))
        assertFalse(HubContentRouting.eligible(anime, docPayload))

        val hub = CloudStreamHub()
        val episodes = listOf(hub.newEpisode("https://fixture.invalid/e2") { season = 1; episode = 2 })
        val series = hub.newTvSeriesLoadResponse("Test", "https://test", TvType.TvSeries, episodes)
        val epPayload = AggregatorLinkPayload("Test", 2020, false, 1, 2)
        assertEquals("https://fixture.invalid/e2", HubContentRouting.linkData(series, epPayload))
        assertNull(HubContentRouting.linkData(series, epPayload.copy(episode = 3)))

        // All bundled provider classes must instantiate cleanly as MainAPI
        val instances = CloudStreamProviderRegistryAdapter.knownProviderClasses.map {
            Class.forName(it).getDeclaredConstructor().newInstance() as MainAPI
        }
        assertEquals(CloudStreamProviderRegistryAdapter.knownProviderClasses.size, instances.map { it.name }.distinct().size)
        assertTrue(instances.all { it.supportedTypes.isNotEmpty() })
    }
}
