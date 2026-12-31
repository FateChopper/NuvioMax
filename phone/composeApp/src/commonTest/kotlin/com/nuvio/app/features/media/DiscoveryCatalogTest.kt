package com.nuvio.app.features.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscoveryCatalogTest {
    private val item = """{
        "identifier":"track-1","mediatype":"audio","collection":["netlabels","community"],
        "title":"Winter Day","creator":"Example Artist","format":["24bit Flac","VBR MP3"],
        "licenseurl":"https://creativecommons.org/publicdomain/zero/1.0/"
    }"""
    private val files = """
        {"name":"disc 1/01.flac","track":"1","title":"Evening","artist":"Example Artist","format":"24bit Flac","length":"235.2"},
        {"name":"disc 1/01.mp3","original":"disc 1/01.flac","format":"VBR MP3","bitrate":"193"},
        {"name":"02.mp3","title":"Walk","format":"MP3","track":"2","length":"2:21"}
    """
    private val album = AudioCollection("discover:track-1", AudioKind.Music, "Winter Day")
    private fun page(vararg docs: String) = """{"response":{"docs":[${docs.joinToString()}]}}"""
    private fun detail(metadata: String = item, entries: String = files) = """{
        "server":"ia800001.us.archive.org","dir":"/8/items/track-1","metadata":$metadata,"files":[$entries]
    }"""

    @Test
    fun albumAndSongSearchShareMetadataAndTheSameVerifiedMirror() = runTest {
        var indexCalls = 0
        var releaseCalls = 0
        val catalog = DiscoveryCatalog { url ->
            delay(10)
            when {
                url.startsWith("https://archive.org/advancedsearch.php?") -> {
                    indexCalls++
                    assertTrue("licenseurl" in url && "mediatype" in url)
                    page(item, item)
                }
                url == "https://archive.org/metadata/track-1" -> { releaseCalls++; detail() }
                else -> error("Unexpected request")
            }
        }
        val albums = async { catalog.albums(" Evening  ") }
        val songs = async { catalog.songs("evening") }
        val record = albums.await().single()
        assertEquals(album.id, record.id)
        val song = songs.await().single()
        assertEquals("Evening", song.title)
        assertEquals(24, song.bitDepth)
        assertEquals("FLAC", song.audioFormat)
        assertEquals(235200L, song.durationMs)
        assertEquals("https://archive.org/download/track-1/disc%201/01.flac", song.url)
        assertEquals("https://ia800001.us.archive.org/8/items/track-1/disc%201/01.flac", catalog.cacheUrl(song))
        assertEquals(song, catalog.tracks(record).first())
        val small = catalog.tracks(record, lossless = false).first()
        assertEquals("Evening", small.title)
        assertEquals(193, small.bitrateKbps)
        assertTrue(small.url.endsWith(".mp3"))
        assertEquals(1, indexCalls)
        assertEquals(1, releaseCalls)
        catalog.forget()
        catalog.albums("evening")
        assertEquals(2, indexCalls)
    }

    @Test
    fun artistAndTitleSearchDoesNotReturnTheRestOfASelfTitledRelease() = runTest {
        val named = item.replace("Winter Day", "Evening")
        val catalog = DiscoveryCatalog { if ("advancedsearch" in it) page(named) else detail(metadata = named) }
        assertEquals(listOf("Evening"), catalog.songs("Example Artist Evening").map { it.title })
        assertEquals(2, catalog.songs("Example Artist").size)
        assertTrue(catalog.songs("Artist Unrelated").isEmpty())
    }

    @Test
    fun browsingIsLazyAndFiltersRightsBeforeRequestingIndividualReleases() = runTest {
        val allowed = item.replace("zero", "mark").replace("https:", "http:")
        val bad = listOf(
            item.replace("zero", "other"),
            item.replace("creativecommons.org", "creativecommons.org.example"),
            item.replace("licenseurl", "missing"),
            item.replace("netlabels", "unverified"),
            item.replace("audio", "video"),
            item.replaceFirst("{", """{"access-restricted-item":"true","""),
        ).mapIndexed { i, doc -> doc.replace("track-1", "denied-$i") }
        val catalog = DiscoveryCatalog { url ->
            assertTrue(url.contains("advancedsearch.php"))
            page(allowed, *bad.toTypedArray())
        }
        assertEquals(listOf(album.id), catalog.albums().map { it.id })
    }

    @Test
    fun cacheRequiresAnExactFileAndTheCurrentPermission() = runTest {
        var metadata = detail()
        val catalog = DiscoveryCatalog { metadata }
        val song = catalog.tracks(album).first()
        assertTrue(DiscoveryCatalog.canCache(song))
        assertFalse(DiscoveryCatalog.canCache(song.copy(mayKeep = false)))
        assertFalse(DiscoveryCatalog.canCache(song.copy(url = song.url.replace("archive.org", "archive.org.example"))))
        assertFalse(DiscoveryCatalog.canCache(song.copy(id = "addon:untested")))
        val forged = song.copy(id = "discover:track-1/unlisted.mp3", url = "https://archive.org/download/track-1/unlisted.mp3")
        assertNull(catalog.cacheUrl(forged))
        for (invalid in listOf(
            detail().replace("archive.org", "archive.org.example"),
            detail().replace("/8/items/track-1", "/8/items/other"),
            detail().replace("zero", "else"),
            detail().replaceFirst("{", """{"is_downloadable":false,"""),
            detail().replace("disc 1/01.flac", "disc 1/new.flac"),
        )) {
            metadata = invalid
            catalog.forget()
            assertNull(catalog.cacheUrl(song))
        }
    }

    @Test
    fun privateOriginalsAndUnsafeFilenamesAreNeverAccepted() = runTest {
        val unsafe = listOf("../bad.mp3", "/bad.mp3", "dir/%2e%2e/bad.mp3", "bad.html", "dir//bad.mp3",
            "track#1.flac.mp3", "track?.mp3", "track%20.mp3")
            .joinToString { """{"name":"$it","format":"MP3"}""" }
        val catalog = DiscoveryCatalog { detail(entries = """
            $unsafe,
            {"name":"hidden.flac","private":true,"format":"Flac"},
            {"name":"copy.mp3","original":"hidden.flac","format":"MP3"},
            {"name":"other.mp3","format":"MP3","licenseurl":"https://example.org/no"}
        """) }
        assertTrue(catalog.tracks(album).isEmpty())
        assertTrue(catalog.tracks(album.copy(id = "discover:../other")).isEmpty())
    }

    @Test
    fun aSlowOrMalformedReleaseDoesNotHideTheOthers() = runTest {
        val catalog = DiscoveryCatalog { url ->
            if ("advancedsearch" in url) page(item.replace("track-1", "bad"), item) else {
                if (url.endsWith("/bad")) error("No metadata")
                detail()
            }
        }
        assertEquals(listOf("Evening"), catalog.songs("Artist", lossless = true).map { it.title })
        val requests = List(3) { async { catalog.tracks(album) } }.awaitAll()
        assertTrue(requests.all { it.size == 2 })
    }

    @Test
    fun cancelledMetadataRequestsLeaveNoStaleAnswers() = runTest {
        var first = true
        val catalog = DiscoveryCatalog {
            if (first) {
                first = false
                throw CancellationException("Left the screen")
            }
            detail()
        }
        assertFailsWith<CancellationException> { catalog.tracks(album) }
        assertEquals(2, catalog.tracks(album).size)
    }
}
