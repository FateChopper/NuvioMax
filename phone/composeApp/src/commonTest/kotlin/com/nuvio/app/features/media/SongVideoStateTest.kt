package com.nuvio.app.features.media

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SongVideoStateTest {
    @Test
    fun rendererLossKeepsQueueAndAllowsRetryWithoutCallingTheOldPlayer() = runTest {
        val queue = listOf(youTubeSong("first000001", "First"), youTubeSong("second00002", "Second"))
        val state = SongVideoState(queue, 0, this) {}
        state.show = { error("The old player has been destroyed") }

        state.onPlayerLost()
        state.onEnded()
        state.onRefused()
        assertTrue(state.failed)
        assertFalse(state.refused)
        assertNull(state.videoId)
        assertEquals(0, state.index)
        assertEquals(queue, state.songs)

        state.open(state.index)
        assertFalse(state.failed)
        assertEquals("first000001", state.videoId)
        state.next()
        assertEquals("second00002", state.videoId)
    }
}
