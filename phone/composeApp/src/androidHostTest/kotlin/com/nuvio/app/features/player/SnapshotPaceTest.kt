package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class SnapshotPaceTest {
    private suspend fun TestScope.waited(pace: SnapshotPace, moves: Boolean): Long {
        val before = currentTime
        pace.pause(moves)
        return currentTime - before
    }

    @Test
    fun `quick only while it moves on a visible screen`() = runTest {
        var visible = true
        val pace = SnapshotPace { visible }
        assertEquals(SnapshotPace.QUICK_MS, waited(pace, moves = true))
        assertEquals(SnapshotPace.SLOW_MS, waited(pace, moves = false))
        visible = false
        assertEquals(SnapshotPace.SLOW_MS, waited(pace, moves = true))
    }

    @Test
    fun `a change ends the slow wait`() = runTest {
        val pace = SnapshotPace { true }
        var ended = -1L
        launch {
            pace.pause(moves = false)
            ended = currentTime
        }
        advanceTimeBy(100)
        pace.hurry()
        testScheduler.runCurrent()
        assertEquals(100L, ended)
    }
}
