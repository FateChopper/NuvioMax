package com.nuvio.app.features.media

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaCatalogTest {
    private val book = AudioCollection("some_book", AudioKind.Book, "Some Book", "A. Writer", "art")

    /** Answers every request with [answer] and keeps what was asked. */
    private class Web(private val answer: String) {
        val asked = mutableListOf<String>()
        suspend fun get(url: String): String = answer.also { asked += url }
    }

    @Test
    fun booksAreReadFromTheArchive() = runTest {
        val web = Web(
            """{"response":{"docs":[
                {"identifier":"holmes","title":"Sherlock Holmes","creator":["A. Doyle","B. Reader"],"runtime":"10:17:59"},
                {"identifier":"holmes","title":"Twice"},
                {"identifier":"untitled"}
            ]}}""",
        )
        val books = ArchiveCatalog("https://a.test", web::get).books("sherlock \"doyle\" OR", "mystery")
        assertEquals(listOf(AudioCollection("holmes", AudioKind.Book, "Sherlock Holmes", "A. Doyle, B. Reader", "https://a.test/services/img/holmes", 37_079_000)), books)
        val asked = web.asked.single()
        assertTrue("subject%3A%22mystery%22" in asked, asked)
        // Each word is quoted, so nothing typed can act as a sign of the query.
        assertTrue("title%3A%22doyle%22" in asked && "title%3A%22OR%22" in asked, asked)
    }

    @Test
    fun eachRecordingIsListedOnceInItsBestVersion() = runTest {
        val web = Web(
            """{"result":[
                {"name":"b 2.mp3","format":"VBR MP3","title":"Two","track":"2/3","length":"65:06","source":"original"},
                {"name":"b 2_64kb.mp3","format":"64Kbps MP3","title":"Two","length":"65:06","original":"b 2.mp3"},
                {"name":"z1.flac","format":"Flac","title":"One","track":"1","length":"28.2","source":"original"},
                {"name":"z1.mp3","format":"VBR MP3","length":"00:28","original":"z1.flac"},
                {"name":"a3.mp3","format":"VBR MP3","title":"03 - Three","track":"3/3"},
                {"name":"secret.mp3","format":"VBR MP3","title":"Hidden","track":"4","private":"true"},
                {"name":"cover.jpg","format":"JPEG"}
            ]}""",
        )
        // The original's track number and title stand in for those its copy lacks.
        val tracks = ArchiveCatalog("https://a.test", web::get).tracks(book)
        assertEquals(listOf("One", "Two", "Three"), tracks.map { it.title })
        assertEquals("https://a.test/download/some_book/b%202.mp3", tracks[1].url)
        assertEquals(listOf(28_200L, 3_906_000L, 0L), tracks.map { it.durationMs })
    }

    @Test
    fun onlyAdsAreKeptFromYouTube() {
        assertTrue(SiteAds.isAd("googleads.g.doubleclick.net", "/pagead/id"))
        assertTrue(SiteAds.isAd("m.youtube.com", "/pagead/adview"))
        assertFalse(SiteAds.isAd("m.youtube.com", "/youtubei/v1/player"))
        assertFalse(SiteAds.isAd("rr4---sn-abc.googlevideo.com", "/videoplayback"))
        assertFalse(SiteAds.isAd("notdoubleclick.net", "/"))
        assertFalse(SiteAds.isAd(null, null))
    }

    @Test
    fun songsThatMustBeBoughtAreLeftOut() = runTest {
        val web = Web(
            """{"data":[
                {"id":"D7KyD","title":"Open","duration":241,"user":{"name":"Someone"},"artwork":{"150x150":"s","480x480":"m","1000x1000":"l","mirrors":["https://a.test"]},"is_streamable":true,"access":{"stream":true}},
                {"id":"x1","title":"Paid","duration":1,"access":{"stream":false}},
                {"id":"x2","title":"Gone","duration":1,"is_streamable":false},
                {"id":"x3","title":"Bare","artwork":null,"user":null,"access":null}
            ]}""",
        )
        val songs = AudiusCatalog("https://b.test/v1", web::get).search(" lo & behold ")
        assertEquals(listOf("Open", "Bare"), songs.map { it.title })
        assertEquals(AudioTrack("audius:D7KyD", "Open", "Someone", "https://b.test/v1/tracks/D7KyD/stream?app_name=Nuvio", "m", 241_000), songs[0])
        assertEquals("https://b.test/v1/tracks/search?query=lo%20%26%20behold&app_name=Nuvio", web.asked.single())
    }

    @Test
    fun timesAreReadAndWritten() {
        assertEquals(3_906_740, mediaDurationMs("3906.74"))
        assertEquals(4_334_000, mediaDurationMs("1:12:14"))
        assertEquals(0, mediaDurationMs("about an hour"))
        assertEquals(0, mediaDurationMs(null))
        assertEquals("3:05", mediaTime(185_000))
        assertEquals("1:02:03", mediaTime(3_723_999))
    }

    @Test
    fun channelsOfStreamSitesCanBeKept() {
        assertEquals("https://m.twitch.tv/some_one", VideoSite.Twitch.saveable("https://www.twitch.tv/Some_One/videos?filter=all"))
        assertEquals("https://kick.com/someone", VideoSite.Kick.saveable("https://kick.com/someone"))
        assertNull(VideoSite.Twitch.saveable("https://m.twitch.tv/directory/category/music"))
        assertNull(VideoSite.Twitch.saveable("https://m.twitch.tv/"))
        assertNull(VideoSite.Kick.saveable("https://m.twitch.tv/someone"))
        assertTrue(VideoSite.Twitch.staysInApp("https://passport.twitch.tv/x"))
        assertFalse(VideoSite.Twitch.staysInApp("https://nottwitch.tv/x"))
        assertEquals("Someone", VideoSite.Twitch.title("Someone - Twitch"))
        assertEquals("https://m.twitch.tv/search?term=cats%20%26%20dogs", streamSearch(VideoSite.Twitch, " cats & dogs "))
        assertEquals("https://kick.com/someone", streamSearch(VideoSite.Twitch, "https://kick.com/someone"))
        assertTrue(streamSearch(VideoSite.YouTube, "news").endsWith("search_query=news&sp=EgJAAQ%253D%253D"))
    }

    @Test
    fun onlyYouTubeStaysInTheApp() {
        assertTrue(VideoSite.YouTube.staysInApp("https://m.youtube.com/watch?v=abcdefghijk"))
        assertTrue(VideoSite.YouTube.staysInApp("https://consent.google.com/ml?continue=x"))
        assertFalse(VideoSite.YouTube.staysInApp("https://youtube.com.evil.test/watch"))
        assertFalse(VideoSite.YouTube.staysInApp("https://evil.test/?u=youtube.com"))
        assertFalse(VideoSite.YouTube.staysInApp("intent://www.youtube.com/#Intent;end"))
        assertEquals("https://youtu.be/abcdefghijk", VideoSite.YouTube.open(" https://youtu.be/abcdefghijk "))
        assertEquals("https://m.youtube.com/results?search_query=cats%20%26%20dogs", VideoSite.YouTube.open("cats & dogs"))
    }

    @Test
    fun videosAndChannelsAreKeptWithoutTheRestOfTheirLink() {
        val video = "https://m.youtube.com/watch?v=abcdefghijk"
        assertEquals(video, VideoSite.YouTube.saveable("https://m.youtube.com/watch?v=abcdefghijk&t=30&list=PL1"))
        assertEquals(video, VideoSite.YouTube.saveable("https://www.youtube.com/shorts/abcdefghijk?feature=share"))
        assertEquals(video, VideoSite.YouTube.saveable("https://youtu.be/abcdefghijk?si=1"))
        assertEquals("https://m.youtube.com/@someone", VideoSite.YouTube.saveable("https://m.youtube.com/@someone/videos"))
        assertEquals("https://m.youtube.com/channel/UC123", VideoSite.YouTube.saveable("https://m.youtube.com/channel/UC123/about"))
        assertNull(VideoSite.YouTube.saveable("https://m.youtube.com/results?search_query=x"))
        assertNull(VideoSite.YouTube.saveable("https://m.youtube.com/"))
        assertEquals("Some video", VideoSite.YouTube.title("(3) Some video - YouTube"))
        assertEquals(video, VideoSite.YouTube.saveable("https://music.youtube.com/watch?v=abcdefghijk&list=RDAMVM1"))
        assertEquals("https://m.youtube.com/watch?v=abcdefghijk", VideoSite.YouTube.open("https://music.youtube.com/watch?v=abcdefghijk"))
        assertEquals("https://m.youtube.com/", YouTube.plain("https://music.youtube.com"))
        assertEquals("https://m.youtube.com/playlist?list=PL1", VideoSite.YouTube.saveable("https://m.youtube.com/playlist?list=PL1"))
        assertNull(VideoSite.YouTube.saveable("https://m.youtube.com/playlist"))
        assertNull(VideoSite.YouTube.saveable("https://music.youtube.com/"))
        assertEquals("Some song", VideoSite.YouTube.title("Some song | YouTube Music"))
    }

    @Test
    fun eachDownloadSnapshotNeedsOnlyOnePassEvenForALargeAlbum() {
        val tracks = List(1_000) { AudioTrack("part$it", "Part $it", url = "file:///$it") }
        var reads = 0
        val downloads = object : AbstractList<AudioDownload>() {
            override val size = tracks.size
            override fun get(index: Int): AudioDownload {
                reads++
                return AudioDownload(tracks[index], book)
            }
        }
        val library = MediaLibrary(downloads = downloads)
        for (track in tracks) assertEquals(track, library.download(track.id)?.track)
        assertNull(library.download("unlisted"))
        assertTrue(reads <= tracks.size, "Repeated scans of the download list: $reads reads")

        val updated = library.downloaded("part0")
        assertEquals(true, updated.download("part0")?.done)
        assertEquals(false, library.download("part0")?.done)
        val duplicate = AudioDownload(tracks.first().copy(url = "file:///duplicate"))
        assertEquals(tracks.first(), library.copy(downloads = downloads + duplicate).download("part0")?.track)
    }

    @Test
    fun aBookMovesToTheFrontWhenItIsListenedTo() {
        val other = book.copy(id = "other")
        val library = MediaLibrary()
            .withProgress(BookProgress(book, 0, 5, 3, 1))
            .withProgress(BookProgress(other, 0, 5, 3, 2))
            .withProgress(BookProgress(book, 1, 7, 3, 3))
        assertEquals(listOf("some_book" to 1, "other" to 0), library.books.map { it.book.id to it.chapter })
        assertEquals(listOf("other"), library.withoutProgress(book.id).books.map { it.book.id })
    }

    @Test
    fun audiobookFilesOfOneAlbumAreOneBook() {
        fun file(id: String, album: String, isBook: Boolean) = PhoneTrack(AudioTrack(id, "Part $id", "Writer", id, durationMs = 1_000), album, album, isBook)
        val books = phoneBooks(listOf(file("1", "Novel", true), file("2", "Novel", true), file("3", "Songs", false), file("4", "", true)))
        assertEquals(listOf("Novel" to 2_000L, "Part 4" to 1_000L), books.map { it.title to it.durationMs })
    }
}
