package com.cloudstream.tr.core.resolvers

import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.URLDecoder

class TorrentResolversTest {
    private val hash = "a".repeat(40)

    private fun stream(index: Int? = 0, title: String = "Movie 1080p\n👤 693"): TorrentioStream =
        TorrentioStream(title = title, infoHash = hash, fileIdx = index)

    @Test
    fun torrentioEvidenceAndGuardsDistinguishEmptyMalformedAndMissingSeriesIds() = runBlocking {
        val empty = TorrentioResolver.parseStreamEvidence(TorrentioResponse(emptyList()), false)
        assertTrue(empty.links.isEmpty() && empty.authoritativeEmpty)

        val malformed = TorrentioResolver.parseStreamEvidence(TorrentioResponse(null), false)
        assertTrue(malformed.links.isEmpty() && !malformed.authoritativeEmpty)

        val filtered = TorrentioResolver.parseStreamEvidence(
            TorrentioResponse(listOf(stream(index = 2, title = "Movie 2160p (0 seeds)"))), false
        )
        assertTrue(filtered.links.isEmpty() && !filtered.authoritativeEmpty)

        // Series lookups without season/episode must return immediately without invalid network requests.
        assertTrue(TorrentioResolver.resolveWithEvidence("tt0133093", isMovie = false, season = 1, episode = null).links.isEmpty())
        assertTrue(TorrentsDbResolver.resolveWithEvidence("tt0133093", isMovie = false, season = null, episode = 2).links.isEmpty())
    }

    @Test
    fun torrentioUrlSizeAndMetadataParsingContract() {
        val p2pUrl = TorrentioResolver.buildTorrentioUrl("tt0133093", true, null, null, null)
        assertTrue(p2pUrl.contains("sort=seeders") && !p2pUrl.contains("sort=quality"))
        val debridUrl = TorrentioResolver.buildTorrentioUrl("tt0133093", true, null, null, "realdebrid=tok")
        assertTrue(debridUrl.contains("realdebrid=tok|") && debridUrl.contains("sort=quality"))

        assertEquals(1.86, TorrentioResolver.parseSizeGb("1080p [1.86 GB] (100 seeds)")!!, 0.01)
        assertEquals(0.5, TorrentioResolver.parseSizeGb("720p [512 MB] (50 seeds)")!!, 0.01)
        assertNull(TorrentioResolver.parseSizeGb("1080p (50 seeds)"))

        assertEquals(1234, TorrentioResolver.seedCount("👥 1,234"))
        assertEquals(0, TorrentioResolver.reportedSeeds("0 seeds"))
        assertNull(TorrentioResolver.reportedSeeds("Movie.2026.2160p"))

        assertEquals(720, TorrentioResolver.qualityOf("Movie 720p", "Movie.2160p.mkv", "1080p"))
        assertEquals(2160, TorrentioResolver.qualityOf("Movie HDR", "Movie.2160p.mkv", "1080p"))
        assertEquals(Qualities.Unknown.value, TorrentioResolver.qualityOf("HDR Atmos 7.1"))
    }

    @Test
    fun trackersPreserveUpstreamAndFallbacksWithoutDhtOrDuplicates() {
        val upstream = "https://tracker.example/announce?passkey=one&mode=two"
        val trackers = TorrentTrackers.magnetParams(listOf(
            "tracker:$upstream", "tracker:$upstream", "dht:$hash", "file:///tmp/tracker",
            "tracker:${TorrentTrackers.list.first()}"
        )).split("&tr=").drop(1).map { URLDecoder.decode(it, "UTF-8") }
        assertEquals(upstream, trackers.first())
        assertEquals(1, trackers.count { it == upstream })
        assertEquals(1, trackers.count { it == TorrentTrackers.list.first() })
        assertTrue(trackers.containsAll(TorrentTrackers.list))
        assertFalse(trackers.any { it.startsWith("dht:") || it.startsWith("file:") })
    }

