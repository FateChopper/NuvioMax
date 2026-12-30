package com.nuvio.app.features.p2p

import kotlin.test.Test
import kotlin.test.assertEquals

class P2pTelemetryTest {
    @Test
    fun connectingStateCarriesStartupTelemetry() {
        val state = P2pStreamingState.Connecting(
            phase = "add_magnet",
            downloadSpeed = 2_000_000L,
            peers = 12,
            seeds = 7,
        )

        assertEquals("add_magnet", state.phase)
        assertEquals(2_000_000L, state.downloadSpeed)
        assertEquals(12, state.peers)
        assertEquals(7, state.seeds)
    }
}
