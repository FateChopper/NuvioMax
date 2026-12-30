package com.nuvio.app.features.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FreeCatalogsTest {
    private fun song(title: String, artist: String, id: String, lossless: Boolean = false, durationMs: Long = 0) =
        AudioTrack(id, title, artist, "https://a.test/$id", durationMs = durationMs, lossless = lossless)

    private fun album(title: String, creator: String, id: String, lossless: Boolean = false) = AudioCollection(id, AudioKind.Music, title, creator, lossless = lossless)

    @Test
    fun openverseGivesMusicAndNoSounds() = runTest {
        var asked = ""
        val songs = OpenverseCatalog {
            asked = it
            """{"results":[
                {"id":"1","title":"Balade &amp; nocturne","creator":"Daniel H","url":"https://a.test/?trackid=1&format=mp32","source":"jamendo","category":"music","filetype":"mp32","duration":240000,"thumbnail":"https://a.test/t"},
                {"id":"2","title":"Prelude","creator":"F. Chopin","url":"https://a.test/2.flac","source":"wikimedia_audio","category":null,"filetype":"flac","duration":252471},
                {"id":"3","title":"En-uk-night","creator":"A","url":"https://a.test/3.ogg","source":"wikimedia_audio","category":null,"filetype":"ogg","duration":1200},
                {"id":"4","title":"Rain","creator":"B","url":"https://a.test/4.mp3","source":"freesound","category":"sound_effect","filetype":"mp3","duration":90000}]}"""
        }.songs(" slow tide ")
        assertEquals("https://api.openverse.org/v1/audio/?q=slow%20tide", asked)
        assertEquals(listOf("Balade & nocturne", "Prelude"), songs.map { it.title })
        assertEquals(listOf(false, true), songs.map { it.lossless })
        assertTrue(songs.all { it.mayKeep })
    }

    @Test
    fun openAudioOnlyGivesWhatHasALicence() = runTest {
        val songs = OpenAudioCatalog("https://o.test") {
            """{"results":[
                {"id":7,"title":"Night","license":"cc-by-4.0","content_category":"music","listen_url":"/api/v2/listen/x/","artist_credit":[{"credit":"Mira","joinphrase":" & "},{"credit":"Juno","joinphrase":""}],"uploads":[{"duration":375,"extension":"flac"}]},
                {"id":8,"title":"No licence","license":null,"listen_url":"/x","artist_credit":[],"uploads":[{"duration":1,"extension":"mp3"}]},
                {"id":9,"title":"Talk","license":"cc-by-4.0","content_category":"podcast","listen_url":"/x","artist_credit":[],"uploads":[{"duration":1,"extension":"mp3"}]}]}"""
        }.songs("night")
        assertEquals(AudioTrack("openaudio:7", "Night", "Mira & Juno", "https://o.test/api/v2/listen/x/", null, 375_000, lossless = true, mayKeep = true), songs.single())
    }

    @Test
    fun polishBooksHaveTheirChapters() = runTest {
        val catalog = WolneLekturyCatalog("https://w.test") { url ->
            if (url.endsWith("/audiobooks/")) """[{"slug":"wyspa","title":"Wyspa","author":"J. Verne","simple_thumb":"https://w.test/t.jpg"}]"""
            else """{"media":[{"type":"daisy","name":"x","url":"https://w.test/x.zip"},{"type":"mp3","name":"01. J. Verne, Wyspa, Burza","artist":"A. Reader","url":"https://w.test/1.mp3"}]}"""
        }
        val book = catalog.books().single()
        assertEquals("J. Verne", book.creator)
        val chapter = catalog.chapters(book).single()
        assertEquals(listOf("Burza", "A. Reader", "https://w.test/1.mp3"), listOf(chapter.title, chapter.artist, chapter.url))
        assertFalse(book.isFromArchive)
    }

    @Test
    fun aSongIsListedOnceAndLossless() {
        val own = listOf(song("Slow Tide", "Mira Vale", "cloud", durationMs = 187_000))
        val web = listOf(song("Slow Tide (Remastered 2019)", "Mira Vale & Juno", "web", lossless = true, durationMs = 188_000), song("Slow Tide", "Mira Vale", "live", durationMs = 400_000), song("Other", "Mira Vale", "other"))
        assertEquals(listOf("web", "live", "other"), mergedSongs("slow tide", listOf(own, web)).map { it.id })
        assertEquals(listOf("cloud", "live", "other"), mergedSongs("slow tide", listOf(own, web), wantLossless = false).map { it.id })
        // What has all the words comes before what only has some, whoever it is from.
        assertEquals("live", mergedSongs("tide", listOf(listOf(web[2]), listOf(web[1]))).first().id)
    }

    @Test
    fun anAlbumIsListedOnceButTwoConcertsAreTwo() {
        val own = listOf(album("Night Harbour", "Mira Vale", "own"))
        val web = listOf(album("Night harbour", "Mira Vale", "web", lossless = true), album("Live at the pier", "Kestrel", "a"), album("Live at the pier", "Kestrel", "b"))
        assertEquals(listOf("web", "a", "b"), mergedAlbums(listOf(own, web)).map { it.id })
        assertEquals(listOf("own", "a", "b"), mergedAlbums(listOf(own, web), wantLossless = false).map { it.id })
    }

    @Test
    fun catalogExtrasPreserveEditionsAndOmitMatchesByIdOrName() {
        val playable = listOf(album("One", "The Artist", "first"), album("One", "The Artist", "second"))
        val sameName = album("ONE", "Artist", "other")
        val sameId = album("Changed", "Artist", "second")
        val untouched = listOf(album("Two", "Artist", "a"), album("Two", "Artist", "b"))
        assertEquals(untouched, unlistedAlbums(playable, listOf(sameName, sameId) + untouched))
        val upgraded = sameName.copy(lossless = true)
        assertEquals(listOf(playable[0], upgraded), mergedAlbums(listOf(playable, emptyList(), listOf(upgraded))))
    }

    @Test
    fun oneSourceThatIsDownDoesNotStopTheOthers() = runTest {
        assertEquals(listOf(listOf(1)), askAll({ listOf(1) }, { error("down") }))
        assertFailsWith<IllegalStateException> { askAll<Int>({ error("down") }, { error("down") }) }
    }

    @Test
    fun aSlowSourceIsLeftOutAndCountsAsNotAsked() = runTest {
        var missed = 0
        assertEquals(listOf(listOf(1)), askAll({ listOf(1) }, { awaitCancellation() }, patience = 6.seconds) { missed++ })
        assertEquals(1, missed)
        assertEquals(listOf(listOf(1), emptyList()), askAll({ listOf(1) }, { emptyList() }) { missed++ })
        assertEquals(1, missed)
    }

    @Test
    fun allSourcesTimingOutIsARecoverableFailureButTheCallerCanStillCancel() = runTest {
        val failure = assertFailsWith<IllegalStateException> {
            askAll<Int>({ awaitCancellation() }, { awaitCancellation() }, patience = 6.seconds)
        }
        assertFalse(failure is CancellationException)
        assertNull(withTimeoutOrNull(1.seconds) {
            askAll<Int>({ awaitCancellation() }, patience = 6.seconds)
        })
    }

    @Test
    fun theArchivePlaysTheLosslessCopyAndTheSongStaysTheSame() = runTest {
        val files = """{"result":[
            {"name":"01.flac","format":"Flac","title":"One","track":"1","length":"28.2"},
            {"name":"01.mp3","format":"VBR MP3","length":"00:28","original":"01.flac"},
            {"name":"02.shn","format":"Shorten","title":"Two","track":"2"},
            {"name":"02.mp3","format":"VBR MP3","length":"00:30","original":"02.shn"}]}"""
        val archive = ArchiveCatalog("https://a.test") { files }
        val best = archive.tracks(album("Pier", "Kestrel", "pier"))
        val small = archive.tracks(album("Pier", "Kestrel", "pier"), lossless = false)
        assertEquals(listOf("https://a.test/download/pier/01.flac", "https://a.test/download/pier/02.mp3"), best.map { it.url })
        assertEquals(listOf(true, false), best.map { it.lossless })
        assertEquals("https://a.test/download/pier/01.mp3", small.first().url)
        assertEquals(small.map { it.id }, best.map { it.id })
        assertEquals(listOf("One", "Two"), best.map { it.title })
    }

    @Test
    fun albumsOfTheArchiveSayWhoMadeThemAndWhetherTheyAreLossless() = runTest {
        var asked = ""
        val albums = ArchiveCatalog("https://a.test") {
            asked = it
            """{"response":{"docs":[{"identifier":"jamendo-1","title":"Mira Vale - Night - Day","format":["VBR MP3"]},{"identifier":"x","title":"A - B","creator":"C","format":["Flac","VBR MP3"]}]}}"""
        }.albums("night", lossless = true)
        assertEquals(listOf("Mira Vale" to "Night - Day", "C" to "A - B"), albums.map { it.creator to it.title })
        assertEquals(listOf(false, true), albums.map { it.lossless })
        assertFalse("VBR" in asked, asked)
    }

    /** They were kept as songs once, and are videos. */
    @Test
    fun songsOfYouTubeBecomeSavedVideos() {
        val video = AudioTrack("youtube:abcdefghijk", "Slow Tide", url = "nuvio-youtube://abcdefghijk")
        val other = song("Other", "Kestrel", "other")
        val library = MediaLibrary(
            songs = listOf(video, other),
            recent = listOf(video),
            playlists = listOf(Playlist("1", "Mine", listOf(other, video))),
            pages = listOf(SavedPage("https://music.youtube.com/playlist?list=PL1", "Evening")),
        ).withoutYouTubeSongs()
        assertEquals(listOf(other), library.songs)
        assertEquals(listOf(other), library.playlists.single().tracks)
        assertTrue(library.recent.isEmpty())
        assertEquals(listOf("https://m.youtube.com/playlist?list=PL1", "https://m.youtube.com/watch?v=abcdefghijk"), library.pages.map { it.url })
        assertEquals(library, library.withoutYouTubeSongs())
    }
}
