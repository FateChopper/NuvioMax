package com.nuvio.app.features.media

import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryProviderState
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.CloudSource
import com.nuvio.app.features.debrid.DebridProviders
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudAudioTest {
    private fun item(name: String, vararg files: String, progress: Float? = null) = CloudLibraryItem(
        providerId = "torbox",
        providerName = "TorBox",
        id = "7",
        type = CloudLibraryItemType.Torrent,
        name = name,
        progressFraction = progress,
        files = files.mapIndexed { index, file -> CloudLibraryFile("$index", file, playable = file.endsWith(".mkv")) },
    )

    private fun shelf(kind: AudioKind, vararg items: CloudLibraryItem) =
        CloudLibraryUiState(isLoaded = true, providers = listOf(CloudLibraryProviderState(DebridProviders.Torbox, items = items.toList()))).shelf(kind)

    @Test
    fun anAlbumIsPlayedInItsOrder() {
        val album = item("Mira Vale - Paper Lanterns (2019) [FLAC]", "02 - Slow Tide.flac", "cover.jpg", "01. Mira Vale - Copper Sky.flac", "10 Embers.flac")
        assertEquals("Mira Vale" to "Paper Lanterns (2019)", album.audioCollection().run { creator to title })
        assertEquals(listOf("Copper Sky", "Slow Tide", "Embers"), album.audioTracks().map { it.title })
        assertEquals(setOf("Mira Vale"), album.audioTracks().map { it.artist }.toSet())
        assertEquals("nuvio-cloud://torbox/Torrent/7/2", album.audioTracks().first().url)
    }

    @Test
    fun discsFollowEachOther() {
        assertEquals(listOf("C", "A", "B"), item("Box", "2-01 A.mp3", "2-02 B.mp3", "1-05 C.mp3").audioTracks().map { it.title })
        // Two that both start at 1 stay as the cloud lists them.
        assertEquals(listOf("A", "B", "C", "D"), item("Box", "01 A.mp3", "02 B.mp3", "01 C.mp3", "02 D.mp3").audioTracks().map { it.title })
    }

    @Test
    fun aSongOnItsOwnIsASong() {
        val shelf = assertIs<CloudShelf.Ready>(shelf(AudioKind.Music, item("Lowlight - 99 Red Kites.mp3", "Lowlight - 99 Red Kites.mp3")))
        assertEquals(emptyList(), shelf.collections)
        assertEquals("99 Red Kites" to "Lowlight", shelf.songs.single().run { title to artist })
    }

    @Test
    fun oneIndexPerCloudSnapshotAndNoReuseAfterReset() {
        val album = item("Mira Vale - Night", "01 Copper Sky.flac", "02 Slow Tide.flac")
        val cloud = CloudLibraryUiState(isLoaded = true, providers = listOf(CloudLibraryProviderState(DebridProviders.Torbox, items = listOf(album))))
        val index = CloudAudio.musicIn(cloud)
        val query = AudioTrack("query", "Slow Tide", "Mira Vale", "nuvio-find://query")
        assertEquals(album.audioTracks().last(), index.matches(query).single())
        kotlin.test.assertSame(index.songs, cloud.songs())
        val search = index.search("VALE   TiDe")
        assertEquals(listOf("Slow Tide"), search.map { it.title })
        kotlin.test.assertSame(search, index.search("VALE   TiDe"))
        assertTrue(index.search("missing").isEmpty())
        assertEquals(index.songs, index.search(" "))
        kotlin.test.assertTrue(CloudAudio.musicIn(cloud.copy(providers = emptyList())).matches(query).isEmpty())
        val latest = CloudAudio.musicIn(cloud)
        CloudAudio.reset()
        kotlin.test.assertNotSame(latest, CloudAudio.musicIn(cloud))
    }

    @Test
    fun aTorBoxAlbumListsEachTrackOnceButKeepsOtherFormatsForRecovery() {
        val album = item("Vale - Fixture", "01 Sound.mp3", "01 Sound.flac", "02 Sound (Live).flac", "cover.jpg")
        val cloud = CloudLibraryUiState(isLoaded = true, providers = listOf(CloudLibraryProviderState(DebridProviders.Torbox, items = listOf(album))))
        val index = CloudAudio.musicIn(cloud)
        assertEquals(listOf("Sound", "Sound (Live)"), index.songs.map { it.title })
        val studio = index.songs.first()
        val copies = index.matches(studio)
        assertEquals(listOf("FLAC", "MP3"), copies.map { it.audioFormat })
        assertEquals(listOf("1", "0"), copies.map { it.url.substringAfterLast('/') })
        assertEquals(listOf(true, false), copies.map { it.lossless })
        assertEquals(2, copies.distinctBy { it.id }.size)
        assertEquals(listOf(index.songs.last()), index.matches(index.songs.last()))
    }

    @Test
    fun filmsAndUnfinishedDownloadsAreLeftOut() {
        val film = item("A Film", "film.mkv", "theme.mp3")
        val unfinished = item("An Album", "01 A.mp3", "02 B.mp3", progress = 0.4f)
        val book = item("The Lamp Keeper", "The Lamp Keeper.m4b")
        assertEquals(CloudShelf.Ready(emptyList(), emptyList()), shelf(AudioKind.Music, film, unfinished, book))
        assertEquals(listOf("The Lamp Keeper"), assertIs<CloudShelf.Ready>(shelf(AudioKind.Book, film, unfinished, book)).collections.map { it.title })
    }

    @Test
    fun oneVersionOfASongIsEnough() {
        fun files(vararg files: Pair<String, Long>) =
            item("Box").copy(files = files.mapIndexed { index, (name, size) -> CloudLibraryFile("$index", name, sizeBytes = size, playable = false) }).audioTracks().map { it.url.last() }
        assertEquals(listOf('1', '4'), files("a_01_x_64kb.mp3" to 1, "a_01_x_128kb.mp3" to 2, "a_01_x.ogg" to 1, "a_02_x.mp3" to 1, "a_02_x.flac" to 5))
        // The first songs of two discs.
        assertEquals(4, files("01.mp3" to 1, "01.flac" to 5, "01.mp3" to 1, "01.flac" to 5).size)
    }

    @Test
    fun aCopyOfAFreeBookPlaysFromTheCloud() {
        val book = AudioCollection("lamp_librivox", AudioKind.Book, "The Lamp Keeper", "E. Marsh")
        fun cloud(vararg items: CloudLibraryItem) =
            CloudLibraryUiState(isLoaded = true, providers = listOf(CloudLibraryProviderState(DebridProviders.Torbox, items = items.toList())))
        val copy = item("lamp_librivox", "lamp_01 a_64kb.mp3", "lamp_01 a_128kb.mp3", "cover.jpg", progress = 1f)
        val url = "https://archive.org/download/lamp_librivox/lamp_01%20a_128kb.mp3"
        assertEquals("nuvio-cloud://torbox/Torrent/7/1", cloud(copy).copyOfFile(url))
        assertNull(cloud(copy).copyOfFile("https://archive.org/download/lamp_librivox/lamp_02.mp3"))
        assertNull(cloud(copy).copyOfFile("https://archive.org/download/other/lamp_01%20a_128kb.mp3"))
        assertNull(cloud(copy.copy(progressFraction = 0.5f)).copyOfFile(url))
        assertNull(cloud(copy.copy(files = copy.files + copy.files)).copyOfFile(url))
        // It shows as the book it is, and an unknown one as its file name says.
        assertEquals(listOf(book), assertIs<CloudShelf.Ready>(cloud(copy).shelf(AudioKind.Book, listOf(book))).collections)
        assertEquals(emptyList(), assertIs<CloudShelf.Ready>(cloud(copy).shelf(AudioKind.Music, listOf(book))).collections)
        assertEquals("lamp librivox", assertIs<CloudShelf.Ready>(cloud(copy).shelf(AudioKind.Book)).collections.single().title)
    }

    @Test
    fun theArchiveSharesATorrentOfEachItem() = runTest {
        val files = """{"result":[{"name":"x.mp3","format":"VBR MP3"},{"name":"x_archive.torrent","format":"Archive BitTorrent","btih":"f7b45761a8eec0fac8a7f5f885e38ece864ecfd9"}]}"""
        val magnet = ArchiveCatalog { files }.magnet("a.b_c")!!
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:f7b45761a8eec0fac8a7f5f885e38ece864ecfd9&dn=a.b_c&tr=http%3A%2F%2Fbt1.archive.org%3A6969%2Fannounce"), magnet)
        assertEquals(CloudSource.Kind.Magnet, CloudSource.of(magnet)?.kind)
        assertNull(ArchiveCatalog { """{"result":[]}""" }.magnet("a"))
    }

    @Test
    fun withoutAnAccountTheUserIsAskedToConnectOne() {
        assertEquals(CloudShelf.Loading, CloudLibraryUiState().shelf(AudioKind.Music))
        assertEquals(CloudShelf.NotConnected, CloudLibraryUiState(isLoaded = true).shelf(AudioKind.Music))
    }

    @Test
    fun aPlaylistHoldsASongOnce() {
        val song = AudioTrack("a", "A", url = "https://a.test/a.mp3")
        val library = MediaLibrary(playlists = listOf(Playlist("1", "Evening", emptyList())))
        val added = library.added(song, "1").added(song, "1")
        assertEquals(listOf(song), added.playlist("playlist:1")?.tracks)
        assertEquals(library, added.removed("a", "1"))
    }
}
