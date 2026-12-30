package com.nuvio.app.features.media

import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicSourcesTest {
    private val studio = AudioTrack("studio", "January Lights", "Test Artist", "content://fixture/1", durationMs = 180_000)
    private val first = studio.copy(isrc = "USABC2400001")
    private val second = studio.copy(id = "other", url = "https://music.test/other", isrc = "USABC2400002", durationMs = 210_000)
    private val unnamed = studio.copy(id = "cloud", url = "nuvio-cloud://torbox/Torrent/7/0", durationMs = 0, lossless = true)

    @Test
    fun aCloudFilenameCannotBridgeTwoKnownRecordingsRegardlessOfProviderOrder() {
        for (different in listOf(second, second.copy(durationMs = first.durationMs), second.copy(isrc = ""))) {
            for (tracks in listOf(listOf(unnamed, first, different), listOf(first, unnamed, different), listOf(first, different, unnamed))) {
                val songs = mergedSongs("", listOf(tracks)) { _, copies ->
                    assertFalse(first in copies && different in copies)
                }
                assertEquals(tracks, songs)
                val sources = tracks.map { MusicSource(it, null) }
                assertEquals(listOf(unnamed), rankedSources(unnamed, sources, true).map { it.track })
            }
        }
    }

    @Test
    fun missingMetadataCanStillUpgradeAnUnambiguousRecording() {
        val short = first.copy(id = "short", url = "https://music.test/short", durationMs = 177_000)
        val tracks = listOf(first, unnamed, short)
        assertEquals(listOf(unnamed), mergedSongs("", listOf(tracks)) { _, copies -> assertEquals(tracks, copies) })
        assertEquals(unnamed, rankedSources(first, tracks.map { MusicSource(it, null) }, true).first().track)
    }

    @Test
    fun ambiguousCacheHasManualChoicesButNoAutomaticSubstitution() = runTest {
        MusicSources.clear()
        try {
            val choices = listOf(unnamed, first, second).map { MusicSource(it, null) }
            MusicSources.remember(unnamed, choices)
            assertEquals(listOf(unnamed), MusicSources.cached(unnamed).map { it.track })
            assertEquals(choices, MusicSources.cached(unnamed, manual = true))
            assertEquals(listOf(unnamed), MusicSources.choices(unnamed).map { it.track })
            assertEquals(choices.map { it.track }, MusicSources.choices(unnamed, manual = true).map { it.track })
            assertEquals(listOf(unnamed), MusicSources.cached(unnamed).map { it.track })
            assertFalse(MusicSources.cached(first).any { it.track == second })
            val catalog = unnamed.copy(id = "apple:song:1", url = "nuvio-find://music")
            MusicSources.remember(catalog, choices)
            assertTrue(MusicSources.cached(catalog).isEmpty())
        } finally {
            MusicSources.clear()
        }
    }

    @Test
    fun aKnownCopyConstrainsRetriesAfterAnUpgradeOrCatalogRefresh() {
        val upgraded = unnamed.withRecordingOf(first)
        assertEquals(first.isrc, upgraded.isrc)
        assertEquals(first.durationMs, upgraded.durationMs)
        assertFalse(Recording(upgraded).matches(second))
        val catalog = unnamed.copy(id = "apple:song:1", url = "nuvio-find://music")
        val owner = MusicSources.session
        assertTrue(MusicSources.markAttempt(catalog.url, first, owner))
        MusicSources.remember(catalog, listOf(MusicSource(second, null)), owner)
        val attempted = checkNotNull(MusicSources.attempts.value[catalog.url])
        assertTrue(MusicSources.cached(attempted.anchor(catalog)).isEmpty())
        MusicSources.clear()
    }

    @Test
    fun lateContradictionBeyondTheCacheLimitStillBlocksAutomaticSwitching() {
        val copies = List(25) { first.copy(id = "copy-$it", url = "https://music.test/$it") }
        val sources = (listOf(unnamed) + copies + second).map { MusicSource(it, null) }
        MusicSources.remember(unnamed, sources)
        assertEquals(listOf(unnamed), MusicSources.cached(unnamed).map { it.track })
        val manual = MusicSources.cached(unnamed, manual = true)
        assertTrue(manual.size <= 24)
        assertTrue(manual.any { it.track == second })
        MusicSources.clear()
    }

    @Test
    fun qualityWinsEvenAgainstAnOfflineCopyAndDuplicatesDoNotPlayTwice() {
        val cd = studio.copy(id = "cd", url = "nuvio-cloud://torbox/Torrent/7/0", lossless = true, bitDepth = 16, sampleRateHz = 44100)
        val high = studio.copy(id = "high", url = "nuvio-addon://fixture/3", lossless = true, bitDepth = 24, sampleRateHz = 96000)
        val sources = listOf(MusicSource(studio, null, true), MusicSource(cd, "TorBox"), MusicSource(high, "Fixture"), MusicSource(cd, "TorBox"))
        assertEquals(listOf(high, cd, studio), rankedSources(studio, sources, true).map { it.track })
        assertEquals(studio, rankedSources(studio, sources, false).first().track)
        assertEquals("24 bit · 96 kHz", high.qualityLabel())
        assertEquals(high, mergedSongs("", listOf(listOf(cd), listOf(high))).single())
    }

    @Test
    fun searchKeepsStudioAndOtherVersionsSeparateAndRetainsTheFallback() {
        val flac = studio.copy(id = "flac", url = "https://music.test/file", lossless = true)
        val live = flac.copy(id = "live", title = "January Lights (Live)", url = "https://music.test/live")
        val radio = flac.copy(id = "radio", title = "January Lights (Radio Edit)", url = "https://music.test/radio")
        val retained = mutableMapOf<AudioTrack, List<AudioTrack>>()
        val songs = mergedSongs("Lights", listOf(listOf(studio), listOf(live, flac, radio))) { best, copies ->
            retained[best] = copies
        }
        assertEquals(listOf(flac, live, radio), songs)
        assertEquals(mapOf(flac to listOf(studio, flac)), retained)
    }

    @Test
    fun aLateProviderAnswerCannotRepopulateTheNextProfile() {
        val previous = MusicSources.session
        MusicSources.clear()
        MusicSources.remember(studio, listOf(MusicSource(studio, "Fixture")), previous)
        assertTrue(MusicSources.cached(studio).isEmpty())
    }

    @Test
    fun changingCloudAccountsAlsoDropsPendingAndRememberedMatches() {
        val owner = MusicSources.session
        val copy = listOf(MusicSource(studio, "Fixture"))
        MusicSources.remember(studio, copy, owner)
        assertEquals(copy, MusicSources.cached(studio))
        CloudAudio.reset()
        MusicSources.remember(studio, copy, owner)
        assertTrue(MusicSources.cached(studio).isEmpty())
    }

    @Test
    fun refreshingSourcesDoesNotChangeTheCopyPlayingOrKeepASignedLink() {
        val catalog = studio.copy(id = "apple:song:1", url = "nuvio-find://fixture")
        val owner = MusicSources.session
        val original = studio.copy(url = "https://music.test/song?signature=temporary")
        val better = studio.copy(id = "flac", url = "nuvio-cloud://torbox/Torrent/7/0", lossless = true)
        assertTrue(MusicSources.markAttempt(catalog.url, original, owner))
        MusicSources.remember(catalog, listOf(MusicSource(better, "TorBox")), owner)
        assertEquals(better, MusicSources.cached(catalog).first().track)
        assertEquals(MusicSources.Attempt(original.id, null, "", original.durationMs), MusicSources.attempts.value[catalog.url])
        MusicSources.clear()
        assertFalse(MusicSources.markAttempt(catalog.url, better, owner))
        assertTrue(MusicSources.attempts.value.isEmpty())
    }

    @Test
    fun automaticSelectionPreservesFeaturedArtistsAndEditionYears() {
        val alternate = studio.copy(url = "https://fixture.test/copy", lossless = true)
        val credits = Recording(studio)
        assertFalse(credits.matches(alternate.copy(artist = "Artist Test")))
        assertFalse(credits.matches(alternate.copy(artist = "Test Artist feat. Aster")))
        assertFalse(credits.matches(alternate.copy(title = "January Lights (feat. Aster)")))
        val remaster = studio.copy(title = "January Lights (2019 Remaster)")
        val otherYear = alternate.copy(title = "January Lights (2022 Remaster)")
        val sameYear = alternate.copy(title = "JANUARY LIGHTS - 2019 Remaster")
        assertFalse(Recording(remaster).matches(otherYear))
        assertTrue(Recording(remaster).matches(sameYear))
        assertEquals(listOf(remaster), rankedSources(remaster, listOf(
            MusicSource(otherYear, "Other"), MusicSource(remaster, "Original"),
        ), preferQuality = true).map { it.track })
    }

    @Test
    fun doNotSubstituteVersionsOrUnrelatedArtists() {
        val recording = Recording(studio)
        val other = studio.copy(url = "https://fixture.test/file")
        assertTrue(recording.matches(other.copy(durationMs = 180_700)))
        assertFalse(recording.matches(studio.copy(title = "January Lights (Live)")))
        assertFalse(recording.matches(other.copy(durationMs = 187_000)))
        assertFalse(recording.matches(other.copy(artist = "Different Artist")))
        for (edition in listOf("Live", "Remix", "Cover", "Radio Edit", "Original Karaoke", "Remastered")) {
            assertFalse(recording.matches(other.copy(title = "${studio.title} ($edition)")), edition)
        }
    }

    @Test
    fun torboxFileZeroAndLosslessArePreferredToALargerLossyFile() {
        val album = CloudLibraryItem(
            providerId = "torbox", providerName = "TorBox", id = "7", type = CloudLibraryItemType.Torrent,
            name = "Test Artist - Album", files = listOf(
                CloudLibraryFile("0", "01 Title.flac", sizeBytes = 10L, playable = false),
                CloudLibraryFile("1", "01 Title.mp3", sizeBytes = 200L, playable = false),
            ),
        )
        val track = album.audioTracks().single()
        assertTrue(track.lossless)
        assertEquals("nuvio-cloud://torbox/Torrent/7/0", track.url)
    }

    @Test
    fun suggestOnlyPublicRoots() {
        val addon = MusicAddon("fixture", "Fixture", "https://music.example.org")
        assertEquals(addon.base, SharedMusicAddresses.address(addon))
        for (bad in listOf("https://key@site.org", "https://site.org/key", "http://host.local", "https://127.0.0.1", "https://host.local", "https://host.org:443", "https://music.TEST", "https://host.internal", "https://site.onion")) {
            assertNull(SharedMusicAddresses.address(addon.copy(base = bad)))
        }
        assertNull(SharedMusicAddresses.address(addon.copy(query = "token=example")))
        assertNull(SharedMusicAddresses.address(addon.copy(settings = listOf(AddonSetting("auth", AddonSetting.Type.Text, "Auth")))))
    }

    @Test
    fun automaticDeadlineKeepsTheFastAnswer() = runTest {
        val fast = MusicAddon("1", "Fast", "https://first.test")
        val slow = MusicAddon("2", "Slow", "https://second.test")
        val match = MusicSource(studio.copy(lossless = true), "Fast")
        var missed = 0
        val results = MusicSources.collect(listOf(slow, fast), 1_500L, { missed++ }) { addon ->
            if (addon == slow) kotlinx.coroutines.awaitCancellation()
            kotlinx.coroutines.delay(100)
            listOf(match)
        }
        assertEquals(listOf(match), results)
        assertEquals(1, missed)
    }

    @Test
    fun resolveByRecordingIdBeforeTryingText() = runTest {
        val song = studio.copy(isrc = "us-abc-24-00001")
        val addon = MusicAddon("catalog", "Catalog", "https://music.test", searchable = false, resolvesIsrc = true)
        val client = EclipseAddons(addon = { addon }, now = { 0 }) { url ->
            assertEquals("https://music.test/resolve-isrc?isrc=USABC2400001", url)
            RawHttpResponse(200, "OK", url, """{"trackId":"song/1","quality":"320kbps"}""", emptyMap())
        }
        val exact = checkNotNull(client.resolveRecording(addon, song))
        assertEquals("nuvio-addon://catalog/song%2F1", exact.url)
        assertEquals(320, exact.bitrateKbps)
        assertFalse(exact.lossless)
        assertTrue(Recording(song).matches(exact))
        assertFalse(Recording(song).matches(exact.copy(title = "January Lights (Live)")))
        assertFalse(Recording(song).matches(exact.copy(isrc = "USABC2400002")))
        assertNull(client.resolveRecording(addon, song.copy(isrc = "malformed")))
    }

    @Test
    fun aRecordingLookupMustRespectConflictingMetadata() = runTest {
        val song = studio.copy(isrc = "USABC2400001")
        val addon = MusicAddon("catalog", "Catalog", "https://music.test", resolvesIsrc = true)
        suspend fun lookup(field: String) = EclipseAddons(addon = { addon }, now = { 0 }) { url ->
            RawHttpResponse(200, "OK", url, """{"trackId":"1",$field}""", emptyMap())
        }.resolveRecording(addon, song)
        for (field in listOf(
            """"isrc":"USABC2400002"""", """"artist":"Different Artist"""", """"title":"January Lights (Live)"""",
            """"duration":210""", """"encrypted":true""",
        )) assertNull(lookup(field))
        assertTrue(checkNotNull(lookup(""""hiRes":true""")).lossless)
    }

    @Test
    fun catalogOnlyAddonResolvesAStableIdAndRefreshesAfterReset() = runTest {
        val requests = mutableListOf<String>()
        val root = "https://fixture.test"
        var installed: MusicAddon? = null
        val client = EclipseAddons(addon = { installed }, now = { 0 }) { url ->
            requests += url
            val body = when (url.removePrefix(root)) {
                "/manifest.json" -> """{"id":"fixture","name":"Fixture","resources":["catalog","stream"],"catalogs":[{"id":"releases","name":"Releases"}]}"""
                "/catalog/releases?skip=0" -> """{"items":[{"id":"7","title":"Sample","format":"flac","bitDepth":24,"sampleRate":96000},{"id":"a","type":"album","title":"Samples","lossless":true}]}"""
                "/stream/7" -> """{"url":"https://cdn.test/audio.flac?temporary=${requests.size}"}"""
                else -> error("Unexpected request")
            }
            RawHttpResponse(200, "OK", url, body, emptyMap())
        }
        val addon = client.read(root)
        installed = addon
        assertFalse(addon.searchable)
        val results = client.shelf(addon, addon.shelves.single())
        assertTrue(results.collections.single().lossless)
        val song = results.songs.single()
        assertTrue(song.lossless)
        assertEquals("FLAC · 24 bit · 96 kHz", song.qualityLabel())
        assertEquals("nuvio-addon://fixture/7", song.url)
        assertEquals(client.link(song.url), client.link(song.url))
        client.forget()
        client.link(song.url)
        assertEquals(2, requests.count { it.endsWith("/stream/7") })
    }
}
