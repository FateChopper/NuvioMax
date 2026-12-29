package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamDebridCacheStatus
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadQueueTest {
    private class FakeWork : DownloadQueueWork {
        override val downloads = MutableStateFlow(DownloadsUiState())
        override val openPlayers = MutableStateFlow(0)
        var offline = false
        var stored: String? = null
        var found: suspend (WantedDownload) -> List<StreamItem> = { listOf(stream("1080p")) }
        var dead = emptySet<String>()
        val started = mutableListOf<Pair<String, String>>()
        var full = false
        var lost = emptySet<Int>()
        override fun isLost(item: DownloadItem) = item.episodeNumber in lost

        var visible = true
        var answers = true
        override suspend fun isOffline() = offline
        override fun canStart() = visible
        override suspend fun prepare() = answers
        override suspend fun sources(wanted: WantedDownload) = found(wanted)
        override suspend fun ready(wanted: WantedDownload, stream: StreamItem) = stream.takeIf { it.name !in dead }
        override fun start(wanted: WantedDownload, stream: StreamItem): DownloadEnqueueResult {
            started += wanted.key to stream.name.orEmpty()
            val status = if (full) DownloadStatus.Failed else DownloadStatus.Downloading
            downloads.update { it.copy(items = it.items + item(wanted).copy(status = status)) }
            return if (full) DownloadEnqueueResult.Failed else DownloadEnqueueResult.Started
        }
        override fun load() = stored
        override fun save(payload: String) { stored = payload }

        fun finish(episode: Int, status: DownloadStatus = DownloadStatus.Completed) = downloads.update { state ->
            state.copy(items = state.items.map { if (it.episodeNumber == episode) it.copy(status = status) else it })
        }
    }

    private fun TestScope.runner(work: FakeWork) = DownloadQueueRunner(work, backgroundScope)

    @Test
    fun aSeasonGoesTwoAtATimeInOrder() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        assertEquals(4, queue.add((1..4).map(::episode)))
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
        assertEquals(listOf(3, 4), queue.state.value.items.map { it.episodeNumber })

        work.finish(2)
        runCurrent()
        assertEquals(listOf(1, 2, 3), work.episodes())

        // One that fails, or that the person pauses, makes room as well.
        work.finish(1, DownloadStatus.Failed)
        runCurrent()
        assertEquals(listOf(1, 2, 3, 4), work.episodes())
        assertTrue(queue.state.value.items.isEmpty())
        assertFalse(queue.state.value.hasWork)
    }

    @Test
    fun whatIsAlreadyHereIsNotAddedAgain() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        work.downloads.value = DownloadsUiState(listOf(item(episode(1)), item(episode(2)).copy(status = DownloadStatus.Failed)))
        assertEquals(1, queue.add(listOf(episode(1), episode(2), episode(2))))
        assertEquals(0, queue.add(listOf(episode(1))))
    }

    @Test
    fun oneWhoseFileIsGoneCanBeDownloadedAgain() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        work.downloads.value = DownloadsUiState((1..2).map { item(episode(it)).copy(status = DownloadStatus.Completed) })
        work.lost = setOf(2)
        assertEquals(1, queue.add(listOf(episode(1), episode(2))))
        runCurrent()
        assertEquals(listOf(2), work.episodes())
    }

    @Test
    fun aDeadLinkFallsBackAndNoSourceIsShown() = runTest {
        val work = FakeWork()
        work.found = { if (it.episodeNumber == 1) listOf(stream("1080p dead"), stream("720p")) else emptyList() }
        work.dead = setOf("1080p dead")
        val queue = runner(work)
        queue.add(listOf(episode(1), episode(2)))
        runCurrent()
        assertEquals(listOf("show|1|1" to "720p"), work.started)
        assertEquals(WantedState.NotFound, queue.state.value.items.single().state)

        work.found = { listOf(stream("1080p")) }
        queue.retry("show|1|2")
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
    }

    @Test
    fun itWaitsForTheConnection() = runTest {
        val work = FakeWork().apply { offline = true }
        val queue = runner(work)
        queue.add(listOf(episode(1)))
        runCurrent()
        assertTrue(work.started.isEmpty())
        assertEquals(WantedState.Waiting, queue.state.value.items.single().state)
        work.offline = false
        advanceTimeBy(DownloadQueueRunner.OfflineWaitMs + 1)
        runCurrent()
        assertEquals(listOf(1), work.episodes())
    }

    @Test
    fun itWaitsForAddonsAndForTheAppToBeOpen() = runTest {
        val work = FakeWork().apply { answers = false; found = { if (answers) listOf(stream("1080p")) else emptyList() } }
        val queue = runner(work)
        queue.add(listOf(episode(1), episode(2)))
        runCurrent()
        assertEquals(listOf(WantedState.Waiting, WantedState.Waiting), queue.state.value.items.map { it.state })
        work.answers = true
        work.visible = false
        advanceTimeBy(DownloadQueueRunner.OfflineWaitMs + 1)
        runCurrent()
        assertTrue(work.started.isEmpty())
        work.visible = true
        advanceTimeBy(DownloadQueueRunner.OfflineWaitMs + 1)
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
    }

    @Test
    fun oneDownloadedByHandInTheMeantimeIsLeftAlone() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        queue.add((1..3).map(::episode))
        runCurrent()
        work.downloads.update { it.copy(items = it.items + item(episode(3)).copy(status = DownloadStatus.Completed)) }
        work.finish(1)
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
        assertTrue(queue.state.value.items.isEmpty())
    }

    @Test
    fun nothingFoundWhileSomethingPlaysIsLookedForAgainAfterwards() = runTest {
        val work = FakeWork()
        work.openPlayers.value = 1
        work.found = { if (work.openPlayers.value > 0) emptyList() else listOf(stream("1080p")) }
        val queue = runner(work)
        queue.add(listOf(episode(1)))
        runCurrent()
        assertEquals(WantedState.Waiting, queue.state.value.items.single().state)
        work.openPlayers.value = 0
        runCurrent()
        assertEquals(listOf(1), work.episodes())
    }

    @Test
    fun pauseStopsTheNextOneAndResumeCarriesOn() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        queue.add((1..3).map(::episode))
        runCurrent()
        queue.setPaused(true)
        work.finish(1)
        work.finish(2)
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
        queue.setPaused(false)
        runCurrent()
        assertEquals(listOf(1, 2, 3), work.episodes())
    }

    @Test
    fun onAFullPhoneTheRestOfTheSeasonWaits() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        work.full = true
        queue.add((1..4).map(::episode))
        runCurrent()
        assertEquals(listOf(1), work.episodes())
        assertEquals(listOf(2, 3, 4), queue.state.value.items.map { it.episodeNumber })
        assertTrue(queue.state.value.paused)

        work.full = false
        queue.setPaused(false)
        runCurrent()
        assertEquals(listOf(1, 2, 3), work.episodes())
    }

    @Test
    fun aDownloadThatFillsThePhoneHoldsTheOthersUntilThePersonGoesOn() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        queue.add((1..5).map(::episode))
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())

        work.downloads.value = DownloadsUiState(work.downloads.value.items.map {
            it.copy(status = DownloadStatus.Failed, errorMessage = NoRoom, updatedAtEpochMs = 5)
        })
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
        assertTrue(queue.state.value.paused)

        // The two that stopped are still there. They don't hold it up a second time.
        queue.setPaused(false)
        runCurrent()
        assertEquals(listOf(1, 2, 3, 4), work.episodes())
    }

    @Test
    fun aPhoneThatFillsUpDuringASearchStartsNothingMore() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        // The first download fills the phone while the second one's source is being looked for.
        work.found = { wanted ->
            if (wanted.episodeNumber == 2) {
                work.downloads.value = DownloadsUiState(work.downloads.value.items.map {
                    it.copy(status = DownloadStatus.Failed, errorMessage = NoRoom, updatedAtEpochMs = 5)
                })
            }
            listOf(stream("1080p"))
        }
        queue.add((1..3).map(::episode))
        runCurrent()
        assertEquals(listOf(1), work.episodes())
        assertTrue(queue.state.value.paused)
        assertEquals(listOf(WantedState.Waiting, WantedState.Waiting), queue.state.value.items.map { it.state })
    }

    @Test
    fun aFilmThatIsTooLargeDoesNotStopTheOthers() = runTest {
        val work = FakeWork()
        val queue = runner(work)
        queue.add((1..4).map(::episode))
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
        work.downloads.value = DownloadsUiState(work.downloads.value.items.map {
            if (it.episodeNumber == 1) it.copy(status = DownloadStatus.Failed, errorMessage = TooLarge, updatedAtEpochMs = 5) else it
        })
        runCurrent()
        assertEquals(listOf(1, 2, 3), work.episodes())
        assertFalse(queue.state.value.paused)
        assertTrue(work.downloads.value.items.first { it.episodeNumber == 1 }.hadNoRoom)
    }

    @Test
    fun aFullPhoneIsToldFromOtherFaults() {
        val full = java.io.IOException("write failed: ENOSPC (No space left on device)")
        assertTrue(full.meansNoRoom())
        assertTrue(IllegalStateException("stopped", full).meansNoRoom())
        assertFalse(java.io.IOException("unexpected end of stream").meansNoRoom())
        assertFalse(shouldRetryAndroidDownload(full, retries = 0))
        assertTrue(shouldRetryAndroidDownload(java.io.IOException("unexpected end of stream"), retries = 0))
    }

    @Test
    fun removingTheOneBeingLookedForMovesOn() = runTest {
        val work = FakeWork()
        work.found = { if (it.episodeNumber == 1) awaitCancellation() else listOf(stream("1080p")) }
        val queue = runner(work)
        queue.add(listOf(episode(1), episode(2)))
        runCurrent()
        assertEquals(WantedState.Searching, queue.state.value.items.first().state)
        queue.remove("show|1|1")
        runCurrent()
        assertEquals(listOf(2), work.episodes())
    }

    @Test
    fun restoringDuplicateQueueEntriesOnlyStartsEachEpisodeOnce() = runTest {
        val work = FakeWork().apply {
            stored = Json.encodeToString(WantedDownloads(listOf(episode(1), episode(1), episode(2))))
        }
        runner(work).load()
        runCurrent()
        assertEquals(listOf(1, 2), work.episodes())
    }

    @Test
    fun theQueueSurvivesTheAppClosing() = runTest {
        val work = FakeWork()
        work.found = { awaitCancellation() }
        runner(work).add(listOf(episode(1), episode(2)))
        runCurrent()

        val reopened = FakeWork().apply { stored = work.stored }
        val queue = runner(reopened)
        queue.load()
        runCurrent()
        assertEquals(listOf(1, 2), reopened.episodes())
    }

    @Test
    fun thePickKeepsToTheSizeAskedFor() {
        val streams = listOf(
            stream("Show 2160p WEB"),
            stream("Show HDTS 1080p"),
            stream("Show 720p WEB"),
            stream("Show WEB"),
            stream("Show 1080p WEB"),
        )
        assertEquals(
            listOf("Show 1080p WEB", "Show 720p WEB", "Show WEB", "Show HDTS 1080p"),
            DownloadPick(maxHeight = 1080).order(streams).map { it.name },
        )
        assertEquals("Show 2160p WEB", DownloadPick().order(streams).first().name)
    }

    @Test
    fun whatNoServiceHasReadyIsLeftOut() {
        val notReady = stream("Show 2160p WEB").copy(
            url = null,
            infoHash = "a".repeat(40),
            debridCacheStatus = StreamDebridCacheStatus("torbox", "TorBox", StreamDebridCacheState.NOT_CACHED),
        )
        val streams = List(DownloadQueueRunner.MaxTries) { notReady } + stream("Show 1080p WEB")

        assertEquals(listOf("Show 1080p WEB"), DownloadPick().order(streams).map { it.name })
    }

    @Test
    fun theSameReleaseComesFirst() {
        val chosen = stream("Show 720p GRP", group = "grp-720", addon = "b")
        val streams = listOf(
            stream("Show 720p other", addon = "b"),
            stream("Show 720p GRP", group = "grp-720", addon = "a"),
            stream("Show 720p GRP", group = "grp-720", addon = "b"),
            stream("Show 1080p other", addon = "b"),
        )
        val order = downloadPickLike(chosen).order(streams)
        assertEquals(listOf("b", "a", "b"), order.map { it.addonId })
        assertEquals("Show 720p other", order.last().name)
    }

    private fun FakeWork.episodes() = started.map { it.first.substringAfterLast('|').toInt() }

    private companion object {
        fun episode(number: Int) = WantedDownload(
            contentType = "series", videoId = "show:1:$number", parentMetaId = "show", parentMetaType = "series",
            title = "Show", seasonNumber = 1, episodeNumber = number,
        )

        fun stream(name: String, group: String? = null, addon: String = "a") = StreamItem(
            name = name, url = "https://example.test/$name.mkv", addonName = addon, addonId = addon,
            behaviorHints = StreamBehaviorHints(bingeGroup = group),
        )

        fun item(wanted: WantedDownload) = DownloadItem(
            id = wanted.key, contentType = wanted.contentType, parentMetaId = wanted.parentMetaId, parentMetaType = wanted.parentMetaType,
            videoId = wanted.videoId, title = wanted.title, seasonNumber = wanted.seasonNumber, episodeNumber = wanted.episodeNumber,
            streamTitle = "", providerName = "", sourceUrl = "", fileName = wanted.key, status = DownloadStatus.Downloading,
            createdAtEpochMs = 1, updatedAtEpochMs = 1,
        )
    }
}
