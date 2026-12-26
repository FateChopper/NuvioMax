package com.nuvio.app.features.media

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleCatalogTest {
    private val asked = mutableListOf<String>()
    private fun catalog(answer: (String) -> String) = AppleCatalog { url -> asked += url; answer(url) }

    @Test
    fun aSearchFindsSongsArtistsAndAlbums() = runTest {
        val found = catalog { url ->
            when {
                "entity=song" in url -> """{"results":[
                    {"wrapperType":"track","kind":"song","trackId":11,"trackName":"Slow Tide","artistName":"Mira Vale","trackTimeMillis":187000,"artworkUrl100":"https://p.test/a.jpg/100x100bb.jpg"},
                    {"wrapperType":"track","kind":"music-video","trackId":12,"trackName":"Slow Tide","artistName":"Mira Vale"}]}"""
                "entity=album" in url -> """{"results":[{"wrapperType":"collection","collectionId":21,"collectionName":"Paper Lanterns","artistName":"Mira Vale"}]}"""
                else -> error("busy")
            }
        }.search(" slow & tide ")
        val song = found.songs.single()
        assertEquals(listOf("apple:song:11", "Slow Tide", "Mira Vale", "https://p.test/a.jpg/600x600bb.jpg"), listOf(song.id, song.title, song.artist, song.artworkUrl))
        assertEquals("nuvio-find://Slow%20Tide/Mira%20Vale/187000", song.url)
        assertEquals("apple:album:21", found.albums.single().id)
        // One that fails does not take the others with it, unless it is the songs.
        assertEquals(emptyList(), found.artists)
        assertTrue(asked.any { "term=slow%20%26%20tide&" in it })
        assertFailsWith<IllegalStateException> { catalog { error("busy") }.search("x") }
    }

    @Test
    fun theChartsAreRead() = runTest {
        val songs = catalog { """{"feed":{"results":[{"id":"1","name":"Embers","artistName":"Juno Hart","artworkUrl100":"https://p.test/1.jpg/100x100bb.png"},{"name":"No id"}]}}""" }.topSongs()
        assertEquals(listOf("Embers" to "Juno Hart"), songs.map { it.title to it.artist })
        // One entry comes without a list around it.
        val genre = catalog {
            """{"feed":{"entry":{"im:name":{"label":"Salt"},"im:artist":{"label":"The Quiet Pier"},"im:image":[{"label":"https://p.test/2.jpg/55x55bb.png"}],"id":{"attributes":{"im:id":"2"}}}}}"""
        }.topSongs("14")
        assertEquals(listOf("apple:song:2", "Salt", "https://p.test/2.jpg/600x600bb.png"), genre.single().let { listOf(it.id, it.title, it.artworkUrl) })
        assertTrue("genre=14" in asked.last())
        assertEquals(AudioKind.Podcast, catalog { """{"feed":{"results":[{"id":"3","name":"Harbour Talk"}]}}""" }.topPodcasts().single().kind)
    }

    @Test
    fun anAlbumIsInItsOrder() = runTest {
        val rows = listOf(2 to 1, 1 to 2, 1 to 1).joinToString(",") { (disc, number) ->
            """{"wrapperType":"track","kind":"song","trackId":$disc$number,"trackName":"$disc-$number","discNumber":$disc,"trackNumber":$number}"""
        }
        val songs = catalog { """{"results":[{"wrapperType":"collection","collectionId":9,"collectionName":"X"},$rows]}""" }
            .songs(AudioCollection("apple:album:9", AudioKind.Music, "X"))
        assertEquals(listOf("1-1", "1-2", "2-1"), songs.map { it.title })
        assertTrue("id=9&" in asked.single())
    }

    @Test
    fun aFeedGivesItsEpisodes() {
        val show = AudioCollection("apple:podcast:3", AudioKind.Podcast, "Harbour Talk", artworkUrl = "https://p.test/show.jpg")
        val episodes = podcastEpisodes(
            """<?xml version="1.0"?><rss><channel><title>Harbour Talk</title><itunes:image href="https://p.test/other.jpg"/>
            <item><title><![CDATA[Ropes & knots]]></title><guid isPermaLink="false">g2</guid><pubDate>Tue, 22 Dec 2026 10:00:00 GMT</pubDate><itunes:duration>1:02:03</itunes:duration>
              <enclosure url="http://a.test/2.mp3?x=1&amp;y=2" length="1" type="audio/mpeg"/><itunes:image href='https://p.test/2.jpg'/></item>
            <item><title>Tides &amp; time&#8217;s up</title><itunes:title>Short</itunes:title><itunes:duration>90</itunes:duration><enclosure type="audio/mpeg" url="https://a.test/1.mp3"/></item>
            <item><title>Seen</title><enclosure type="video/mp4" url="https://a.test/0.mp4"/></item><item><title>Text only</title></item></channel></rss>""",
            show,
        )
        assertEquals(listOf("Ropes & knots", "Tides & time’s up"), episodes.map { it.title })
        val (new, old) = episodes
        assertEquals(listOf("podcast:3/g2", "22 Dec 2026", "https://a.test/2.mp3?x=1&y=2", "https://p.test/2.jpg"), listOf(new.id, new.artist, new.url, new.artworkUrl))
        assertEquals(3_723_000 to 90_000L, new.durationMs.toInt() to old.durationMs)
        assertEquals("https://p.test/show.jpg", old.artworkUrl)
        assertTrue(new.isEpisode)
    }

    @Test
    fun aRadioStationIsReadFromTheNextServerWhenOneIsAway() = runTest {
        val stations = RadioCatalog { url ->
            asked += url
            if ("//all." in url) error("away")
            """[{"stationuuid":"u1","name":" Harbour FM ","url_resolved":"https://a.test/live","country":"Greece","bitrate":128,"hls":0,"favicon":"http://a.test/i.png"},
                {"stationuuid":"u2","name":"Pieces","url_resolved":"https://a.test/x.m3u8","hls":1},{"stationuuid":"u3","name":"Open","url_resolved":"http://a.test/open","hls":0}]"""
        }.stations("sea side")
        assertEquals(listOf("radio:u1", "Harbour FM", "Greece · 128 kbps", "https://a.test/live", null), stations.single().let { listOf(it.id, it.title, it.artist, it.url, it.artworkUrl) })
        assertTrue(asked.size == 2 && asked.last().endsWith("&name=sea%20side"))
    }

    private fun song(title: String, artist: String, ms: Long = 0) = AudioTrack("$title/$artist", title, artist, "x", durationMs = ms)

    @Test
    fun theSameSongIsKnownByItsWords() {
        val wanted = Wanted(song("Slow Tide (feat. Juno Hart)", "Mira Vale & Kestrel", 187_000))
        assertTrue(wanted.matches(song("Slow Tide [2019 Remaster]", "Mira Vale")))
        assertTrue(wanted.matches(song("Slow Tide - Remastered 2011", "mira vale", 190_000)))
        assertTrue(Wanted(song("Hélène", "The Quiet Pier")).matches(song("Quiet Pier Helene", "")))
        assertFalse(wanted.matches(song("Slow Tide (Live)", "Mira Vale")))
        assertFalse(wanted.matches(song("Slow Tide", "Mira Vale", 260_000)))
        assertFalse(wanted.matches(song("Slow Tide", "Somebody Else")))
        assertFalse(wanted.matches(song("Slow Tide", "")))
        assertTrue(Wanted(song("Μέλισσα", "Άννα")).matches(song("μελισσα", "αννα")))
    }

    @Test
    fun theVideoOfTheSongComesFirst() {
        val found = listOf(
            youTubeSong("live0000000", "Mira Vale - Slow Tide (Live)", durationMs = 188_000),
            youTubeSong("long0000000", "Slow Tide 1 hour", durationMs = 3_600_000),
            youTubeSong("other000000", "Another Song", durationMs = 187_000),
            youTubeSong("right000000", "Mira Vale - Slow Tide (Official Audio)", durationMs = 187_000),
        )
        assertEquals("right000000", bestVideos(song("Slow Tide", "Mira Vale", 187_000), found).first())
        assertEquals("live0000000", bestVideos(song("Slow Tide (Live)", "Mira Vale", 188_000), found).first())
    }

    @Test
    fun aBookIsKnownByItsTitleAndAuthor() {
        fun book(title: String, creator: String) = AudioCollection("b", AudioKind.Book, title, creator)
        val wanted = book("The Lamp Keeper: A Novel", "Edith Marsh")
        assertTrue(sameBook(wanted, book("The Lamp Keeper", "E. Marsh")))
        assertTrue(sameBook(wanted, book("Edith Marsh The Lamp Keeper", "")))
        assertFalse(sameBook(wanted, book("The Lamp Keeper", "T. Alder")))
        assertFalse(sameBook(wanted, book("The Lamp", "E. Marsh")))
    }

    @Test
    fun aPodcastGoesOnWithItsEpisodeAndNotItsNumber() {
        val show = AudioCollection("apple:podcast:3", AudioKind.Podcast, "Harbour Talk")
        val (old, new) = song("Old", "") to song("New", "")
        val place = BookProgress(show, 0, 5_000, 1, 0, old)
        assertEquals(1, place.placeIn(listOf(new, old)))
        assertNull(place.placeIn(listOf(new)))
        assertEquals(0, place.copy(track = null).placeIn(listOf(new)))
    }

    @Test
    fun downloadsAndRecentSongsAreKeptOnce() {
        val (a, b) = song("A", "") to song("B", "")
        val library = MediaLibrary().played(a).played(b).played(a).withDownloads(listOf(a, a), null).withDownloads(listOf(a, b), null).downloaded(a.id)
        assertEquals(listOf(a, b), library.recent)
        assertEquals(listOf(true, false), library.downloads.map { it.done })
        assertEquals(DownloadState.Done, library.downloadState(a.id, emptyMap()))
        assertEquals(DownloadState.Failed, library.downloadState(b.id, mapOf(b.id to DownloadProgress(failed = true))))
        assertNull(library.downloadState("c", emptyMap()))
        assertTrue(fileName(1, a.url).startsWith("1-") && fileName(1, "a") != fileName(1, "b"))
    }
}
