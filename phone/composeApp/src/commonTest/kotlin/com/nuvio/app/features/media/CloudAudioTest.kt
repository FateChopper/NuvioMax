package com.nuvio.app.features.media

import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryItemType
import com.nuvio.app.features.cloud.CloudLibraryProviderState
import com.nuvio.app.features.cloud.CloudLibraryUiState
import com.nuvio.app.features.debrid.DebridProviders
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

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
    fun filmsAndUnfinishedDownloadsAreLeftOut() {
        val film = item("A Film", "film.mkv", "theme.mp3")
        val unfinished = item("An Album", "01 A.mp3", "02 B.mp3", progress = 0.4f)
        val book = item("The Lamp Keeper", "The Lamp Keeper.m4b")
        assertEquals(CloudShelf.Ready(emptyList(), emptyList()), shelf(AudioKind.Music, film, unfinished, book))
        assertEquals(listOf("The Lamp Keeper"), assertIs<CloudShelf.Ready>(shelf(AudioKind.Book, film, unfinished, book)).collections.map { it.title })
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
