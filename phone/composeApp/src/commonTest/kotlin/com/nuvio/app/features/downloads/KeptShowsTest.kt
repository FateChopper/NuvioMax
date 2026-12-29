package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals

class KeptShowsTest {
    private val episodes = (1..10).map { MetaVideo(id = "tt1:1:$it", title = "Episode $it", season = 1, episode = it) }

    private fun key(episode: Int) = downloadKey("tt1", 1, episode)

    private fun show(count: Int = 3, fetched: List<Int> = emptyList(), removeWatched: Boolean = false) = KeptShow(
        metaId = "tt1", metaType = "series", title = "Show", count = count, removeWatched = removeWatched,
        fetched = fetched.mapTo(HashSet(), ::key),
    )

    private fun download(episode: Int, status: DownloadStatus = DownloadStatus.Completed, metaId: String = "tt1") = DownloadItem(
        id = "$metaId-$episode", contentType = "series", parentMetaId = metaId, parentMetaType = "series",
        videoId = "$metaId:1:$episode", title = "Show", seasonNumber = 1, episodeNumber = episode, streamTitle = "",
        providerName = "", sourceUrl = "", fileName = "$episode.mkv", status = status, createdAtEpochMs = 0, updatedAtEpochMs = 0,
    )

    private fun queued(episode: Int, state: WantedState = WantedState.Waiting) = WantedDownload(
        contentType = "series", videoId = "tt1:1:$episode", parentMetaId = "tt1", parentMetaType = "series", title = "Show",
        seasonNumber = 1, episodeNumber = episode, state = state,
    )

    private fun plan(
        show: KeptShow,
        watched: Set<Int> = emptySet(),
        downloads: List<DownloadItem> = emptyList(),
        queued: List<WantedDownload> = emptyList(),
        retry: Boolean = false,
    ) = planKeptShow(show, episodes, { it.episode in watched }, downloads, queued, retry) { it.episodeNumber in watched }

    private fun KeptPlan.numbers() = fetch.map { it.episode }

    @Test
    fun theNextEpisodesFollowTheLastWatchedOne() {
        assertEquals(listOf(1, 2, 3), plan(show()).numbers())
        assertEquals(listOf(5, 6, 7), plan(show(), watched = setOf(1, 2, 4)).numbers())
        assertEquals(listOf(10), plan(show(), watched = (1..9).toSet()).numbers())
        assertEquals(emptyList(), plan(show(), watched = (1..10).toSet()).numbers())
    }

    @Test
    fun whatIsHereOrOnItsWayCountsWhoeverAskedForIt() {
        val plan = plan(show(), watched = setOf(1), downloads = listOf(download(2)), queued = listOf(queued(3)))
        assertEquals(listOf(4), plan.numbers())
    }

    @Test
    fun anEpisodeThePersonRemovedStaysAway() {
        assertEquals(listOf(4), plan(show(fetched = listOf(1, 2, 3)), downloads = listOf(download(1), download(3))).numbers())
    }

    @Test
    fun failedOnesAreAskedForAgainOnlyNowAndThen() {
        val failed = listOf(download(1, DownloadStatus.Failed))
        val missing = listOf(queued(2, WantedState.NotFound))
        val show = show(fetched = listOf(1, 2))
        assertEquals(listOf(3), plan(show, downloads = failed, queued = missing).numbers())
        assertEquals(listOf(1, 2, 3), plan(show, downloads = failed, queued = missing, retry = true).numbers())
    }

    @Test
    fun onlyWatchedEpisodesItFetchedItselfAreRemovedAndOnlyWhenAsked() {
        val downloads = listOf(download(1), download(2), download(3), download(4, DownloadStatus.Downloading), download(1, metaId = "tt2"))
        val watched = setOf(1, 2, 4)
        assertEquals(emptyList(), plan(show(fetched = listOf(1, 3, 4)), watched, downloads).remove)
        val remove = plan(show(fetched = listOf(1, 3, 4), removeWatched = true), watched, downloads).remove
        assertEquals(listOf("tt1-1"), remove.map { it.id })
    }
}
