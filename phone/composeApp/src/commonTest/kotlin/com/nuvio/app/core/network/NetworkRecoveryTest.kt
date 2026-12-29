package com.nuvio.app.core.network

import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkRecoveryTest {
    @Test
    fun looksSoonAtFirstAndThenOnceAMinute() {
        assertEquals(listOf(5L, 10L, 20L, 40L, 60L, 60L), listOf(0, 1, 2, 3, 4, 90).map { networkRecoveryDelayMs(it) / 1000 })
    }
}
