package com.nuvio.app.features.media

import com.nuvio.app.features.debrid.TorBoxMusicResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoveryTransfersTest {
    private val first = AudioTrack("discover:a/one.flac", "One", url = "https://archive.org/download/a/one.flac")
    private val second = first.copy(id = "discover:b/one.flac", url = "https://archive.org/download/b/one.flac")

    @Test
    fun startsAtOriginAndReusesOneTransferThroughSeeksAndRepeats() = runTest {
        var requests = 0
        var checks = 0
        val transfers = DiscoveryTransfers(backgroundScope, { true }, {
            requests++
            TorBoxMusicResult.Pending
        }, {
            checks++
            TorBoxMusicResult.Ready("https://cdn.test/one")
        })
        repeat(5) { transfers.start(first) }
        assertEquals(first.url, transfers.playable(first.url))
        assertNull(transfers.playable(second.url))
        runCurrent()
        assertEquals(DiscoveryState.Queued, transfers.state(first.url))
        advanceTimeBy(4_000)
        assertEquals(0, checks)
        advanceTimeBy(3_000)
        assertEquals(DiscoveryState.Saved, transfers.state(first.url))
        transfers.start(first)
        runCurrent()
        assertEquals(1, requests)
        assertEquals(1, checks)
        assertEquals("https://cdn.test/one", transfers.playable(first.url))
        // A bad cloud link falls back once to the very same recording.
        assertTrue(transfers.retryDirect(first.url))
        assertFalse(transfers.retryDirect(first.url))
        assertEquals(first.url, transfers.playable(first.url))
    }

    @Test
    fun oldAccountCannotPublishALateResultOrReuseItsPlaybackLink() = runTest {
        var valid = true
        val result = CompletableDeferred<TorBoxMusicResult>()
        val transfers = DiscoveryTransfers(backgroundScope, { valid }, { result.await() }, { error("unexpected probe") })
        transfers.start(first)
        runCurrent()
        valid = false
        result.complete(TorBoxMusicResult.Ready("https://private.test/link"))
        runCurrent()
        assertNull(transfers.playable(first.url))
        assertNull(transfers.state(first.url))
    }

    @Test
    fun timeoutsPreserveTheOriginalAndRepeatedFailuresDoNotSpin() = runTest {
        var requests = 0
        val transfers = DiscoveryTransfers(backgroundScope, { true }, {
            requests++
            if (it == first) error("network failed")
            TorBoxMusicResult.Pending
        }, { TorBoxMusicResult.Pending })
        transfers.start(first)
        transfers.start(second)
        advanceTimeBy(200_000)
        assertEquals(DiscoveryState.Failed, transfers.state(first.url))
        assertEquals(DiscoveryState.Queued, transfers.state(second.url))
        assertEquals(second.url, transfers.playable(second.url))
        assertEquals(first.url, transfers.playable(first.url))
        assertFalse(transfers.retryDirect(first.url))
        assertEquals(2, requests)
    }

    @Test
    fun cancelledProfileCannotCacheOrPollAnotherAccountsFiles() = runTest {
        var probes = 0
        val transfers = DiscoveryTransfers(backgroundScope, { true }, { TorBoxMusicResult.Pending }, {
            probes++
            TorBoxMusicResult.Unavailable
        })
        transfers.start(first)
        runCurrent()
        transfers.clear()
        advanceTimeBy(60_000)
        assertNull(transfers.playable(first.url))
        assertNull(transfers.state(first.url))
        assertEquals(0, probes)
    }
}