    @Test
    fun streamMappingEnforcesIndicesHashesSeedsDvTagsDirectUrlsAndSourcePrefix() = runBlocking {
        val links = TorrentioResolver.mapStreams(listOf(
            stream(7, "Movie 2160p DOVI HDR [2.1 GB]\n👤 120"),
            stream(null, "Movie.2160p.WEB-DL"),
            stream(8, "Movie 2160p DOVI [2.1 GB]\n👤 120"), // pure DV dropped in P2P
            stream(9, "Movie 2160p REMUX [45.0 GB]\n👤 120"), // REMUX & >15GB dropped in P2P
            stream(10, "Movie 1080p WEB-DL [3.0 GB]\n👤 8"), // <20 seeds dropped in P2P
            stream(11, "Movie 1080p Tigole [3.0 GB]\n👤 80"), // zlib group dropped
            stream(-1),
            stream().copy(infoHash = "invalid&index=1"),
            stream(3, "Movie 2160p (0 seeds)"),
            TorrentioStream(title = "Movie", name = "Torrentio 1080p", url = "https://media.example/movie.mp4")
        ), hasDebrid = false, sourceName = "TorrentsDB", displayPrefix = "TorrentsDB • ")

        assertEquals(3, links.size)
        assertTrue(links[0].url.contains("&index=7&") && links[0].name.startsWith("TorrentsDB • ") && links[0].name.contains("[DV/HDR]") && !links[0].name.contains("Just Player"))
        assertEquals("TorrentsDB", links[0].source)
        assertTrue(links[1].url.contains("&index=0&") && links[1].name.contains("seeds unknown") && !links[1].name.contains("[DV]"))
        assertEquals(ExtractorLinkType.VIDEO, links[2].type)
        assertEquals(1080, links[2].quality)

        // Debrid mode preserves REMUX, pure DV, and large files
        val debridLinks = TorrentioResolver.mapStreams(listOf(
            stream(8, "Movie 2160p DOVI [2.1 GB]\n👤 5"),
            stream(9, "Movie 2160p REMUX [45.0 GB]\n👤 5")
        ), hasDebrid = true)
        assertEquals(2, debridLinks.size)
    }

    @Test
    fun ytsMirrorRaceReturnsFirstNonEmptyCancelsSlowAndPropagatesCancellation() = runBlocking {
        val abandoned = CompletableDeferred<Unit>()
        val result = firstNonEmptyMirror(listOf<suspend () -> List<String>>(
            { try { awaitCancellation() } finally { abandoned.complete(Unit) } },
            { emptyList() },
            { listOf("2160p REMUX") }
        ))
        assertEquals(listOf("2160p REMUX"), result)
        abandoned.await()

        try {
            firstNonEmptyMirror(listOf<suspend () -> List<String>>({ throw CancellationException("user exited") }))
            fail("Cancellation must propagate")
        } catch (e: CancellationException) {
            assertEquals("user exited", e.message)
        }
    }

    @Test
    fun ytsParsingRejectsInvalidInputsAndMapsRequestedImdbQualitiesAndSeeds() = runBlocking {
        assertNull(YtsResolver.parseResponse("<html>blocked</html>"))
        assertNull(YtsResolver.parseResponse("{invalid json}"))
        assertTrue(YtsResolver.mapResponse(YtsResolver.parseResponse("{}"), "tt123", false).isEmpty())

        val response = YtsResolver.parseResponse("""
            {"status":"ok","data":{"movies":[
              {"imdb_code":"tt999","title":"Wrong","torrents":[{"hash":"$hash","quality":"1080p","seeds":50}]},
              {"imdb_code":"tt123","title":"Movie & More","torrents":[
                {"hash":"$hash","quality":"2160p","seeds":null},
                {"hash":"$hash","quality":"1080p","seeds":30},
                {"hash":"$hash","quality":"720p","seeds":0},
                {"hash":"bad","quality":"1080p","seeds":999}
              ]}
            ]},"@meta":{"server_time":1}}
        """.trimIndent())
        val links = YtsResolver.mapResponse(response, "tt123", false)
        assertEquals(listOf(2160, 1080), links.map { it.quality })
        assertTrue(links[0].name.contains("seeds unknown"))
        assertTrue(links[1].url.contains("&index=0&") && links[1].name.contains("(30 seeds)"))
        assertTrue(YtsResolver.mapResponse(response?.copy(status = "error"), "tt123", false).isEmpty())
    }
}
