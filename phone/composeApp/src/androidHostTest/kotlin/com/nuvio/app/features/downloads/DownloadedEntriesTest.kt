package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DownloadedEntriesTest {
    private val movie = downloadItem(id = "show:series").copy(status = DownloadStatus.Completed, createdAtEpochMs = 5)
    private val episode = downloadItem(id = "one").copy(
        parentMetaId = "series",
        seasonNumber = 1,
        episodeNumber = 1,
        status = DownloadStatus.Completed,
    )

    @Test
    fun newestReadyItemOrdersTheShowAndPendingEpisodesAreCountedSeparately() {
        val next = episode.copy(id = "two", episodeNumber = 2, createdAtEpochMs = 10)
        val pending = episode.copy(id = "three", episodeNumber = 3, status = DownloadStatus.Downloading)
        val entries = listOf(movie, next, pending, episode).downloadedEntries()
        assertEquals(2, entries.size)
        val show = assertIs<DownloadedEntry.Show>(entries.first())
        assertEquals(listOf(episode, next), show.episodes)
        assertEquals(1, show.downloadingCount)
        assertEquals(movie, assertIs<DownloadedEntry.Movie>(entries.last()).item)
        // A legacy movie ID can look just like the synthetic key of the show above.
        assertEquals(entries.size, entries.map { it.key }.distinct().size)
    }

    @Test
    fun onlyCompletedDownloadsAppearAsReady() {
        val notReady = DownloadStatus.entries.filterNot { it == DownloadStatus.Completed }.map { episode.copy(status = it) }
        assertTrue(notReady.downloadedEntries().isEmpty())
        assertTrue(emptyList<DownloadItem>().downloadedEntries().isEmpty())
    }
}
