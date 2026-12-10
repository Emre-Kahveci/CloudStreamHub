package com.cloudstream.tr.core.resolvers

import com.lagradost.cloudstream3.utils.AppUtils
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SubtitlesResolverTest {

    @Test
    fun parseStremioSubtitlesFiltersTurkishNormalizesUrlsAndTracksUtf8() {
        val sampleJson = """
        {
          "subtitles": [
            {"id": "1", "url": "https://subs5.strem.io/en/download/subencoding-stremio-utf8/file/10", "lang": "eng", "subtitleFileName": "Movie.EN.srt"},
            {"id": "2", "url": "https://subs5.strem.io/en/download/subencoding-stremio-utf8/file/11", "lang": "tur", "subtitleFileName": "movie.done.srt"},
            {"id": "3", "url": "https://subsense.nepiraw.com/api/yify/proxy/test", "lang": "tr", "subtitleFileName": "Movie.BluRay.srt"},
            {"id": "4", "url": "http://subdl.strem.top/invalid-addon-config.srt", "lang": "tr"}
          ],
          "cacheMaxAge": 172800
        }
        """.trimIndent()

        val parsed = AppUtils.tryParseJson<OpenSubtitlesResponse>(sampleJson)
        val candidates = SubtitlesResolver.parseStremioSubtitles(parsed, sourceName = "OpenSubtitles", preferUtf8 = false)

        assertEquals(2, candidates.size)
        assertTrue(candidates[0].url.endsWith("/file/11.srt"))
        assertTrue(candidates[0].isUtf8)
        assertEquals("https://subsense.nepiraw.com/api/yify/proxy/test?format=.srt", candidates[1].url)
        assertNull(SubtitlesResolver.normalizeSubtitleUrl("https://subsource.strem.top/error-subtitle/x.srt"))
    }

    @Test
    fun parseOpenSubtitlesRestJsonFiltersNonSrtUnzipsGzAndSortsByDownloads() {
        val restJson = """
        [
          {"IDSubtitleFile": "207402", "SubFileName": "Matrix.BluRay.srt", "SubDownloadLink": "https://dl.opensubtitles.org/file/207402.gz", "SubDownloadsCnt": "5050", "SubFormat": "srt", "ISO639": "tr"},
          {"IDSubtitleFile": "207403", "SubFileName": "Matrix.WEB-DL.srt", "SubDownloadLink": "https://dl.opensubtitles.org/file/207403.gz", "SubDownloadsCnt": "12000", "SubFormat": "srt", "ISO639": "tr"},
          {"IDSubtitleFile": "999", "SubFileName": "ignored.sub", "SubDownloadLink": "https://dl.opensubtitles.org/file/999.gz", "SubDownloadsCnt": "99999", "SubFormat": "sub", "ISO639": "tr"}
        ]
        """.trimIndent()

        val parsed = SubtitlesResolver.parseOpenSubtitlesRestJson(restJson)
        assertEquals(2, parsed.size)
        assertEquals(12000, parsed[0].downloads)
        assertTrue(parsed[0].url.endsWith("/file/207403.srt"))
        assertTrue(parsed[1].url.endsWith("/file/207402.srt"))
    }

    @Test
    fun rankDeduplicateAndLabelFormattingPreferUtf8ThenDownloads() {
        val candidates = listOf(
            SubtitleCandidate("https://a.test/1.srt", "OpenSubtitles", "Movie.BluRay.srt", downloads = 100, isUtf8 = false),
            SubtitleCandidate("https://b.test/2.srt", "SubSense", "Movie.WEB-DL.srt", downloads = 0, isUtf8 = true),
            SubtitleCandidate("https://a.test/1.srt", "OpenSubtitles", "Duplicate", downloads = 100, isUtf8 = false),
            SubtitleCandidate("https://c.test/3.srt", "OpenSubtitles", "Movie.YTS.srt", downloads = 5000, isUtf8 = false)
        )
        val ranked = SubtitlesResolver.rankAndDeduplicate(candidates)
        assertEquals(listOf("https://b.test/2.srt", "https://c.test/3.srt", "https://a.test/1.srt"), ranked.map { it.url })
        assertEquals("Turkish", SubtitlesResolver.formatLabel(ranked[0], 1, "Movie"))
        assertEquals("Turkish (OpenSubtitles • YTS)", SubtitlesResolver.formatLabel(ranked[1], 2, "Movie"))
        assertEquals("Turkish (OpenSubtitles • BluRay)", SubtitlesResolver.formatLabel(ranked[2], 3, "Movie"))
    }

    @Test
    fun seriesSubtitleLookupSkipsWhenSeasonOrEpisodeMissing() = runBlocking {
        var emitted = 0
        SubtitlesResolver.resolveTurkishSubtitles(imdbId = "tt1540133", isMovie = false, season = 1, episode = null) {
            emitted++
        }
        assertEquals(0, emitted)
    }
}
