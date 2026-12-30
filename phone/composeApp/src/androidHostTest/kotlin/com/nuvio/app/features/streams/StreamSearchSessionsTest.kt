package com.nuvio.app.features.streams

import android.app.Application
import com.nuvio.app.features.servers.ServerStreamSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamSearchSessionsTest {
    @Volatile
    private var loads = 0

    @Volatile
    private var failures = 0
    private val asked = CopyOnWriteArrayList<Int>()

    @Before
    fun reset() = runBlocking {
        StreamSearchSessions.clear()
        loads = 0
        failures = 0
    }

    @Test
    fun aSecondSearchForTheSameEpisodeReusesTheResults() = runBlocking {
        val first = StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        val second = StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()

        assertEquals(1, loads)
        assertEquals(first, second)
    }

    @Test
    fun forceRefreshStartsANewSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = true).toList()

        assertEquals(2, loads)
    }

    @Test
    fun anotherEpisodeIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(episode = 1), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE, targets(episode = 2), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun anotherProfileIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE + 1, targets(), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun aChangedSourceSetupIsASeparateSearch() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        StreamSearchSessions.search(PROFILE, targets(sourceId = "server:other"), forceRefresh = false).toList()

        assertEquals(2, loads)
    }

    @Test
    fun aTitleAskedForAheadIsNotAskedAgain() = runBlocking {
        StreamSearchSessions.askAhead(PROFILE, targets())
        val found = StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()

        assertEquals(1, loads)
        assertEquals(1, found.size)
    }

    @Test
    fun aSourceThatFailedAheadIsAskedAgainOnPlay() = runBlocking {
        failures = 1
        StreamSearchSessions.askAhead(PROFILE, targets())
        withTimeout(5_000) { while (loads < 1) delay(10) }
        delay(500) // until its message is there
        assertEquals(1, loads)

        val found = StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()

        assertEquals(2, loads)
        assertEquals(1, (found.single() as StreamLoadCompletion.Addon).group.streams.size)
    }

    @Test
    fun theTimeSinceAskingAheadCounts() = runBlocking {
        assertEquals(0, StreamSearchSessions.headStart(PROFILE, targets()).ageMs)
        StreamSearchSessions.askAhead(PROFILE, targets())
        delay(300)

        val start = StreamSearchSessions.headStart(PROFILE, targets())
        assertTrue(start.ageMs >= 250, "${start.ageMs} ms")
        assertEquals(1, start.answers)
    }

    @Test
    fun aSearchThatWasNotAskedForAheadHasNoHeadStart() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        delay(100)

        assertEquals(0, StreamSearchSessions.headStart(PROFILE, targets()).ageMs)
    }

    @Test
    fun manyTitlesAskedForAheadDoNotPushOutTheOneThatIsUsed() = runBlocking {
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()
        repeat(30) { StreamSearchSessions.askAhead(PROFILE, targets(episode = it + 2)) }
        StreamSearchSessions.search(PROFILE, targets(), forceRefresh = false).toList()

        assertEquals(1, asked.count { it == 1 })
    }

    private fun targets(episode: Int = 1, sourceId: String = "server:test") = StreamSearchTargets(
        type = "series",
        videoId = "tt2026:1:$episode",
        season = 1,
        episode = episode,
        streamAddons = emptyList(),
        serverSources = listOf(
            ServerStreamSource(addonId = sourceId, addonName = "Server", preferred = false) {
                synchronized(this@StreamSearchSessionsTest) {
                    loads++
                    asked += episode
                }
                if (failures-- > 0) error("no answer")
                listOf(StreamItem(name = "1080p", url = "https://example.com/$episode.mkv", addonName = "Server", addonId = sourceId))
            },
        ),
        pluginProviderGroups = emptyList(),
    )

    private companion object {
        const val PROFILE = 1
    }
}
