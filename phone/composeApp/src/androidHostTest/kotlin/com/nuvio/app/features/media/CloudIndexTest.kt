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
import kotlin.test.assertSame

class CloudIndexTest {
    private fun item(id: String, name: String, progress: Float = 1f) = CloudLibraryItem(
        "torbox", "TorBox", id, CloudLibraryItemType.WebDownload, name,
        progressFraction = progress,
        files = listOf(CloudLibraryFile("0", "$name.flac", playable = false)),
    )

    private fun cloud(items: List<CloudLibraryItem>) = CloudLibraryUiState(
        isLoaded = true,
        providers = listOf(CloudLibraryProviderState(DebridProviders.Torbox, items = items)),
    )

    @Test
    fun knownAlbumsRequireOnlyOneVisitPerCloudItem() {
        val saved = List(250) { AudioCollection("record_$it", AudioKind.Music, "Record $it") }
        var visits = 0
        val items = object : AbstractList<CloudLibraryItem>() {
            override val size = saved.size
            override fun get(index: Int): CloudLibraryItem {
                visits++
                return item("$index", " RECORD_${lastIndex - index} ")
            }
        }
        val shelf = assertIs<CloudShelf.Ready>(cloud(items).shelf(AudioKind.Music, saved))
        assertEquals(saved, shelf.collections)
        assertEquals(emptyList(), shelf.songs)
        assertEquals(items.size, visits)
    }

    @Test
    fun aPartialCopyDoesNotHideAnotherCompletedCopyOrLeakBookFilesIntoMusic() {
        val music = AudioCollection("record", AudioKind.Music, "Record")
        val book = AudioCollection("story", AudioKind.Book, "Story")
        val incomplete = music.copy(id = "later")
        val items = listOf(
            item("0", "record", 0.3f), item("1", "later", 0.5f),
            item("2", "story"), item("3", "record"), item("4", "Single"),
        )
        val saved = listOf(music, book, incomplete)
        val shelf = assertIs<CloudShelf.Ready>(cloud(items).shelf(AudioKind.Music, saved))
        assertEquals(listOf(music), shelf.collections)
        assertEquals("Single", shelf.songs.single().title)
        assertEquals(listOf(book), assertIs<CloudShelf.Ready>(cloud(items).shelf(AudioKind.Book, saved)).collections)
    }

    @Test
    fun extendingAndErasingAQueryReturnTheSameSongsAsAFreshSearch() {
        val snapshot = cloud(listOf(item("a", "Vale - Fire"), item("b", "Vale - Fireflies"), item("c", "Mist - Fire")))
        val index = CloudMusic(snapshot)
        val songs = index.search("vale")
        assertSame(songs, index.search("VALE"))
        for (query in listOf("Vale  fi", "Vale  Fire", "Vale  Firef", "Vale  Fire", "Fire", "Mist", "missing", " ")) {
            assertEquals(CloudMusic(snapshot).search(query), index.search(query), query)
        }
    }

    @Test
    fun artworkPreservesCatalogOrderAcrossBothFormsOfAFilenameAndHonorsDuration() {
        val song = AudioTrack("a", "Slow Tide", "Míra", "a", artworkUrl = "first", durationMs = 180_000)
        val combined = AudioTrack("b", "Mira Slow Tide", "", "b", artworkUrl = "second")
        val local = combined.copy(id = "c", url = "c", artworkUrl = null)
        val index = CatalogSongIndex(listOf(song, combined))
        assertEquals(local.copy(artworkUrl = "first"), index.withArtwork(local))
        assertEquals("second", index.withArtwork(local.copy(durationMs = 220_000)).artworkUrl)
        assertSame(song, index.withArtwork(song))
        val missing = local.copy(title = "Other")
        assertSame(missing, index.withArtwork(missing))
    }

    @Test
    fun borrowingArtworkDoesNotMergeRecordingsForPlayback() {
        val listed = AudioTrack("a", "Slow Tide", "Mira", "a", artworkUrl = "cover")
        val remaster = listed.copy(id = "b", title = "Slow Tide [2019 Remaster]", url = "b", artworkUrl = null)
        val index = CatalogSongIndex(listOf(listed))
        assertEquals("cover", index.withArtwork(remaster).artworkUrl)
        assertEquals(listOf(listed), index.unlisted(listOf(remaster)))
        assertEquals(emptyList(), index.unlisted(listOf(listed.copy(id = "c", url = "c"))))
    }
}
